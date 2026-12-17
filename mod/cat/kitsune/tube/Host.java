/*
 * KitsuTube (GPL-3.0). What a plugin may ask of the app.
 */
package cat.kitsune.tube;

import android.content.Context;
import android.content.SharedPreferences;

public interface Host {

    /** The application context. */
    Context context();

    /** This plugin's own settings, kept apart from the mod's and from other plugins'. */
    SharedPreferences prefs();

    void toast(String words);

    /** Written to logcat under the tag KitsuTubePlugin. */
    void log(String words);

    /** The id of the video playing now, or null. */
    String videoId();

    long positionMs();

    void seek(long positionMs);

    void play();

    void pause();
}
