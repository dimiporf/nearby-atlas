package org.nearbyatlas;

import android.Manifest;
import android.app.*;
import android.os.Bundle;
import android.content.pm.PackageManager;
import android.media.*;
import android.view.MotionEvent;
import android.widget.*;
import com.google.android.gms.nearby.Nearby;
import com.google.android.gms.nearby.connection.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

public final class RadioActivity extends Activity {
    private static final String SERVICE = "org.nearbyatlas.radio.v1";
    private static final int RATE = 16000;
    private final Map<String, String> peers = new LinkedHashMap<>();
    private final Set<String> connected = new LinkedHashSet<>();
    private final Set<String> pending = new HashSet<>();
    private ConnectionsClient client;
    private LinearLayout devices;
    private TextView status, history;
    private EditText message;
    private Button talk;
    private Button send;
    private Button microphone;
    private Button demoToggle, demoLink, demoReceive;
    private TextView micStatus;
    private boolean demo, demoConnected;
    private boolean micRecording;
    private final android.os.Handler ui = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable endDemoReception = () -> {
        listening = false;
        render();
    };
    private AlertDialog peerPicker;
    private boolean active;
    private volatile boolean talking, listening;
    private Thread captureThread;
    private volatile Payload incoming;
    private volatile PipedOutputStream outgoing;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        client = Nearby.getConnectionsClient(this);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        AtlasLayout.inset(this, root, 12);
        root.setFocusableInTouchMode(true);
        root.addView(AtlasLayout.title(this, "ATLAS · Intercom"));
        ScrollView screen = new ScrollView(this);
        screen.addView(page);
        root.addView(screen, new LinearLayout.LayoutParams(-1, 0, 1));
        status = new TextView(this);
        status.setTypeface(android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.BOLD);
        int pad = AtlasLayout.dp(this, 16);
        status.setPadding(pad, pad, pad, pad);
        status.setBackground(GlassPanel.surface(this, 0xff202d23, 0xff617458, 18));
        status.setTextColor(0xffcce4a1);
        micStatus = new TextView(this);
        micStatus.setTypeface(android.graphics.Typeface.MONOSPACE);
        micStatus.setPadding(pad, pad / 2, pad, pad / 2);
        devices = new LinearLayout(this);
        devices.setOrientation(LinearLayout.VERTICAL);
        history = new TextView(this);
        history.setMaxLines(8);
        history.setMovementMethod(new android.text.method.ScrollingMovementMethod());
        message = new EditText(this);
        message.setHint("Message to connected devices");
        message.setSingleLine(true);
        message.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEND);
        message.setOnEditorActionListener((view, action, event) -> {
            if (action != android.view.inputmethod.EditorInfo.IME_ACTION_SEND) return false;
            sendText();
            return true;
        });
        message.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) {
                updateSend();
            }
            @Override public void afterTextChanged(android.text.Editable text) {}
        });
        message.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(2000)});
        talk = new Button(this);
        talk.setText("Hold to talk");
        talk.setMinHeight(AtlasLayout.dp(this, 96));
        talk.setTextSize(20);
        talk.setLetterSpacing(0.08f);
        talk.setTextColor(0xfff5f4e7);
        talk.setOnTouchListener((view, event) -> {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    view.getParent().requestDisallowInterceptTouchEvent(true);
                    startTalk();
                    return true;
                case MotionEvent.ACTION_UP: view.performClick(); stopTalk(); return true;
                case MotionEvent.ACTION_CANCEL: stopTalk(); return true;
                default: return true;
            }
        });
        page.addView(status);
        page.addView(micStatus);
        page.addView(button("Nearby devices", () -> {
            if (demo) line("Use Connect demo device while in silent demo.");
            else showPeers();
        }));
        page.addView(talk);
        microphone = button("Enable microphone", () -> permissions(11));
        page.addView(microphone);
        demoToggle = button("Silent demo", this::toggleDemo);
        demoLink = button("Connect demo device", () -> {
            if (!demo) return;
            demoConnected = !demoConnected;
            stopDemoActivity();
            line(demoConnected ? "DEMO-01 connected" : "DEMO-01 disconnected");
            render();
        });
        demoReceive = button("Simulate incoming voice", () -> {
            if (!demo || !demoConnected || talking || listening) return;
            listening = true;
            render();
            ui.postDelayed(endDemoReception, 5000);
        });
        page.addView(demoToggle);
        page.addView(demoLink);
        page.addView(demoReceive);
        page.addView(history);
        LinearLayout composer = new LinearLayout(this);
        composer.setGravity(android.view.Gravity.CENTER_VERTICAL);
        composer.addView(message, new LinearLayout.LayoutParams(0, -2, 1));
        send = button("Send", this::sendText);
        composer.addView(send);
        root.addView(composer);
        setContentView(root);
        render();
    }

    private void toggleDemo() {
        if (active || !connected.isEmpty() || !pending.isEmpty()) return;
        stopDemoActivity();
        demo = !demo;
        demoConnected = false;
        history.setText("");
        message.setText("");
        render();
    }

    private void stopDemoActivity() {
        ui.removeCallbacks(endDemoReception);
        if (demo) {
            talking = false;
            listening = false;
        }
    }

    private boolean hasPeer() { return demo ? demoConnected : !connected.isEmpty(); }

    private void showPeers() {
        if (peerPicker != null && peerPicker.isShowing()) return;
        ScrollView list = new ScrollView(this);
        list.addView(devices);
        peerPicker = new AlertDialog.Builder(this).setTitle("Nearby devices")
                .setView(list).setNegativeButton("Done", null).create();
        peerPicker.setOnDismissListener(dialog -> list.removeView(devices));
        peerPicker.show();
        if (!active) permissions(10);
        render();
    }

    private void updateSend() {
        if (send != null) send.setEnabled(hasPeer() && !message.getText().toString().trim().isEmpty());
    }

    private Button button(String label, Runnable command) {
        Button button = new Button(this);
        button.setText(label);
        button.setOnClickListener(view -> command.run());
        return button;
    }

    private void permissions(int request) {
        List<String> needed = new ArrayList<>();
        if (request == 11) needed.add(Manifest.permission.RECORD_AUDIO);
        else if (android.os.Build.VERSION.SDK_INT < 31) needed.add(Manifest.permission.ACCESS_FINE_LOCATION);
        else {
            needed.addAll(Arrays.asList(Manifest.permission.BLUETOOTH_SCAN,
                    Manifest.permission.BLUETOOTH_ADVERTISE, Manifest.permission.BLUETOOTH_CONNECT));
            if (android.os.Build.VERSION.SDK_INT >= 33) needed.add(Manifest.permission.NEARBY_WIFI_DEVICES);
            else needed.add(Manifest.permission.ACCESS_FINE_LOCATION);
        }
        needed.removeIf(permission -> checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED);
        if (!needed.isEmpty()) requestPermissions(needed.toArray(new String[0]), request);
        else if (request == 10) startNearby();
        else render();
    }

    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] grants) {
        super.onRequestPermissionsResult(request, permissions, grants);
        if (grants.length == 0) return;
        for (int grant : grants) if (grant != PackageManager.PERMISSION_GRANTED) {
            line("Permission denied"); return;
        }
        if (request == 10) startNearby();
        render();
    }

    private void startNearby() {
        if (active || demo) return;
        active = true;
        String alias = "Atlas " + UUID.randomUUID().toString().substring(0, 6);
        client.startAdvertising(alias, SERVICE, connections,
                new AdvertisingOptions.Builder().setStrategy(Strategy.P2P_CLUSTER).build())
                .addOnFailureListener(error -> line("Advertising failed: " + error.getMessage()));
        client.startDiscovery(SERVICE, new EndpointDiscoveryCallback() {
            @Override public void onEndpointFound(String id, DiscoveredEndpointInfo info) {
                if (active) { peers.put(id, info.getEndpointName()); render(); }
            }
            @Override public void onEndpointLost(String id) {
                if (!connected.contains(id) && !pending.contains(id)) { peers.remove(id); render(); }
            }
        }, new DiscoveryOptions.Builder().setStrategy(Strategy.P2P_CLUSTER).build())
                .addOnFailureListener(error -> line("Discovery failed: " + error.getMessage()));
        line("This device: " + alias);
        render();
    }

    private final ConnectionLifecycleCallback connections = new ConnectionLifecycleCallback() {
        @Override public void onConnectionInitiated(String id, ConnectionInfo info) {
            if (!active || connected.size() + pending.size() >= 4 && !pending.contains(id)) {
                client.rejectConnection(id); return;
            }
            peers.put(id, info.getEndpointName());
            pending.add(id);
            new AlertDialog.Builder(RadioActivity.this).setTitle(info.getEndpointName())
                    .setMessage("Compare this code on both devices: " + info.getAuthenticationDigits())
                    .setPositiveButton("Codes match", (dialog, which) -> {
                        if (active) client.acceptConnection(id, payloads).addOnFailureListener(error -> {
                            pending.remove(id); line("Could not accept connection"); render();
                        });
                    })
                    .setNegativeButton("Reject", (dialog, which) -> client.rejectConnection(id))
                    .setOnCancelListener(dialog -> client.rejectConnection(id)).show();
            render();
        }

        @Override public void onConnectionResult(String id, ConnectionResolution result) {
            pending.remove(id);
            if (!active) return;
            if (result.getStatus().isSuccess()) connected.add(id);
            else line("Connection failed or declined");
            render();
        }

        @Override public void onDisconnected(String id) {
            connected.remove(id);
            pending.remove(id);
            if (connected.isEmpty()) stopTalk();
            render();
        }
    };

    private final PayloadCallback payloads = new PayloadCallback() {
        @Override public void onPayloadReceived(String id, Payload payload) {
            if (!active || !connected.contains(id)) { payload.close(); return; }
            if (payload.getType() == Payload.Type.BYTES) {
                byte[] bytes = payload.asBytes();
                if (bytes != null && bytes.length <= 8000)
                    line(peers.getOrDefault(id, "Peer") + ": " + new String(bytes, StandardCharsets.UTF_8));
                payload.close();
            } else if (payload.getType() == Payload.Type.STREAM && !talking && !listening) {
                listening = true;
                incoming = payload;
                render();
                new Thread(() -> play(payload), "atlas-play").start();
            } else {
                client.cancelPayload(payload.getId());
                payload.close();
            }
        }
        @Override public void onPayloadTransferUpdate(String id, PayloadTransferUpdate update) {}
    };

    private void sendText() {
        String value = message.getText().toString().trim();
        if (value.isEmpty() || !hasPeer()) return;
        if (demo) {
            line("You → DEMO-01: " + value);
            line("DEMO-01: Message received");
            message.setText("");
            return;
        }
        client.sendPayload(new ArrayList<>(connected), Payload.fromBytes(value.getBytes(StandardCharsets.UTF_8)))
                .addOnSuccessListener(unused -> line("You (queued for sending): " + value))
                .addOnFailureListener(error -> line("Send failed"));
        message.setText("");
    }

    private void startTalk() {
        if (demo) {
            if (demoConnected && !listening) { talking = true; render(); }
            return;
        }
        if (!active || talking || listening || connected.isEmpty()
                || (captureThread != null && captureThread.isAlive())) return;
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            line("Enable the microphone, then hold to talk"); return;
        }
        try {
            PipedInputStream input = new PipedInputStream(16384);
            PipedOutputStream output = new PipedOutputStream(input);
            outgoing = output;
            talking = true;
            client.sendPayload(new ArrayList<>(connected), Payload.fromStream(input))
                    .addOnFailureListener(error -> { stopTalk(); line("Voice connection failed"); });
            captureThread = new Thread(() -> capture(output), "atlas-mic");
            captureThread.start();
            render();
        } catch (IOException error) {
            line("Could not open microphone stream");
        }
    }

    private void capture(PipedOutputStream output) {
        AudioRecord mic = null;
        try (PipedOutputStream stream = output) {
            int minimum = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT);
            mic = new AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, RATE,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, Math.max(2048, minimum));
            if (!talking) return;
            mic.startRecording();
            if (mic.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING)
                throw new IllegalStateException("Microphone did not start");
            runOnUiThread(() -> {
                if (talking && outgoing == output) { micRecording = true; render(); }
            });
            byte[] frame = new byte[640];
            long deadline = android.os.SystemClock.elapsedRealtime() + 30000;
            while (talking && android.os.SystemClock.elapsedRealtime() < deadline) {
                int count = mic.read(frame, 0, frame.length);
                if (count <= 0 || !talking) break;
                stream.write(frame, 0, count);
            }
        } catch (IOException | RuntimeException error) {
            if (talking) runOnUiThread(() -> line("Microphone stream interrupted"));
        } finally {
            if (mic != null) mic.release();
            runOnUiThread(this::stopTalk);
        }
    }

    private void play(Payload payload) {
        AudioTrack track = null;
        try (InputStream source = payload.asStream().asInputStream()) {
            int minimum = AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT);
            track = new AudioTrack(AudioManager.STREAM_MUSIC, RATE, AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT, Math.max(2048, minimum), AudioTrack.MODE_STREAM);
            track.play();
            byte[] frame = new byte[640];
            int count;
            while (listening && (count = source.read(frame)) > 0)
                if (track.write(frame, 0, count) < 0) break;
        } catch (IOException | RuntimeException ignored) {
            // Disconnect or an unavailable audio output ends the stream.
        } finally {
            if (track != null) track.release();
            payload.close();
            runOnUiThread(() -> { incoming = null; listening = false; render(); });
        }
    }

    private void stopTalk() {
        talking = false;
        micRecording = false;
        PipedOutputStream output = outgoing;
        outgoing = null;
        if (output != null) try { output.close(); } catch (IOException ignored) {}
        render();
    }

    private void line(String value) {
        history.append(value + "\n");
        if (history.length() > 24000)
            history.setText(history.getText().subSequence(history.length() - 16000, history.length()));
    }

    private void render() {
        String mode = talking ? (demo || micRecording ? "TX · TRANSMITTING" : "TX · STARTING")
                : listening ? "RX · RECEIVING" : "STANDBY";
        status.setText((demo ? "SILENT DEMO · " : "") + mode + "\n" +
                (demo ? (demoConnected ? "DEMO-01 · Connected" : "No demo device")
                        : connected.size() + " connected" + (active ? "" : " · Radio off")));
        micStatus.setText(demo ? (talking ? "MIC OFF · Simulated transmission" : "MIC OFF · Silent demo")
                : micRecording ? "MIC LIVE · Recording" : "MIC OFF");
        micStatus.setTextColor((micRecording || demo && talking) ? 0xffa73628 :
                GlassPanel.dark(this) ? 0xffd8dfcc : 0xff344734);
        talk.setText(talking ? "Transmitting…" : listening ? "Receiving…" : "Hold to talk");
        talk.setEnabled(hasPeer() && !listening);
        demoToggle.setText(demo ? "Exit silent demo" : "Silent demo");
        demoToggle.setEnabled(demo || !active);
        demoLink.setVisibility(demo ? android.view.View.VISIBLE : android.view.View.GONE);
        demoLink.setText(demoConnected ? "Disconnect demo device" : "Connect demo device");
        demoReceive.setVisibility(demo ? android.view.View.VISIBLE : android.view.View.GONE);
        demoReceive.setEnabled(demoConnected && !talking && !listening);
        microphone.setVisibility(demo || checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED ? android.view.View.GONE : android.view.View.VISIBLE);
        updateSend();
        talk.setBackground(GlassPanel.surface(this, talking ? 0xff883c31 : listening ? 0xff2e5961 : 0xff465b3f,
                0xff879675, 24));
        devices.removeAllViews();
        if (peers.isEmpty()) {
            TextView empty = new TextView(this);
            int inset = AtlasLayout.dp(this, 16);
            empty.setPadding(inset, inset, inset, inset);
            empty.setText(active ? "Searching… Open ATLAS Intercom on another phone."
                    : "Enable Wi-Fi and Bluetooth, then allow nearby devices.");
            devices.addView(empty);
        }
        peers.forEach((id, name) -> {
            if (connected.contains(id) || pending.contains(id)) {
                TextView row = new TextView(this);
                int inset = AtlasLayout.dp(this, 12);
                row.setPadding(inset, inset, inset, inset);
                row.setText(name + (connected.contains(id) ? " · Connected" : " · Pairing"));
                devices.addView(row);
            }
            if (!connected.contains(id) && !pending.contains(id)) devices.addView(button("Pair with " + name, () -> {
                if (connected.size() + pending.size() >= 4) return;
                pending.add(id);
                client.requestConnection("Nearby Atlas", id, connections).addOnFailureListener(error -> {
                    pending.remove(id); line("Could not request connection"); render();
                });
                render();
            }));
        });
    }

    @Override protected void onStop() {
        stopDemoActivity();
        active = false;
        stopTalk();
        if (incoming != null) { client.cancelPayload(incoming.getId()); incoming.close(); }
        client.stopAdvertising();
        client.stopDiscovery();
        client.stopAllEndpoints();
        connected.clear();
        pending.clear();
        peers.clear();
        render();
        super.onStop();
    }
}
