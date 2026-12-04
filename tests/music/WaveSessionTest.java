package soundgram.music;

import android.content.Context;
import java.util.*;
import java.util.concurrent.*;
import org.telegram.messenger.*;
import soundgram.music.wave.*;

/** Tests the production engine with deterministic seed/network/UI scheduling doubles. */
public class WaveSessionTest {
    static int checks;
    static void check(boolean ok, String message) {
        checks++;
        if (!ok) throw new AssertionError(message);
    }
    static ArrayList<MessageObject> tracks(String title) {
        return new ArrayList<>(Arrays.asList(new MessageObject(title)));
    }
    static WaveQueueManager manager(String target) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
        while (!WaveQueueManager.all.containsKey(target)) {
            if (System.nanoTime() > deadline) throw new AssertionError("Manager did not start: " + target);
            Thread.sleep(2);
        }
        return WaveQueueManager.all.get(target);
    }
    static void drainUntil(java.util.function.BooleanSupplier done) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
        while (!done.getAsBoolean()) {
            AndroidUtilities.drain();
            if (System.nanoTime() > deadline) throw new AssertionError("UI result timeout");
            Thread.sleep(2);
        }
    }
    public static void main(String[] args) throws Exception {
        try { run(); } finally {
            SeedSelector.release.countDown();
            SmartRadioEngine.stopWaveSession();
        }
        System.out.println("Wave host checks passed: " + checks);
    }
    static void run() throws Exception {
        Context context = new Context();
        WaveUi ui = new WaveUi();
        MediaController media = MediaController.getInstance();
        SmartRadioEngine.restoreSettings(0);
        check("инди".equals(SmartRadioEngine.currentConfig.query), "initial genre");
        ui.applyWaveGenre(context, "A");
        check(!SmartRadioEngine.isWaveActive, "selection before first start");
        ui.click(context);
        WaveQueueManager a = manager("A");
        check(SmartRadioEngine.isLoading && ui.waveLiveText.text.contains("Переключаем"), "first wave loading");
        ui.click(context);
        check(!a.stopped, "click while loading does not restart");
        a.cb.onTracksFound(tracks("A1"));
        AndroidUtilities.drain();
        check(!SmartRadioEngine.isLoading && !media.paused && media.queue.size() == 1, "first track autoplays");
        ui.click(context);
        check(media.paused && !a.stopped, "pause current wave");
        ui.click(context);
        check(!media.paused && !a.stopped, "resume current wave");
        check(!SmartRadioEngine.isCurrentSession(0, "A", 1), "account identity");

        ui.applyWaveGenre(context, "B");
        WaveQueueManager b = manager("B");
        check(a.stopped && media.paused, "A to B stops producer and pauses old music");
        // Enqueue B's first result before switching, deliver it after C is started.
        b.cb.onTracksFound(tracks("B1"));
        ui.applyWaveGenre(context, "C");
        WaveQueueManager c = manager("C");
        a.cb.onTracksFound(tracks("late A"));
        a.cb.onMoreTracksAdded(tracks("late A append"));
        a.cb.onError();
        AndroidUtilities.drain();
        check(SmartRadioEngine.isLoading && b.stopped && media.queue.get(0).title.equals("A1"), "late A/B cannot mutate C loading/queue");
        c.cb.onTracksFound(tracks("C1"));
        c.cb.onMoreTracksAdded(tracks("C2"));
        AndroidUtilities.drain();
        check(media.queue.size() == 2 && media.queue.get(0).title.equals("C1") && !media.paused, "C replaces A and autoplays");
        a.cb.onMoreTracksAdded(tracks("late A again"));
        AndroidUtilities.drain();
        check(media.queue.size() == 2, "old additions ignored after C plays");

        ui.applyWaveGenre(context, "stop-loading");
        WaveQueueManager stopped = manager("stop-loading");
        SmartRadioEngine.stopWaveSession();
        stopped.cb.onTracksFound(tracks("stopped"));
        stopped.cb.onError();
        AndroidUtilities.drain();
        check(stopped.stopped && !SmartRadioEngine.isWaveActive && !SmartRadioEngine.isLoading, "stop during loading");
        check(media.queue.get(0).title.equals("C1"), "stop rejects pending result");

        // Simulate a network request that ignores thread interruption.
        SeedSelector.blocked = "blocked-A";
        ui.applyWaveGenre(context, "blocked-A");
        ui.click(context);
        check(SeedSelector.entered.await(2, TimeUnit.SECONDS), "old request entered");
        ui.applyWaveGenre(context, "fast-B");
        manager("fast-B");
        ui.applyWaveGenre(context, "fast-C");
        WaveQueueManager fastC = manager("fast-C");
        check(SeedSelector.blockedFlag.get(), "old cancellation token stays cancelled");
        SeedSelector.release.countDown();
        check(SeedSelector.finished.await(2, TimeUnit.SECONDS), "old request finished");
        fastC.cb.onTracksFound(tracks("fast C"));
        AndroidUtilities.drain();
        check(!WaveQueueManager.all.containsKey("blocked-A") && media.playing.title.equals("fast C"), "new sessions progress while old network blocks");

        SmartRadioEngine.currentConfig.mood = "Спокойное";
        SmartRadioEngine.currentConfig.moodProgress = .13f;
        SmartRadioEngine.saveSettings(0);
        SmartRadioEngine.restoreSettings(1);
        check(SmartRadioEngine.currentConfig.query.equals("инди"), "other account defaults");
        SmartRadioEngine.currentConfig.query = "account-1";
        SmartRadioEngine.saveSettings(1);
        SmartRadioEngine.currentConfig = new SmartRadioEngine.WaveConfig();
        SmartRadioEngine.restoreSettings(0);
        check(SmartRadioEngine.currentConfig.query.equals("fast-C") && SmartRadioEngine.currentConfig.mood.equals("Спокойное") && SmartRadioEngine.currentConfig.moodProgress == .13f, "restore saved genre/mood/progress");
        SmartRadioEngine.restoreSettings(1);
        check(SmartRadioEngine.currentConfig.query.equals("account-1"), "account isolation");
        SmartRadioEngine.restoreSettings(0);

        ui.applyWaveGenre(context, "failure");
        WaveQueueManager failure = manager("failure");
        int errors = WaveUi.Toast.errors;
        failure.cb.onError();
        AndroidUtilities.drain();
        check(!SmartRadioEngine.isWaveActive && !SmartRadioEngine.isLoading && failure.stopped, "first track error stops resources");
        check(WaveUi.Toast.errors == errors + 1 && ui.waveLiveText.text.equals("В эфир"), "error shown, no success status");
        failure.cb.onError();
        AndroidUtilities.drain();
        check(WaveUi.Toast.errors == errors + 1, "error delivered once");

        SeedSelector.failure = "seed-failure";
        ui.applyWaveGenre(context, "seed-failure");
        ui.click(context);
        drainUntil(() -> !SmartRadioEngine.isLoading);
        check(!SmartRadioEngine.isWaveActive && WaveUi.Toast.errors == errors + 2, "seed exception handled");
        ui.applyWaveGenre(context, "timeout");
        ui.click(context);
        WaveQueueManager timeout = manager("timeout");
        new ArrayList<>(AndroidUtilities.delayed.entrySet()).stream().filter(e -> e.getValue() == 60_000L).forEach(e -> e.getKey().run());
        AndroidUtilities.drain();
        check(!SmartRadioEngine.isWaveActive && timeout.stopped && WaveUi.Toast.errors == errors + 3, "first track deadline releases session");
        check(AndroidUtilities.delayed.keySet().stream().noneMatch(r -> AndroidUtilities.delayed.get(r) == 60_000L), "deadline removed on stop");

        SmartRadioEngine.generateWaveByArtist("artist", 0, null);
        manager("artist");
        check(SmartRadioEngine.isCurrentSession(1, "artist", 0), "artist mode preserved");
        SmartRadioEngine.generateWaveByAlbum("artist", "album", tracks("album"), 0, null);
        manager("album");
        check(SmartRadioEngine.isCurrentSession(2, "artist - album", 0), "album mode preserved");
        SmartRadioEngine.generateWaveByPlaylist(tracks("playlist"), 0, null);
        manager("playlist");
        check(SmartRadioEngine.isCurrentSession(3, "playlist", 0), "playlist mode preserved");
    }
}
