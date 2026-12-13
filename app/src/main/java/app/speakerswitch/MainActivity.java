package app.speakerswitch;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.service.quicksettings.TileService;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import rikka.shizuku.Shizuku;

public class MainActivity extends Activity {
    private TextView status, detail, error;
    private Button btnPermission, btnToggle, btnShizuku, btnCopy, btnA11y;
    private TextView volStatus;

    private final Shizuku.OnRequestPermissionResultListener permListener =
            new Shizuku.OnRequestPermissionResultListener() {
                @Override public void onRequestPermissionResult(int requestCode, int grantResult) {
                    runOnUiThread(new Runnable() { @Override public void run() { refresh(); } });
                }
            };
    private final Shizuku.OnBinderReceivedListener receivedListener = new Shizuku.OnBinderReceivedListener() {
        @Override public void onBinderReceived() {
            runOnUiThread(new Runnable() { @Override public void run() { refresh(); } });
        }
    };
    private final Shizuku.OnBinderDeadListener deadListener = new Shizuku.OnBinderDeadListener() {
        @Override public void onBinderDead() {
            runOnUiThread(new Runnable() { @Override public void run() { refresh(); } });
        }
    };

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density + 0.5f); }

    private Button pill(String text, int color) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(16);
        b.setTextColor(Color.WHITE);
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(26));
        b.setBackground(g);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(52));
        lp.topMargin = dp(12);
        b.setLayoutParams(lp);
        return b;
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(24), dp(48), dp(24), dp(24));

        TextView title = new TextView(this);
        title.setText("Speaker Switch");
        title.setTextSize(30);
        title.setGravity(Gravity.START);
        root.addView(title);

        status = new TextView(this);
        status.setTextSize(20);
        status.setPadding(0, dp(24), 0, dp(4));
        root.addView(status);

        detail = new TextView(this);
        detail.setTextSize(14);
        detail.setAlpha(0.75f);
        root.addView(detail);

        btnShizuku = pill("Open Shizuku", 0xFF6B7280);
        root.addView(btnShizuku);
        btnPermission = pill("Grant Shizuku permission", 0xFF1B6EF3);
        root.addView(btnPermission);
        btnToggle = pill("Use phone speaker", 0xFF1B6EF3);
        root.addView(btnToggle);

        Button tile = pill("How to add the quick tile", 0xFF6B7280);
        tile.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Toast.makeText(MainActivity.this,
                        "Pull down Quick Settings > pencil/edit icon > drag 'Audio output' into your tiles.",
                        Toast.LENGTH_LONG).show();
            }
        });
        root.addView(tile);


        // ---- Volume button section ----
        TextView volTitle = new TextView(this);
        volTitle.setText("Volume button");
        volTitle.setTextSize(20);
        volTitle.setPadding(0, dp(32), 0, dp(4));
        root.addView(volTitle);

        volStatus = new TextView(this);
        volStatus.setTextSize(14);
        volStatus.setAlpha(0.75f);
        root.addView(volStatus);

        btnA11y = pill("Enable in Accessibility settings", 0xFF1B6EF3);
        btnA11y.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
                Toast.makeText(MainActivity.this, "Find 'Speaker Switch volume button' and turn it on", Toast.LENGTH_LONG).show();
            }
        });
        root.addView(btnA11y);

        Button appInfo = pill("App info (battery & restricted settings)", 0xFF6B7280);
        appInfo.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()));
                startActivity(i);
            }
        });
        root.addView(appInfo);

        final SharedPreferences op = getSharedPreferences(VolumeButtonService.PREFS, Context.MODE_PRIVATE);
        root.addView(seekRow("Height on screen", 0, 90,
                op.getInt(VolumeButtonService.KEY_Y, VolumeButtonService.DEFAULT_Y), VolumeButtonService.KEY_Y));
        root.addView(seekRow("Distance from right edge", 0, 220,
                op.getInt(VolumeButtonService.KEY_X, VolumeButtonService.DEFAULT_X), VolumeButtonService.KEY_X));


        root.addView(switchRow("Show text label next to the icon", VolumeButtonService.KEY_LABEL, VolumeButtonService.DEF_LABEL));
        root.addView(switchRow("Glass look (HyperOS style approximation)", VolumeButtonService.KEY_GLASS, VolumeButtonService.DEF_GLASS));
        root.addView(switchRow("Blur behind the button (experimental)", VolumeButtonService.KEY_BLUR, VolumeButtonService.DEF_BLUR));
        root.addView(switchRow("Only show when headphones are connected", VolumeButtonService.KEY_ONLY_EXTERNAL, VolumeButtonService.DEF_ONLY_EXTERNAL));

        Button preview = pill("Preview button", 0xFF6B7280);
        preview.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                VolumeButtonService svc = VolumeButtonService.instance;
                if (svc == null) {
                    Toast.makeText(MainActivity.this, "Enable the accessibility service first", Toast.LENGTH_SHORT).show();
                } else svc.preview();
            }
        });
        root.addView(preview);

        btnCopy = pill("Copy error", 0xFFE5484D);
        btnCopy.setVisibility(View.GONE);
        btnCopy.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                String e = sp().getString(SpeakerTileService.KEY_ERROR, "");
                ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                cm.setPrimaryClip(ClipData.newPlainText("Speaker Switch error", e));
                Toast.makeText(MainActivity.this, "Error copied", Toast.LENGTH_SHORT).show();
            }
        });
        root.addView(btnCopy);

        error = new TextView(this);
        error.setTextIsSelectable(true);
        error.setTextSize(13);
        error.setTextColor(0xFFE5484D);
        error.setPadding(0, dp(20), 0, 0);
        root.addView(error);

        ScrollView sv = new ScrollView(this);
        sv.addView(root);
        setContentView(sv);

        btnShizuku.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Intent i = getPackageManager().getLaunchIntentForPackage("moe.shizuku.privileged.api");
                if (i == null) {
                    i = new Intent(Intent.ACTION_VIEW, Uri.parse("https://shizuku.rikka.app/download/"));
                }
                startActivity(i);
            }
        });
        btnPermission.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                try {
                    if (Shizuku.shouldShowRequestPermissionRationale()) {
                        Toast.makeText(MainActivity.this,
                                "Permission was denied permanently. Allow it in the Shizuku app > Authorized apps.",
                                Toast.LENGTH_LONG).show();
                    } else {
                        Shizuku.requestPermission(1);
                    }
                } catch (Throwable t) {
                    Toast.makeText(MainActivity.this, "Shizuku isn't running", Toast.LENGTH_SHORT).show();
                }
            }
        });
        btnToggle.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { toggle(); }
        });

        Shizuku.addBinderReceivedListenerSticky(receivedListener);
        Shizuku.addBinderDeadListener(deadListener);
        Shizuku.addRequestPermissionResultListener(permListener);
    }

    @Override protected void onResume() { super.onResume(); refresh(); syncActualState(); }

    @Override
    protected void onDestroy() {
        Shizuku.removeBinderReceivedListener(receivedListener);
        Shizuku.removeBinderDeadListener(deadListener);
        Shizuku.removeRequestPermissionResultListener(permListener);
        super.onDestroy();
    }


    private View switchRow(String label, final String key, boolean def) {
        Switch sw = new Switch(this);
        sw.setText(label);
        sw.setTextSize(15);
        sw.setPadding(0, dp(14), 0, 0);
        sw.setChecked(getSharedPreferences(VolumeButtonService.PREFS, Context.MODE_PRIVATE).getBoolean(key, def));
        sw.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton b, boolean checked) {
                getSharedPreferences(VolumeButtonService.PREFS, Context.MODE_PRIVATE).edit().putBoolean(key, checked).apply();
                VolumeButtonService svc = VolumeButtonService.instance;
                if (svc != null) svc.preview();
            }
        });
        return sw;
    }

    private View seekRow(String label, int min, int max, int value, final String key) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(0, dp(14), 0, 0);
        final TextView t = new TextView(this);
        t.setTextSize(14);
        t.setText(label + ": " + value);
        row.addView(t);
        SeekBar sb = new SeekBar(this);
        sb.setMax(max - min);
        sb.setProgress(value - min);
        final int mn = min;
        final String lbl = label;
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                t.setText(lbl + ": " + (p + mn));
                getSharedPreferences(VolumeButtonService.PREFS, Context.MODE_PRIVATE).edit().putInt(key, p + mn).apply();
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {
                VolumeButtonService svc = VolumeButtonService.instance;
                if (svc != null) svc.preview();
            }
        });
        row.addView(sb);
        return row;
    }

    private boolean a11yEnabled() {
        String e = Settings.Secure.getString(getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        return e != null && e.contains(getPackageName()) && e.contains("VolumeButtonService");
    }

    private SharedPreferences sp() { return getSharedPreferences(SpeakerTileService.PREFS, Context.MODE_PRIVATE); }

    private void syncActualState() {
        if (!SpeakerTileService.shizukuReady()) return;
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    boolean f = AudioRouter.isSpeakerForced();
                    sp().edit().putBoolean(SpeakerTileService.KEY_FORCED, f).apply();
                    runOnUiThread(new Runnable() { @Override public void run() { refresh(); } });
                } catch (Throwable ignored) {}
            }
        }).start();
    }

    private void toggle() {
        final boolean target = !sp().getBoolean(SpeakerTileService.KEY_FORCED, false);
        btnToggle.setEnabled(false);
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    AudioRouter.setSpeakerForced(target);
                    sp().edit().putBoolean(SpeakerTileService.KEY_FORCED, target)
                            .remove(SpeakerTileService.KEY_ERROR).apply();
                } catch (Throwable t) {
                    sp().edit().putString(SpeakerTileService.KEY_ERROR, t.getClass().getSimpleName() + ": " + t.getMessage()).apply();
                }
                runOnUiThread(new Runnable() { @Override public void run() {
                    btnToggle.setEnabled(true);
                    refresh();
                    try { TileService.requestListeningState(MainActivity.this,
                            new android.content.ComponentName(MainActivity.this, SpeakerTileService.class)); } catch (Throwable ignored) {}
                } });
            }
        }).start();
    }

    private void refresh() {
        boolean running;
        try { running = Shizuku.pingBinder(); } catch (Throwable t) { running = false; }
        boolean granted = SpeakerTileService.shizukuReady();
        boolean forced = sp().getBoolean(SpeakerTileService.KEY_FORCED, false);

        btnPermission.setVisibility(running && !granted ? View.VISIBLE : View.GONE);
        btnToggle.setVisibility(granted ? View.VISIBLE : View.GONE);
        btnShizuku.setVisibility(running ? View.GONE : View.VISIBLE);

        if (!running) {
            status.setText("Shizuku is not running");
            detail.setText("Install Shizuku and start it (Developer options > Wireless debugging, then 'Start via Wireless debugging' inside the Shizuku app). It has to be started again after every reboot.");
        } else if (!granted) {
            status.setText("Permission needed");
            detail.setText("Shizuku is running. Grant this app access so it can change the audio routing.");
        } else if (forced) {
            status.setText("Output: phone speaker");
            detail.setText("Media is forced to the phone speaker, even with Bluetooth or wired audio connected.");
            btnToggle.setText("Back to automatic (Bluetooth / wired)");
        } else {
            status.setText("Output: automatic");
            detail.setText("Media follows the connected Bluetooth or wired device.");
            btnToggle.setText("Use phone speaker");
        }
        boolean a11y = a11yEnabled();
        String base = a11y
                ? "Enabled. A small button appears next to the volume panel when headphones are connected."
                : "Off. If the switch is greyed out, open App info > three-dot menu > Allow restricted settings first.";
        String diag = getSharedPreferences(VolumeButtonService.PREFS, Context.MODE_PRIVATE)
                .getString(VolumeButtonService.KEY_DIAG, "no volume events seen yet");
        volStatus.setText(base + "\nService: " + (VolumeButtonService.instance != null ? "running" : "not running")
                + "\nLast event: " + diag);
        btnA11y.setVisibility(a11y ? View.GONE : View.VISIBLE);
        String e = sp().getString(SpeakerTileService.KEY_ERROR, null);
        error.setText(e == null ? "" : "Last error: " + e);
        btnCopy.setVisibility(e == null ? View.GONE : View.VISIBLE);
    }
}
