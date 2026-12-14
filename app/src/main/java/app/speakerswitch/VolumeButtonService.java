package app.speakerswitch;

import android.accessibilityservice.AccessibilityService;
import android.animation.TimeInterpolator;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.database.ContentObserver;
import android.graphics.PixelFormat;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Event-driven: does nothing until a volume change happens, then shows a small button
 * for a few seconds. No polling, no wake locks, no foreground service.
 */
public class VolumeButtonService extends AccessibilityService {
    static final String PREFS = "overlay";

    // position
    static final String KEY_Y = "y_percent";
    static final String KEY_X = "x_dp";
    static final int DEFAULT_Y = 30;
    static final int DEFAULT_X = 72;

    // look
    static final String KEY_SIZE = "size_dp";
    static final String KEY_ROUND = "round";
    static final String KEY_LABEL = "show_label";
    static final String KEY_GLASS = "glass";          // "soft glass" HyperOS look
    static final String KEY_BLUR = "blur";
    static final String KEY_OPACITY = "opacity";
    static final String KEY_ACTIVE_FILL = "active_fill";
    static final String KEY_ACTIVE_ICON_COLOR = "active_icon_color";
    static final String KEY_INACTIVE_FILL = "inactive_fill";
    static final String KEY_INACTIVE_ICON_COLOR = "inactive_icon_color";
    static final String KEY_ICON_AUTO = "icon_auto";
    static final String KEY_ICON_FORCED = "icon_forced";
    static final int DEF_SIZE = 44;
    static final boolean DEF_ROUND = false;
    static final boolean DEF_LABEL = false;
    static final boolean DEF_GLASS = true;
    static final boolean DEF_BLUR = false;
    static final int DEF_OPACITY = 100;
    static final int DEF_ICON_AUTO = 1;    // headphones
    static final int DEF_ICON_FORCED = 0;  // speaker

    // animation
    static final String KEY_ANIM_STYLE = "anim_style";   // 0 slide from edge, 1 fade + scale, 2 none
    static final String KEY_ANIM_INTERP = "anim_interp"; // 0 smooth, 1 bouncy
    static final String KEY_IN_MS = "in_ms";
    static final String KEY_OUT_MS = "out_ms";
    static final String KEY_VISIBLE_MS = "visible_ms";
    static final String KEY_FROM_EDGE = "from_edge";
    static final String KEY_SLIDE_DP = "slide_dp";
    static final int DEF_ANIM_STYLE = 0;
    static final int DEF_ANIM_INTERP = 0;
    static final int DEF_IN_MS = 350;
    static final int DEF_OUT_MS = 350;
    static final int DEF_VISIBLE_MS = 1800;
    static final boolean DEF_FROM_EDGE = true;
    static final int DEF_SLIDE_DP = 60;

    // behaviour
    static final String KEY_ONLY_EXTERNAL = "only_external";
    static final String KEY_DIAG = "diag";
    static final boolean DEF_ONLY_EXTERNAL = true;

    static final int[] ICONS = {
            R.drawable.ic_tile, R.drawable.ic_headset, R.drawable.ic_bluetooth,
            R.drawable.ic_phone, R.drawable.ic_speaker_box, R.drawable.ic_music
    };

    static volatile VolumeButtonService instance;

    private final Handler main = new Handler(Looper.getMainLooper());
    private WindowManager wm;
    private FrameLayout rootView;   // the window's content
    private LinearLayout box;       // the visible button
    private ImageView icon;
    private TextView label;
    private boolean attached = false;
    private boolean hiding = false;
    private boolean wideWindow = false;
    private boolean receiverRegistered = false;
    private boolean observerRegistered = false;
    private long lastDiagWrite = 0;

    private final Runnable hideRunnable = new Runnable() {
        @Override public void run() { hide(true); }
    };

