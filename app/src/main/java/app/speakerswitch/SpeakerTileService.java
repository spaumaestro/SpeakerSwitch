package app.speakerswitch;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;
import rikka.shizuku.Shizuku;

public class SpeakerTileService extends TileService {
    static final String PREFS = "state";
    static final String KEY_FORCED = "forced";
    static final String KEY_ERROR = "error";

    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile boolean busy = false;

    static boolean shizukuReady() {
        try {
            return Shizuku.pingBinder() && !Shizuku.isPreV11()
                    && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable t) {
            return false;
        }
    }

    @Override
    public void onStartListening() {
        render();
        if (shizukuReady()) {
            new Thread(new Runnable() {
                @Override public void run() {
                    try {
                        boolean forced = AudioRouter.isSpeakerForced();
                        getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_FORCED, forced).apply();
                    } catch (Throwable ignored) {}
                    main.post(new Runnable() { @Override public void run() { render(); } });
                }
            }).start();
        }
    }

    @Override
    public void onClick() {
        if (!shizukuReady()) {
            openApp();
            return;
        }
        if (busy) return;
        busy = true;
        final SharedPreferences sp = getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        final boolean target = !sp.getBoolean(KEY_FORCED, false);
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    AudioRouter.setSpeakerForced(target);
                    sp.edit().putBoolean(KEY_FORCED, target).remove(KEY_ERROR).apply();
                } catch (Throwable t) {
                    sp.edit().putString(KEY_ERROR, String.valueOf(t.getMessage())).apply();
                    main.post(new Runnable() { @Override public void run() { openApp(); } });
                }
                busy = false;
                main.post(new Runnable() { @Override public void run() { render(); } });
            }
        }).start();
    }

    private void openApp() {
        Intent i = new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
        } else {
            startActivityAndCollapse(i);
        }
    }

    private void render() {
        Tile t = getQsTile();
        if (t == null) return;
        boolean forced = getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_FORCED, false);
        t.setLabel("Audio output");
        t.setIcon(Icon.createWithResource(this, R.drawable.ic_tile));
        if (!shizukuReady()) {
            t.setState(Tile.STATE_INACTIVE);
            t.setSubtitle("Set up Shizuku");
        } else if (forced) {
            t.setState(Tile.STATE_ACTIVE);
            t.setSubtitle("Phone speaker");
        } else {
            t.setState(Tile.STATE_INACTIVE);
            t.setSubtitle("Automatic");
        }
        t.updateTile();
    }
}
