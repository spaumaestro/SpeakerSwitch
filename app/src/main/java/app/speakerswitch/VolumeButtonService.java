package app.speakerswitch;

import android.accessibilityservice.AccessibilityService;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.database.ContentObserver;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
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
    static final String KEY_Y = "y_percent";            // vertical position, % of screen height
    static final String KEY_X = "x_dp";                 // distance from right edge in dp
    static final String KEY_LABEL = "show_label";       // show text next to the icon
    static final String KEY_GLASS = "glass";            // glass look instead of solid
    static final String KEY_BLUR = "blur";              // experimental background blur
    static final String KEY_ONLY_EXTERNAL = "only_external"; // only when headphones are connected
    static final String KEY_DIAG = "diag";              // last event, for troubleshooting

    static final int DEFAULT_Y = 30;
    static final int DEFAULT_X = 72;
    static final boolean DEF_LABEL = false;
    static final boolean DEF_GLASS = true;
    static final boolean DEF_BLUR = false;
    static final boolean DEF_ONLY_EXTERNAL = true;

    private static final long HIDE_DELAY_MS = 3500;

    static volatile VolumeButtonService instance;

    private final Handler main = new Handler(Looper.getMainLooper());
    private WindowManager wm;
    private LinearLayout box;
    private ImageView icon;
    private TextView label;
    private boolean attached = false;
    private boolean hiding = false;
    private boolean previewing = false;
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

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density + 0.5f); }

    private SharedPreferences prefs() { return getSharedPreferences(PREFS, MODE_PRIVATE); }

    private boolean isDark() {
        return (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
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

    /** Used by the settings screen to preview the button. */
    void preview() {
        main.post(new Runnable() {
            @Override public void run() {
                previewing = true;
                showOrExtend();
                previewing = false;
            }
        });
    }

    private void onVolumeActivity(final String source) {
        main.post(new Runnable() {
            @Override public void run() {
                boolean only = prefs().getBoolean(KEY_ONLY_EXTERNAL, DEF_ONLY_EXTERNAL);
                boolean show = !only || forced() || externalOutputConnected();
                writeDiag(source + " -> " + (show ? "shown" : "hidden (no headphones detected, outputs: " + outputsSummary() + ")"), false);
                if (show) showOrExtend();
            }
        });
    }

    private void showOrExtend() {
        if (!attached) {
            attach();
            if (!attached) return;
            updateLook();
            applyPosition();
            animateIn();
        } else {
            updateLook();
            applyPosition();
            if (hiding) {
                hiding = false;
                box.animate().cancel();
                animateIn();
            }
        }
        main.removeCallbacks(hideRunnable);
        main.postDelayed(hideRunnable, HIDE_DELAY_MS);
    }

    // ---------------------------------------------------------------- window

    private boolean blurWanted() {
        return Build.VERSION.SDK_INT >= 31 && prefs().getBoolean(KEY_BLUR, DEF_BLUR)
                && wm != null && wm.isCrossWindowBlurEnabled();
    }

    private void applyTo(WindowManager.LayoutParams lp) {
        int yPct = prefs().getInt(KEY_Y, DEFAULT_Y);
        int xDp = prefs().getInt(KEY_X, DEFAULT_X);
        lp.y = (int) (getResources().getDisplayMetrics().heightPixels * (yPct / 100f));
        lp.x = dp(xDp);
        int flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN;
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

    private WindowManager.LayoutParams params() {
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                0,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.END;
        applyTo(lp);
        return lp;
    }

    private void applyPosition() {
        if (box == null || !attached) return;
        try {
            WindowManager.LayoutParams lp = (WindowManager.LayoutParams) box.getLayoutParams();
            applyTo(lp);
            wm.updateViewLayout(box, lp);
        } catch (Throwable ignored) {}
    }

    private void attach() {
        box = new LinearLayout(this);
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setGravity(Gravity.CENTER_VERTICAL);

        icon = new ImageView(this);
        icon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        box.addView(icon, new LinearLayout.LayoutParams(dp(24), dp(24)));

        label = new TextView(this);
        label.setTextSize(14);
        label.setPadding(dp(8), 0, 0, 0);
        box.addView(label, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        box.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { onButtonClicked(); }
        });
        try {
            wm.addView(box, params());
            attached = true;
            hiding = false;
        } catch (Throwable t) {
            attached = false;
            box = null;
            writeDiag("overlay failed: " + t, true);
        }
    }

    private void removeNow() {
        if (attached && box != null) {
            try { box.animate().cancel(); } catch (Throwable ignored) {}
            try { wm.removeView(box); } catch (Throwable ignored) {}
        }
        attached = false;
        hiding = false;
        box = null;
        icon = null;
        label = null;
    }

    // ---------------------------------------------------------------- animation
    // Approximates the HyperOS volume bar: it slides in from the right edge with a soft
    // overshoot and fades/scales away again on exit.

    private void animateIn() {
        final View v = box;
        if (v == null) return;
        v.setAlpha(0f);
        v.setTranslationX(dp(40));
        v.setScaleX(0.88f);
        v.setScaleY(0.88f);
        v.animate().cancel();
        v.animate()
                .alpha(1f).translationX(0f).scaleX(1f).scaleY(1f)
                .setDuration(380)
                .setInterpolator(new PathInterpolator(0.2f, 0.9f, 0.25f, 1.08f))
                .start();
    }

    private void hide(boolean animate) {
        if (!attached || box == null) return;
        if (!animate) { removeNow(); return; }
        if (hiding) return;
        hiding = true;
        final View target = box;
        target.animate().cancel();
        target.animate()
                .alpha(0f).translationX(dp(28)).scaleX(0.92f).scaleY(0.92f)
                .setDuration(230)
                .setInterpolator(new PathInterpolator(0.4f, 0f, 1f, 1f))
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
        boolean dark = isDark();
        boolean glass = prefs().getBoolean(KEY_GLASS, DEF_GLASS);
        boolean showLabel = prefs().getBoolean(KEY_LABEL, DEF_LABEL);

        int iconColor;
        if (f) iconColor = 0xFFFFFFFF;
        else iconColor = dark ? 0xFFFFFFFF : 0xFF1C1C1E;

        Drawable bg;
        if (glass) {
            int fill;
            if (f) fill = 0xAA2F7BFF;
            else fill = dark ? 0x40FFFFFF : 0x66FFFFFF;

            GradientDrawable base = new GradientDrawable();
            base.setShape(GradientDrawable.RECTANGLE);
            base.setCornerRadius(dp(40));
            base.setColor(fill);
            base.setStroke(Math.max(1, dp(1)), dark ? 0x55FFFFFF : 0x99FFFFFF);

            // soft specular highlight, brighter at the top-left like a glass edge
            GradientDrawable shine = new GradientDrawable(
                    GradientDrawable.Orientation.TL_BR,
                    new int[]{0x66FFFFFF, 0x00FFFFFF, 0x22FFFFFF});
            shine.setShape(GradientDrawable.RECTANGLE);
            shine.setCornerRadius(dp(40));

            // subtle dark tint under the glass for contrast on bright content
            GradientDrawable under = new GradientDrawable();
            under.setShape(GradientDrawable.RECTANGLE);
            under.setCornerRadius(dp(40));
            under.setColor(dark ? 0x33000000 : 0x14000000);

            bg = new LayerDrawable(new Drawable[]{under, base, shine});
            box.setElevation(0f);
        } else {
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.RECTANGLE);
            g.setCornerRadius(dp(40));
            if (f) g.setColor(0xFF1B6EF3);
            else g.setColor(dark ? 0xEE2B2B2E : 0xF2FFFFFF);
            bg = g;
            box.setElevation(dp(6));
        }
        box.setBackground(bg);

        int hPad = showLabel ? dp(16) : dp(11);
        box.setPadding(hPad, dp(11), hPad, dp(11));

        icon.setImageResource(f ? R.drawable.ic_headset : R.drawable.ic_tile);
        icon.setColorFilter(iconColor);

        if (showLabel) {
            label.setVisibility(View.VISIBLE);
            label.setText(f ? "Headphones" : "Phone speaker"); // what tapping will do
            label.setTextColor(iconColor);
        } else {
            label.setVisibility(View.GONE);
        }
    }

    // ---------------------------------------------------------------- action

    private void onButtonClicked() {
        main.removeCallbacks(hideRunnable);
        main.postDelayed(hideRunnable, HIDE_DELAY_MS);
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
