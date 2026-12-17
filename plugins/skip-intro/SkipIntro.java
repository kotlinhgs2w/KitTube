package example;

import android.app.Activity;
import android.app.AlertDialog;

import cat.kitsune.tube.Host;
import cat.kitsune.tube.Plugin;

/** An example plugin: jumps over the first seconds of every video. */
public final class SkipIntro extends Plugin {

    private static final int[] CHOICES = {5, 10, 15, 30};

    private Host host;
    private String waiting;

    @Override
    public void onLoad(Host host) {
        this.host = host;
    }

    @Override
    public void onVideo(String id, String title) {
        waiting = id;
    }

    @Override
    public void onPlayback(String id, boolean playing, long positionMs) {
        if (!playing || !id.equals(waiting)) return;
        waiting = null;
        long from = host.prefs().getInt("seconds", 10) * 1000L;
        // a video opened somewhere in the middle stays where it is
        if (positionMs >= from) return;
        host.seek(from);
        host.toast("Начало пропущено: " + from / 1000 + " сек");
        host.log("skipped the start of " + id);
    }

    @Override
    public boolean onSettings(Activity activity) {
        String[] names = new String[CHOICES.length];
        int now = 1;
        for (int i = 0; i < CHOICES.length; i++) {
            names[i] = CHOICES[i] + " секунд";
            if (CHOICES[i] == host.prefs().getInt("seconds", 10)) now = i;
        }
        new AlertDialog.Builder(activity)
                .setTitle("Сколько пропускать")
                .setSingleChoiceItems(names, now, (dialog, which) -> {
                    host.prefs().edit().putInt("seconds", CHOICES[which]).apply();
                    dialog.dismiss();
                })
                .show();
        return true;
    }
}
