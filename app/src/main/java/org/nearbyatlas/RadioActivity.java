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

/** Hosts or joins a nearby text and push-to-talk session with optional Morse audio. */
public final class RadioActivity extends Activity {
    private static final int[] MORSE_SPEEDS = {10, 12, 15, 20, 25};
    private static final String SERVICE = "org.nearbyatlas.radio.v1";
    private static final String ROSTER_PREFIX = "\u0000ATLAS_ROSTER_V1:";
    private static final int MORSE_MAX_CHARS = 140;
    private static final int MAX_LINKS = 4;
    private static final int RATE = 16000, REQ_NEARBY = 10, REQ_MIC = 11;
    private final Map<String,String> peers = new LinkedHashMap<>();
    private final List<String> channelMembers = new ArrayList<>();
    private final Set<String> connected = new LinkedHashSet<>(), pending = new HashSet<>();
    private final android.os.Handler ui = new android.os.Handler(android.os.Looper.getMainLooper());
    private ConnectionsClient client;
    private LinearLayout root, roster, messagePanel, morsePanel;
    private Button morseTab, morseDecode, morseClear;
    private ImageButton morseLoop;
    private volatile int decodeGeneration;
    private EditText morseDraft;
    private TextView morseReadout, morseState;
    private View morseSpacer;
    private boolean morseDetected;
    private String morseSource = "";
    private final Map<Long, StringBuilder> decodedStreams = new java.util.concurrent.ConcurrentHashMap<>();
    private final MorseHistory morseHistory = new MorseHistory();
    private volatile boolean decodingMorse, loopingMorse;
    private boolean transmittingMorse;
    private volatile int morseSpeed = 15;
    private ScrollView historyScroll;
    private static final class IncomingAudio {
        final String station;
        final Payload payload;

        IncomingAudio(String station, Payload payload) {
            this.station = station;
            this.payload = payload;
        }
    }

    private final Map<Long, IncomingAudio> incomingAudio = new java.util.concurrent.ConcurrentHashMap<>();
    private TextView status, hint, history, radioLed, unreadIndicator;
    private EditText message;
    private Button talk, send, host, scan, messages, moreLinks, leave, morseSend;
    private TextView pttUp, pttOff, pttDown;
    private VolumeLever volumeLever;
    private int unreadMessages;
    private String rosterSignature = "";
    private Dialog disconnectDialog;
    private String disconnectTarget;
    private Dialog peerDialog;
    private boolean active, hosting, locked, micRecording;
    private int sessionGeneration;
    private String alias, hostPin = "";
    private volatile boolean talking;
    private volatile PipedOutputStream outgoing;
    private Thread captureThread;
    private float downY;
    private boolean gestureLocked;
    private int volumeKey = 0;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        if (dark()) {
            getWindow().setStatusBarColor(Color.rgb(27,39,30));
            getWindow().setNavigationBarColor(Color.rgb(20,29,23));
            getWindow().getDecorView().setSystemUiVisibility(0);
        }
        client = Nearby.getConnectionsClient(this);
        alias = "ATLAS-" + UUID.randomUUID().toString().substring(0,4).toUpperCase(Locale.ROOT);
        volumeKey = getPreferences(MODE_PRIVATE).getInt("pttVolumeKey",0);

