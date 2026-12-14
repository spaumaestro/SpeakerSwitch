package app.speakerswitch;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/** All customization options for the volume button: look, icons, colors and animation. */
public class ButtonSettingsActivity extends Activity {
    private SharedPreferences p;
    private LinearLayout root;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable previewRunnable = new Runnable() {
        @Override public void run() {
            VolumeButtonService s = VolumeButtonService.instance;
            if (s != null) s.preview();
        }
    };

    private static final int[] SWATCHES = {
            0xFF3382FF, 0xFFFF5139, 0xFF34C759, 0xFFFF9F0A, 0xFFAF52DE,
            0xFFFFFFFF, 0xFF1C1C1E, 0xFF8E8E93
    };

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private void ping() {
        handler.removeCallbacks(previewRunnable);
        handler.postDelayed(previewRunnable, 120);
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        p = getSharedPreferences(VolumeButtonService.PREFS, Context.MODE_PRIVATE);

        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(24), dp(40), dp(24), dp(32));

        TextView title = new TextView(this);
        title.setText("Customize volume button");
        title.setTextSize(26);
        root.addView(title);

        TextView hint = new TextView(this);
        hint.setText("Changes show up live on the button. If nothing appears, enable the accessibility service first.");
        hint.setTextSize(13);
        hint.setAlpha(0.7f);
        hint.setPadding(0, dp(6), 0, 0);
        root.addView(hint);

        root.addView(actionButton("Preview button", 0xFF1B6EF3, new View.OnClickListener() {
            @Override public void onClick(View v) { previewNow(); }
        }));

        // ---- Position
        section("Position");
        seek("Height on screen", 0, 90, 1, "%", VolumeButtonService.KEY_Y, VolumeButtonService.DEFAULT_Y);
        seek("Distance from right edge", 0, 300, 2, " dp", VolumeButtonService.KEY_X, VolumeButtonService.DEFAULT_X);

        // ---- Size & look
        section("Size and look");
        seek("Button size", 32, 72, 1, " dp", VolumeButtonService.KEY_SIZE, VolumeButtonService.DEF_SIZE);
        toggle("Circle instead of pill", VolumeButtonService.KEY_ROUND, VolumeButtonService.DEF_ROUND);
        toggle("Soft glass look (HyperOS 4 style)", VolumeButtonService.KEY_GLASS, VolumeButtonService.DEF_GLASS);
        toggle("Blur behind the button (experimental)", VolumeButtonService.KEY_BLUR, VolumeButtonService.DEF_BLUR);
        toggle("Show text label next to the icon", VolumeButtonService.KEY_LABEL, VolumeButtonService.DEF_LABEL);
        seek("Background opacity", 10, 100, 5, "%", VolumeButtonService.KEY_OPACITY, VolumeButtonService.DEF_OPACITY);

        // ---- Colors
        section("Colors");
        colorRow("Active background (phone speaker mode)", VolumeButtonService.KEY_ACTIVE_FILL);
        colorRow("Active icon color", VolumeButtonService.KEY_ACTIVE_ICON_COLOR);
        colorRow("Inactive background (automatic mode)", VolumeButtonService.KEY_INACTIVE_FILL);
        colorRow("Inactive icon color", VolumeButtonService.KEY_INACTIVE_ICON_COLOR);

        // ---- Icons
        section("Icons");
        iconRow("Icon in automatic mode (Bluetooth / wired)", VolumeButtonService.KEY_ICON_AUTO, VolumeButtonService.DEF_ICON_AUTO);
        iconRow("Icon in phone speaker mode", VolumeButtonService.KEY_ICON_FORCED, VolumeButtonService.DEF_ICON_FORCED);

        // ---- Animation
        section("Animation");
        choice("Style", VolumeButtonService.KEY_ANIM_STYLE, VolumeButtonService.DEF_ANIM_STYLE,
                "Slide in from the screen edge", "Fade and scale", "None");
        choice("Motion", VolumeButtonService.KEY_ANIM_INTERP, VolumeButtonService.DEF_ANIM_INTERP,
                "Smooth", "Bouncy");
        seek("Appear duration", 100, 1000, 50, " ms", VolumeButtonService.KEY_IN_MS, VolumeButtonService.DEF_IN_MS);
        seek("Time visible", 500, 6000, 100, " ms", VolumeButtonService.KEY_VISIBLE_MS, VolumeButtonService.DEF_VISIBLE_MS);
        seek("Disappear duration", 100, 1000, 50, " ms", VolumeButtonService.KEY_OUT_MS, VolumeButtonService.DEF_OUT_MS);
        toggle("Slide from the very edge of the screen", VolumeButtonService.KEY_FROM_EDGE, VolumeButtonService.DEF_FROM_EDGE);
        seek("Slide distance (when not from the edge)", 0, 300, 5, " dp", VolumeButtonService.KEY_SLIDE_DP, VolumeButtonService.DEF_SLIDE_DP);

