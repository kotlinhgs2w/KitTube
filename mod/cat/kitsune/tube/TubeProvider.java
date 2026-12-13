/*
 * KitsuTube (GPL-3.0).
 */
package cat.kitsune.tube;

import android.app.Activity;
import android.app.Application;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;

/** Answers nothing: it is only how the mod gets to run at start-up. */
public final class TubeProvider extends ContentProvider {

    @Override
    public boolean onCreate() {
        Context context = getContext();
        sendDownloadsHere(context);
        Application app = (Application) context.getApplicationContext();
        app.registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
            @Override public void onActivityResumed(Activity activity) {
                if (!activity.getClass().getName().startsWith("cat.kitsune.")) Chrome.attach(activity);
            }
            @Override public void onActivityCreated(Activity a, Bundle b) {}
            @Override public void onActivityStarted(Activity a) {}
            @Override public void onActivityPaused(Activity a) {}
            @Override public void onActivityStopped(Activity a) {}
            @Override public void onActivitySaveInstanceState(Activity a, Bundle b) {}
            @Override public void onActivityDestroyed(Activity a) {}
        });
        return true;
    }

    /**
     * Once, on first start: the player's Download button opens KitsuTube's own
     * quality list, through the "external downloader" setting of the base patches.
     */
    private static void sendDownloadsHere(Context context) {
        SharedPreferences own = context.getSharedPreferences("kitsutube", Context.MODE_PRIVATE);
        if (own.getBoolean("seeded", false)) return;
        context.getSharedPreferences("morphe_prefs", Context.MODE_PRIVATE).edit()
                .putString("morphe_download_mode", "EXTERNAL")
                .putString("morphe_external_downloader_name", context.getPackageName())
                .putBoolean("morphe_external_downloader", true)
                .putBoolean("morphe_external_downloader_action_button", true)
                .apply();
        own.edit().putBoolean("seeded", true).apply();
    }

    @Override public Cursor query(Uri u, String[] p, String s, String[] a, String o) { return null; }
    @Override public String getType(Uri u) { return null; }
    @Override public Uri insert(Uri u, ContentValues v) { return null; }
    @Override public int delete(Uri u, String s, String[] a) { return 0; }
    @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
}
