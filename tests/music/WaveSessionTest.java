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
        check("инди".equals(SmartRadioEngine.currentConfig.query), "initial confirmed genre");
        ui.selectWaveGenre("draft-before-start");
        check(ui.selectedWaveGenre().equals("draft-before-start") && SmartRadioEngine.currentConfig.query.equals("инди"), "draft separated from confirmed setting");
        SmartRadioEngine.restoreSettings(0);
        check(SmartRadioEngine.currentConfig.query.equals("инди"), "draft never persisted");
        ui.cancelWaveGenreDraft();
        check(ui.selectedWaveGenre().equals("инди") && !SmartRadioEngine.hasPendingGenre(0), "Cancel discards draft without preparation");

        ui.applyWaveGenre(context, "A");
        WaveQueueManager a = manager("A");
        check(a.preparedOnly && !SmartRadioEngine.isWaveActive && media.playing == null, "Apply while stopped prepares without starting playback");
        a.cb.onTracksFound(tracks("A1")); AndroidUtilities.drain();
        check(!SmartRadioEngine.isWaveActive && media.playing == null && SmartRadioEngine.hasPendingGenre(0), "ready queue does not force playback");
        check(SmartRadioEngine.currentConfig.query.equals("A"), "stopped selection applies immediately");
        ui.click(context);
        check(SmartRadioEngine.isWaveActive && !a.preparedOnly && media.playing.title.equals("A1"), "explicit Play activates prepared queue");
        long aId = SmartRadioEngine.getSessionId(0);
        ui.click(context); check(media.paused && !a.stopped, "pause current wave");
        ui.click(context); check(!media.paused && !a.stopped, "resume current wave");
        check(!SmartRadioEngine.isCurrentSession(0, "A", 1), "active account identity");

        int replacements = media.replacements;
        media.position = 45000;
        ui.selectWaveGenre("B"); ui.selectWaveGenre("C");
        check(!media.paused && media.position == 45000 && media.replacements == replacements, "browsing preserves playback position and queue");
        check(SmartRadioEngine.currentConfig.query.equals("A") && SmartRadioEngine.sCurrentTarget.equals("A"), "draft does not change confirmed or active genre");
        ui.cancelWaveGenreDraft();
        check(ui.selectedWaveGenre().equals("A") && media.reasons.isEmpty() && a.skips == 0, "Cancel has no playback or negative preference signal");
        ui.applyWaveGenre(context, "B");
        WaveQueueManager b = manager("B");
        ui.applyWaveGenre(context, "B");
        check(!b.stopped && SmartRadioEngine.getSessionId(0) == aId, "repeated Apply reuses pending request");
        check(!a.stopped && !media.paused && media.position == 45000 && media.replacements == replacements, "Apply preserves active producer, track and position");
        check(SmartRadioEngine.sCurrentTarget.equals("A") && SmartRadioEngine.currentConfig.query.equals("B"), "confirmed genre differs from active playback genre");
        check(!media.boundary(false) && media.reasons.isEmpty(), "unready transition cannot replace queue or synthesize a skip");
        b.cb.onTracksFound(tracks("B1"));
        ui.applyWaveGenre(context, "C");
        WaveQueueManager c = manager("C");
        b.cb.onMoreTracksAdded(tracks("late B")); b.cb.onError(); AndroidUtilities.drain();
        check(b.stopped && !a.stopped && SmartRadioEngine.isGenrePreparing(0) && media.playing.title.equals("A1"), "late B result cannot mutate replacement C or active A");
        c.cb.onTracksFound(tracks("C1")); AndroidUtilities.drain();
        check(!SmartRadioEngine.isGenrePreparing(0) && media.playing.title.equals("A1") && !a.stopped, "readiness alone never interrupts playback");
        check(media.boundary(true), "natural completion activates ready genre");
        check(a.stopped && !c.preparedOnly && media.playing.title.equals("C1") && SmartRadioEngine.sCurrentTarget.equals("C"), "natural transition promotes manager and queue");
        check(media.reasons.equals(List.of("transition")) && a.skips == 0, "natural transition does not become a skip");
        a.cb.onMoreTracksAdded(tracks("late A")); c.cb.onMoreTracksAdded(tracks("C2")); AndroidUtilities.drain();
        check(media.queue.size() == 2 && media.queue.get(1).title.equals("C2"), "only promoted manager can append tracks");

        media.pauseMessage(media.playing); media.position = 47000;
        ui.applyWaveGenre(context, "D"); WaveQueueManager d = manager("D");
        d.cb.onTracksFound(tracks("D1")); AndroidUtilities.drain();
        check(media.paused && media.position == 47000 && media.playing.title.equals("C1"), "paused track remains paused at its position after Apply and readiness");
        check(media.boundary(false) && media.playing.title.equals("D1"), "explicit skip activates prepared genre");
        check(Collections.frequency(media.reasons, "skip") == 1 && d.skips == 0, "explicit skip belongs to old track, never new manager");
        ui.applyWaveGenre(context, "failure"); WaveQueueManager failure = manager("failure");
        int errors = WaveUi.Toast.errors; replacements = media.replacements; media.position = 60000;
        failure.cb.onError(); AndroidUtilities.drain();
        check(SmartRadioEngine.isWaveActive && failure.stopped && !d.stopped && !SmartRadioEngine.hasPendingGenre(0), "failed preparation preserves active wave");
        check(media.playing.title.equals("D1") && !media.paused && media.position == 60000 && media.replacements == replacements, "failure preserves playback and position");
        check(WaveUi.Toast.errors == errors + 1, "preparation error is visible");
        failure.cb.onError(); AndroidUtilities.drain(); check(WaveUi.Toast.errors == errors + 1, "preparation error delivered once");

        ui.applyWaveGenre(context, "empty"); WaveQueueManager empty = manager("empty");
        empty.cb.onTracksFound(new ArrayList<>()); AndroidUtilities.drain();
        check(empty.stopped && !d.stopped && !SmartRadioEngine.hasPendingGenre(0), "empty recommendation queue cannot replace playback");
        ui.applyWaveGenre(context, "timeout"); WaveQueueManager timeout = manager("timeout");
        new ArrayList<>(AndroidUtilities.delayed.entrySet()).stream().filter(e -> e.getValue() == 60_000L).forEach(e -> e.getKey().run());
        AndroidUtilities.drain();
        check(timeout.stopped && !d.stopped && !SmartRadioEngine.hasPendingGenre(0), "preparation deadline preserves old wave");
        check(AndroidUtilities.delayed.values().stream().noneMatch(ms -> ms == 60_000L), "pending deadline removed");
        SeedSelector.failure = "seed-failure";
        ui.applyWaveGenre(context, "seed-failure"); drainUntil(() -> !SmartRadioEngine.hasPendingGenre(0));
        check(!d.stopped && media.playing.title.equals("D1"), "seed failure preserves playback");

        ui.applyWaveGenre(context, "stopped-result"); WaveQueueManager stopped = manager("stopped-result");
        SmartRadioEngine.stopWaveSession(); stopped.cb.onTracksFound(tracks("stopped")); AndroidUtilities.drain();
        check(stopped.stopped && d.stopped && !SmartRadioEngine.isWaveActive && !SmartRadioEngine.hasPendingGenre(0), "Stop cancels active and staged sessions");
        check(media.playing.title.equals("D1"), "late stopped result cannot start playback");

        SeedSelector.blocked = "blocked-A";
        ui.applyWaveGenre(context, "blocked-A");
        check(SeedSelector.entered.await(2, TimeUnit.SECONDS), "preparation worker entered blocking provider");
        ui.applyWaveGenre(context, "fast-B"); ui.applyWaveGenre(context, "fast-C");
        check(SeedSelector.blockedFlag.get(), "repeated selection cancels old token");
        SeedSelector.release.countDown(); check(SeedSelector.finished.await(2, TimeUnit.SECONDS), "blocked provider released");
        WaveQueueManager fastC = manager("fast-C");
        check(!WaveQueueManager.all.containsKey("blocked-A") && !WaveQueueManager.all.containsKey("fast-B"), "bounded worker retains only latest selection");
        fastC.cb.onTracksFound(tracks("fast C")); AndroidUtilities.drain();
        check(!SmartRadioEngine.isWaveActive && media.playing.title.equals("D1"), "late readiness does not autoplay after Stop");
        ui.startGenreWave(context);
        check(media.playing.title.equals("fast C") && SmartRadioEngine.sCurrentTarget.equals("fast-C"), "explicit Play uses latest prepared selection");

        SmartRadioEngine.currentConfig.mood = "Спокойное"; SmartRadioEngine.currentConfig.moodProgress = .13f;
        SmartRadioEngine.saveSettings(0);
        ui.selectWaveGenre("unconfirmed"); ui.cancelWaveGenreDraft();
        SmartRadioEngine.restoreSettings(1); check(SmartRadioEngine.currentConfig.query.equals("инди"), "other account defaults");
        SmartRadioEngine.prepareGenre(1, "account-1", null, null);
        SmartRadioEngine.restoreSettings(0);
        check(SmartRadioEngine.currentConfig.query.equals("fast-C") && SmartRadioEngine.currentConfig.mood.equals("Спокойное") && SmartRadioEngine.currentConfig.moodProgress == .13f, "only confirmed genre and existing mood persisted");
        SmartRadioEngine.restoreSettings(1); check(SmartRadioEngine.currentConfig.query.equals("account-1"), "account settings isolated");
        SmartRadioEngine.restoreSettings(0);
        ui.applyWaveGenre(context, "account-pending"); WaveQueueManager accountPending = manager("account-pending");
        SmartRadioEngine.restoreSettings(1); accountPending.cb.onTracksFound(tracks("wrong account")); AndroidUtilities.drain();
        check(accountPending.stopped && !SmartRadioEngine.hasPendingGenre(0) && media.playing.title.equals("fast C"), "account switch rejects stale preparation");

        SmartRadioEngine.restoreSettings(0);
        ui.applyWaveGenre(context, "reused-account"); WaveQueueManager reused = manager("reused-account");
        UserConfig.users.put(0, 999L);
        reused.cb.onTracksFound(tracks("old user result")); AndroidUtilities.drain();
        check(reused.stopped && !SmartRadioEngine.hasPendingGenre(0), "account slot reuse releases stale preparation");
        UserConfig.users.remove(0);

        media.playerAvailable = false;
        ui.applyWaveGenre(context, "stopped-retained"); WaveQueueManager retained = manager("stopped-retained");
        retained.cb.onTracksFound(tracks("retained first")); AndroidUtilities.drain();
        check(!SmartRadioEngine.isWaveActive && !media.playerAvailable && SmartRadioEngine.currentConfig.query.equals("stopped-retained"),
                "stopped player with retained message applies settings without autoplay");
        ui.click(context);
        check(media.playerAvailable && media.playing.title.equals("retained first"), "Play after stopped selection uses new genre");

        long beforeModeChange = SmartRadioEngine.getSessionId(0);
        media.position = 50000;
        WaveQueueManager.all.remove("stopped-retained");
        check(SmartRadioEngine.prepareWave(0, "stopped-retained", WaveRecommendationMode.VARIETY,
                ui.genreWaveCallback(context), null, false), "mode-only Apply confirms successfully");
        WaveQueueManager modeQueue = manager("stopped-retained");
        check(modeQueue.recommendationMode == WaveRecommendationMode.VARIETY, "prepared queue receives an immutable mode snapshot");
        check(SmartRadioEngine.getSessionId(0) == beforeModeChange && media.position == 50000
                && !SmartRadioEngine.isCurrentWaveSettings(0), "mode-only Apply preserves the old playing session");
        modeQueue.cb.onTracksFound(tracks("mode first")); AndroidUtilities.drain();
        check(media.playing.title.equals("retained first") && media.position == 50000, "mode readiness does not interrupt playback");
        check(media.boundary(true) && media.playing.title.equals("mode first") && SmartRadioEngine.isCurrentWaveSettings(0),
                "M05.5 activates the new mode at the actual track boundary");
        SmartRadioEngine.prepareWave(0, "stopped-retained", WaveRecommendationMode.VARIETY, null, null, false);
        check(!SmartRadioEngine.hasPendingGenre(0), "repeated Apply of the active mode does not prepare another queue");
        WaveQueueManager.all.remove("stopped-retained");
        SmartRadioEngine.prepareWave(0, "stopped-retained", WaveRecommendationMode.DISCOVERY, ui.genreWaveCallback(context), null, false);
        WaveQueueManager olderMode = manager("stopped-retained");
        WaveQueueManager.all.remove("stopped-retained");
        SmartRadioEngine.prepareWave(0, "stopped-retained", WaveRecommendationMode.MY_WAVE, ui.genreWaveCallback(context), null, false);
        WaveQueueManager newerMode = manager("stopped-retained");
        olderMode.cb.onTracksFound(tracks("stale mode")); olderMode.cb.onError(); AndroidUtilities.drain();
        check(olderMode.stopped && SmartRadioEngine.isGenrePreparing(0) && media.playing.title.equals("mode first"),
                "stale same-genre mode results cannot activate or fail the latest preparation");
        newerMode.cb.onTracksFound(tracks("latest mode")); AndroidUtilities.drain();
        check(media.boundary(true) && media.playing.title.equals("latest mode")
                && SmartRadioEngine.confirmedMode(0) == WaveRecommendationMode.MY_WAVE,
                "latest confirmed mode wins at the next boundary");

        SmartRadioEngine.generateWaveByArtist("artist", 0, null); manager("artist");
        check(SmartRadioEngine.isCurrentSession(1, "artist", 0), "artist mode preserved");
        SmartRadioEngine.generateWaveByAlbum("artist", "album", tracks("album"), 0, null); manager("album");
        check(SmartRadioEngine.isCurrentSession(2, "artist - album", 0), "album mode preserved");
        SmartRadioEngine.generateWaveByPlaylist(tracks("playlist"), 0, null); manager("playlist");
        check(SmartRadioEngine.isCurrentSession(3, "playlist", 0), "playlist mode preserved");
        media.playing = null; media.playerAvailable = false;
        SmartRadioEngine.currentConfig.query = "loading-first";
        SmartRadioEngine.generateWaveFromSettings(0, ui.genreWaveCallback(context)); WaveQueueManager loading = manager("loading-first");
        ui.applyWaveGenre(context, "loading-confirmed"); WaveQueueManager confirmed = manager("loading-confirmed");
        loading.cb.onTracksFound(tracks("stale first")); confirmed.cb.onTracksFound(tracks("confirmed first")); AndroidUtilities.drain();
        check(loading.stopped && !SmartRadioEngine.isWaveActive && media.playing == null, "Apply during initial loading cancels obsolete autoplay");
    }
}
