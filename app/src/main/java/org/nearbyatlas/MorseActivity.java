package org.nearbyatlas;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.media.*;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputFilter;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import java.util.List;

/** Provides standalone Morse reception, decoding, and audio playback. */
public final class MorseActivity extends Activity {
    private static final String PREFERENCES = "morse";
    private static final int MIC_PERMISSION = 17;
    private static final int[] SPEEDS = {10, 12, 15, 20, 25};
    private static final int[] LEGACY_SPEEDS = {10, 15, 20, 25};
    private LinearLayout receive, send;
    private volatile boolean repeatPlayback;
    private Button receiveTab, sendTab, listen, play;
    private TextView decoded, encoded;
    private EditText input;
    private Spinner speed;
    private boolean receiving = true;
    private volatile Thread worker;
    private int ink, muted, panel, border, accent, onAccent;
    private ScrollView scroll;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        boolean dark = GlassPanel.dark(this);
        ink = dark ? 0xffeee9d5 : 0xff362a1e;
        muted = dark ? 0xffc7c9b6 : 0xff5d4d3a;
        panel = dark ? 0xff30372c : 0xfffbf4e7;
        border = dark ? 0xff757e64 : 0xffb7a382;
        accent = dark ? 0xffc4d397 : 0xffd8be91;
        onAccent = dark ? 0xff1a2615 : 0xff3a2a19;
        LinearLayout page = column();
        AtlasLayout.inset(this, page, 16);
        page.setBackground(new FieldCamo(this, false, 0));
        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        page.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout content = column();
        content.setFocusableInTouchMode(true);
        scroll.addView(content, new ScrollView.LayoutParams(-1, -2));
        Configuration config = getResources().getConfiguration();
        boolean wide = config.screenWidthDp >= 560;
        TextView title = AtlasLayout.title(this, "ATLAS · MORSE");
        title.setTextColor(ink);
        title.setAccessibilityHeading(true);
        content.addView(title);
        LinearLayout tabs = new LinearLayout(this);
        tabs.setBackground(GlassPanel.surface(this, panel, border, 6));
        tabs.setPadding(dp(4), dp(4), dp(4), dp(4));
        receiveTab = button("Receive", () -> select(true));
        sendTab = button("Send", () -> select(false));
        tabs.addView(receiveTab, new LinearLayout.LayoutParams(0, -2, 1));
        tabs.addView(sendTab, new LinearLayout.LayoutParams(0, -2, 1));
        addSpaced(content, tabs);