    private final BroadcastReceiver volumeReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            int stream = i.getIntExtra("android.media.EXTRA_VOLUME_STREAM_TYPE", -1);
            if (stream == AudioManager.STREAM_MUSIC) onVolumeActivity("broadcast");
        }
    };

    private final ContentObserver settingsObserver = new ContentObserver(main) {
        @Override public void onChange(boolean selfChange, Uri uri) {
            if (uri == null) return;
            String seg = uri.getLastPathSegment();
            if (seg != null && seg.startsWith("volume_music")) onVolumeActivity("settings");
        }
    };

    // ---------------------------------------------------------------- lifecycle

    @Override
    protected void onServiceConnected() {
        instance = this;
        wm = (WindowManager) getSystemService(Context.WINDOW_SERVICE);

        try {
            IntentFilter f = new IntentFilter("android.media.VOLUME_CHANGED_ACTION");
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(volumeReceiver, f, Context.RECEIVER_EXPORTED);
            else registerReceiver(volumeReceiver, f);
            receiverRegistered = true;
        } catch (Throwable ignored) {}

        try {
            getContentResolver().registerContentObserver(Settings.System.CONTENT_URI, true, settingsObserver);
            observerRegistered = true;
        } catch (Throwable ignored) {}

        writeDiag("service connected", true);
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent event) { /* no events requested */ }
    @Override public void onInterrupt() {}

    @Override
    protected boolean onKeyEvent(KeyEvent e) {
        int k = e.getKeyCode();
        if ((k == KeyEvent.KEYCODE_VOLUME_UP || k == KeyEvent.KEYCODE_VOLUME_DOWN)
                && e.getAction() == KeyEvent.ACTION_DOWN) {
            onVolumeActivity("key");
        }
        return false; // never consume: the system still handles the key normally
    }

    @Override
    public void onDestroy() {
        instance = null;
        main.removeCallbacks(hideRunnable);
        removeNow();
        if (receiverRegistered) {
            try { unregisterReceiver(volumeReceiver); } catch (Throwable ignored) {}
            receiverRegistered = false;
        }
        if (observerRegistered) {
            try { getContentResolver().unregisterContentObserver(settingsObserver); } catch (Throwable ignored) {}
            observerRegistered = false;
        }
        super.onDestroy();
    }

    // ---------------------------------------------------------------- helpers

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private SharedPreferences prefs() { return getSharedPreferences(PREFS, MODE_PRIVATE); }

    static boolean isDark(Context c) {
        return (c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
    }

    private int color(String key, int light, int dark) {
        SharedPreferences p = prefs();
        return p.contains(key) ? p.getInt(key, light) : (isDark(this) ? dark : light);
    }

    private String outputsSummary() {
        StringBuilder sb = new StringBuilder();
        try {
            AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
            for (AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
                if (sb.length() > 0) sb.append(',');
                sb.append(d.getType());
            }
        } catch (Throwable ignored) {}
        return sb.toString();
    }

    private boolean externalOutputConnected() {
        try {
            AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
            for (AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
                switch (d.getType()) {
                    case AudioDeviceInfo.TYPE_BLUETOOTH_A2DP:
                    case AudioDeviceInfo.TYPE_BLUETOOTH_SCO:
                    case AudioDeviceInfo.TYPE_WIRED_HEADPHONES:
                    case AudioDeviceInfo.TYPE_WIRED_HEADSET:
                    case AudioDeviceInfo.TYPE_USB_HEADSET:
                    case AudioDeviceInfo.TYPE_USB_DEVICE:
                    case AudioDeviceInfo.TYPE_HEARING_AID:
                    case AudioDeviceInfo.TYPE_LINE_ANALOG:
                    case 26: // TYPE_BLE_HEADSET
                    case 27: // TYPE_BLE_SPEAKER
                    case 30: // TYPE_BLE_BROADCAST
                        return true;
                    default:
                }
            }
            if (am.isBluetoothA2dpOn()) return true;
        } catch (Throwable ignored) {}
        return false;
    }

    private boolean forced() {
        return getSharedPreferences(SpeakerTileService.PREFS, Context.MODE_PRIVATE)
                .getBoolean(SpeakerTileService.KEY_FORCED, false);
    }

    private void writeDiag(String text, boolean always) {
        long now = System.currentTimeMillis();
        if (!always && now - lastDiagWrite < 500) return;
        lastDiagWrite = now;
        String t = new SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(new Date(now));
        prefs().edit().putString(KEY_DIAG, t + "  " + text).apply();
    }

    // ---------------------------------------------------------------- triggers

    /** Used by the settings screens to preview the button (and live-update it while visible). */
    void preview() {
        main.post(new Runnable() {
            @Override public void run() { showOrExtend(); }
        });
    }

    private void onVolumeActivity(final String source) {
        main.post(new Runnable() {
            @Override public void run() {
                boolean only = prefs().getBoolean(KEY_ONLY_EXTERNAL, DEF_ONLY_EXTERNAL);
                boolean show = !only || forced() || externalOutputConnected();
                writeDiag(source + " -> " + (show ? "shown"
                        : "hidden (no headphones detected, outputs: " + outputsSummary() + ")"), false);
                if (show) showOrExtend();
            }
        });
    }

    private void showOrExtend() {
        if (!attached) {
            attach();
            if (!attached) return;
            updateLook();
            animateIn();
        } else {
            updateLook();
            if (hiding) {
                hiding = false;
                box.animate().cancel();
                animateIn();
            } else if (!wideWindow) {
                layoutWindow(false);
            }
        }
        main.removeCallbacks(hideRunnable);
        main.postDelayed(hideRunnable, prefs().getInt(KEY_VISIBLE_MS, DEF_VISIBLE_MS) + 0L);
    }

    // ---------------------------------------------------------------- window
    // The button lives in a window that is exactly as big as the button while it sits still
    // (so it never blocks touches on the volume panel). While it slides in or out, the window is
    // temporarily widened up to the screen edge and made non-touchable, so the button can travel
    // in from the edge of the screen.

    private boolean blurWanted() {
        return Build.VERSION.SDK_INT >= 31 && prefs().getBoolean(KEY_BLUR, DEF_BLUR)
                && wm != null && wm.isCrossWindowBlurEnabled();
    }

    private int boxWidthPx() {
        box.measure(View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        return box.getMeasuredWidth();
    }

    private void fillParams(WindowManager.LayoutParams lp, boolean wide) {
        int yPct = prefs().getInt(KEY_Y, DEFAULT_Y);
        int xPx = dp(prefs().getInt(KEY_X, DEFAULT_X));
        lp.gravity = Gravity.TOP | Gravity.END;
        lp.y = (int) (getResources().getDisplayMetrics().heightPixels * (yPct / 100f));
        int flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN;
        if (wide) {
            lp.x = 0;
            lp.width = xPx + boxWidthPx();
            flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        } else {
            lp.x = xPx;
            lp.width = WindowManager.LayoutParams.WRAP_CONTENT;
        }
        lp.height = WindowManager.LayoutParams.WRAP_CONTENT;
        if (Build.VERSION.SDK_INT >= 31) {
            if (blurWanted()) {
                flags |= WindowManager.LayoutParams.FLAG_BLUR_BEHIND;
                lp.setBlurBehindRadius(dp(22));
            } else {
                lp.setBlurBehindRadius(0);
            }
        }
        lp.flags = flags;
    }

    private void layoutWindow(boolean wide) {
        if (!attached || rootView == null) return;
        wideWindow = wide;
        try {
            WindowManager.LayoutParams lp = (WindowManager.LayoutParams) rootView.getLayoutParams();
            fillParams(lp, wide);
            wm.updateViewLayout(rootView, lp);
        } catch (Throwable ignored) {}
    }

    private void attach() {
        rootView = new FrameLayout(this);

        box = new LinearLayout(this);
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setGravity(Gravity.CENTER);

        icon = new ImageView(this);
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        box.addView(icon, new LinearLayout.LayoutParams(dp(22), dp(22)));

        label = new TextView(this);
        label.setTextSize(14);
        box.addView(label, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        box.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { onButtonClicked(); }
        });
        // the button always sits at the left of the window
        rootView.addView(box, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.START | Gravity.TOP));

        updateLook();
        try {
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, 0, PixelFormat.TRANSLUCENT);
            fillParams(lp, false);
            wm.addView(rootView, lp);
            attached = true;
            hiding = false;
            wideWindow = false;
        } catch (Throwable t) {
            attached = false;
            rootView = null;
            box = null;
            writeDiag("overlay failed: " + t, true);
        }
    }

    private void removeNow() {
        if (attached && rootView != null) {
            try { box.animate().cancel(); } catch (Throwable ignored) {}
            try { wm.removeView(rootView); } catch (Throwable ignored) {}
        }
        attached = false;
        hiding = false;
        wideWindow = false;
        rootView = null;
        box = null;
        icon = null;
        label = null;
    }

    // ---------------------------------------------------------------- animation

    private TimeInterpolator enterInterpolator() {
        if (prefs().getInt(KEY_ANIM_INTERP, DEF_ANIM_INTERP) == 1) {
            return new PathInterpolator(0.2f, 0.9f, 0.25f, 1.12f);   // bouncy
        }
        return new PathInterpolator(0.22f, 1f, 0.36f, 1f);            // smooth, fast then settles
    }

    private TimeInterpolator exitInterpolator() {
        return new PathInterpolator(0.4f, 0f, 1f, 1f);
    }

    private float slideDistancePx() {
        int xPx = dp(prefs().getInt(KEY_X, DEFAULT_X));
        float toEdge = xPx + boxWidthPx() + dp(4);
        if (prefs().getBoolean(KEY_FROM_EDGE, DEF_FROM_EDGE)) return toEdge;
        return Math.min(dp(prefs().getInt(KEY_SLIDE_DP, DEF_SLIDE_DP)), toEdge);
    }

    private void animateIn() {
        final View v = box;
        if (v == null) return;
        int style = prefs().getInt(KEY_ANIM_STYLE, DEF_ANIM_STYLE);
        long dur = prefs().getInt(KEY_IN_MS, DEF_IN_MS);
        v.animate().cancel();

        if (style == 2) {                       // no animation
            v.setTranslationX(0f); v.setAlpha(1f); v.setScaleX(1f); v.setScaleY(1f);
            layoutWindow(false);
            return;
        }
        if (style == 0) {                       // slide in from the screen edge
            layoutWindow(true);
            v.setAlpha(1f); v.setScaleX(1f); v.setScaleY(1f);
            v.setTranslationX(slideDistancePx());
        } else {                                // fade + scale
            layoutWindow(false);
            v.setTranslationX(0f); v.setAlpha(0f); v.setScaleX(0.8f); v.setScaleY(0.8f);
        }
        v.animate()
                .translationX(0f).alpha(1f).scaleX(1f).scaleY(1f)
                .setDuration(dur)
                .setInterpolator(enterInterpolator())
                .withEndAction(new Runnable() {
                    @Override public void run() {
                        if (box == v && !hiding && wideWindow) layoutWindow(false);
                    }
                })
                .start();
    }

    private void hide(boolean animate) {
        if (!attached || box == null) return;
        int style = prefs().getInt(KEY_ANIM_STYLE, DEF_ANIM_STYLE);
        if (!animate || style == 2) { removeNow(); return; }
        if (hiding) return;
        hiding = true;
        final View target = box;
        long dur = prefs().getInt(KEY_OUT_MS, DEF_OUT_MS);
        target.animate().cancel();
        if (style == 0) {
            layoutWindow(true);                 // widen so it can slide out to the screen edge
            target.animate().translationX(slideDistancePx());
        } else {
            target.animate().alpha(0f).scaleX(0.8f).scaleY(0.8f);
        }
        target.animate()
                .setDuration(dur)
                .setInterpolator(exitInterpolator())
                .withEndAction(new Runnable() {
                    @Override public void run() {
                        if (hiding && box == target) removeNow();
                    }
                })
                .start();
    }

    // ---------------------------------------------------------------- look

    private void updateLook() {
        if (box == null) return;
        boolean f = forced();
        boolean soft = prefs().getBoolean(KEY_GLASS, DEF_GLASS);
        boolean showLabel = prefs().getBoolean(KEY_LABEL, DEF_LABEL);
        boolean round = prefs().getBoolean(KEY_ROUND, DEF_ROUND);
        float opacity = prefs().getInt(KEY_OPACITY, DEF_OPACITY) / 100f;

        int fill = f
                ? color(KEY_ACTIVE_FILL, 0xFFFDFDFD, 0xFFFDFDFD)
                : color(KEY_INACTIVE_FILL, 0x54000000, 0x40FFFFFF);
        int iconColor = f
                ? color(KEY_ACTIVE_ICON_COLOR, 0xFF3382FF, 0xFF3382FF)
                : color(KEY_INACTIVE_ICON_COLOR, 0xFFFFFFFF, 0xFFFFFFFF);

        int margin = dp(4);
        int ph = dp(prefs().getInt(KEY_SIZE, DEF_SIZE));
        int pw = round ? ph : Math.round(ph * 1.45f);

        box.setBackground(new SoftGlassDrawable(fill, opacity, soft, margin, Math.max(1, dp(1.2f))));
        box.setElevation(0f);
        box.setMinimumWidth(pw + 2 * margin);
        box.setMinimumHeight(ph + 2 * margin);
        int hPad = showLabel ? Math.round(ph * 0.35f) : 0;
        box.setPadding(margin + hPad, margin, margin + hPad, margin);

        int iconPx = Math.round(ph * 0.5f);
        LinearLayout.LayoutParams ip = (LinearLayout.LayoutParams) icon.getLayoutParams();
        ip.width = iconPx;
        ip.height = iconPx;
        icon.setLayoutParams(ip);

        int idx = prefs().getInt(f ? KEY_ICON_FORCED : KEY_ICON_AUTO, f ? DEF_ICON_FORCED : DEF_ICON_AUTO);
        if (idx < 0 || idx >= ICONS.length) idx = 0;
        icon.setImageResource(ICONS[idx]);
        icon.setColorFilter(iconColor);

        if (showLabel) {
            label.setVisibility(View.VISIBLE);
            label.setText(f ? "Phone speaker" : "Headphones");
            label.setTextColor(iconColor);
            label.setPadding(dp(8), 0, 0, 0);
        } else {
            label.setVisibility(View.GONE);
        }
    }

    // ---------------------------------------------------------------- action

    private void onButtonClicked() {
        main.removeCallbacks(hideRunnable);
        main.postDelayed(hideRunnable, prefs().getInt(KEY_VISIBLE_MS, DEF_VISIBLE_MS) + 0L);
        if (!SpeakerTileService.shizukuReady()) {
            Toast.makeText(this, "Start Shizuku and grant permission in Speaker Switch", Toast.LENGTH_LONG).show();
            return;
        }
        final boolean target = !forced();
        if (box != null) box.setAlpha(0.6f);
        new Thread(new Runnable() {
            @Override public void run() {
                String err = null;
                try {
                    AudioRouter.setSpeakerForced(target);
                    getSharedPreferences(SpeakerTileService.PREFS, MODE_PRIVATE).edit()
                            .putBoolean(SpeakerTileService.KEY_FORCED, target)
                            .remove(SpeakerTileService.KEY_ERROR).apply();
                } catch (Throwable t) {
                    err = String.valueOf(t.getMessage());
                    getSharedPreferences(SpeakerTileService.PREFS, MODE_PRIVATE).edit()
                            .putString(SpeakerTileService.KEY_ERROR, err).apply();
                }
                final String e = err;
                main.post(new Runnable() {
                    @Override public void run() {
                        if (box != null) {
                            box.setAlpha(1f);
                            updateLook();
                        }
                        if (e != null) {
                            Toast.makeText(VolumeButtonService.this,
                                    "Switch failed, see Speaker Switch app", Toast.LENGTH_LONG).show();
                        }
                    }
                });
            }
        }).start();
    }
}
