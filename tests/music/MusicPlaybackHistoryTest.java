package soundgram.music;

import java.util.*;
import soundgram.music.wave.MusicPlaybackTracker;
import soundgram.music.wave.WaveHistoryDao;

/** Production state machine and DAO against real local SQLite through a host API double. */
public class MusicPlaybackHistoryTest {
    static int checks;
    static long elapsed = 1_000, wallBase = System.currentTimeMillis();
    static final WaveHistoryDao dao = WaveHistoryDao.getInstance();
    static final MusicPlaybackTracker tracker = new MusicPlaybackTracker();
    static final List<MusicPlaybackTracker.Snapshot> events = new ArrayList<>();

    static void check(boolean ok, String why) {
        checks++;
        if (!ok) throw new AssertionError(why);
    }
    static long wall() { return wallBase + elapsed; }
    static void choose(String key, long account, String source, long generation) {
        tracker.select(new MusicPlaybackTracker.Track(0, account, key, "hash-" + key,
                "artist", key, source, generation), s -> { events.add(s); dao.recordPlayback(s); }, wall());
    }
    static void sample(long position, long duration, boolean playing, float speed) {
        tracker.sample(position, duration, elapsed, wall(), playing, speed);
    }
    static void play(long from, long to, long duration) {
        sample(from, duration, true, 1);
        for (long p = from + 1_000; p <= to; p += 1_000) {
            elapsed += 1_000;
            sample(p, duration, true, 1);
        }
    }
    static MusicPlaybackTracker.Snapshot last() { return events.get(events.size() - 1); }
    static long count(String event) { return events.stream().filter(s -> s.event.equals(event)).count(); }
    static List<WaveHistoryDao.HistoryEntry> entries(long account, String key) {
        List<WaveHistoryDao.HistoryEntry> found = new ArrayList<>();
        for (WaveHistoryDao.HistoryEntry e : dao.readHistory(account, 1000)) {
            if (e.hash.equals("hash-" + key)) found.add(e);
        }
        return found;
    }
    public static void main(String[] args) {
        try {
            if (args.length != 0 && args[0].equals("restore")) {
                List<WaveHistoryDao.HistoryEntry> durable = entries(101, "durable");
                check(durable.size() == 2, "separate JVM: repeated plays survive");
                check(durable.stream().allMatch(e -> e.completedAt > 0 && e.listenedAt > 0), "separate JVM: facts survive");
                check(durable.stream().anyMatch(e -> e.replayOf != null), "separate JVM: replay relation survives");
                check(entries(101, "skip-early").get(0).skippedAt > 0, "separate JVM: skip survives");
                check(entries(202, "durable").size() == 1 && entries(303, "durable").isEmpty(), "separate JVM: accounts isolated");
                check(!dao.isRecentlyPlayed(101, "legacy-candidate"), "legacy candidates never become listening");
            } else if (args.length != 0 && args[0].equals("fresh")) {
                check(dao.readHistory(101, 10).isEmpty(), "fresh schema");
                choose("fresh", 101, "telegram", 0);
                play(0, 5_000, 10_000);
                tracker.finish("stopped", wall());
                dao.close();
                check(entries(101, "fresh").size() == 1, "fresh schema persists and reopens");
            } else {
                run();
            }
        } finally { dao.close(); }
        System.out.println("Music history checks passed: " + checks + (args.length == 0 ? "" : " (" + args[0] + ")"));
    }

