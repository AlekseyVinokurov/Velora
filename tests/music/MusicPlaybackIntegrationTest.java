package soundgram.music;

import org.telegram.messenger.*;
import android.os.SystemClock;
import soundgram.music.wave.*;

/** Real engine + tracker + extracted MediaController adapter, with deterministic player/queue doubles. */
public class MusicPlaybackIntegrationTest {
    static int checks;
    static void check(boolean ok, String why) { checks++; if (!ok) throw new AssertionError(why); }
    static WaveQueueManager wave(String name) throws Exception {
        SmartRadioEngine.generateWaveByArtist(name, 0, null);
        long end = System.nanoTime() + 2_000_000_000L;
        while (!WaveQueueManager.all.containsKey(name)) {
            if (System.nanoTime() > end) throw new AssertionError("wave timeout");
            Thread.sleep(2);
        }
        return WaveQueueManager.all.get(name);
    }
    static void play(HistoryMediaHarness h, int seconds) {
        h.audioPlayer.position = 0;
        h.sampleMusicHistory();
        for (int i = 1; i <= seconds; i++) {
            SystemClock.elapsed += 1000;
            h.audioPlayer.position = i * 1000L;
            h.sampleMusicHistory();
        }
    }
    public static void main(String[] args) throws Exception {
        try { run(); } finally { SmartRadioEngine.stopWaveSession(); }
        System.out.println("Media history integration checks passed: " + checks);
    }
    static void run() throws Exception {
        HistoryMediaHarness h = new HistoryMediaHarness();
        WaveQueueManager a = wave("adapter-A");
        long aId = SmartRadioEngine.getSessionId(0);
        h.playingMessageObject = new MessageObject("first");
        h.selectMusicHistory(h.playingMessageObject);
        check(WaveHistoryDao.rows.isEmpty(), "selection has no playback facts");
        play(h, 10);
        h.finishMusicHistory("natural");
        h.finishMusicHistory("natural");
        check(a.completed == 1 && a.skips == 0, "one real completion feedback, no skip");
        check(WaveHistoryDao.rows.isEmpty(), "SQLite writes dispatched off player thread");
        Utilities.globalQueue.drain();
        check(WaveHistoryDao.rows.stream().filter(s -> s.event.equals("completed")).count() == 1, "one durable completed fact");

        h.playingMessageObject = new MessageObject("old-A");
        h.selectMusicHistory(h.playingMessageObject);
        play(h, 10);
        WaveQueueManager b = wave("adapter-B");
        wave("adapter-C");
        WaveQueueManager c = WaveQueueManager.all.get("adapter-C");
        h.finishMusicHistory("natural");
        check(a.completed == 1 && b.completed == 0 && c.completed == 0, "old A completion never reaches B/C");
        SmartRadioEngine.reportSkip(h.playingMessageObject, 1000, aId);
        check(c.skips == 0, "old token skip ignored");
        Utilities.globalQueue.drain();
        check(WaveHistoryDao.rows.stream().anyMatch(s -> s.track.title.equals("old-A") && s.completedAt > 0), "old real listening persists with captured origin");

        h.playingMessageObject = new MessageObject("skip-C");
        h.selectMusicHistory(h.playingMessageObject);
        play(h, 3);
        h.suspendMusicHistory();
        h.audioPlayer.duration = 180_000;
        h.audioPlayer.position = 170_000; // seek: position is not played time
        h.sampleMusicHistory();
        h.finishMusicHistory("skip");
        Utilities.globalQueue.drain();
        MusicPlaybackTracker.Snapshot skip = WaveHistoryDao.rows.get(WaveHistoryDao.rows.size() - 1);
        check(c.skips == 1 && skip.listenedMs == 3000, "skip signal uses real time, not seek position");
        check(skip.track.waveSessionId == SmartRadioEngine.getSessionId(0), "feedback session captured when selected");

        h.playingMessageObject = new MessageObject("pause-resume");
        h.audioPlayer.duration = 10_000;
        h.selectMusicHistory(h.playingMessageObject);
        play(h, 5);
        h.suspendMusicHistory();
        SystemClock.elapsed += 100_000;
        h.selectMusicHistory(h.playingMessageObject);
        h.sampleMusicHistory();
        for (int i = 6; i <= 10; i++) { SystemClock.elapsed += 1000; h.audioPlayer.position = i * 1000; h.sampleMusicHistory(); }
        h.finishMusicHistory("natural");
        Utilities.globalQueue.drain();
        check(WaveHistoryDao.rows.stream().filter(s -> s.track.title.equals("pause-resume") && s.event.equals("started")).count() == 1, "pause/resume/internal restart keeps attempt");
        check(c.completed == 1, "resume leads to exactly one completion");

        h.playingMessageObject = new MessageObject("buffering");
        h.selectMusicHistory(h.playingMessageObject);
        h.audioPlayer.state = 2;
        play(h, 10);
        h.finishMusicHistory("error");
        Utilities.globalQueue.drain();
        check(WaveHistoryDao.rows.stream().noneMatch(s -> s.track.title.equals("buffering")), "playWhenReady while buffering is not listening");
        check(c.skips == 1 && c.completed == 1, "buffering error is neither skip nor completion");
        h.audioPlayer.state = 3;
        h.playingMessageObject = new MessageObject("remote-cast");
        h.selectMusicHistory(h.playingMessageObject);
        HistoryMediaHarness.CastSync.active = true;
        play(h, 10);
        h.finishMusicHistory("natural");
        Utilities.globalQueue.drain();
        check(WaveHistoryDao.rows.stream().noneMatch(s -> s.track.title.equals("remote-cast")), "local muted Cast player cannot invent remote listening");
        HistoryMediaHarness.CastSync.active = false;
        h.playingMessageObject = new MessageObject("other-account");
        h.playingMessageObject.currentAccount = 1;
        h.selectMusicHistory(h.playingMessageObject);
        play(h, 10);
        h.finishMusicHistory("natural");
        check(c.completed == 1 && c.skips == 1, "other account cannot mutate active wave");

        WaveQueueManager route = wave("route-restart");
        long origin = SmartRadioEngine.getSessionId(0);
        h.playingMessageObject = new MessageObject("route-continuity");
        h.selectMusicHistory(h.playingMessageObject);
        play(h, 5);
        h.suspendMusicHistory();
        SmartRadioEngine.stopWaveSession(); // cleanup(false, true) can invalidate the engine on route changes
        h.audioPlayer = new HistoryMediaHarness.VideoPlayer();
        h.audioPlayer.position = 5000;
        h.selectMusicHistory(h.playingMessageObject);
        h.sampleMusicHistory();
        for (int i = 6; i <= 10; i++) { SystemClock.elapsed += 1000; h.audioPlayer.position = i * 1000; h.sampleMusicHistory(); }
        h.finishMusicHistory("natural");
        Utilities.globalQueue.drain();
        check(WaveHistoryDao.rows.stream().filter(s -> s.track.title.equals("route-continuity") && s.event.equals("started")).count() == 1, "internal player recreation does not double start after engine invalidation");
        MusicPlaybackTracker.Snapshot continuity = WaveHistoryDao.rows.get(WaveHistoryDao.rows.size() - 1);
        check(continuity.track.waveSessionId == origin && continuity.listenedMs == 10000 && continuity.completedAt > 0, "continuation retains original source/session and time");
        check(route.completed == 0, "finished old engine receives no late completion feedback");

        WaveQueueManager oldGenre = wave("genre-origin");
        h.audioPlayer = new HistoryMediaHarness.VideoPlayer(); h.audioPlayer.duration = 180_000;
        h.playingMessageObject = new MessageObject("genre-browsing-track"); h.selectMusicHistory(h.playingMessageObject);
        play(h, 3);
        long oldSession = SmartRadioEngine.getSessionId(0);
        SmartRadioEngine.prepareGenre(0, "genre-staged", null, null);
        WaveQueueManager staged = WaveSessionTest.manager("genre-staged");
        staged.cb.onTracksFound(WaveSessionTest.tracks("staged first")); AndroidUtilities.drain();
        check(oldGenre.skips == 0 && oldGenre.completed == 0 && SmartRadioEngine.getSessionId(0) == oldSession,
                "preparing genre does not finish listening or emit negative preference");
        SmartRadioEngine.activatePreparedGenre(0, () -> h.finishMusicHistory("skip"));
        check(oldGenre.skips == 1 && staged.skips == 0 && staged.completed == 0,
                "explicit genre skip is delivered before old session replacement");
        Utilities.globalQueue.drain();
        check(WaveHistoryDao.rows.stream().filter(row -> row.track.title.equals("genre-browsing-track") && row.event.equals("skipped")).count() == 1,
                "explicit boundary writes exactly one old-track skip");
        h.playingMessageObject = new MessageObject("genre-natural-track"); h.audioPlayer = new HistoryMediaHarness.VideoPlayer();
        h.selectMusicHistory(h.playingMessageObject); play(h, 10);
        SmartRadioEngine.prepareGenre(0, "genre-natural", null, null);
        WaveQueueManager natural = WaveSessionTest.manager("genre-natural");
        natural.cb.onTracksFound(WaveSessionTest.tracks("natural first")); AndroidUtilities.drain();
        SmartRadioEngine.activatePreparedGenre(0, () -> h.finishMusicHistory("natural"));
        check(staged.completed == 1 && natural.completed == 0 && natural.skips == 0,
                "natural completion remains attached to old genre");
    }
}