        root = new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL);
        AtlasLayout.inset(this,root,16);
        root.setBackground(new FieldCamo(this, false, 0));
        ScrollView faceScroll = new ScrollView(this);
        faceScroll.setFillViewport(true);
        faceScroll.setPadding(dp(7), dp(12), dp(7), dp(12));
        LinearLayout faceColumn = new LinearLayout(this);
        faceColumn.setOrientation(LinearLayout.VERTICAL);
        faceColumn.addView(faceScroll, new LinearLayout.LayoutParams(-1, 0, 1));
        root.addView(faceColumn, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout face = new LinearLayout(this);
        face.setOrientation(LinearLayout.VERTICAL);
        face.setPadding(dp(16), dp(18), dp(16), dp(18));
        face.setBackground(new FieldCamo(this, true, 12));
        faceScroll.addView(face, new ScrollView.LayoutParams(-1, -2));

        LinearLayout header = row();
        TextView brand = title("ATLAS  /  INTERCOM");
        brand.setTextColor(ink());
        header.addView(brand, new LinearLayout.LayoutParams(0, -2, 1));
        unreadIndicator = label("");
        unreadIndicator.setTextSize(12);
        unreadIndicator.setTextColor(dark() ? 0xfff6e8cb : 0xff49351f);
        unreadIndicator.setBackground(GlassPanel.surface(this, dark() ? 0xff79582d : 0xffe5cea6,
                dark() ? 0xffab8350 : 0xffac9068, 4));
        unreadIndicator.setVisibility(View.GONE);
        unreadIndicator.setOnClickListener(v -> messages.performClick());
        header.addView(unreadIndicator);
        radioLed = label("RADIO");
        radioLed.setTextSize(11);
        radioLed.setCompoundDrawablePadding(dp(6));
        radioLed.setTextColor(ink());
        header.addView(radioLed);
        face.addView(header);
        LinearLayout controls = row();
        controls.setGravity(Gravity.TOP);
        LinearLayout linkPanel = new LinearLayout(this);
        linkPanel.setOrientation(LinearLayout.VERTICAL);
        LinearLayout transmitPanel = new LinearLayout(this);
        transmitPanel.setOrientation(LinearLayout.VERTICAL);
        controls.addView(linkPanel);
        controls.addView(transmitPanel);
        face.addView(controls);
        controls.setOrientation(LinearLayout.VERTICAL);
        linkPanel.setLayoutParams(new LinearLayout.LayoutParams(-1, -2));
        transmitPanel.setLayoutParams(new LinearLayout.LayoutParams(-1, -2));

        LinearLayout grille = new LinearLayout(this);
        grille.setOrientation(LinearLayout.VERTICAL);
        grille.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        grille.setPadding(dp(12), dp(7), dp(12), dp(4));
        grille.setBackground(GlassPanel.surface(this, dark() ? 0xff292d28 : 0xffded8c4,
                dark() ? 0xff444941 : 0xffb3aa91, 9));
        for (int i = 0; i < 3; i++) {
            View slot = new View(this);
            slot.setBackground(GlassPanel.surface(this, dark() ? 0xff141714 : 0xff8e896f,
                    dark() ? 0xff454a40 : 0xffa39c82, 4));
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-1, dp(3));
            size.bottomMargin = dp(4);
            grille.addView(slot, size);
        }
        linkPanel.addView(grille);

        status = label("");
        status.setTypeface(android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.BOLD);
        status.setTextSize(17); status.setGravity(Gravity.CENTER);
        status.setSingleLine(true);
        status.setEllipsize(android.text.TextUtils.TruncateAt.END);
        status.setTextColor(0xff2e2116);
        status.setPadding(dp(12), dp(10), dp(12), dp(10));
        status.setBackgroundResource(R.drawable.field_lcd);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        LinearLayout display = row();
        display.addView(status, new LinearLayout.LayoutParams(0, -2, 1));
        moreLinks = action("");
        LinearLayout.LayoutParams moreSize = new LinearLayout.LayoutParams(-2, dp(48));
        moreSize.setMarginStart(dp(6));
        display.addView(moreLinks, moreSize);
        moreLinks.setOnClickListener(v -> showPeerList());
        leave = action("Leave");
        LinearLayout.LayoutParams leaveSize = new LinearLayout.LayoutParams(-2, dp(48));
        leaveSize.setMarginStart(dp(6));
        display.addView(leave, leaveSize);
        leave.setOnClickListener(v -> confirmDisconnect(null, null));
        addSpaced(linkPanel, display, 8);

        LinearLayout actions = row();
        host = action("Host");
        host.setOnClickListener(v -> {
            if (!active) configureHost();
            else if (connected.isEmpty()) endSession();
            else confirmDisconnect(null, null);
        });
        scan = action("Find radio");
        scan.setOnClickListener(v -> {
            if (active) endSession();
            else begin(false);
        });
        actions.addView(host, new LinearLayout.LayoutParams(0, dp(48), 1));
        LinearLayout.LayoutParams findSize = new LinearLayout.LayoutParams(0, dp(48), 1);
        findSize.leftMargin = dp(8);
        actions.addView(scan, findSize);
        addSpaced(linkPanel, actions, 8);

        roster = new LinearLayout(this);
        roster.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            boolean showGrille = connected.isEmpty() && controls.getOrientation() == LinearLayout.VERTICAL;
            grille.setVisibility(showGrille ? View.VISIBLE : View.GONE);
        });
        roster.setOrientation(LinearLayout.VERTICAL);
        linkPanel.addView(roster);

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
        addSpaced(transmitPanel, talk, 10);
        hint = label("");
        hint.setGravity(Gravity.CENTER);
        hint.setTextSize(12);
        hint.setTextColor(ink());
        transmitPanel.addView(hint);

        LinearLayout hardware = new LinearLayout(this);
        hardware.setOrientation(LinearLayout.VERTICAL);
        transmitPanel.addView(hardware, new LinearLayout.LayoutParams(-1, -2));
        TextView volumeTitle = label("VOLUME PTT");
        volumeTitle.setTextColor(ink());
        volumeTitle.setTextSize(11); volumeTitle.setGravity(Gravity.CENTER);
        hardware.addView(volumeTitle);
        volumeLever = new VolumeLever(this);
        volumeLever.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        FrameLayout selector = new FrameLayout(this);
        selector.addView(volumeLever, new FrameLayout.LayoutParams(-1, -1));
        hardware.addView(selector, new LinearLayout.LayoutParams(-1, dp(96)));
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
            if (show) {
                morsePanel.setVisibility(View.GONE);
                dismissEditor(morseDraft);
            }
            messagePanel.setVisibility(show ? View.VISIBLE : View.GONE);
            if (show) {
                unreadMessages = 0;
                scrollHistoryToEnd();
            }
            renderMessages();
            if (!show && message.hasFocus()) {
                getSystemService(android.view.inputmethod.InputMethodManager.class)
                        .hideSoftInputFromWindow(message.getWindowToken(), 0);
                message.clearFocus();
            }
        });
        LinearLayout tools = row();
        morseTab = action("Morse");
        morseTab.setOnClickListener(v -> {
            boolean show = morsePanel.getVisibility() != View.VISIBLE;
            morsePanel.setVisibility(show ? View.VISIBLE : View.GONE);
            if (show) messagePanel.setVisibility(View.GONE);
            dismissEditor(show ? message : morseDraft);
            renderMessages();
        });
        tools.addView(messages, new LinearLayout.LayoutParams(0, dp(48), 1));
        LinearLayout.LayoutParams morseTabSize = new LinearLayout.LayoutParams(0, dp(48), 1);
        morseTabSize.setMarginStart(dp(6));
        tools.addView(morseTab, morseTabSize);
        addSpaced(transmitPanel, tools, 6);
        messagePanel.setPadding(dp(7), dp(4), dp(7), 0);
        messagePanel.setBackground(GlassPanel.surface(this, dark() ? 0xff2e352a : 0xfff1e5cc,
                dark() ? 0xff626a57 : 0xffb3a17f, 6));
        root.addView(messagePanel, new LinearLayout.LayoutParams(-1, -2));

        history = label("");
        history.setTextColor(ink());
        history.setHintTextColor(ink());
        historyScroll = new ScrollView(this);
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
        message.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                boolean ready = !connected.isEmpty() && !s.toString().trim().isEmpty();
                if (ready != send.isEnabled()) keyStyle(send, ready, 0xff656e4a);
            }
            @Override public void afterTextChanged(android.text.Editable s) {}
        });
        LinearLayout.LayoutParams sendSize = new LinearLayout.LayoutParams(-2, dp(48));
        sendSize.setMarginStart(dp(6));
        composer.addView(send, sendSize);
        messagePanel.addView(composer);
        message.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI
                | android.view.inputmethod.EditorInfo.IME_ACTION_SEND);
        message.setOnEditorActionListener((view, action, event) -> {
            if (action != android.view.inputmethod.EditorInfo.IME_ACTION_SEND) return false;
            sendText();
            return true;
        });
        morsePanel = createMorsePanel();
        root.addView(morsePanel, new LinearLayout.LayoutParams(-1, -2));
        final boolean[] compact = {false};
        root.getViewTreeObserver().addOnGlobalLayoutListener(() -> {
            int available = root.getHeight() - root.getPaddingTop() - root.getPaddingBottom();
            boolean dockOpen = messagePanel.getVisibility() == View.VISIBLE
                    || morsePanel.getVisibility() == View.VISIBLE;
            int width = root.getWidth() - root.getPaddingLeft() - root.getPaddingRight();
            boolean sideDock = dockOpen && width >= dp(704)
                    && getResources().getConfiguration().orientation
                    == android.content.res.Configuration.ORIENTATION_LANDSCAPE;
            int dockWidth = Math.min(dp(292), Math.max(dp(248), width - dp(456)));
            int flow = sideDock ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL;
            if (root.getOrientation() != flow || (sideDock && messagePanel.getLayoutParams().width != dockWidth)) {
                root.setOrientation(flow);
                faceColumn.setLayoutParams(sideDock ? new LinearLayout.LayoutParams(0, -1, 1)
                        : new LinearLayout.LayoutParams(-1, 0, 1));
                for (LinearLayout dock : new LinearLayout[]{messagePanel, morsePanel}) {
                    LinearLayout.LayoutParams size = sideDock
                            ? new LinearLayout.LayoutParams(dockWidth, -1)
                            : new LinearLayout.LayoutParams(-1, -2);
                    if (sideDock) size.setMarginStart(dp(6));
                    dock.setLayoutParams(size);
                    dock.setGravity(Gravity.TOP);
                    morseSpacer.setVisibility(sideDock ? View.VISIBLE : View.GONE);
                }
            }
            android.view.WindowInsets insets = root.getRootWindowInsets();
            boolean keyboardOpen = android.os.Build.VERSION.SDK_INT >= 30 && insets != null
                    && insets.isVisible(android.view.WindowInsets.Type.ime());
            boolean shortDock = available > 0 && ((width >= dp(520) && available < dp(420))
                    || (dockOpen && (keyboardOpen || available < dp(520))));
            if (compact[0] != shortDock) {
                compact[0] = shortDock;
                ((LinearLayout) tools.getParent()).removeView(tools);
                if (shortDock) {
                    LinearLayout.LayoutParams tabStrip = new LinearLayout.LayoutParams(-1, -2);
                    tabStrip.setMarginStart(dp(7));
                    tabStrip.setMarginEnd(dp(7));
                    tabStrip.bottomMargin = dp(4);
                    faceColumn.addView(tools, tabStrip);
                } else {
                    addSpaced(transmitPanel, tools, 6);
                }
                talk.setMinHeight(dp(shortDock ? 48 : 88));
                face.setPadding(dp(16), dp(shortDock ? 4 : 18), dp(16), dp(shortDock ? 4 : 18));
                faceScroll.setPadding(dp(7), dp(shortDock ? 0 : 12), dp(7), dp(shortDock ? 0 : 12));
                volumeTitle.setVisibility(shortDock ? View.GONE : View.VISIBLE);
                boolean wide = controls.getOrientation() == LinearLayout.HORIZONTAL;
                selector.setLayoutParams(new LinearLayout.LayoutParams(-1, dp(shortDock ? 48 : wide ? 78 : 96)));
            }
            int historyHeight = sideDock ? Math.max(0, available - dp(52))
                    : Math.min(dp(108), Math.max(0, (available - dp(220)) / 3));
            if (historyScroll.getLayoutParams().height != historyHeight) {
                historyScroll.setLayoutParams(new LinearLayout.LayoutParams(-1, historyHeight));
            }
        });
        controls.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            boolean wide = right - left >= dp(root.getOrientation() == LinearLayout.HORIZONTAL ? 400 : 520);
            int orientation = wide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL;
            if (controls.getOrientation() == orientation) return;
            controls.setOrientation(orientation);
            volumeTitle.setPadding(dp(8), wide ? dp(2) : dp(10), dp(8), wide ? dp(2) : dp(10));
            selector.setLayoutParams(new LinearLayout.LayoutParams(-1, dp(compact[0] ? 48 : wide ? 78 : 96)));
            linkPanel.setLayoutParams(new LinearLayout.LayoutParams(wide ? 0 : -1, -2, wide ? 1 : 0));
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(wide ? 0 : -1, -2, wide ? 1 : 0);
            size.setMarginStart(wide ? dp(16) : 0);
            transmitPanel.setLayoutParams(size);
            grille.setVisibility(wide || !connected.isEmpty() ? View.GONE : View.VISIBLE);
            ((LinearLayout) hardware.getParent()).removeView(hardware);
            if (wide) {
                linkPanel.addView(hardware, new LinearLayout.LayoutParams(-1, -2));
            } else {
                transmitPanel.addView(hardware, transmitPanel.indexOfChild(tools),
                        new LinearLayout.LayoutParams(-1, -2));
            }
        });
        setContentView(root);
        render();
    }

    private void addSpaced(LinearLayout parent, View child, int margin) {
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-1, -2);
        size.topMargin = dp(margin);
        parent.addView(child, size);
    }
    private boolean dark() {
        return GlassPanel.dark(this);
    }

    private int ink() {
        return dark() ? 0xffd7dfcd : 0xff4a3929;
    }

    private int dp(int n) {
        return AtlasLayout.dp(this, n);
    }

    private LinearLayout row() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        return row;
    }

    private TextView title(String text) {
        TextView title = AtlasLayout.title(this, text);
        title.setTextSize(19);
        title.setLetterSpacing(.08f);
        return title;
    }

    private Button action(String text) {
        Button button = new Button(this);
        button.setAllCaps(false);
        button.setText(text);
        button.setTextSize(13);
        button.setLetterSpacing(.05f);
        return button;
    }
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
            choice.setTextColor(dark() ? (choice.isSelected() ? 0xfff0e9ce : 0xffb7b9a7)
                    : (choice.isSelected() ? 0xff412b16 : 0xff68543a));
        }
        volumeLever.setPosition(volumeKey == 0 ? 0 : volumeKey == KeyEvent.KEYCODE_VOLUME_UP ? -1 : 1);
    }

    private void keyStyle(Button key, boolean enabled, int fill) {
        key.setEnabled(enabled);
        key.setTextColor(dark() ? (enabled ? 0xfff0e9ce : 0xffa5a7a1) : (enabled ? 0xff3c2e20 : 0xff635647));
        keySurface(key, enabled, fill);
    }

    private void keySurface(View key, boolean enabled, int fill) {
        key.setEnabled(enabled);
        int edge = dark() ? (enabled ? 0xff858777 : 0xff595c57) : 0xffa6a18b;
        key.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x33ffffff),
                GlassPanel.surface(this, dark() ? (enabled ? fill : 0xff454842) : lightKeyFill(enabled, fill), edge, 4), null));
    }
    private int lightKeyFill(boolean enabled, int fill) {
        if (!enabled) return 0xffe7e0d3;
        if (fill == 0xff656e4a) return 0xffe5cea6;
        if (fill == 0xff965538 || fill == 0xff795339 || fill == 0xff79582d) return 0xffd8ba85;
        return 0xfff7efd8;
    }

    private void configureHost(){
        EditText field=new EditText(this); field.setSingleLine(true); field.setInputType(InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        field.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        field.setHint("Optional PIN");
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
        // Async start/discovery callbacks belong to this session only; endSession invalidates them.
        int generation = ++sessionGeneration;
        if (hosting) client.startAdvertising(alias,SERVICE,connections,new AdvertisingOptions.Builder().setStrategy(Strategy.P2P_CLUSTER).build())
                .addOnFailureListener(e -> radioStartFailed(generation, "Could not start hosting"));
        else client.startDiscovery(SERVICE,new EndpointDiscoveryCallback(){
            @Override public void onEndpointFound(String id, DiscoveredEndpointInfo info) {
                if (!active || generation != sessionGeneration) return;
                peers.put(id, info.getEndpointName());
                render();
            }

            @Override public void onEndpointLost(String id) {
                if (!active || generation != sessionGeneration) return;
                if (!connected.contains(id) && !pending.contains(id)) peers.remove(id);
                render();
            }
        },new DiscoveryOptions.Builder().setStrategy(Strategy.P2P_CLUSTER).build())
                .addOnFailureListener(e -> radioStartFailed(generation, "Could not find radios"));
        radioEvent((hosting?"HOST":"SCANNER")+" ACTIVE Â· "+alias+" Â· DIRECT NEARBY RADIO");render();
    }

    private void acceptPeer(String id, String label) {
        client.acceptConnection(id, payloads).addOnFailureListener(error -> {
            pending.remove(id);
            client.rejectConnection(id);
            radioEvent(label + " Â· " + error.getMessage());
            render();
        });
        render();
    }

    private void radioStartFailed(int generation, String reason) {
        // Ignore failures reported late by a session that has already ended or restarted.
        if (!active || generation != sessionGeneration) return;
        endSession();
        Toast.makeText(this, reason + ". Try again.", Toast.LENGTH_SHORT).show();
    }

    private final ConnectionLifecycleCallback connections=new ConnectionLifecycleCallback(){
        @Override public void onConnectionInitiated(String id,ConnectionInfo info){
            boolean allowed = hosting
                    ? connected.size() + pending.size() < MAX_LINKS
                    : connected.isEmpty() && pending.contains(id);
            if (!active || !allowed) {
                client.rejectConnection(id);
                return;
            }
            peers.put(id,info.getEndpointName());pending.add(id);
            if(hosting){
                if(hostPin.isEmpty()){client.acceptConnection(id,payloads).addOnFailureListener(e->radioEvent("ACCEPT ERROR Â· "+e.getMessage()));render();}
                else showPinEntry(id,info.getEndpointName(),hostPin);
            }else{
                // The host is the authority for an optional PIN; guests never invent or request one.
                acceptPeer(id, "GUEST ACCEPT ERROR");
            }
        }
        @Override public void onConnectionResult(String id, ConnectionResolution result) {
            boolean requested = pending.remove(id);
            if (result.getStatus().isSuccess()) {
                if (!active || !requested) {
                    client.disconnectFromEndpoint(id);
                    return;
                }
                connected.add(id);
                radioEvent("LINK UP Â· " + peers.getOrDefault(id, "PEER"));
                if (hosting) publishRoster();
            } else radioEvent("LINK REFUSED OR LOST");
            render();
        }
        @Override public void onDisconnected(String id) { removeLink(id); }
    };

    private void removeLink(String id) {
        boolean wasConnected = connected.remove(id);
        pending.remove(id);
        if (id.equals(disconnectTarget) && disconnectDialog != null) disconnectDialog.dismiss();
        if (wasConnected) radioEvent("LINK DOWN Â· " + peers.getOrDefault(id, "PEER"));
        if (wasConnected) {
            if (hosting) publishRoster();
            else channelMembers.clear();
            peers.remove(id);
        }
        for (IncomingAudio stream : incomingAudio.values()) {
            if (stream.station.equals(id)) stopReceiving(stream);
        }
        if (connected.isEmpty()) {
            stopTransmit();
        } else render();
    }

    private void confirmDisconnect(String id, String name) {
        boolean leaving = id == null;
        if (disconnectDialog != null || (leaving ? connected.isEmpty()
                : !hosting || !connected.contains(id))) return;
        boolean closingHost = leaving && hosting;
        LinearLayout panel = dialogPanel(closingHost ? "STOP HOSTING?" : leaving ? "LEAVE CHANNEL?" : "DISCONNECT RADIO?");
        TextView prompt = label(closingHost ? "Close this channel and disconnect all linked radios?"
                : leaving ? "Disconnect your radio from this channel?"
                : "End the connection with " + name + "?");
        prompt.setGravity(Gravity.CENTER);
        panel.addView(prompt);
        LinearLayout actions = row();
        Button cancel = action("Keep linked");
        Button disconnect = action(closingHost ? "Stop hosting" : leaving ? "Leave channel" : "Disconnect");
        keyStyle(cancel, true, 0xff474c43);
        keyStyle(disconnect, true, 0xff795339);
        actions.addView(cancel, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams right = new LinearLayout.LayoutParams(0, -2, 1);
        right.setMarginStart(dp(8));
        actions.addView(disconnect, right);
        addSpaced(panel, actions, 12);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(panel);
        disconnectTarget = id;
        Dialog dialog = showDialog(scroll);
        disconnectDialog = dialog;
        dialog.setOnDismissListener(ignored -> {
            if (disconnectDialog == dialog) {
                disconnectDialog = null;
                disconnectTarget = null;
            }
        });
        cancel.setOnClickListener(v -> dialog.dismiss());
        disconnect.setOnClickListener(v -> {
            dialog.dismiss();
            if (leaving) {
                if (active && hosting == closingHost) endSession();
                return;
            }
            if (!hosting || !connected.contains(id)) return;
            client.disconnectFromEndpoint(id);
            removeLink(id);
        });
    }

    @Override public void onConfigurationChanged(android.content.res.Configuration config) {
        super.onConfigurationChanged(config);
        if (disconnectDialog != null) sizeDialog(disconnectDialog);
        if (peerDialog != null) sizeDialog(peerDialog);
    }

    private void showPinEntry(String id,String name,String requiredPin){
        EditText field=new EditText(this);field.setSingleLine(true);field.setInputType(InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_VARIATION_PASSWORD);field.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI);field.setHint("Host PIN");
        LinearLayout box=dialogPanel("VERIFY GUEST");box.addView(label("Enter the PIN configured on this host before accepting "+name+"."));box.addView(field);
        TextView pinError = label("PIN does not match");
        pinError.setGravity(Gravity.CENTER);
        pinError.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        pinError.setVisibility(View.GONE);
        box.addView(pinError);
        LinearLayout actions=row();Button reject=action("REJECT");Button accept=action("ACCEPT");actions.addView(reject,new LinearLayout.LayoutParams(0,dp(50),1));actions.addView(accept,new LinearLayout.LayoutParams(0,dp(50),1));box.addView(actions);
        Dialog d=showDialog(box);
        d.setOnCancelListener(dialog -> {pending.remove(id);client.rejectConnection(id);render();});
        reject.setOnClickListener(v->d.cancel());
        accept.setOnClickListener(v->{String entered=field.getText().toString().trim();if(!entered.equals(requiredPin)){pinError.setVisibility(View.VISIBLE);return;}client.acceptConnection(id,payloads).addOnFailureListener(e->radioEvent("ACCEPT ERROR Â· "+e.getMessage()));d.dismiss();});
    }

    private boolean permissionsGranted(int request){
        if(request==REQ_MIC)return checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED;
        if(android.os.Build.VERSION.SDK_INT<31)return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED;
        if(checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN)!=PackageManager.PERMISSION_GRANTED||checkSelfPermission(Manifest.permission.BLUETOOTH_ADVERTISE)!=PackageManager.PERMISSION_GRANTED||checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)!=PackageManager.PERMISSION_GRANTED)return false;
        return android.os.Build.VERSION.SDK_INT<33||checkSelfPermission(Manifest.permission.NEARBY_WIFI_DEVICES)==PackageManager.PERMISSION_GRANTED;
    }
    private void requestPermissions(int request){
        // Request only missing permissions; nearby permissions restart the selected radio action on grant.
        ArrayList<String> needed=new ArrayList<>();
        if(request==REQ_MIC)needed.add(Manifest.permission.RECORD_AUDIO);
        else if(android.os.Build.VERSION.SDK_INT<31)needed.add(Manifest.permission.ACCESS_FINE_LOCATION);
        else{needed.add(Manifest.permission.BLUETOOTH_SCAN);needed.add(Manifest.permission.BLUETOOTH_ADVERTISE);needed.add(Manifest.permission.BLUETOOTH_CONNECT);if(android.os.Build.VERSION.SDK_INT>=33)needed.add(Manifest.permission.NEARBY_WIFI_DEVICES);}
        needed.removeIf(p->checkSelfPermission(p)==PackageManager.PERMISSION_GRANTED);
        if(needed.isEmpty()){if(request==REQ_NEARBY)begin(hosting);return;}
        requestPermissions(needed.toArray(new String[0]),request);
    }
    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] grants) {
        super.onRequestPermissionsResult(code, permissions, grants);
        boolean granted = grants.length > 0;
        for (int result : grants) granted &= result == PackageManager.PERMISSION_GRANTED;
        if (!granted) {
            radioEvent("ACCESS NOT GRANTED Â· TEXT RADIO CAN STILL BE USED WHEN AVAILABLE");
            render();
            return;
        }
        if (code == REQ_NEARBY) begin(hosting);
        else if (code == REQ_MIC) {
            radioEvent("MIC READY Â· HOLD TO TRANSMIT");
            render();
        }
    }

    private boolean pttTouch(View v,MotionEvent e){
        switch(e.getActionMasked()){
            case MotionEvent.ACTION_DOWN:if(locked){unlockChannel();return true;}downY=e.getRawY();gestureLocked=false;startTransmit();return true;
            // A downward drag beyond the threshold turns momentary PTT into a latched open channel.
            case MotionEvent.ACTION_MOVE:if(talking&&!locked&&!gestureLocked&&e.getRawY()-downY>dp(64)){gestureLocked=true;locked=true;hint.setText("CHANNEL LOCKED OPEN  Â·  TAP TO CLOSE");render();}return true;
            case MotionEvent.ACTION_UP:
                if (!locked && !transmittingMorse) stopTransmit();
                return true;
            case MotionEvent.ACTION_CANCEL:
                if (!transmittingMorse) stopTransmit();
                return true;
            default:return true;
        }
    }
    private void startTransmit(){
        if(!active||connected.isEmpty()||talking||(captureThread!=null&&captureThread.isAlive()))return;
        if (!permissionsGranted(REQ_MIC)) {
            requestPermissions(REQ_MIC);
            return;
        }
        try{PipedInputStream input=new PipedInputStream(32768);PipedOutputStream output=new PipedOutputStream(input);outgoing=output;talking=true;
            client.sendPayload(new ArrayList<>(connected),Payload.fromStream(input)).addOnFailureListener(e->{
                if (outgoing != output) return;
                stopTransmit();
                radioEvent("VOICE LINK ERROR Â· "+e.getMessage());
            });
            captureThread=new Thread(()->capture(output),"atlas-mic");captureThread.start();render();
        } catch (IOException error) {
            // Stream construction can fail after `talking` is set; restore the PTT state.
            stopTransmit();
            radioEvent("MIC STREAM COULD NOT START");
        }
    }
    private void stopTransmit() {
        locked = false;
        gestureLocked = false;
        talking = false;
        transmittingMorse = false;
        micRecording = false;
        PipedOutputStream stream = outgoing;
        outgoing = null;
        // Closing the pipe ends Nearby's stream payload and unblocks the capture thread's write.
        if (stream != null) {
            try { stream.close(); } catch (IOException ignored) {}
        }
        render();
    }
    private void unlockChannel() {
        locked = false;
        gestureLocked = false;
        stopTransmit();
        hint.setText("HOLD TO TALK  Â·  DRAG DOWN TO LOCK OPEN CHANNEL");
        radioEvent("CHANNEL LOCK RELEASED");
        render();
    }

    private void capture(PipedOutputStream out){AudioRecord mic=null;try(PipedOutputStream stream=out){int minimum=AudioRecord.getMinBufferSize(RATE,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT);if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            throw new SecurityException("Microphone permission is unavailable");
        }
        mic=new AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION,RATE,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT,Math.max(2048,minimum));if(!talking)return;mic.startRecording();if(mic.getRecordingState()!=AudioRecord.RECORDSTATE_RECORDING)throw new IllegalStateException("mic unavailable");runOnUiThread(()->{if(talking&&outgoing==out){micRecording=true;render();}});byte[] frame=new byte[640];while(talking){int n=mic.read(frame,0,frame.length);if(n<=0||!talking)break;stream.write(frame,0,n);}}catch(IOException|RuntimeException e){if(talking)runOnUiThread(()->radioEvent("MIC STREAM INTERRUPTED"));}finally{if(mic!=null)mic.release();runOnUiThread(()->{if(outgoing==out){locked=false;stopTransmit();hint.setText("HOLD TO TALK  Â·  DRAG DOWN TO LOCK OPEN CHANNEL");}});}}

    private final PayloadCallback payloads=new PayloadCallback(){
        @Override public void onPayloadReceived(String id, Payload payload) {
            if (!active || !connected.contains(id)) {
                if (payload.getType() == Payload.Type.STREAM) client.cancelPayload(payload.getId());
                payload.close();
                return;
            }
            if (payload.getType() == Payload.Type.BYTES) {
                byte[] bytes = payload.asBytes();
                if (bytes != null && bytes.length <= 8000 && !readRoster(bytes)) receiveMessage(id, bytes);
                payload.close();
                return;
            }
            if (payload.getType() != Payload.Type.STREAM || incomingAudio.size() >= MAX_LINKS) {
                client.cancelPayload(payload.getId());
                payload.close();
                return;
            }
            IncomingAudio stream = new IncomingAudio(id, payload);
            incomingAudio.put(payload.getId(), stream);
            decodedStreams.put(payload.getId(), new StringBuilder());
            if (!decodingMorse) morseReadout.setText("â€”");
            render();
            PipedOutputStream relay = relayAudio(id);
            new Thread(() -> play(stream, relay), "atlas-play-" + payload.getId()).start();
        }

        @Override public void onPayloadTransferUpdate(String id, PayloadTransferUpdate update) {
            int status = update.getStatus();
            if (status == PayloadTransferUpdate.Status.SUCCESS) {
                radioEvent("DELIVERED Â· " + peers.getOrDefault(id, "PEER"));
            } else if (status == PayloadTransferUpdate.Status.FAILURE
                    || status == PayloadTransferUpdate.Status.CANCELED) {
                IncomingAudio receiving = incomingAudio.get(update.getPayloadId());
                if (receiving != null) stopReceiving(receiving);
                if (status == PayloadTransferUpdate.Status.FAILURE) {
                    radioEvent("DELIVERY FAILED Â· " + peers.getOrDefault(id, "PEER"));
                }
            }
        }
    };
    private PipedOutputStream relayAudio(String sender) {
        if (!hosting || connected.size() < 2) return null;
        // The host forwards each guest's audio to the other linked guests through a separate pipe.
        List<String> listeners = new ArrayList<>(connected);
        listeners.remove(sender);
        try {
            PipedInputStream input = new PipedInputStream(32768);
            PipedOutputStream output = new PipedOutputStream(input);
            client.sendPayload(listeners, Payload.fromStream(input))
                    .addOnFailureListener(error -> closeRelay(output));
            return output;
        } catch (IOException ignored) {
            return null;
        }
    }

    private static void closeRelay(PipedOutputStream relay) {
        if (relay == null) return;
        try { relay.close(); } catch (IOException ignored) {}
    }

    private void play(IncomingAudio stream, PipedOutputStream relay) {
        Payload payload = stream.payload;
        long payloadId = payload.getId();
        AudioTrack track = null;
        StringBuilder decoded = decodedStreams.computeIfAbsent(payloadId, ignored -> new StringBuilder());
        MorseDetector detector = null;
        int generation = -1;
        boolean completed = false;
        try (InputStream source = payload.asStream().asInputStream()) {
            int min = AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT);
            track = new AudioTrack(AudioManager.STREAM_MUSIC, RATE, AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT, Math.max(min, 640), AudioTrack.MODE_STREAM);
            track.play();
            short[] samples = new short[MorseDetector.FRAME];
            DataInputStream pcm = new DataInputStream(source);
            byte[] frame = new byte[samples.length * 2];
            while (incomingAudio.get(payloadId) == stream) {
                int count = readPcmFrame(pcm, frame);
                if (count < 2) { completed = true; break; }
                count &= ~1;
                if (generation != decodeGeneration) {
                    generation = decodeGeneration;
                    int epoch = generation;
                    decoded.setLength(0);
                    detector = decodingMorse ? new MorseDetector(morseSpeed, fragment -> {
                        decoded.append(fragment);
                        if (decoded.length() > MORSE_MAX_CHARS) {
                            decoded.delete(0, decoded.length() - MORSE_MAX_CHARS);
                        }
                        runOnUiThread(() -> {
                            if (incomingAudio.get(payloadId) != stream || epoch != decodeGeneration) return;
                            morseDetected = true;
                            morseSource = stream.station;
                            updateMorseReadout();
                            morseClear.setEnabled(!decodedStreams.isEmpty());
                            renderMorseState();
                        });
                    }) : null;
                }
                if (detector != null) {
                    Arrays.fill(samples, (short) 0);
                    for (int i = 0; i < count / 2; i++) {
                        samples[i] = (short) ((frame[i * 2] & 255) | frame[i * 2 + 1] << 8);
                    }
                    detector.accept(samples);
                }
                if (relay != null) {
                    try {
                        relay.write(frame, 0, count);
                    } catch (IOException ignored) {
                        closeRelay(relay);
                        relay = null;
                    }
                }
                if (track.write(frame, 0, count) < 0) break;
            }
        } catch (IOException | RuntimeException ignored) {
        } finally {
            // Release the playback/relay resources even when the payload is canceled or malformed.
            closeRelay(relay);
            if (track != null) {
                try {
                    if (completed) track.stop();
                } catch (IllegalStateException ignored) {
                } finally {
                    track.release();
                }
            }
            payload.close();
            if (detector != null && completed) detector.finishLetter();
            int finalGeneration = generation;
            runOnUiThread(() -> {
                if (!incomingAudio.remove(payloadId, stream)) return;
                String finalText = decoded.toString();
                decodedStreams.remove(payloadId);
                if (finalText.length() > 0) morseHistory.add(stream.station, finalText);
                updateMorseReadout();
                morseClear.setEnabled(!decodedStreams.isEmpty() || morseHistory.hasEntries());
                render();
                String message = finalText.trim();
                if (active && decodingMorse && finalGeneration == decodeGeneration && !message.isEmpty()) showIncomingMessage(
                        peers.getOrDefault(stream.station, "Radio") + " Â· Morse", message);
            });
        }
    }

    private static int readPcmFrame(InputStream input, byte[] frame) throws IOException {
        int count = 0;
        while (count < frame.length) {
            int read = input.read(frame, count, frame.length - count);
            if (read < 0) break;
            count += read;
        }
        return count;
    }

    private void publishRoster() {
        for (String guest : connected) {
            org.json.JSONArray roster = new org.json.JSONArray();
            for (String peer : connected) {
                if (!guest.equals(peer)) roster.put(peers.getOrDefault(peer, "Radio"));
            }
            byte[] data = (ROSTER_PREFIX + roster).getBytes(StandardCharsets.UTF_8);
            client.sendPayload(guest, Payload.fromBytes(data));
        }
    }

    private boolean readRoster(byte[] data) {
        if (data.length == 0 || data[0] != 0) return false;
        String packet = new String(data, StandardCharsets.UTF_8);
        if (!packet.startsWith(ROSTER_PREFIX)) return false;
        if (!hosting) {
            try {
                org.json.JSONArray roster = new org.json.JSONArray(packet.substring(ROSTER_PREFIX.length()));
                channelMembers.clear();
                for (int i = 0; i < roster.length(); i++) {
                    channelMembers.add(roster.optString(i, "Radio"));
                }
                renderRoster();
                if (peerDialog != null) refreshPeerList();
            } catch (org.json.JSONException ignored) {
                // Keep the last valid roster.
            }
        }
        return true;
    }

    private void dismissEditor(EditText editor) {
        if (!editor.hasFocus()) return;
        getSystemService(android.view.inputmethod.InputMethodManager.class)
                .hideSoftInputFromWindow(editor.getWindowToken(), 0);
        editor.clearFocus();
    }

    private LinearLayout createMorsePanel() {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(7), dp(4), dp(7), 0);
        panel.setBackground(GlassPanel.surface(this, dark() ? 0xff2e352a : 0xfff1e5cc,
                dark() ? 0xff626a57 : 0xffb3a17f, 6));
        panel.setVisibility(View.GONE);

        LinearLayout display = new LinearLayout(this);
        display.setOrientation(LinearLayout.VERTICAL);
        display.setBackgroundResource(R.drawable.field_lcd);
        display.setPadding(dp(8), dp(3), dp(8), dp(3));
        morseState = new TextView(this);
        morseState.setTextColor(0xff3e3122);
        morseState.setTextSize(11);
        morseState.setTypeface(android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.BOLD);
        morseState.setSingleLine();
        morseState.setEllipsize(android.text.TextUtils.TruncateAt.END);
        morseState.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        display.addView(morseState);
        morseReadout = new TextView(this);
        morseReadout.setTextColor(0xff2e2116);
        morseReadout.setTextSize(18);
        morseReadout.setTypeface(android.graphics.Typeface.MONOSPACE);
        morseReadout.setTextIsSelectable(true);
        morseReadout.setMaxLines(2);
        morseReadout.setEllipsize(android.text.TextUtils.TruncateAt.END);
        morseReadout.setText("â€”");
        display.addView(morseReadout);
        LinearLayout readoutRow = row();
        readoutRow.addView(display, new LinearLayout.LayoutParams(0, -2, 1));
        morseClear = action("Clear");
        morseClear.setContentDescription("Clear decoded Morse");
        keyStyle(morseClear, true, 0xff474c43);
        morseClear.setEnabled(false);
        morseClear.setOnClickListener(v -> {
            decodeGeneration++;
            morseDetected = false;
            morseReadout.setText("â€”");
            for (StringBuilder buffer : decodedStreams.values()) buffer.setLength(0);
            decodedStreams.clear();
            morseHistory.clear();
            morseSource = "";
            morseClear.setEnabled(false);
            renderMorseState();
        });
        LinearLayout.LayoutParams clearSize = new LinearLayout.LayoutParams(-2, dp(48));
        clearSize.setMarginStart(dp(6));
        readoutRow.addView(morseClear, clearSize);
        panel.addView(readoutRow);
        morseSpacer = new Space(this);
        morseSpacer.setVisibility(View.GONE);
        panel.addView(morseSpacer, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout settings = row();
        morseDecode = action("Decode off");
        morseDecode.setOnClickListener(v -> {
            decodingMorse = !decodingMorse;
            decodeGeneration++;
            if (!decodingMorse) morseDetected = false;
            render();
        });
        Button speed = action("15 WPM");
        speed.setOnClickListener(v -> {
            int current = 0;
            while (current < MORSE_SPEEDS.length - 1 && MORSE_SPEEDS[current] != morseSpeed) current++;
            morseSpeed = MORSE_SPEEDS[(current + 1) % MORSE_SPEEDS.length];
            decodeGeneration++;
            morseDetected = false;
            renderMorseState();
            speed.setText(morseSpeed + " WPM");
        });
        keyStyle(speed, true, 0xff474c43);
        morseLoop = new ImageButton(this);
        morseLoop.setImageResource(R.drawable.ic_morse_repeat);
        morseLoop.setContentDescription("Repeat Morse transmission");
        morseLoop.setScaleType(ImageView.ScaleType.CENTER);
        morseLoop.setOnClickListener(v -> {
            loopingMorse = !loopingMorse;
            render();
        });
        for (View setting : new View[]{morseDecode, speed, morseLoop}) {
            LinearLayout.LayoutParams size = setting == morseLoop
                    ? new LinearLayout.LayoutParams(dp(52), dp(48))
                    : new LinearLayout.LayoutParams(0, dp(48), 1);
            size.setMarginEnd(setting == morseLoop ? 0 : dp(4));
            settings.addView(setting, size);
        }
        addSpaced(panel, settings, 4);

        LinearLayout composer = row();
        morseDraft = new EditText(this);
        morseDraft.setSingleLine(true);
        morseDraft.setHint("Message to signal");
        morseDraft.setTextColor(ink());
        morseDraft.setHintTextColor(ink());
        morseDraft.setFilters(new android.text.InputFilter[]{
                new android.text.InputFilter.LengthFilter(MORSE_MAX_CHARS)});
        morseDraft.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        composer.addView(morseDraft, new LinearLayout.LayoutParams(0, dp(48), 1));
        morseSend = action("Send Morse");
        morseSend.setOnClickListener(v -> {
            if (transmittingMorse) {
                stopTransmit();
                return;
            }
            if (connected.isEmpty() || talking) return;
            try {
                List<String> symbols = MorseCode.encode(morseDraft.getText().toString());
                if (symbols.isEmpty()) throw new IllegalArgumentException("Enter text to encode.");
                dismissEditor(morseDraft);
                transmitMorse(symbols);
            } catch (IllegalArgumentException ex) {
                morseDraft.setError(ex.getMessage());
            }
        });
        LinearLayout.LayoutParams sendSize = new LinearLayout.LayoutParams(-2, dp(48));
        sendSize.setMarginStart(dp(6));
        composer.addView(morseSend, sendSize);
        panel.addView(composer);
        return panel;
    }

    private static final class MorseHistory {
        private final LinkedHashMap<String, String> completed = new LinkedHashMap<>();

        synchronized void add(String station, String text) {
            completed.merge(station, text, (previous, next) -> previous + " " + next);
            while (completed.size() > MAX_LINKS) {
                completed.remove(completed.keySet().iterator().next());
            }
        }

        synchronized boolean hasEntries() { return !completed.isEmpty(); }
        synchronized void clear() { completed.clear(); }

        synchronized String display(boolean activeStreams, Map<String, String> activeText) {
            List<String> lines = new ArrayList<>();
            for (Map.Entry<String, String> item : completed.entrySet()) {
                lines.add(item.getKey() + ": " + item.getValue());
            }
            for (Map.Entry<String, String> item : activeText.entrySet()) {
                if (!item.getValue().isEmpty()) lines.add(item.getKey() + ": " + item.getValue() + " â€¦");
            }
            if (lines.isEmpty()) return activeStreams ? "Listening for Morseâ€¦" : "â€”";
            return String.join("  |  ", lines);
        }
    }

    private void updateMorseReadout() {
        Map<String, String> activeText = new LinkedHashMap<>();
        long latest = -1;
        String latestStation = "";
        for (Map.Entry<Long, IncomingAudio> entry : incomingAudio.entrySet()) {
            StringBuilder buffer = decodedStreams.get(entry.getKey());
            String text = buffer == null ? "" : buffer.toString();
            String station = peers.getOrDefault(entry.getValue().station, "Radio");
            activeText.merge(station, text, (first, next) -> first.isEmpty() ? next : next.isEmpty() ? first : first + " " + next);
            if (entry.getKey() > latest) {
                latest = entry.getKey();
                latestStation = entry.getValue().station;
            }
        }
        morseSource = latestStation;
        morseReadout.setText(morseHistory.display(!incomingAudio.isEmpty(), activeText));
    }

    private void renderMorseState() {
        boolean listening = !incomingAudio.isEmpty();
        String state;
        if (transmittingMorse && listening) state = "TX MORSE  +  RX AUDIO";
        else if (transmittingMorse) state = loopingMorse ? "TX  Â·  REPEATING TONES" : "TX  Â·  SENDING TONES";
        else if (connected.isEmpty()) state = "LINK A RADIO TO TRANSMIT";
        else if (listening && !decodingMorse) state = "RX  Â·  AUDIO ONLY";
        else if (listening && morseDetected) state = "RX  Â·  DECODING MORSE";
        else if (listening) state = "RX  Â·  LISTENING FOR TONES";
        else if (talking) state = "CHANNEL BUSY  Â·  VOICE TX";
        else if (decodingMorse) state = "RX READY  Â·  WAITING FOR AUDIO";
        else state = "READY TO TRANSMIT";
        if (!state.contentEquals(morseState.getText())) morseState.setText(state);
    }

    private void transmitMorse(List<String> symbols) {
        int unit = RATE * 12 / (morseSpeed * 10);
        try {
            PipedInputStream input = new PipedInputStream(32768);
            PipedOutputStream output = new PipedOutputStream(input);
            outgoing = output;
            talking = true;
            transmittingMorse = true;
            micRecording = true;
            Payload payload = Payload.fromStream(input);
            client.sendPayload(new ArrayList<>(connected), payload)
                    .addOnFailureListener(error -> {
                        if (outgoing == output) stopTransmit();
                        Toast.makeText(this, "Morse audio could not be sent", Toast.LENGTH_SHORT).show();
                    });
            new Thread(() -> writeMorse(symbols, unit, output), "atlas-morse").start();
            render();
        } catch (IOException error) {
            Toast.makeText(this, "Morse audio could not start", Toast.LENGTH_SHORT).show();
        }
    }

    private void writeMorse(List<String> symbols, int unit, PipedOutputStream output) {
        byte[] dot = littleEndian(MorseActivity.tone(unit));
        byte[] dash = littleEndian(MorseActivity.tone(3 * unit));
        byte[] silence = new byte[14 * unit];
        try (PipedOutputStream stream = output) {
            do {
                long start = android.os.SystemClock.elapsedRealtime();
                int durationSamples = 7 * unit;
                for (int i = 0; i < symbols.size(); i++) {
                    String symbol = symbols.get(i);
                    if (symbol.equals("/")) continue;
                    for (int j = 0; j < symbol.length(); j++) {
                        if (j > 0) {
                            stream.write(silence, 0, 2 * unit);
                            durationSamples += unit;
                        }
                        byte[] tone = symbol.charAt(j) == '.' ? dot : dash;
                        stream.write(tone);
                        durationSamples += tone.length / 2;
                    }
                    if (i + 1 < symbols.size()) {
                        int gap = (symbols.get(i + 1).equals("/") ? 7 : 3) * unit;
                        stream.write(silence, 0, 2 * gap);
                        durationSamples += gap;
                    }
                }
                stream.write(silence);
                long next = start + durationSamples * 1000L / RATE;
                while (loopingMorse && outgoing == output
                        && android.os.SystemClock.elapsedRealtime() < next) {
                    android.os.SystemClock.sleep(20);
                }
            } while (loopingMorse && outgoing == output);
        } catch (IOException ignored) {
        } finally {
            runOnUiThread(() -> {
                if (outgoing != output) return;
                stopTransmit();
            });
        }
    }

    private byte[] littleEndian(short[] samples) {
        byte[] pcm = new byte[samples.length * 2];
        for (int i = 0; i < samples.length; i++) {
            pcm[i * 2] = (byte) samples[i];
            pcm[i * 2 + 1] = (byte) (samples[i] >>> 8);
        }
        return pcm;
    }

    private void sendText() {
        String draft = message.getText().toString().trim();
        if (draft.isEmpty() || connected.isEmpty()) return;
        byte[] bytes = draft.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > 8000) {
            Toast.makeText(this, "Message is too long", Toast.LENGTH_SHORT).show();
            return;
        }
        message.setText("");
        client.sendPayload(new ArrayList<>(connected), Payload.fromBytes(bytes))
                .addOnSuccessListener(unused -> appendMessage("You", draft))
                .addOnFailureListener(error -> {
                    radioEvent("SEND FAILED");
                    if (message.length() == 0) message.setText(draft);
                    Toast.makeText(this, "Message could not be sent", Toast.LENGTH_SHORT).show();
                });
    }
    @Override public boolean onKeyDown(int key, KeyEvent event) {
        if (!transmittingMorse && key == volumeKey && volumeKey != 0) {
            if (event.getRepeatCount() == 0) startTransmit();
            return true;
        }
        return super.onKeyDown(key, event);
    }

    @Override public boolean onKeyUp(int key, KeyEvent event) {
        if (!transmittingMorse && key == volumeKey && volumeKey != 0) {
            if (!locked) stopTransmit();
            return true;
        }
        return super.onKeyUp(key, event);
    }

    private void render() {
        if (status == null) return;
        boolean linked = !connected.isEmpty();
        renderLed();
        int receivers = incomingAudio.size();
        String rx = receivers > 1 ? "RX Â· " + receivers + " STREAMS" : "RECEIVING";
        status.setText(transmittingMorse ? (receivers > 0 ? "MORSE TX + RX" : "MORSE TX")
                : talking && receivers > 0 ? (receivers == 1 ? "TX + RX" : "TX + " + rx)
                : talking ? (micRecording ? "TRANSMITTING" : "OPENING MIC")
                : receivers > 0 ? rx
                : linked ? (connected.size() == 1
                    ? peers.getOrDefault(connected.iterator().next(), "Radio linked")
                    : connected.size() + " radios linked")
                : active ? (hosting ? "Waiting for a radio" : "Finding radiosâ€¦") : "Radio off");

        host.setVisibility(!active || hosting ? View.VISIBLE : View.GONE);
        scan.setVisibility(!active || (!hosting && !linked) ? View.VISIBLE : View.GONE);
        host.setText(active && hosting ? "Stop hosting" : "Host");
        scan.setText(active && !hosting ? "Stop search" : "Find radio");
        keyStyle(host, true, 0xff474c43);
        keyStyle(scan, true, 0xff474c43);
        talk.setText(locked ? "Tap to close mic" : talking ? "Transmittingâ€¦" : "Hold to talk");
        keyStyle(talk, active && linked && !transmittingMorse,
                locked || talking ? 0xff965538 : 0xff656e4a);
        keyStyle(morseSend, transmittingMorse || (linked && !talking), 0xff656e4a);
        morseSend.setText(transmittingMorse ? "Stop" : "Transmit");
        renderMorseState();
        morseDecode.setText(decodingMorse ? "Decode on" : "Decode off");
        morseLoop.setSelected(loopingMorse);
        if (android.os.Build.VERSION.SDK_INT >= 30) morseLoop.setStateDescription(loopingMorse ? "On" : "Off");
        morseLoop.setColorFilter(loopingMorse && dark() ? 0xfff0e9ce : ink());
        keyStyle(morseDecode, true, decodingMorse ? 0xff656e4a : 0xff474c43);
        keySurface(morseLoop, true, loopingMorse ? 0xff656e4a : 0xff474c43);
        hint.setVisibility(linked ? View.VISIBLE : View.GONE);
        hint.setText(locked ? "Mic stays on until you tap" : "Hold and slide down to lock the mic");
        renderPttChoice();
        renderMessages();
        keyStyle(send, linked && !message.getText().toString().trim().isEmpty(), 0xff656e4a);
        history.setHint(linked ? "No messages yet" : "Link a radio to send your message.");
        message.setTextColor(ink());
        message.setHintTextColor(dark() ? 0xffa5a7a1 : 0xff65533e);

        renderRoster();
        if (peerDialog != null) refreshPeerList();
    }

    private void renderRoster() {
        StringBuilder signature = new StringBuilder(hosting ? "H" : "G");
        for (String id : connected) signature.append('|').append(id).append('=').append(peers.get(id));
        if (!hosting) for (String name : channelMembers) signature.append('|').append(name);
        for (Map.Entry<String, String> peer : peers.entrySet()) {
            String id = peer.getKey();
            if (!connected.contains(id)) signature.append(pending.contains(id) ? "!" : "?")
                    .append(id).append('=').append(peer.getValue());
        }
        if (signature.toString().equals(rosterSignature)) return;
        rosterSignature = signature.toString();
        roster.removeAllViews();
        LinearLayout pair = null;
        int shown = 0;
        List<View> cards = peerCards();
        for (View card : cards) {
            if (shown == 4) break;
            if (shown % 2 == 0) {
                pair = row();
                addSpaced(roster, pair, 5);
            }
            LinearLayout.LayoutParams cell = new LinearLayout.LayoutParams(0, dp(48), 1);
            if (shown % 2 == 1) cell.setMarginStart(dp(6));
            pair.addView(card, cell);
            shown++;
        }
        if (shown > 1 && shown % 2 == 1) pair.addView(new Space(this), new LinearLayout.LayoutParams(0, 1, 1));
        int extra = cards.size() - shown;
        leave.setVisibility(!hosting && !connected.isEmpty() ? View.VISIBLE : View.GONE);
        keyStyle(leave, true, 0xff795339);
        moreLinks.setVisibility(extra > 0 ? View.VISIBLE : View.GONE);
        moreLinks.setText("+" + extra);
        moreLinks.setContentDescription(extra > 0 ? extra + " more linked radios" : "Available radios");
        keyStyle(moreLinks, true, 0xff474c43);
        if (!hosting && shown == 0) addAvailablePeers(roster);
    }

    private List<View> peerCards() {
        List<View> cards = new ArrayList<>();
        for (String id : connected) {
            String name = peers.getOrDefault(id, "Radio");
            cards.add(peerControl(hosting ? id : null, hosting ? name : "Host Â· " + name));
        }
        if (!hosting) for (String name : channelMembers) cards.add(peerControl(null, name));
        return cards;
    }

    private View peerControl(String id, String name) {
        LinearLayout link = row();
        int edge = dark() ? 0xff626a57 : 0xffb3a17f;
        link.setBackground(GlassPanel.surface(this, dark() ? 0xff2e352a : 0xfff1e5cc, edge, 6));
        TextView callSign = label(name);
        callSign.setPadding(dp(6), 0, dp(6), 0);
        callSign.setSingleLine(true);
        callSign.setContentDescription(name);
        callSign.setAutoSizeTextTypeUniformWithConfiguration(11, 14, 1,
                android.util.TypedValue.COMPLEX_UNIT_SP);
        callSign.setEllipsize(android.text.TextUtils.TruncateAt.END);
        callSign.setGravity(Gravity.CENTER);
        callSign.setTextColor(ink());
        link.addView(callSign, new LinearLayout.LayoutParams(0, -1, 1));
        if (id == null) return link;
        View separator = new View(this);
        separator.setBackgroundColor(edge);
        link.addView(separator, new LinearLayout.LayoutParams(dp(1), dp(28)));
        Button close = action("Ã—");
        close.setTextSize(22);
        close.setContentDescription("Disconnect from " + name);
        close.setMinWidth(0);
        close.setMinimumWidth(0);
        close.setPadding(0, 0, 0, 0);
        close.setTextColor(ink());
        close.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(dark() ? 0x33ffffff : 0x333c2e20),
                null, new ColorDrawable(Color.WHITE)));
        close.setOnClickListener(v -> {
            if (peerDialog != null) peerDialog.dismiss();
            confirmDisconnect(id, name);
        });
        link.addView(close, new LinearLayout.LayoutParams(dp(48), dp(48)));
        return link;
    }

    private LinearLayout peerList;

    private void showPeerList() {
        ScrollView scroll = new ScrollView(this);
        peerList = dialogPanel("LINKED RADIOS");
        refreshPeerList();
        scroll.addView(peerList);
        peerDialog = showDialog(scroll);
        peerDialog.setOnDismissListener(dialog -> {
            peerDialog = null;
            peerList = null;
        });
    }

    private void refreshPeerList() {
        if (peerList == null) return;
        if (peerList.getChildCount() > 1) {
            peerList.removeViews(1, peerList.getChildCount() - 1);
        }
        for (View card : peerCards()) {
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-1, dp(48));
            size.topMargin = dp(5);
            peerList.addView(card, size);
        }
    }

    private void addAvailablePeers(LinearLayout list) {
        for (Map.Entry<String, String> peer : peers.entrySet()) {
            String id = peer.getKey();
            String name = peer.getValue();
            if (connected.contains(id)) continue;
            if (pending.contains(id)) {
                TextView waiting = label("Connecting to " + name + "â€¦");
                waiting.setTextColor(ink());
                list.addView(waiting);
                continue;
            }
            Button pair = action("Link " + name);
            keyStyle(pair, pending.isEmpty(), 0xff474c43);
            pair.setOnClickListener(v -> {
                if (!active || hosting || !connected.isEmpty() || !pending.isEmpty()) return;
                pending.add(id);
                client.requestConnection(alias, id, connections).addOnFailureListener(error -> {
                    pending.remove(id);
                    radioEvent("LINK REQUEST FAILED Â· " + error.getMessage());
                    render();
                });
                render();
            });
            addSpaced(list, pair, 5);
        }
    }

    private void receiveMessage(String id, byte[] bytes) {
        showIncomingMessage(peers.getOrDefault(id, "Peer"), new String(bytes, StandardCharsets.UTF_8));
    }

    private void showIncomingMessage(String sender, String text) {
        appendMessage(sender, text);
        if (messagePanel.getVisibility() != View.VISIBLE) {
            unreadMessages++;
            messages.announceForAccessibility("New Intercom message");
            renderMessages();
        }
    }

    private void renderMessages() {
        unreadIndicator.setVisibility(unreadMessages == 0 ? View.GONE : View.VISIBLE);
        unreadIndicator.setText(unreadMessages + " NEW");
        unreadIndicator.setContentDescription(unreadMessages + " new Intercom messages. Open messages.");
        styleToolTab(messages, messagePanel);
        styleToolTab(morseTab, morsePanel);
    }

    private void styleToolTab(Button tab, View panel) {
        boolean open = panel.getVisibility() == View.VISIBLE;
        tab.setSelected(open);
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            tab.setStateDescription(open ? "Open" : "Closed");
        }
        keyStyle(tab, true, open ? 0xff656e4a : 0xff474c43);
    }

    private void renderLed() {
        int[] lampColors = dark()
                ? (active ? new int[]{0xffdcffb1, 0xff69d444, 0xff1a581d}
                          : new int[]{0xff5d6250, 0xff363c2c, 0xff252920})
                : (active ? new int[]{0xffffedba, 0xffdca249, 0xff9a5d19}
                          : new int[]{0xffbfaa8c, 0xff8a755e, 0xff6d5844});
        android.graphics.drawable.GradientDrawable lamp = new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR, lampColors);
        lamp.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        lamp.setStroke(dp(1), dark() ? (active ? 0xff99db70 : 0xff161a15) : 0xff8a6a44);
        lamp.setBounds(0, 0, dp(13), dp(13));
        radioLed.setCompoundDrawablesRelative(lamp, null, null, null);
        radioLed.setContentDescription(active ? "Radio on" : "Radio off");
    }
    private TextView label(String text) {
        TextView label = new TextView(this);
        label.setText(text);
        label.setTextColor(ink());
        label.setTextSize(14);
        label.setPadding(dp(8), dp(10), dp(8), dp(10));
        return label;
    }
    private void radioEvent(String text) {
        android.util.Log.d("AtlasRadio", text);
    }

    private void scrollHistoryToEnd() {
        historyScroll.post(() -> historyScroll.scrollTo(0, history.getBottom()));
    }

    private void appendMessage(String sender, String text) {
        boolean follow = !historyScroll.canScrollVertically(1);
        if (history.length() > 0) history.append("\n");
        history.append(sender + "  â€º  " + text);
        if (history.length() > 16000) {
            String contents = history.getText().toString();
            int boundary = contents.indexOf('\n', contents.length() - 10000);
            if (boundary >= 0) history.setText(contents.substring(boundary + 1));
        }
        if (follow && messagePanel.getVisibility() == View.VISIBLE) scrollHistoryToEnd();
    }
    private LinearLayout dialogPanel(String heading) {
        LinearLayout panel = GlassPanel.panel(this);
        panel.addView(title(heading));
        return panel;
    }
    private Dialog showDialog(View content) {
        Dialog dialog = new Dialog(this);
        if (!(content instanceof ScrollView)) {
            ScrollView scroll = new ScrollView(this);
            scroll.addView(content);
            content = scroll;
        }
        dialog.setContentView(content);
        Window window = dialog.getWindow();
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        window.setDimAmount(.55f);
        dialog.show();
        sizeDialog(dialog);
        return dialog;
    }

    private void sizeDialog(Dialog dialog) {
        int width = dp(getResources().getConfiguration().screenWidthDp);
        dialog.getWindow().setLayout(Math.min(dp(480), Math.max(dp(160), width - dp(32))), -2);
    }

    private void stopReceiving(IncomingAudio stream) {
        long id = stream.payload.getId();
        if (!incomingAudio.remove(id, stream)) return;
        decodedStreams.remove(id);
        // Remove first so the playback loop observes cancellation before closing its payload.
        client.cancelPayload(id);
        stream.payload.close();
    }

    private void endSession() {
        // Stop local streams before clearing peers so callbacks cannot revive the old session UI.
        active = false;
        locked = false;
        stopTransmit();
        for (IncomingAudio stream : incomingAudio.values()) stopReceiving(stream);
        decodedStreams.clear();
        morseHistory.clear();
        morseSource = "";
        client.stopAdvertising();
        client.stopDiscovery();
        client.stopAllEndpoints();
        connected.clear();
        channelMembers.clear();
        pending.clear();
        peers.clear();
        if (peerDialog != null) peerDialog.dismiss();
        if (disconnectDialog != null) disconnectDialog.dismiss();
        render();
    }

    @Override protected void onStop() {
        endSession();
        super.onStop();
    }
}
