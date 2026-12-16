package soundgram.music;

import java.util.ArrayList;
import org.telegram.messenger.MediaController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.SharedConfig;
import org.telegram.ui.Components.AudioPlayerAlert;

/** Shared adapter from Wave sessions to the existing M04 playlist and playback implementation. */
public final class WavePlayback {
    private WavePlayback() {}

    public static void start(int account, SmartRadioEngine.WaveCallback callback) {
        MediaController media = MediaController.getInstance();
        MessageObject oldTrack = media.getPlayingMessageObject();
        if (oldTrack != null) media.pauseMessage(oldTrack);
        AudioPlayerAlert.currentSource = AudioPlayerAlert.SOURCE_WAVE;
        AudioPlayerAlert.currentSourceLabel = "";
        SharedConfig.shuffleMusic = false;
        SharedConfig.playOrderReversed = false;
        SmartRadioEngine.generateWaveFromSettings(account, callback);
    }

    public static SmartRadioEngine.WaveCallback callback(Runnable updated, Runnable error) {
        MediaController media = MediaController.getInstance();
        return new SmartRadioEngine.WaveCallback() {
            @Override public void onTracksFound(ArrayList<MessageObject> tracks) {
                if (tracks == null || tracks.isEmpty()) { onError(); return; }
                media.setPlaylist(tracks, tracks.get(0), MediaController.WAVE_CONTEXT_ID);
                media.playMessage(tracks.get(0));
                updated.run();
            }
            @Override public void onMoreTracksAdded(ArrayList<MessageObject> tracks) { media.addTracksToPlaylist(tracks); }
            @Override public void onError() { error.run(); updated.run(); }
        };
    }
}
