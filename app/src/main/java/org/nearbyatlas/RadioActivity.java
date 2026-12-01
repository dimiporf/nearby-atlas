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
    private static final String ROSTER_PREFIX = "\u0000ATLAS_ROSTER_V1:";
    private static final int MAX_LINKS = 4;
    private static final int RATE = 16000, REQ_NEARBY = 10, REQ_MIC = 11;
    private final Map<String,String> peers = new LinkedHashMap<>();
    private final List<String> channelMembers = new ArrayList<>();
    private final Set<String> connected = new LinkedHashSet<>(), pending = new HashSet<>();
    private final android.os.Handler ui = new android.os.Handler(android.os.Looper.getMainLooper());
    private ConnectionsClient client;
    private LinearLayout root, roster, messagePanel;
    private TextView status, hint, history, radioLed, unreadIndicator;
    private EditText message;
    private Button talk, send, host, scan, messages, moreLinks, leave;
    private TextView pttUp, pttOff, pttDown;
    private VolumeLever volumeLever;
    private int unreadMessages;
    private Dialog disconnectDialog;
    private String disconnectTarget;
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
        root.addView(faceScroll, new LinearLayout.LayoutParams(-1, -1));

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
        host.setOnClickListener(v -> configureHost());
        scan = action("Find radio");
        scan.setOnClickListener(v -> begin(false));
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
            messagePanel.setVisibility(show ? View.VISIBLE : View.GONE);
            if (show) unreadMessages = 0;
            renderMessages();
            if (show) faceScroll.post(() -> faceScroll.smoothScrollTo(0, face.getHeight()));
        });
        addSpaced(transmitPanel, messages, 12);
        transmitPanel.addView(messagePanel);

        history = label("");
        history.setTextColor(ink());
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
        controls.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            boolean wide = right - left >= dp(520);
            int orientation = wide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL;
            if (controls.getOrientation() == orientation) return;
            controls.setOrientation(orientation);
            volumeTitle.setPadding(dp(8), wide ? dp(2) : dp(10), dp(8), wide ? dp(2) : dp(10));
            selector.setLayoutParams(new LinearLayout.LayoutParams(-1, dp(wide ? 78 : 96)));
            linkPanel.setLayoutParams(new LinearLayout.LayoutParams(wide ? 0 : -1, -2, wide ? 2 : 0));
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(wide ? 0 : -1, -2, wide ? 3 : 0);
            size.setMarginStart(wide ? dp(16) : 0);
            transmitPanel.setLayoutParams(size);
            grille.setVisibility(wide || !connected.isEmpty() ? View.GONE : View.VISIBLE);
            ((LinearLayout) hardware.getParent()).removeView(hardware);
            if (wide) {
                linkPanel.addView(hardware, new LinearLayout.LayoutParams(-1, -2));
            } else {
                transmitPanel.addView(hardware, transmitPanel.indexOfChild(messages),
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
    private boolean dark(){return GlassPanel.dark(this);}
    private int ink(){return dark()?0xffd7dfcd:0xff4a3929;}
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
            choice.setTextColor(dark() ? (choice.isSelected() ? 0xfff0e9ce : 0xffb7b9a7)
                    : (choice.isSelected() ? 0xff412b16 : 0xff68543a));
        }
        volumeLever.setPosition(volumeKey == 0 ? 0 : volumeKey == KeyEvent.KEYCODE_VOLUME_UP ? -1 : 1);
    }

    private void keyStyle(Button key, boolean enabled, int fill) {
        key.setEnabled(enabled);
        key.setTextColor(dark() ? (enabled ? 0xfff0e9ce : 0xffa5a7a1) : (enabled ? 0xff3c2e20 : 0xff635647));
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
        if (hosting) client.startAdvertising(alias,SERVICE,connections,new AdvertisingOptions.Builder().setStrategy(Strategy.P2P_CLUSTER).build())
                .addOnFailureListener(e->{radioEvent("HOST RADIO ERROR · "+e.getMessage());render();});
        else client.startDiscovery(SERVICE,new EndpointDiscoveryCallback(){
            @Override public void onEndpointFound(String id,DiscoveredEndpointInfo info){peers.put(id,info.getEndpointName());render();}
            @Override public void onEndpointLost(String id){if(!connected.contains(id)&&!pending.contains(id))peers.remove(id);render();}
        },new DiscoveryOptions.Builder().setStrategy(Strategy.P2P_CLUSTER).build())
                .addOnFailureListener(e->{radioEvent("SCAN ERROR · "+e.getMessage());render();});
        radioEvent((hosting?"HOST":"SCANNER")+" ACTIVE · "+alias+" · DIRECT NEARBY RADIO");render();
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
                if(hostPin.isEmpty()){client.acceptConnection(id,payloads).addOnFailureListener(e->radioEvent("ACCEPT ERROR · "+e.getMessage()));render();}
                else showPinEntry(id,info.getEndpointName(),hostPin);
            }else{
                // The host is the authority for an optional PIN; guests never invent or request one.
                client.acceptConnection(id,payloads).addOnFailureListener(e->radioEvent("ACCEPT ERROR · "+e.getMessage()));render();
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
                radioEvent("LINK UP · " + peers.getOrDefault(id, "PEER"));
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
        if (wasConnected) radioEvent("LINK DOWN · " + peers.getOrDefault(id, "PEER"));
        if (wasConnected) {
            if (hosting) publishRoster();
            else channelMembers.clear();
        }
        if (connected.isEmpty()) {
            if (incoming != null) {
                client.cancelPayload(incoming.getId());
                incoming.close();
            }
            stopTransmit();
        } else render();
    }

    private void confirmDisconnect(String id, String name) {
        boolean leaving = id == null;
        if (disconnectDialog != null || (leaving ? hosting || connected.isEmpty()
                : !hosting || !connected.contains(id))) return;
        LinearLayout panel = dialogPanel(leaving ? "LEAVE CHANNEL?" : "DISCONNECT RADIO?");
        TextView prompt = label(leaving ? "Disconnect your radio from this channel?"
                : "End the connection with " + name + "?");
        prompt.setGravity(Gravity.CENTER);
        panel.addView(prompt);
        LinearLayout actions = row();
        Button cancel = action("Keep linked");
        Button disconnect = action(leaving ? "Leave channel" : "Disconnect");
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
                if (!hosting && !connected.isEmpty()) endSession();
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
        EditText field=new EditText(this);field.setSingleLine(true);field.setInputType(InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_VARIATION_PASSWORD);field.setHint("Host PIN");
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
        accept.setOnClickListener(v->{String entered=field.getText().toString().trim();if(!entered.equals(requiredPin)){pinError.setVisibility(View.VISIBLE);return;}client.acceptConnection(id,payloads).addOnFailureListener(e->radioEvent("ACCEPT ERROR · "+e.getMessage()));d.dismiss();});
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
    @Override public void onRequestPermissionsResult(int code,String[] p,int[] grants){super.onRequestPermissionsResult(code,p,grants);boolean ok=grants.length>0;for(int g:grants)ok&=g==PackageManager.PERMISSION_GRANTED;if(!ok){radioEvent("ACCESS NOT GRANTED · TEXT RADIO CAN STILL BE USED WHEN AVAILABLE");render();return;}if(code==REQ_NEARBY)begin(hosting);else if(code==REQ_MIC){radioEvent("MIC READY · HOLD TO TRANSMIT");render();}}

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
                radioEvent("VOICE LINK ERROR · "+e.getMessage());
            });
            captureThread=new Thread(()->capture(output),"atlas-mic");captureThread.start();render();
        }catch(IOException e){radioEvent("MIC STREAM COULD NOT START");}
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
    private void unlockChannel(){locked=false;gestureLocked=false;stopTransmit();hint.setText("HOLD TO TALK  ·  DRAG DOWN TO LOCK OPEN CHANNEL");radioEvent("CHANNEL LOCK RELEASED");render();}

    private void capture(PipedOutputStream out){AudioRecord mic=null;try(PipedOutputStream stream=out){int minimum=AudioRecord.getMinBufferSize(RATE,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT);mic=new AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION,RATE,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT,Math.max(2048,minimum));if(!talking)return;mic.startRecording();if(mic.getRecordingState()!=AudioRecord.RECORDSTATE_RECORDING)throw new IllegalStateException("mic unavailable");runOnUiThread(()->{if(talking&&outgoing==out){micRecording=true;render();}});byte[] frame=new byte[640];while(talking){int n=mic.read(frame,0,frame.length);if(n<=0||!talking)break;stream.write(frame,0,n);}}catch(IOException|RuntimeException e){if(talking)runOnUiThread(()->radioEvent("MIC STREAM INTERRUPTED"));}finally{if(mic!=null)mic.release();runOnUiThread(()->{if(outgoing==out){locked=false;stopTransmit();hint.setText("HOLD TO TALK  ·  DRAG DOWN TO LOCK OPEN CHANNEL");}});}}

    private final PayloadCallback payloads=new PayloadCallback(){
        @Override public void onPayloadReceived(String id,Payload payload){if(!active||!connected.contains(id)){payload.close();return;}if(payload.getType()==Payload.Type.BYTES){byte[] b=payload.asBytes();if (b != null && b.length <= 8000 && !readRoster(b)) receiveMessage(id, b);payload.close();}else if(payload.getType()==Payload.Type.STREAM&&!talking&&!listening){listening=true;incoming=payload;render();new Thread(()->play(payload),"atlas-play").start();}else{client.cancelPayload(payload.getId());payload.close();}}
        @Override public void onPayloadTransferUpdate(String id,PayloadTransferUpdate u){if(u.getStatus()==PayloadTransferUpdate.Status.SUCCESS)radioEvent("DELIVERED · "+peers.getOrDefault(id,"PEER"));else if(u.getStatus()==PayloadTransferUpdate.Status.FAILURE)radioEvent("DELIVERY FAILED · "+peers.getOrDefault(id,"PEER"));}
    };
    private void play(Payload payload){AudioTrack track=null;try(InputStream src=payload.asStream().asInputStream()){int min=AudioTrack.getMinBufferSize(RATE,AudioFormat.CHANNEL_OUT_MONO,AudioFormat.ENCODING_PCM_16BIT);track=new AudioTrack(AudioManager.STREAM_MUSIC,RATE,AudioFormat.CHANNEL_OUT_MONO,AudioFormat.ENCODING_PCM_16BIT,Math.max(2048,min),AudioTrack.MODE_STREAM);track.play();byte[] b=new byte[640];int n;while(listening&&(n=src.read(b))>0)if(track.write(b,0,n)<0)break;}catch(IOException|RuntimeException ignored){}finally{if(track!=null)track.release();payload.close();runOnUiThread(()->{incoming=null;listening=false;render();});}}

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
        renderMessages();
        keyStyle(send, linked, 0xff656e4a);
        message.setEnabled(linked);
        message.setTextColor(ink());
        message.setHintTextColor(dark() ? 0xffa5a7a1 : 0xff65533e);

        renderRoster();
        if (peerDialog != null) refreshPeerList();
    }

    private void renderRoster() {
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
        if (shown % 2 == 1) pair.addView(new Space(this), new LinearLayout.LayoutParams(0, 1, 1));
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
            cards.add(peerControl(hosting ? id : null, hosting ? name : "Host · " + name));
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
        callSign.setEllipsize(android.text.TextUtils.TruncateAt.END);
        callSign.setGravity(Gravity.CENTER);
        callSign.setTextColor(ink());
        link.addView(callSign, new LinearLayout.LayoutParams(0, -1, 1));
        if (id == null) return link;
        View separator = new View(this);
        separator.setBackgroundColor(edge);
        link.addView(separator, new LinearLayout.LayoutParams(dp(1), dp(28)));
        Button close = action("×");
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
                TextView waiting = label("Connecting to " + name + "…");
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
                    radioEvent("LINK REQUEST FAILED · " + error.getMessage());
                    render();
                });
                render();
            });
            addSpaced(list, pair, 5);
        }
    }

    private void receiveMessage(String id, byte[] bytes) {
        appendMessage(peers.getOrDefault(id, "Peer"), new String(bytes, StandardCharsets.UTF_8));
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
        messages.setText(messagePanel.getVisibility() == View.VISIBLE ? "Hide messages"
                : unreadMessages == 0 ? "Messages" : "Messages  ·  " + unreadMessages + " NEW");
        keyStyle(messages, true, unreadMessages == 0 ? 0xff474c43 : 0xff79582d);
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
    private TextView label(String text){TextView t=new TextView(this);t.setText(text);t.setTextColor(ink());t.setTextSize(14);t.setPadding(dp(8),dp(10),dp(8),dp(10));return t;}
    private void radioEvent(String text) {
        android.util.Log.d("AtlasRadio", text);
    }

    private void appendMessage(String sender, String text) {
        if (history.length() > 0) history.append("\n");
        history.append(sender + "  ›  " + text);
        if (history.length() > 16000) {
            String contents = history.getText().toString();
            int boundary = contents.indexOf('\n', contents.length() - 10000);
            if (boundary >= 0) history.setText(contents.substring(boundary + 1));
        }
    }
    private LinearLayout dialogPanel(String heading){LinearLayout p=GlassPanel.panel(this);p.addView(title(heading));return p;}
    private Dialog showDialog(View content){Dialog d=new Dialog(this);d.setContentView(content);Window w=d.getWindow();w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);w.setDimAmount(.55f);d.show();sizeDialog(d);return d;}

    private void sizeDialog(Dialog dialog) {
        int width = dp(getResources().getConfiguration().screenWidthDp);
        dialog.getWindow().setLayout(Math.min(dp(480), Math.max(dp(160), width - dp(32))), -2);
    }

    private void endSession() {
        active = false;
        locked = false;
        stopTransmit();
        if (incoming != null) {
            client.cancelPayload(incoming.getId());
            incoming.close();
            incoming = null;
        }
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