    static void run() {
        check(dao.readHistory(101, 10).isEmpty(), "v1 candidates are not plays");
        choose("found-only", 101, "wave", 1);
        check(events.isEmpty(), "finding/queueing/selecting does not count");
        tracker.finish("error", wall());
        check(events.isEmpty(), "failed before advancing is not a start or skip");

        choose("pause-seek", 101, "wave", 2);
        sample(0, 180_000, false, 1);
        elapsed += 5_000;
        sample(0, 180_000, false, 1);
        check(events.isEmpty(), "buffering is not playback");
        play(0, 10_000, 180_000);
        check(count("started") == 1 && count("listened") == 0, "advancing playback starts once, below listened threshold");
        String attempt = last().attemptId;
        tracker.suspend();
        elapsed += 120_000;
        choose("pause-seek", 101, "wave", 2); // resume/recreate same player/queue
        play(10_000, 20_000, 180_000);
        check(last().listenedMs == 20_000 && last().attemptId.equals(attempt), "pause/restart has no duplicate start or paused time");
        tracker.suspend();
        play(0, 10_000, 180_000); // seek back and replay the same portion
        check(last().listenedMs == 30_000 && last().coveredMs == 20_000, "rewind counts real time, unique coverage once");
        check(count("started") == 1 && count("listened") == 1, "listened threshold once per attempt");
        tracker.suspend();
        play(175_000, 180_000, 180_000);
        tracker.finish("natural", wall());
        check(last().completedAt == 0 && last().listenedAt > 0, "seek to end is not completion");
        int size = events.size();
        tracker.finish("natural", wall());
        check(events.size() == size, "duplicate end callback ignored");
        check(entries(101, "pause-seek").size() == 1, "pause/seek/checkpoints update one durable attempt");

        choose("durable", 101, "wave", 3);
        play(0, 180_000, 180_000);
        tracker.finish("natural", wall());
        check(last().completedAt > 0 && last().coveredMs == 180_000, "full natural end completed");
        check(last().listenedMs == 180_000 && last().listenedAt > 0, "actual listened time recorded");
        check(dao.isRecentlyPlayed(101, "hash-durable"), "real listened track participates in soft repeat filter");
        check(!dao.isRecentlyPlayed(202, "hash-durable"), "soft repeat filter is account-specific");
        String original = last().attemptId;
        choose("durable", 101, "wave", 3);
        play(0, 180_000, 180_000);
        tracker.finish("natural", wall());
        check(!last().attemptId.equals(original), "repeat creates another attempt");
        List<WaveHistoryDao.HistoryEntry> repeated = entries(101, "durable");
        check(repeated.size() == 2 && repeated.get(0).replayOf.equals(original), "repeat retained with replay relation, no hard ban");
        choose("durable", 202, "telegram", 0);
        play(0, 10_000, 180_000);
        tracker.finish("stopped", wall());
        check(entries(202, "durable").get(0).replayOf == null, "other account has independent replay history");
        check(!dao.isRecentlyPlayed(202, "hash-durable"), "start below threshold is not listened");

        choose("skip-early", 101, "wave", 4);
        play(0, 5_000, 180_000);
        tracker.finish("skip", wall());
        check(last().event.equals("skipped") && last().skippedAt > 0 && last().listenedMs < MusicPlaybackTracker.EARLY_SKIP_MS, "manual early skip uses actual elapsed time");
        check(last().listenedAt == 0 && last().completedAt == 0, "skip is not listened/completed");
        check(!dao.isRecentlyPlayed(101, "hash-skip-early"), "early skip does not poison repeat filter");
        choose("skip-late", 101, "wave", 4);
        play(0, 40_000, 180_000);
        tracker.finish("skip", wall());
        check(last().skippedAt > 0 && last().listenedAt > 0 && last().completedAt == 0, "late skip and listened are separate facts");

        choose("source-change", 101, "wave", 5);
        play(0, 10_000, 180_000);
        String old = last().attemptId;
        choose("source-change", 101, "telegram", 0);
        check(last().endReason.equals("replaced") && last().skippedAt == 0, "source replacement is not a user skip");
        play(0, 5_000, 180_000);
        check(!last().attemptId.equals(old) && last().track.source.equals("telegram"), "new source has captured metadata");
        tracker.finish("stopped", wall());
        choose("wave-A", 101, "wave", 6);
        play(0, 5_000, 180_000);
        choose("wave-B", 101, "wave", 7);
        choose("wave-C", 101, "wave", 8);
        play(0, 5_000, 180_000);
        tracker.finish("stopped", wall());
        check(entries(101, "wave-B").isEmpty(), "rapid wave: queued B never became a start");
        check(entries(101, "wave-A").size() == 1 && entries(101, "wave-C").size() == 1, "rapid wave retains only observed A/C plays");

        choose("short", 101, "web", 0);
        play(0, 5_000, 10_000);
        check(last().listenedAt > 0, "short track: 50 percent threshold");
        play(5_000, 10_000, 10_000);
        tracker.finish("crossfade", wall());
        check(last().completedAt > 0, "crossfade with enough coverage completes");
        choose("fast", 101, "telegram", 0);
        sample(0, 10_000, true, 2);
        for (int p = 2_000; p <= 10_000; p += 2_000) { elapsed += 1_000; sample(p, 10_000, true, 2); }
        tracker.finish("natural", wall());
        check(last().listenedMs == 5_000 && last().coveredMs == 10_000 && last().completedAt > 0, "speed: wall time and media coverage separated");
        choose("unknown", 101, "telegram", 0);
        play(0, 30_000, -1);
        tracker.finish("natural", wall());
        check(last().listenedAt > 0 && last().completedAt == 0, "unknown duration: conservative completion");
        choose("stall", 101, "telegram", 0);
        sample(0, 180_000, true, 1);
        elapsed += 60_000;
        sample(60_000, 180_000, true, 1);
        check(entries(101, "stall").isEmpty(), "long sampling gap not invented listening");
        elapsed += 1_000;
        sample(61_000, 180_000, true, 1);
        tracker.finish("error", wall());
        check(last().listenedMs == 1_000 && last().skippedAt == 0 && last().completedAt == 0, "player error is neither skip nor completion");
        choose("coarse-position", 101, "telegram", 0);
        sample(0, 10_000, true, 1);
        for (int i = 1; i <= 20; i++) {
            elapsed += 500;
            sample((i / 2) * 1000, 10_000, true, 1);
        }
        tracker.finish("natural", wall());
        check(last().listenedMs == 10_000 && last().completedAt > 0, "coarse position updates do not lose flat-tick time");
        MusicPlaybackTracker ancient = new MusicPlaybackTracker();
        long oldWall = System.currentTimeMillis() - 3 * 60 * 60 * 1000;
        ancient.select(new MusicPlaybackTracker.Track(0, 101, "old", "hash-old", "artist", "old", "telegram", 0), dao::recordPlayback, oldWall);
        ancient.sample(0, 10_000, 0, oldWall, true, 1);
        ancient.sample(5_000, 10_000, 5_000, oldWall + 5_000, true, 1);
        ancient.sample(10_000, 10_000, 10_000, oldWall + 10_000, true, 1);
        ancient.finish("natural", oldWall + 10_000);
        check(!dao.isRecentlyPlayed(101, "hash-old") && entries(101, "old").get(0).completedAt > 0, "history survives beyond two-hour soft repeat window");
        choose("checkpoint", 101, "telegram", 0);
        play(0, 7_000, 180_000);
        check(entries(101, "checkpoint").get(0).listenedMs >= 5_000, "periodic durable checkpoint without stop");
        tracker.suspend();
        check(entries(101, "checkpoint").get(0).listenedMs == 7_000, "pause flushes remaining observed time");
        tracker.finish("stopped", wall());
        dao.close();
        check(entries(101, "durable").size() == 2 && entries(202, "durable").size() == 1, "reopened DB retains per-account history");
        check(dao.readHistory(101, 1).size() == 1 && dao.readHistory(101, 0).isEmpty(), "bounded history query");
    }
}