        speed = new Spinner(this);
        speed.setContentDescription("Morse speed");
        speed.setAdapter(new ArrayAdapter<String>(this, android.R.layout.simple_spinner_dropdown_item,
                new String[]{"10 WPM", "12 WPM", "15 WPM", "20 WPM", "25 WPM"}) {
            @Override public View getView(int position, View recycled, ViewGroup parent) {
                TextView view = (TextView) super.getView(position, recycled, parent);
                view.setTextColor(ink);
                view.setText("SPEED  ·  " + getItem(position));
                return view;
            }

            @Override public View getDropDownView(int position, View recycled, ViewGroup parent) {
                TextView view = (TextView) super.getDropDownView(position, recycled, parent);
                view.setTextColor(ink);
                view.setBackgroundColor(panel);
                return view;
            }
        });
        speed.setBackgroundTintList(android.content.res.ColorStateList.valueOf(ink));
        android.content.SharedPreferences preferences = getSharedPreferences(PREFERENCES, MODE_PRIVATE);
        int savedWpm = preferences.getInt("speedWpm", -1);
        if (savedWpm < 0) {
            int oldIndex = Math.max(0, Math.min(LEGACY_SPEEDS.length - 1,
                    preferences.getInt("speedIndex", 1)));
            savedWpm = LEGACY_SPEEDS[oldIndex];
            preferences.edit().putInt("speedWpm", savedWpm).apply();
        }
        speed.setSelection(speedIndex(savedWpm));
        speed.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                preferences.edit().putInt("speedWpm", SPEEDS[position]).apply();
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });
        addSpaced(content, speed);

        receive = column();
        content.addView(receive);
        LinearLayout receiveControls = column();
        LinearLayout receiveOutput = column();
        addPanels(receive, receiveOutput, receiveControls, wide);
        TextView instruction = new TextView(this);
        instruction.setText("Match the sender’s speed. Start listening, then play the tone nearby.");
        instruction.setTextColor(muted); instruction.setGravity(Gravity.CENTER);
        addSpaced(receiveControls, instruction);
        listen = button("Start listening", this::toggleListening);
        addSpaced(receiveControls, listen);
        decoded = readout("Decoded text");
        decoded.setTextIsSelectable(true);
        addSpaced(receiveOutput, decoded);
        addSpaced(receiveControls, button("Clear", () -> decoded.setText("")));

        send = column();
        content.addView(send);
        LinearLayout sendInput = column();
        LinearLayout sendOutput = column();
        addPanels(send, sendOutput, sendInput, wide);
        input = new EditText(this);
        input.setHint("Enter letters A–Z, numbers or punctuation");
        input.setTextColor(ink);
        input.setHintTextColor(muted);
        input.setGravity(Gravity.TOP | Gravity.START);
        input.setMinLines(2);
        input.setBackgroundTintList(null);
        input.setBackground(GlassPanel.surface(this, panel, border, 6));
        input.setPadding(dp(12), dp(10), dp(12), dp(10));
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(240)});
        addSpaced(sendInput, input);
        encoded = readout("Morse code");
        encoded.setTextIsSelectable(true);
        addSpaced(sendOutput, encoded);
        repeatPlayback = state != null && state.getBoolean("repeatPlayback");
        addSpaced(sendInput, playbackControl());
        input.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) { preview(); }
            public void afterTextChanged(Editable s) {}
        });
        if (state != null) {
            input.setText(state.getString("input"));
            decoded.setText(state.getString("decoded"));
            speed.setSelection(state.getInt("speed", 1));
        }
        setContentView(page);
        content.requestFocus();
        select(state == null || state.getBoolean("receiving", true));
        preview();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putString("input", input.getText().toString());
        state.putString("decoded", decoded.getText().toString());
        state.putInt("speed", speed.getSelectedItemPosition());
        state.putBoolean("receiving", receiving);
        state.putBoolean("repeatPlayback", repeatPlayback);
        super.onSaveInstanceState(state);
    }

    private void select(boolean receiving) {
        boolean changed = this.receiving != receiving;
        if (changed) {
            stopAudio();
            if (input.hasFocus()) {
                getSystemService(android.view.inputmethod.InputMethodManager.class)
                        .hideSoftInputFromWindow(input.getWindowToken(), 0);
                input.clearFocus();
            }
        }
        this.receiving = receiving;
        receive.setVisibility(receiving ? View.VISIBLE : View.GONE);
        send.setVisibility(receiving ? View.GONE : View.VISIBLE);
        styleTab(receiveTab, receiving);
        styleTab(sendTab, !receiving);
        if (changed) scroll.scrollTo(0, 0);
    }

    private void styleTab(Button tab, boolean selected) {
        tab.setSelected(selected);
        if (android.os.Build.VERSION.SDK_INT >= 30) tab.setStateDescription(selected ? "Selected tab" : "Inactive tab");
        tab.setTextColor(selected ? onAccent : ink);
        tab.setBackground(GlassPanel.surface(this, selected ? accent : panel, selected ? accent : panel, 4));
    }

    private int dp(int value) { return AtlasLayout.dp(this, value); }

    private void addPanels(LinearLayout parent, LinearLayout first, LinearLayout second, boolean wide) {
        if (!wide) {
            parent.addView(second);
            parent.addView(first);
            return;
        }
        parent.setOrientation(LinearLayout.HORIZONTAL);
        parent.setGravity(Gravity.TOP);
        parent.addView(first, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(0, -2, 1);
        size.setMarginStart(dp(14));
        parent.addView(second, size);
    }

    private void addSpaced(LinearLayout parent, View view) {
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-1, -2);
        size.topMargin = dp(8);
        parent.addView(view, size);
    }

    private void preview() {
        try {
            List<String> symbols = MorseCode.encode(input.getText().toString());
            encoded.setText(String.join(" ", symbols));
            play.setEnabled(!symbols.isEmpty() || worker != null);
        } catch (IllegalArgumentException error) {
            encoded.setText(error.getMessage());
            play.setEnabled(worker != null);
        }
    }

    private void toggleListening() {
        if (worker != null) { stopAudio(); return; }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, MIC_PERMISSION);
            return;
        }
        int wpm = wordsPerMinute();
        startAudio(() -> capture(wpm));
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == MIC_PERMISSION && grantResults.length > 0) {
            if (grantResults[0] == PackageManager.PERMISSION_GRANTED && receiving && !isFinishing()) {
                toggleListening();
            } else if (grantResults[0] != PackageManager.PERMISSION_GRANTED) {
                showError("Microphone permission is required");
            }
        }
    }

    private void capture(int wpm) {
        int rate = MorseDetector.RATE;
        int buffer = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            throw new SecurityException("Microphone permission is unavailable");
        }
        AudioManager audio = getSystemService(AudioManager.class);
        boolean supportsUnprocessed = audio != null && "true".equalsIgnoreCase(
                audio.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED));
        int source = supportsUnprocessed ? MediaRecorder.AudioSource.UNPROCESSED
                : MediaRecorder.AudioSource.VOICE_RECOGNITION;
        android.util.Log.i("ATLAS_MORSE_TEST", "unprocessed=" + supportsUnprocessed + " inputSource=" + source);
        AudioRecord recorder = new AudioRecord(source, rate, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, Math.max(buffer, 2048));
        if (recorder.getState() != AudioRecord.STATE_INITIALIZED && source != MediaRecorder.AudioSource.MIC) {
            recorder.release();
            recorder = new AudioRecord(MediaRecorder.AudioSource.MIC, rate, AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT, Math.max(buffer, 2048));
        }
        if (recorder.getState() != AudioRecord.STATE_INITIALIZED) {
            recorder.release();
            throw new IllegalStateException("Microphone input unavailable");
        }
        Thread session = Thread.currentThread();
        try {
            // Read fixed-size chunks so detector timing stays tied to the configured sample rate.
            short[] frame = new short[MorseDetector.FRAME];
            MorseDetector detector = new MorseDetector(wpm, text -> runOnUiThread(() -> {
                if (worker != session) return;
                if (decoded.length() >= 4000) decoded.setText(decoded.getText().subSequence(1000, decoded.length()));
                decoded.append(text);
            }), true);
            recorder.startRecording();
            while (worker == session) {
                int filled = 0;
                while (worker == session && filled < frame.length) {
                    int count = recorder.read(frame, filled, frame.length - filled, AudioRecord.READ_BLOCKING);
                    if (count < 0) throw new IllegalStateException("Microphone input failed");
                    filled += count;
                }
                if (filled == frame.length) detector.accept(frame);
            }
        } finally {
            // Stopping the worker exits the read loop; always release the microphone afterward.
            recorder.release();
        }
    }

    private void togglePlayback() {
        if (worker != null) { stopAudio(); return; }
        List<String> symbols;
        try {
            symbols = MorseCode.encode(input.getText().toString());
        } catch (IllegalArgumentException error) {
            showError(error.getMessage());
            return;
        }
        if (symbols.isEmpty()) return;
        int unit = MorseDetector.RATE * 12 / (wordsPerMinute() * 10);
        startAudio(() -> playback(symbols, unit));
    }

    private void playback(List<String> symbols, int unit) {
        int rate = MorseDetector.RATE;
        AudioFormat format = new AudioFormat.Builder().setSampleRate(rate)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build();
        int min = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
        AudioTrack track = new AudioTrack.Builder().setAudioFormat(format)
                .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
                .setBufferSizeInBytes(Math.max(2048, min)).setTransferMode(AudioTrack.MODE_STREAM).build();
        try {
            AudioManager audio = getSystemService(AudioManager.class);
            for (AudioDeviceInfo device : audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
                if (device.getType() == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER) {
                    track.setPreferredDevice(device);
                    break;
                }
            }
            short[] dot = tone(unit), dash = tone(3 * unit), silence = new short[7 * unit];
            track.play();
            int written = 0;
            do {
                // Encoded '/' markers separate words; intra-character and character gaps use 1/3 units.
                for (int i = 0; i < symbols.size() && current(); i++) {
                    String symbol = symbols.get(i);
                    if (symbol.equals("/")) continue;
                    for (int j = 0; j < symbol.length() && current(); j++) {
                        if (j > 0) written += write(track, silence, unit);
                        short[] sound = symbol.charAt(j) == '.' ? dot : dash;
                        written += write(track, sound, sound.length);
                    }
                    if (i + 1 < symbols.size()) {
                        written += write(track, silence, unit * (symbols.get(i + 1).equals("/") ? 7 : 3));
                    }
                }
                written += write(track, silence, repeatPlayback ? silence.length : unit);
            } while (repeatPlayback && current());
            while (current() && track.getPlaybackHeadPosition() < written) Thread.sleep(10);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } finally {
            // AudioTrack may still have queued samples when playback is stopped or fails.
            track.release();
        }
    }

    private int write(AudioTrack track, short[] samples, int length) {
        int offset = 0;
        // Bound each blocking write so stop requests are observed promptly.
        while (current() && offset < length) {
            int count = track.write(samples, offset, Math.min(256, length - offset), AudioTrack.WRITE_BLOCKING);
            if (count <= 0) throw new IllegalStateException("Speaker playback failed");
            offset += count;
        }
        return offset;
    }

    static short[] tone(int length) {
        short[] samples = new short[length];
        for (int i = 0; i < length; i++) {
            double envelope = Math.min(1, Math.min(i, length - i - 1) / 80.0);
            samples[i] = (short) (12000 * envelope * Math.sin(2 * Math.PI * 700 * i / MorseDetector.RATE));
        }
        return samples;
    }

    private void startAudio(Runnable task) {
        worker = new Thread(() -> {
            Thread session = Thread.currentThread();
            try {
                if (current()) task.run();
            } catch (RuntimeException error) {
                runOnUiThread(() -> { if (worker == session) showError("Audio unavailable"); });
            } finally {
                runOnUiThread(() -> { if (worker == session) stopAudio(); });
            }
        }, "atlas-morse");
        worker.start();
        listen.setText("Stop listening");
        play.setText("Stop playback");
        speed.setEnabled(false);
    }

    private boolean current() {
        return worker == Thread.currentThread();
    }

    private int wordsPerMinute() {
        return SPEEDS[speed.getSelectedItemPosition()];
    }

    private static int speedIndex(int wordsPerMinute) {
        for (int i = 0; i < SPEEDS.length; i++) if (SPEEDS[i] == wordsPerMinute) return i;
        return 2;
    }

    private void stopAudio() {
        // Clearing the session token makes capture/playback loops stop at their next check.
        worker = null;
        listen.setText("Start listening");
        play.setText("Play Morse");
        speed.setEnabled(true);
        preview();
    }

    @Override protected void onStop() {
        // Do not keep microphone capture or speaker playback alive while this screen is backgrounded.
        stopAudio();
        super.onStop();
    }

    private LinearLayout column() {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        return panel;
    }

    private View playbackControl() {
        LinearLayout control = new LinearLayout(this);
        control.setGravity(Gravity.CENTER_VERTICAL);
        control.setBackground(GlassPanel.surface(this, panel, border, 4));
        control.setClipToOutline(true);

        play = button("Play Morse", this::togglePlayback);
        play.setPadding(dp(8), 0, dp(8), 0);
        play.setTextColor(new android.content.res.ColorStateList(
                new int[][]{new int[]{-android.R.attr.state_enabled}, new int[0]},
                new int[]{muted, ink}));
        play.setBackground(playbackRipple(null));
        control.addView(play, new LinearLayout.LayoutParams(0, -2, 1));

        View separator = new View(this);
        separator.setBackgroundColor(border);
        control.addView(separator, new LinearLayout.LayoutParams(dp(1), dp(28)));

        ImageButton repeat = new ImageButton(this);
        repeat.setImageResource(R.drawable.ic_morse_repeat);
        repeat.setContentDescription("Repeat playback");
        repeat.setOnClickListener(v -> {
            repeatPlayback = !repeatPlayback;
            styleRepeat(repeat);
        });
        styleRepeat(repeat);
        control.addView(repeat, new LinearLayout.LayoutParams(dp(52), -1));
        return control;
    }

    private void styleRepeat(ImageButton repeat) {
        repeat.setSelected(repeatPlayback);
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            repeat.setStateDescription(repeatPlayback ? "On" : "Off");
        }
        repeat.setColorFilter(repeatPlayback ? onAccent : ink);
        repeat.setBackground(playbackRipple(repeatPlayback
                ? new android.graphics.drawable.ColorDrawable(accent) : null));
    }

    private android.graphics.drawable.RippleDrawable playbackRipple(android.graphics.drawable.Drawable fill) {
        return new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x33777777), fill,
                new android.graphics.drawable.ColorDrawable(android.graphics.Color.WHITE));
    }

    private Button button(String text, Runnable click) {
        Button button = new Button(this);
        button.setText(text);
        button.setMinHeight(dp(48));
        button.setBackgroundTintList(null);
        button.setBackgroundResource(R.drawable.field_key);
        button.setOnClickListener(v -> click.run());
        return button;
    }

    private TextView readout(String hint) {
        TextView view = new TextView(this);
        view.setHint(hint);
        view.setGravity(Gravity.CENTER);
        view.setHintTextColor(0xff523d28);
        view.setTextColor(0xff2e2116);
        view.setTypeface(Typeface.MONOSPACE);
        view.setTextSize(18);
        view.setBackgroundResource(R.drawable.field_lcd);
        int pad = AtlasLayout.dp(this, 12);
        view.setPadding(pad, pad, pad, pad);
        return view;
    }

    private void showError(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }
}
