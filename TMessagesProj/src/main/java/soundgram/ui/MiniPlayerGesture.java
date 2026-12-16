package soundgram.ui;

/** One-finger horizontal intent. Vertical intent and cancellation are terminal for this gesture. */
public final class MiniPlayerGesture {
    private float startX, startY;
    private boolean rejected, horizontal;
    public void begin(float x, float y, boolean onControl) {
        startX = x; startY = y; rejected = onControl; horizontal = false;
    }
    public boolean move(float x, float y, float slop) {
        if (rejected) return false;
        float dx = Math.abs(x - startX), dy = Math.abs(y - startY);
        if (!horizontal && dy > slop && dy >= dx) { cancel(); return false; }
        if (!horizontal && dx > slop * 2 && dx > dy * 1.8f) horizontal = true;
        return horizontal;
    }
    /** -1 means previous, +1 means next. Call only on ACTION_UP, never on CANCEL. */
    public int finish(float x, float y, float width, float minimumDistance) {
        float dx = x - startX, dy = Math.abs(y - startY);
        int result = horizontal && !rejected && width > 0 && Math.abs(dx) >= Math.max(minimumDistance, width * .22f)
                && Math.abs(dx) > dy * 1.8f ? dx < 0 ? 1 : -1 : 0;
        cancel();
        return result;
    }
    public boolean isHorizontal() { return horizontal; }
    public void cancel() { rejected = true; horizontal = false; }
}
