package soundgram.music.lyrics;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Provider timestamps only. Negative times represent untimed content, never estimated timings. */
public final class LyricsDocument {
    public static final int MAX_LINES = 1200;
    public static final long MAX_TIME = 24 * 60 * 60 * 1000L;
    public static final class Word {
        public final String text;
        public final long start, end;
        public Word(String text, long start, long end) { this.text = text; this.start = start; this.end = end; }
    }
    public static final class Line {
        public final String text;
        public final long start, end;
        public final List<Word> words;
        public Line(String text, long start, long end, List<Word> words) {
            this.text = text; this.start = start; this.end = end;
            this.words = Collections.unmodifiableList(new ArrayList<>(words));
        }
        public int wordAt(long position) {
            for (int i = words.size() - 1; i >= 0; i--) {
                Word word = words.get(i);
                if (position >= word.start) return word.end >= 0 && position >= word.end ? -1 : i;
            }
            return -1;
        }
    }
    public final List<Line> lines;
    public final boolean instrumental;
    public final int quality;
    public LyricsDocument(List<Line> lines, boolean instrumental) {
        if (lines.size() > MAX_LINES) throw new IllegalArgumentException("Too many lyrics lines");
        this.lines = Collections.unmodifiableList(new ArrayList<>(lines)); this.instrumental = instrumental;
        int value = 0;
        for (Line line : lines) value = Math.max(value, !line.words.isEmpty() ? 3 : line.start >= 0 ? 2 : 1);
        quality = value;
    }
    public int lineAt(long playbackMs, int offsetMs) {
        if (playbackMs < 0 || quality < 2) return -1;
        long time = playbackMs + offsetMs;
        for (int i = lines.size() - 1; i >= 0; i--) {
            Line line = lines.get(i);
            if (line.start >= 0 && time >= line.start) return line.end >= 0 && time >= line.end ? -1 : i;
        }
        return -1;
    }
    /** Positive offset advances the lyrics; inverse adjustment keeps tap-to-seek aligned. */
    public long seekPosition(int line, int offset, long durationMs) {
        if (line < 0 || line >= lines.size() || lines.get(line).start < 0 || durationMs <= 0) return -1;
        return Math.max(0, Math.min(durationMs, lines.get(line).start - offset));
    }
}
