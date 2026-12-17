package com.darkshadow.chessvision;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.projection.MediaProjectionManager;
import android.media.projection.MediaProjectionConfig;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

public final class MainActivity extends Activity {
    static final int BASE = 0xff101c1d, PANEL = 0xff1d3131, TEXT = 0xffeef7ee;
    static final int MINT = 0xff92f1c5, MUTED = 0xffb4c9c3;
    private boolean white = true;
    private Button side, start, notificationMode;
    private TextView status;
    private boolean usePopup = true;

    static int dp(android.content.Context c, float n) { return Math.round(n*c.getResources().getDisplayMetrics().density); }
    static GradientDrawable shape(android.content.Context c, int color, int radius) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(dp(c,radius));
        return bg;
    }
    static TextView text(android.content.Context c, String value, int sp, int color, boolean bold) {
        TextView view = new TextView(c);
        view.setText(value); view.setTextSize(sp); view.setTextColor(color);
        view.setTypeface(Typeface.create("sans-serif", bold ? Typeface.BOLD : Typeface.NORMAL));
        return view;
    }
    static Button button(android.content.Context c, String label, boolean primary) {
        Button button = new Button(c);
        button.setAllCaps(false); button.setText(label); button.setTextSize(15);
        button.setTextColor(primary ? BASE : TEXT);
        button.setBackground(shape(c, primary ? MINT : 0xff304747, 16));
        return button;
    }
    private void add(LinearLayout parent, View view, int top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1,-2);
        p.topMargin = dp(this,top);
        parent.addView(view,p);
    }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        white = getPreferences(0).getBoolean("white", true);
        if (state != null) usePopup = state.getBoolean("popup",true);
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true); scroll.setBackgroundColor(BASE);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(content);
        content.setOnApplyWindowInsetsListener((view, insets) -> {
            int left, top, right, bottom;
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                left = bars.left; top = bars.top; right = bars.right; bottom = bars.bottom;
            } else {
                left = insets.getSystemWindowInsetLeft(); right = insets.getSystemWindowInsetRight();
                top = insets.getSystemWindowInsetTop(); bottom = insets.getSystemWindowInsetBottom();
            }
            view.setPadding(left+dp(this,24), top+dp(this,22), right+dp(this,24), bottom+dp(this,24));
            return insets;
        });
        setContentView(scroll);
        add(content, text(this,"♞",48,MINT,true),0);
        add(content, text(this,"Chess Vision",36,TEXT,true),8);
        add(content, text(this,"13 piece styles · On-device practice analysis",17,MUTED,false),6);
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        int padding = dp(this,18);
        card.setPadding(padding,padding,padding,padding);
        card.setBackground(shape(this,PANEL,24));
        add(content,card,28);
        add(card,text(this,"Capture setup",21,TEXT,true),0);
        add(card,text(this,"Keep the full 2D board visible. Choose the colour at the bottom.",15,MUTED,false),8);
        side = button(this, "", false);
        add(card,side,12);
        side.setOnClickListener(view -> {
            white = !white;
            getPreferences(0).edit().putBoolean("white",white).apply();
            refresh();
        });
        start = button(this,"Start screen capture",true);
        add(card,start,12);
        start.setOnClickListener(view -> {
            if (CaptureService.running) {
                stopService(new Intent(this,CaptureService.class));
                start.postDelayed(this::refresh,180);
                return;
            }
            if (!Settings.canDrawOverlays(this)) {
                try {
                    startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:"+getPackageName())));
                } catch (android.content.ActivityNotFoundException error) {
                    status.setText("Floating popup settings are unavailable. Try notification mode.");
                }
                return;
            }
            beginCapture(true);
        });
        notificationMode = button(this,"Use notifications instead",false);
        add(card,notificationMode,10);
        notificationMode.setOnClickListener(view -> beginCapture(false));
        status = text(this,"",14,MUTED,false);
        add(card,status,12);
        add(content,text(this,"While capturing",20,TEXT,true),26);
        add(content,text(this,"Switch to your chess board. Drag the popup away from the squares. Tap the popup to choose the turn or Select board. Drag from one corner of the grid to the opposite corner.",16,MUTED,false),8);
        add(content,text(this,"Frames are processed on this device. Tap × on the popup or Stop in the notification to end capture.",14,MUTED,false),16);
        refresh();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putBoolean("popup",usePopup);
        super.onSaveInstanceState(state);
    }

    private void beginCapture(boolean popup) {
        usePopup = popup;
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                && (!popup || !getPreferences(0).getBoolean("askedNotifications",false))) {
            getPreferences(0).edit().putBoolean("askedNotifications",true).apply();
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},8);
        } else {
            requestCapture();
        }
    }

    private void requestCapture() {
        if (!usePopup && Build.VERSION.SDK_INT >= 24
                && !getSystemService(android.app.NotificationManager.class).areNotificationsEnabled()) {
            status.setText("Enable Chess Vision notifications in Settings to use notification mode.");
            return;
        }
        MediaProjectionManager manager = getSystemService(MediaProjectionManager.class);
        Intent consent = Build.VERSION.SDK_INT >= 34
                ? manager.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
                : manager.createScreenCaptureIntent();
        startActivityForResult(consent, 9);
    }

    @Override public void onRequestPermissionsResult(int request,String[] permissions,int[] results) {
        super.onRequestPermissionsResult(request,permissions,results);
        if (request == 8) {
            if (usePopup || (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED)) requestCapture();
            else status.setText("Notification mode requires notification permission.");
        }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request,result,data);
        if (request != 9) return;
        if (result != RESULT_OK || data == null) return;
        Intent intent = new Intent(this,CaptureService.class);
        intent.putExtra("consent",data).putExtra("white",white).putExtra("popup",usePopup);
        try {
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(intent);
            else startService(intent);
            moveTaskToBack(true);
        } catch (RuntimeException error) {
            status.setText("Android could not start capture. Try again from this screen.");
        }
    }

    @Override protected void onResume() { super.onResume(); refresh(); }

    private void refresh() {
        if (start == null) return;
        side.setText(white ? "White at bottom" : "Black at bottom");
        side.setEnabled(!CaptureService.running);
        notificationMode.setVisibility(CaptureService.running ? View.GONE : View.VISIBLE);
        boolean overlay = Settings.canDrawOverlays(this);
        start.setText(CaptureService.running ? "Stop capture" : overlay ? "Start screen capture" : "Allow floating popup");
        status.setText(CaptureService.running ? "Capture is active" : overlay ? "Ready to capture" : "Enable display over other apps, then return here.");
    }
}


