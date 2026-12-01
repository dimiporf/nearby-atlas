package org.nearbyatlas;

import android.Manifest;
import android.app.Activity;
import android.app.Dialog;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.media.*;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.*;
import com.google.android.gms.nearby.Nearby;
import com.google.android.gms.nearby.connection.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

public final class RadioActivity extends Activity {
    private static final String SERVICE = "org.nearbyatlas.radio.v1";
    private static final int RATE = 16000, REQ_NEARBY = 10, REQ_MIC = 11;
    private final Map<String,String> peers = new LinkedHashMap<>();
    private final Set<String> connected = new LinkedHashSet<>(), pending = new HashSet<>();
    private final android.os.Handler ui = new android.os.Handler(android.os.Looper.getMainLooper());
    private ConnectionsClient client;
    private LinearLayout root, roster, messagePanel;
    private TextView status, hint, history, radioLed;
    private EditText message;
    private Button talk, send, host, scan, messages;
    private TextView pttUp, pttOff, pttDown;
    private VolumeLever volumeLever;
    private Dialog peerDialog;
    private boolean active, hosting, locked, micRecording;
    private String alias, hostPin = "";
    private volatile boolean talking, listening;
    private volatile PipedOutputStream outgoing;
    private volatile Payload incoming;
    private Thread captureThread;
    private float downY;
    private boolean gestureLocked;
    private int volumeKey = 0;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(Color.rgb(27,39,30));
        getWindow().setNavigationBarColor(Color.rgb(20,29,23));
        getWindow().getDecorView().setSystemUiVisibility(0);
        client = Nearby.getConnectionsClient(this);
        alias = "ATLAS-" + UUID.randomUUID().toString().substring(0,4).toUpperCase(Locale.ROOT);
        volumeKey = getPreferences(MODE_PRIVATE).getInt("pttVolumeKey",0);

