package soundgram.ui;

/** Lock one axis until release. Cancellation cannot become a skip or expansion. */
public final class MiniPlayerGesture {
    private float startX, startY;
    private boolean rejected, horizontal, vertical;
    public void begin(float x, float y, boolean onControl) {
        startX = x; startY = y; rejected = onControl; horizontal = vertical = false;
    }
    public boolean move(float x, float y, float slop) {
        if (rejected) return false;
        float dx = Math.abs(x - startX), dy = Math.abs(y - startY);
        if (!horizontal && dy > slop && dy >= dx) vertical = true;
        if (vertical) return true;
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
    public float horizontalOffset(float x) { return horizontal ? x - startX : 0; }
    public float verticalOffset(float y) { return vertical ? y - startY : 0; }
    public boolean expands(float x, float y, float threshold) {
        return vertical && !rejected && startY - y >= threshold && startY - y > Math.abs(x - startX) * 1.5f;
    }
    public boolean isHorizontal() { return horizontal; }
    public void cancel() { rejected = true; horizontal = vertical = false; }
}
