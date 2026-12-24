package android.view;

import android.content.Context;
import android.graphics.Canvas;
import java.util.ArrayList;
import java.util.List;

/** What it posts, the tests run. */
public class View {
    public static final List<Runnable> POSTED = new ArrayList<>();
    private final Context context;
    private int width, height;

    public View(Context c) { context = c; }
    public Context getContext() { return context; }
    public int getWidth() { return width; }
    public int getHeight() { return height; }
    public void size(int w, int h) {
        width = w;
        height = h;
        onSizeChanged(w, h, 0, 0);
    }
    public Canvas draw() {
        Canvas c = new Canvas();
        onDraw(c);
        return c;
    }
    protected void onSizeChanged(int w, int h, int ow, int oh) {}
    protected void onDraw(Canvas c) {}
    protected void onDetachedFromWindow() {}
    public void onWindowFocusChanged(boolean focus) {}
    public boolean onTouchEvent(MotionEvent e) { return false; }
    public void invalidate() {}
    public void postInvalidateOnAnimation() {}
    public void postOnAnimation(Runnable r) { POSTED.add(r); }
    public boolean post(Runnable r) { return POSTED.add(r); }
    public boolean postDelayed(Runnable r, long ms) { return POSTED.add(r); }
    public boolean removeCallbacks(Runnable r) { return POSTED.remove(r); }
    public boolean performHapticFeedback(int kind) { return true; }
    public void setHapticFeedbackEnabled(boolean on) {}
    public void setSystemGestureExclusionRects(List<android.graphics.Rect> r) {}
    public WindowInsets getRootWindowInsets() { return null; }
}