        root = new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL);
        AtlasLayout.inset(this,root,16);
        root.setGravity(Gravity.CENTER_VERTICAL);
        root.setBackgroundColor(0xff181c19);
        ScrollView faceScroll = new ScrollView(this);
        faceScroll.setClipToPadding(false);
        faceScroll.setPadding(dp(7), dp(12), dp(7), dp(12));
        root.addView(faceScroll, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout face = new LinearLayout(this);
        face.setOrientation(LinearLayout.VERTICAL);
        face.setPadding(dp(16), dp(18), dp(16), dp(18));
        face.setBackground(GlassPanel.surface(this, 0xff30372c, 0xff69705b, 12));
        faceScroll.addView(face, new ScrollView.LayoutParams(-1, -2));

        LinearLayout header = row();
        TextView brand = title("ATLAS  /  INTERCOM");
        brand.setTextColor(0xfff0e9ce);
        header.addView(brand, new LinearLayout.LayoutParams(0, -2, 1));
        radioLed = label("RADIO");
        radioLed.setTextSize(11);
        radioLed.setCompoundDrawablePadding(dp(6));
        radioLed.setTextColor(0xffd0cbb8);
        header.addView(radioLed);
        face.addView(header);

        LinearLayout grille = new LinearLayout(this);
        grille.setOrientation(LinearLayout.VERTICAL);
        grille.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        grille.setPadding(dp(12), dp(7), dp(12), dp(4));
        grille.setBackground(GlassPanel.surface(this, 0xff292d28, 0xff444941, 9));
        for (int i = 0; i < 3; i++) {
            View slot = new View(this);
            slot.setBackground(GlassPanel.surface(this, 0xff141714, 0xff454a40, 4));
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-1, dp(3));
            size.bottomMargin = dp(4);
            grille.addView(slot, size);
        }
        face.addView(grille);

        status = label("");
        status.setTypeface(android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.BOLD);
        status.setTextSize(17);
        status.setTextColor(0xff152211);
        status.setPadding(dp(12), dp(10), dp(12), dp(10));
        status.setBackgroundResource(R.drawable.field_lcd);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        addSpaced(face, status, 12);

        LinearLayout actions = row();
        host = action("Host");
        host.setOnClickListener(v -> configureHost());
        scan = action("Find radio");
        scan.setOnClickListener(v -> begin(false));
        actions.addView(host, new LinearLayout.LayoutParams(0, dp(48), 1));
        LinearLayout.LayoutParams findSize = new LinearLayout.LayoutParams(0, dp(48), 1);
        findSize.leftMargin = dp(8);
        actions.addView(scan, findSize);
        addSpaced(face, actions, 8);

        roster = new LinearLayout(this);
        roster.setOrientation(LinearLayout.VERTICAL);
        face.addView(roster);

        talk = action("Hold to talk");
        talk.setTextSize(20);
        talk.setLetterSpacing(0.10f);
        talk.setAllCaps(true);
        talk.setMinHeight(dp(88));
        talk.setOnTouchListener((v, e) -> {
            boolean handled = pttTouch(v, e);
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN && talking) {
                v.getParent().requestDisallowInterceptTouchEvent(true);
            }
            return handled;
        });
        talk.setOnClickListener(v -> { if (locked) unlockChannel(); });
        addSpaced(face, talk, 10);
        hint = label("");
        hint.setGravity(Gravity.CENTER);
        hint.setTextSize(12);
        hint.setTextColor(0xffd0cbb8);
        face.addView(hint);

        TextView volumeTitle = label("VOLUME PTT");
        volumeTitle.setTextColor(0xffd0cbb8);
        volumeTitle.setTextSize(11);
        face.addView(volumeTitle);
        volumeLever = new VolumeLever(this);
        volumeLever.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        FrameLayout selector = new FrameLayout(this);
        selector.addView(volumeLever, new FrameLayout.LayoutParams(-1, -1));
        face.addView(selector, new LinearLayout.LayoutParams(-1, dp(96)));
        LinearLayout volume = row();
        pttUp = pttChoice("VOL UP", KeyEvent.KEYCODE_VOLUME_UP);
        pttOff = pttChoice("OFF", 0);
        pttDown = pttChoice("VOL DOWN", KeyEvent.KEYCODE_VOLUME_DOWN);
        volumeLever.setOnTouchListener((view, event) -> {
            if (event.getActionMasked() == MotionEvent.ACTION_UP
                    && event.getX() >= 0 && event.getX() < view.getWidth()
                    && event.getY() >= 0 && event.getY() < view.getHeight()) {
                float fraction = event.getX() / view.getWidth();
                (fraction < 1f / 3 ? pttUp : fraction < 2f / 3 ? pttOff : pttDown).performClick();
            }
            return true;
        });
        for (TextView choice : new TextView[]{pttUp, pttOff, pttDown}) {
            LinearLayout.LayoutParams segment = new LinearLayout.LayoutParams(0, dp(48), 1);
            volume.addView(choice, segment);
        }
        selector.addView(volume, new FrameLayout.LayoutParams(-1, dp(48), Gravity.BOTTOM));

        messagePanel = new LinearLayout(this);
        messagePanel.setOrientation(LinearLayout.VERTICAL);
        messagePanel.setVisibility(View.GONE);
        messages = action("Messages");
        messages.setOnClickListener(v -> {
            boolean show = messagePanel.getVisibility() != View.VISIBLE;
            messagePanel.setVisibility(show ? View.VISIBLE : View.GONE);
            messages.setText(show ? "Hide messages" : "Messages");
            if (show) faceScroll.post(() -> faceScroll.smoothScrollTo(0, face.getHeight()));
        });
        addSpaced(face, messages, 12);
        face.addView(messagePanel);

        history = label("");
        history.setTextColor(0xffe6e2d6);
        ScrollView historyScroll = new ScrollView(this);
        historyScroll.addView(history);
        messagePanel.addView(historyScroll, new LinearLayout.LayoutParams(-1, dp(108)));

        LinearLayout composer = row();
        message = new EditText(this);
        message.setSingleLine(true);
        message.setHint("Message");
        message.setPadding(dp(10), 0, dp(6), 0);
        composer.addView(message, new LinearLayout.LayoutParams(0, dp(48), 1));
        send = action("Send");
        send.setOnClickListener(v -> sendText());
        composer.addView(send);
        messagePanel.addView(composer);
        setContentView(root);
        render();
    }

    private void addSpaced(LinearLayout parent, View child, int margin) {
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-1, -2);
        size.topMargin = dp(margin);
        parent.addView(child, size);
    }
    private boolean dark(){return GlassPanel.dark(this);}
    private int ink(){return dark()?0xffd7dfcd:0xff344333;}
    private int dp(int n){return AtlasLayout.dp(this,n);}
    private LinearLayout row(){LinearLayout x=new LinearLayout(this);x.setOrientation(LinearLayout.HORIZONTAL);x.setGravity(Gravity.CENTER_VERTICAL);return x;}
    private TextView title(String s){TextView t=AtlasLayout.title(this,s);t.setTextSize(19);t.setLetterSpacing(.08f);return t;}
    private Button action(String s){Button b=new Button(this);b.setAllCaps(false);b.setText(s);b.setTextSize(13);b.setLetterSpacing(.05f);return b;}
    private TextView pttChoice(String label, int code) {
        TextView button = new TextView(this);
        button.setText(label);
        button.setTextSize(12);
        button.setTypeface(android.graphics.Typeface.create("sans-serif-condensed", android.graphics.Typeface.BOLD));
        button.setLetterSpacing(0.13f);
        button.setGravity(Gravity.CENTER_HORIZONTAL | Gravity.BOTTOM);
        button.setPadding(0, 0, 0, dp(12));
        button.setFocusable(true);
        button.setOnClickListener(v -> {
            volumeKey = code;
            getPreferences(MODE_PRIVATE).edit().putInt("pttVolumeKey", volumeKey).apply();
            renderPttChoice();
        });
        return button;
    }

    private void renderPttChoice() {
        pttUp.setSelected(volumeKey == KeyEvent.KEYCODE_VOLUME_UP);
        pttOff.setSelected(volumeKey == 0);
        pttDown.setSelected(volumeKey == KeyEvent.KEYCODE_VOLUME_DOWN);
        for (TextView choice : new TextView[]{pttUp, pttOff, pttDown}) {
            choice.setTextColor(choice.isSelected() ? 0xfff0e9ce : 0xffb7b9a7);
        }
        volumeLever.setPosition(volumeKey == 0 ? 0 : volumeKey == KeyEvent.KEYCODE_VOLUME_UP ? -1 : 1);
    }

    private void keyStyle(Button key, boolean enabled, int fill) {
        key.setEnabled(enabled);
        key.setTextColor(enabled ? 0xfff0e9ce : 0xffa5a7a1);
        int edge = enabled ? 0xff858777 : 0xff595c57;
        key.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x33ffffff),
                GlassPanel.surface(this, enabled ? fill : 0xff454842, edge, 4), null));
    }
    private void configureHost(){
        EditText field=new EditText(this); field.setSingleLine(true); field.setInputType(InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        field.setHint("Optional PIN · leave blank for open channel");
        field.setText(hostPin);
        LinearLayout box=dialogPanel("HOST CHANNEL");
        box.addView(label("Set an optional guest PIN. With no PIN, guests join without a verification code."));
        box.addView(field);
        Button start=action("START HOSTING"); Button cancel=action("CANCEL");
        LinearLayout actions=row(); actions.addView(cancel,new LinearLayout.LayoutParams(0,dp(50),1));actions.addView(start,new LinearLayout.LayoutParams(0,dp(50),1));box.addView(actions);
        Dialog d=showDialog(box);cancel.setOnClickListener(v->d.dismiss());start.setOnClickListener(v->{hostPin=field.getText().toString().trim();hosting=true;d.dismiss();begin(true);});
    }

    private void begin(boolean asHost){
        if(active)return;
        hosting = asHost;
        if (!permissionsGranted(REQ_NEARBY)) {
            requestPermissions(REQ_NEARBY);
            return;
        }
        hosting=asHost;active=true;alias="ATLAS-"+UUID.randomUUID().toString().substring(0,4).toUpperCase(Locale.ROOT);
        client.startAdvertising(alias,SERVICE,connections,new AdvertisingOptions.Builder().setStrategy(Strategy.P2P_CLUSTER).build())
                .addOnFailureListener(e->{line("HOST RADIO ERROR · "+e.getMessage());render();});
        client.startDiscovery(SERVICE,new EndpointDiscoveryCallback(){
            @Override public void onEndpointFound(String id,DiscoveredEndpointInfo info){peers.put(id,info.getEndpointName());render();}
            @Override public void onEndpointLost(String id){if(!connected.contains(id)&&!pending.contains(id))peers.remove(id);render();}
        },new DiscoveryOptions.Builder().setStrategy(Strategy.P2P_CLUSTER).build())
                .addOnFailureListener(e->{line("SCAN ERROR · "+e.getMessage());render();});
        line((hosting?"HOST":"SCANNER")+" ACTIVE · "+alias+" · DIRECT NEARBY RADIO");render();
    }

    private final ConnectionLifecycleCallback connections=new ConnectionLifecycleCallback(){
        @Override public void onConnectionInitiated(String id,ConnectionInfo info){
            if(!active||connected.size()+pending.size()>=4&&!pending.contains(id)){client.rejectConnection(id);return;}
            peers.put(id,info.getEndpointName());pending.add(id);
            if(hosting){
                if(hostPin.isEmpty()){client.acceptConnection(id,payloads).addOnFailureListener(e->line("ACCEPT ERROR · "+e.getMessage()));render();}
                else showPinEntry(id,info.getEndpointName(),hostPin);
            }else{
                // The host is the authority for an optional PIN; guests never invent or request one.
                client.acceptConnection(id,payloads).addOnFailureListener(e->line("ACCEPT ERROR · "+e.getMessage()));render();
            }
        }
        @Override public void onConnectionResult(String id,ConnectionResolution result){pending.remove(id);if(result.getStatus().isSuccess()){connected.add(id);line("LINK UP · "+peers.getOrDefault(id,"PEER"));}else line("LINK REFUSED OR LOST");render();}
        @Override public void onDisconnected(String id){connected.remove(id);pending.remove(id);line("LINK DOWN · "+peers.getOrDefault(id,"PEER"));if(connected.isEmpty())stopTransmit();render();}
    };

    private void showPinEntry(String id,String name,String requiredPin){
        EditText field=new EditText(this);field.setSingleLine(true);field.setInputType(InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_VARIATION_PASSWORD);field.setHint("Host PIN");
        LinearLayout box=dialogPanel("VERIFY GUEST");box.addView(label("Enter the PIN configured on this host before accepting "+name+"."));box.addView(field);
        LinearLayout actions=row();Button reject=action("REJECT");Button accept=action("ACCEPT");actions.addView(reject,new LinearLayout.LayoutParams(0,dp(50),1));actions.addView(accept,new LinearLayout.LayoutParams(0,dp(50),1));box.addView(actions);
        Dialog d=showDialog(box);
        d.setOnCancelListener(dialog -> {pending.remove(id);client.rejectConnection(id);render();});
        reject.setOnClickListener(v->d.cancel());
        accept.setOnClickListener(v->{String entered=field.getText().toString().trim();if(!entered.equals(requiredPin)){field.setError("PIN DOES NOT MATCH");return;}client.acceptConnection(id,payloads).addOnFailureListener(e->line("ACCEPT ERROR · "+e.getMessage()));d.dismiss();});
    }

    private boolean permissionsGranted(int request){
        if(request==REQ_MIC)return checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED;
        if(android.os.Build.VERSION.SDK_INT<31)return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED;
        if(checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN)!=PackageManager.PERMISSION_GRANTED||checkSelfPermission(Manifest.permission.BLUETOOTH_ADVERTISE)!=PackageManager.PERMISSION_GRANTED||checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)!=PackageManager.PERMISSION_GRANTED)return false;
        return android.os.Build.VERSION.SDK_INT<33||checkSelfPermission(Manifest.permission.NEARBY_WIFI_DEVICES)==PackageManager.PERMISSION_GRANTED;
    }
    private void requestPermissions(int request){
        ArrayList<String> needed=new ArrayList<>();
        if(request==REQ_MIC)needed.add(Manifest.permission.RECORD_AUDIO);
        else if(android.os.Build.VERSION.SDK_INT<31)needed.add(Manifest.permission.ACCESS_FINE_LOCATION);
        else{needed.add(Manifest.permission.BLUETOOTH_SCAN);needed.add(Manifest.permission.BLUETOOTH_ADVERTISE);needed.add(Manifest.permission.BLUETOOTH_CONNECT);if(android.os.Build.VERSION.SDK_INT>=33)needed.add(Manifest.permission.NEARBY_WIFI_DEVICES);}
        needed.removeIf(p->checkSelfPermission(p)==PackageManager.PERMISSION_GRANTED);
        if(needed.isEmpty()){if(request==REQ_NEARBY)begin(hosting);return;}
        requestPermissions(needed.toArray(new String[0]),request);
    }
    @Override public void onRequestPermissionsResult(int code,String[] p,int[] grants){super.onRequestPermissionsResult(code,p,grants);boolean ok=grants.length>0;for(int g:grants)ok&=g==PackageManager.PERMISSION_GRANTED;if(!ok){line("ACCESS NOT GRANTED · TEXT RADIO CAN STILL BE USED WHEN AVAILABLE");render();return;}if(code==REQ_NEARBY)begin(hosting);else if(code==REQ_MIC){line("MIC READY · HOLD TO TRANSMIT");render();}}

    private boolean pttTouch(View v,MotionEvent e){
        switch(e.getActionMasked()){
            case MotionEvent.ACTION_DOWN:if(locked){unlockChannel();return true;}downY=e.getRawY();gestureLocked=false;startTransmit();return true;
            case MotionEvent.ACTION_MOVE:if(talking&&!locked&&!gestureLocked&&e.getRawY()-downY>dp(64)){gestureLocked=true;locked=true;hint.setText("CHANNEL LOCKED OPEN  ·  TAP TO CLOSE");render();}return true;
            case MotionEvent.ACTION_UP:
                if (!locked) stopTransmit();
                return true;
            case MotionEvent.ACTION_CANCEL:
                stopTransmit();
                return true;
            default:return true;
        }
    }
    private void startTransmit(){
        if(!active||connected.isEmpty()||talking||listening||(captureThread!=null&&captureThread.isAlive()))return;
        if (!permissionsGranted(REQ_MIC)) {
            requestPermissions(REQ_MIC);
            return;
        }
        try{PipedInputStream input=new PipedInputStream(32768);PipedOutputStream output=new PipedOutputStream(input);outgoing=output;talking=true;
            client.sendPayload(new ArrayList<>(connected),Payload.fromStream(input)).addOnFailureListener(e->{
                if (outgoing != output) return;
                stopTransmit();
                line("VOICE LINK ERROR · "+e.getMessage());
            });
            captureThread=new Thread(()->capture(output),"atlas-mic");captureThread.start();render();
        }catch(IOException e){line("MIC STREAM COULD NOT START");}
    }
    private void stopTransmit() {
        locked = false;
        gestureLocked = false;
        talking = false;
        micRecording = false;
        PipedOutputStream stream = outgoing;
        outgoing = null;
        if (stream != null) {
            try { stream.close(); } catch (IOException ignored) {}
        }
        render();
    }
    private void unlockChannel(){locked=false;gestureLocked=false;stopTransmit();hint.setText("HOLD TO TALK  ·  DRAG DOWN TO LOCK OPEN CHANNEL");line("CHANNEL LOCK RELEASED");render();}

    private void capture(PipedOutputStream out){AudioRecord mic=null;try(PipedOutputStream stream=out){int minimum=AudioRecord.getMinBufferSize(RATE,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT);mic=new AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION,RATE,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT,Math.max(2048,minimum));if(!talking)return;mic.startRecording();if(mic.getRecordingState()!=AudioRecord.RECORDSTATE_RECORDING)throw new IllegalStateException("mic unavailable");runOnUiThread(()->{if(talking&&outgoing==out){micRecording=true;render();}});byte[] frame=new byte[640];while(talking){int n=mic.read(frame,0,frame.length);if(n<=0||!talking)break;stream.write(frame,0,n);}}catch(IOException|RuntimeException e){if(talking)runOnUiThread(()->line("MIC STREAM INTERRUPTED"));}finally{if(mic!=null)mic.release();runOnUiThread(()->{if(outgoing==out){locked=false;stopTransmit();hint.setText("HOLD TO TALK  ·  DRAG DOWN TO LOCK OPEN CHANNEL");}});}}

    private final PayloadCallback payloads=new PayloadCallback(){
        @Override public void onPayloadReceived(String id,Payload payload){if(!active||!connected.contains(id)){payload.close();return;}if(payload.getType()==Payload.Type.BYTES){byte[] b=payload.asBytes();if(b!=null&&b.length<=8000)line(peers.getOrDefault(id,"PEER")+"  ›  "+new String(b,StandardCharsets.UTF_8));payload.close();}else if(payload.getType()==Payload.Type.STREAM&&!talking&&!listening){listening=true;incoming=payload;render();new Thread(()->play(payload),"atlas-play").start();}else{client.cancelPayload(payload.getId());payload.close();}}
        @Override public void onPayloadTransferUpdate(String id,PayloadTransferUpdate u){if(u.getStatus()==PayloadTransferUpdate.Status.SUCCESS)line("DELIVERED · "+peers.getOrDefault(id,"PEER"));else if(u.getStatus()==PayloadTransferUpdate.Status.FAILURE)line("DELIVERY FAILED · "+peers.getOrDefault(id,"PEER"));}
    };
    private void play(Payload payload){AudioTrack track=null;try(InputStream src=payload.asStream().asInputStream()){int min=AudioTrack.getMinBufferSize(RATE,AudioFormat.CHANNEL_OUT_MONO,AudioFormat.ENCODING_PCM_16BIT);track=new AudioTrack(AudioManager.STREAM_MUSIC,RATE,AudioFormat.CHANNEL_OUT_MONO,AudioFormat.ENCODING_PCM_16BIT,Math.max(2048,min),AudioTrack.MODE_STREAM);track.play();byte[] b=new byte[640];int n;while(listening&&(n=src.read(b))>0)if(track.write(b,0,n)<0)break;}catch(IOException|RuntimeException ignored){}finally{if(track!=null)track.release();payload.close();runOnUiThread(()->{incoming=null;listening=false;render();});}}

    private void sendText(){String value=message.getText().toString().trim();if(value.isEmpty()||connected.isEmpty())return;String text=value;ArrayList<String> ids=new ArrayList<>(connected);client.sendPayload(ids,Payload.fromBytes(text.getBytes(StandardCharsets.UTF_8))).addOnSuccessListener(unused->line("TX QUEUED · "+text)).addOnFailureListener(e->line("SEND FAILED · "+e.getMessage()));message.setText("");}
    @Override public boolean onKeyDown(int key,KeyEvent e){if(key==volumeKey&&volumeKey!=0){if(e.getRepeatCount()==0)startTransmit();return true;}return super.onKeyDown(key,e);}
    @Override public boolean onKeyUp(int key,KeyEvent e){if(key==volumeKey&&volumeKey!=0){if(!locked)stopTransmit();return true;}return super.onKeyUp(key,e);}

    private void render() {
        if (status == null) return;
        boolean linked = !connected.isEmpty();
        renderLed();
        status.setText(talking ? (micRecording ? "TRANSMITTING" : "OPENING MIC")
                : listening ? "RECEIVING"
                : linked ? (connected.size() == 1
                    ? peers.getOrDefault(connected.iterator().next(), "Radio linked")
                    : connected.size() + " radios linked")
                : active ? (hosting ? "Waiting for a radio" : "Finding radios…") : "Radio off");

        host.setVisibility(active ? View.GONE : View.VISIBLE);
        scan.setVisibility(active ? View.GONE : View.VISIBLE);
        keyStyle(host, !active, 0xff474c43);
        keyStyle(scan, !active, 0xff474c43);
        talk.setText(locked ? "Tap to close mic" : talking ? "Transmitting…" : "Hold to talk");
        keyStyle(talk, active && linked && !listening,
                locked || talking ? 0xff965538 : 0xff656e4a);
        hint.setVisibility(linked ? View.VISIBLE : View.GONE);
        hint.setText(locked ? "Mic stays on until you tap" : "Hold and slide down to lock the mic");
        renderPttChoice();
        keyStyle(messages, true, 0xff474c43);
        keyStyle(send, linked, 0xff656e4a);
        message.setEnabled(linked);
        message.setTextColor(linked ? 0xfff0e9ce : 0xffa5a7a1);
        message.setHintTextColor(0xffa5a7a1);

        roster.removeAllViews();
        for (Map.Entry<String, String> peer : peers.entrySet()) {
            String id = peer.getKey();
            String name = peer.getValue();
            if (connected.contains(id)) continue;
            if (pending.contains(id)) {
                TextView waiting = label("Connecting to " + name + "…");
                waiting.setTextColor(0xffd0cbb8);
                roster.addView(waiting);
                continue;
            }
            Button pair = action("Link " + name);
            keyStyle(pair, true, 0xff474c43);
            pair.setOnClickListener(v -> {
                pending.add(id);
                client.requestConnection(alias, id, connections).addOnFailureListener(error -> {
                    pending.remove(id);
                    line("LINK REQUEST FAILED · " + error.getMessage());
                    render();
                });
                render();
            });
            addSpaced(roster, pair, 5);
        }
    }

    private void renderLed() {
        android.graphics.drawable.GradientDrawable lamp = new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                active ? new int[]{0xffdcffb1, 0xff69d444, 0xff1a581d}
                        : new int[]{0xff5d6250, 0xff363c2c, 0xff252920});
        lamp.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        lamp.setStroke(dp(1), active ? 0xff99db70 : 0xff161a15);
        lamp.setBounds(0, 0, dp(13), dp(13));
        radioLed.setCompoundDrawablesRelative(lamp, null, null, null);
        radioLed.setContentDescription(active ? "Radio on" : "Radio off");
    }
    private TextView label(String text){TextView t=new TextView(this);t.setText(text);t.setTextColor(ink());t.setTextSize(14);t.setPadding(dp(8),dp(10),dp(8),dp(10));return t;}
    private void line(String s){if(history==null)return;history.append("• "+s+"\n");if(history.length()>16000)history.setText(history.getText().subSequence(history.length()-10000,history.length()));}
    private LinearLayout dialogPanel(String heading){LinearLayout p=new LinearLayout(this);p.setOrientation(LinearLayout.VERTICAL);p.setPadding(dp(18),dp(16),dp(18),dp(16));p.setBackground(GlassPanel.surface(this,dark()?0xff263329:0xffedf1e8,0xff829071,20));TextView h=title(heading);h.setTextColor(dark()?0xffd8cf9a:0xff314630);p.addView(h);return p;}
    private Dialog showDialog(View content){Dialog d=new Dialog(this);d.setContentView(content);Window w=d.getWindow();w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);w.setDimAmount(.55f);d.show();w.setLayout(Math.min(dp(480),getResources().getDisplayMetrics().widthPixels-dp(36)),-2);return d;}

    @Override protected void onStop(){active=false;locked=false;stopTransmit();if(incoming!=null){client.cancelPayload(incoming.getId());incoming.close();incoming=null;}client.stopAdvertising();client.stopDiscovery();client.stopAllEndpoints();connected.clear();pending.clear();peers.clear();if(peerDialog!=null)peerDialog.dismiss();render();super.onStop();}
}