        // ---- Behaviour
        section("Behaviour");
        toggle("Only show when headphones are connected", VolumeButtonService.KEY_ONLY_EXTERNAL, VolumeButtonService.DEF_ONLY_EXTERNAL);

        root.addView(actionButton("Preview button", 0xFF1B6EF3, new View.OnClickListener() {
            @Override public void onClick(View v) { previewNow(); }
        }));
        root.addView(actionButton("Reset everything to defaults", 0xFF6B7280, new View.OnClickListener() {
            @Override public void onClick(View v) {
                p.edit().clear().apply();
                Toast.makeText(ButtonSettingsActivity.this, "Reset", Toast.LENGTH_SHORT).show();
                recreate();
                ping();
            }
        }));

        ScrollView sv = new ScrollView(this);
        sv.addView(root);
        setContentView(sv);
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacks(previewRunnable);
        super.onDestroy();
    }

    private void previewNow() {
        VolumeButtonService s = VolumeButtonService.instance;
        if (s == null) {
            Toast.makeText(this, "Enable the accessibility service first", Toast.LENGTH_SHORT).show();
        } else {
            s.preview();
        }
    }

    // ------------------------------------------------------------------ UI helpers

    private Button actionButton(String text, int color, View.OnClickListener l) {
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
        lp.topMargin = dp(14);
        b.setLayoutParams(lp);
        b.setOnClickListener(l);
        return b;
    }

    private void section(String name) {
        TextView t = new TextView(this);
        t.setText(name);
        t.setTextSize(19);
        t.setPadding(0, dp(30), 0, dp(2));
        root.addView(t);
    }

    private void seek(final String label, final int min, int max, final int step, final String unit,
                      final String key, int def) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(0, dp(14), 0, 0);
        int value = p.getInt(key, def);
        final TextView t = new TextView(this);
        t.setTextSize(14);
        t.setText(label + ": " + value + unit);
        row.addView(t);
        SeekBar sb = new SeekBar(this);
        sb.setMax((max - min) / step);
        sb.setProgress((value - min) / step);
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int progress, boolean fromUser) {
                int v = min + progress * step;
                t.setText(label + ": " + v + unit);
                if (fromUser) {
                    p.edit().putInt(key, v).apply();
                    ping();
                }
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {}
        });
        row.addView(sb);
        root.addView(row);
    }

    private void toggle(String label, final String key, boolean def) {
        Switch sw = new Switch(this);
        sw.setText(label);
        sw.setTextSize(15);
        sw.setPadding(0, dp(14), 0, 0);
        sw.setChecked(p.getBoolean(key, def));
        sw.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton b, boolean checked) {
                p.edit().putBoolean(key, checked).apply();
                ping();
            }
        });
        root.addView(sw);
    }

    private void choice(String label, final String key, int def, String... options) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextSize(14);
        t.setPadding(0, dp(16), 0, 0);
        root.addView(t);
        RadioGroup g = new RadioGroup(this);
        g.setOrientation(RadioGroup.VERTICAL);
        int cur = p.getInt(key, def);
        for (int i = 0; i < options.length; i++) {
            RadioButton rb = new RadioButton(this);
            rb.setId(1000 + i);
            rb.setText(options[i]);
            rb.setTextSize(15);
            g.addView(rb);
            if (i == cur) rb.setChecked(true);
        }
        g.setOnCheckedChangeListener(new RadioGroup.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(RadioGroup group, int checkedId) {
                p.edit().putInt(key, checkedId - 1000).apply();
                ping();
            }
        });
        root.addView(g);
    }

    private GradientDrawable circle(int color, boolean selected) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(color);
        boolean dark = VolumeButtonService.isDark(this);
        g.setStroke(dp(selected ? 3 : 1), selected ? (dark ? 0xFFFFFFFF : 0xFF000000) : 0x66808080);
        return g;
    }

    private void colorRow(String label, final String key) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextSize(14);
        t.setPadding(0, dp(16), 0, dp(6));
        root.addView(t);

        final List<View> views = new ArrayList<>();
        final List<Integer> values = new ArrayList<>();   // -1 marks the "default" chip
        final EditText hex = new EditText(this);

        LinearLayout strip = new LinearLayout(this);
        strip.setOrientation(LinearLayout.HORIZONTAL);
        strip.setGravity(Gravity.CENTER_VERTICAL);

        // default chip
        TextView def = new TextView(this);
        def.setText("Default");
        def.setTextSize(13);
        def.setGravity(Gravity.CENTER);
        def.setPadding(dp(12), 0, dp(12), 0);
        strip.addView(def, new LinearLayout.LayoutParams(-2, dp(36)));
        views.add(def);
        values.add(-1);

        for (int i = 0; i < SWATCHES.length; i++) {
            View sw = new View(this);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(36), dp(36));
            lp.leftMargin = dp(10);
            strip.addView(sw, lp);
            views.add(sw);
            values.add(SWATCHES[i]);
        }

        final Runnable refresh = new Runnable() {
            @Override public void run() {
                boolean has = p.contains(key);
                int cur = p.getInt(key, 0) & 0x00FFFFFF;
                for (int i = 0; i < views.size(); i++) {
                    View v = views.get(i);
                    int val = values.get(i);
                    boolean selected = val == -1 ? !has : (has && cur == (val & 0x00FFFFFF));
                    if (val == -1) {
                        GradientDrawable g = new GradientDrawable();
                        g.setCornerRadius(dp(18));
                        g.setColor(0x22808080);
                        g.setStroke(dp(selected ? 3 : 1), selected
                                ? (VolumeButtonService.isDark(ButtonSettingsActivity.this) ? 0xFFFFFFFF : 0xFF000000)
                                : 0x66808080);
                        v.setBackground(g);
                    } else {
                        v.setBackground(circle(val, selected));
                    }
                }
            }
        };
        refresh.run();

        for (int i = 0; i < views.size(); i++) {
            final int val = values.get(i);
            views.get(i).setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (val == -1) {
                        p.edit().remove(key).apply();
                        hex.setText("");
                    } else {
                        p.edit().putInt(key, val).apply();
                        hex.setText(String.format("%06X", val & 0x00FFFFFF));
                    }
                    refresh.run();
                    ping();
                }
            });
        }

        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        hs.addView(strip);
        root.addView(hs);

        hex.setHint("Custom hex: RRGGBB or AARRGGBB");
        hex.setTextSize(14);
        hex.setSingleLine(true);
        hex.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        if (p.contains(key)) {
            int c = p.getInt(key, 0);
            hex.setText(Color.alpha(c) == 255 ? String.format("%06X", c & 0x00FFFFFF) : String.format("%08X", c));
        }
        hex.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable e) {
                String s = e.toString().trim().replace("#", "");
                if (s.length() != 6 && s.length() != 8) return;
                try {
                    long v = Long.parseLong(s, 16);
                    int color = s.length() == 6 ? (int) (0xFF000000L | v) : (int) v;
                    if (!p.contains(key) || p.getInt(key, 0) != color) {
                        p.edit().putInt(key, color).apply();
                        refresh.run();
                        ping();
                    }
                } catch (NumberFormatException ignored) {}
            }
        });
        root.addView(hex);
    }

    private void iconRow(String label, final String key, final int def) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextSize(14);
        t.setPadding(0, dp(16), 0, dp(6));
        root.addView(t);

        final List<ImageView> views = new ArrayList<>();
        LinearLayout strip = new LinearLayout(this);
        strip.setOrientation(LinearLayout.HORIZONTAL);
        final int tint = VolumeButtonService.isDark(this) ? 0xFFFFFFFF : 0xFF222222;

        for (int i = 0; i < VolumeButtonService.ICONS.length; i++) {
            ImageView iv = new ImageView(this);
            iv.setImageResource(VolumeButtonService.ICONS[i]);
            iv.setColorFilter(tint);
            iv.setPadding(dp(11), dp(11), dp(11), dp(11));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(48), dp(48));
            lp.rightMargin = dp(8);
            strip.addView(iv, lp);
            views.add(iv);
        }

        final Runnable refresh = new Runnable() {
            @Override public void run() {
                int cur = p.getInt(key, def);
                for (int i = 0; i < views.size(); i++) {
                    GradientDrawable g = new GradientDrawable();
                    g.setCornerRadius(dp(14));
                    boolean sel = i == cur;
                    g.setColor(sel ? 0x333382FF : 0x14808080);
                    g.setStroke(dp(sel ? 2 : 1), sel ? 0xFF3382FF : 0x33808080);
                    views.get(i).setBackground(g);
                }
            }
        };
        // seed the stored value with the default so the current choice is highlighted
        if (!p.contains(key)) p.edit().putInt(key, def).apply();
        refresh.run();

        for (int i = 0; i < views.size(); i++) {
            final int idx = i;
            views.get(i).setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    p.edit().putInt(key, idx).apply();
                    refresh.run();
                    ping();
                }
            });
        }
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        hs.addView(strip);
        root.addView(hs);
    }
}
