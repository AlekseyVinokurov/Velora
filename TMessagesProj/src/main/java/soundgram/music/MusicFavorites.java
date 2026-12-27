package soundgram.music;

import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.UserConfig;

import java.util.ArrayList;
import java.util.List;

/** Account-local bookmarks. Never persist stream credentials, file paths or Telegram messages. */
public final class MusicFavorites {
    private MusicFavorites() {}

    private static String key(MessageObject message) {
        return new JSONArray().put(message.getMusicAuthor()).put(message.getMusicTitle())
                .put((int) message.getDuration()).toString();
    }

    private static SharedPreferences preferences(int account) {
        return MessagesController.getMainSettings(account);
    }

    private static String namespace(int account) {
        return "music_stars_" + UserConfig.getInstance(account).getClientUserId();
    }

    public static boolean contains(MessageObject message) {
        return message != null && preferences(message.currentAccount)
                .getStringSet(namespace(message.currentAccount), java.util.Collections.emptySet()).contains(key(message));
    }

    public static void toggle(MessageObject message) {
        int account = message.currentAccount;
        if (UserConfig.getInstance(account).getClientUserId() <= 0) return;
        String name = namespace(account);
        java.util.Set<String> stars = new java.util.HashSet<>(preferences(account)
                .getStringSet(name, java.util.Collections.emptySet()));
        String value = key(message);
        if (!stars.remove(value)) stars.add(value);
        preferences(account).edit().putStringSet(name, stars).apply();
    }

    static List<MusicHomeRepository.Item> items(int account) {
        List<MusicHomeRepository.Item> items = new ArrayList<>();
        for (String value : preferences(account).getStringSet(namespace(account), java.util.Collections.emptySet())) {
            try {
                JSONArray data = new JSONArray(value);
                String title = data.getString(1), artist = data.getString(0);
                items.add(new MusicHomeRepository.Item(MusicHomeRepository.Kind.TRACK, title, artist,
                        MessageObject.getArtworkUrl(artist, title, true), "", "", data.getInt(2)));
            } catch (JSONException invalid) {
                FileLog.e("Invalid music bookmark");
            }
        }
        return items;
    }
}
