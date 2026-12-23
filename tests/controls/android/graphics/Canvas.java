package android.graphics;

import java.util.ArrayList;
import java.util.List;

/** Remembers the texts and paths drawn on it. */
public class Canvas {
    public final List<String> texts = new ArrayList<>();
    public final List<Path> paths = new ArrayList<>();

    public void drawCircle(float x, float y, float r, Paint p) {}
    public void drawArc(RectF r, float a, float b, boolean c, Paint p) {}
    public void drawLine(float a, float b, float c, float d, Paint p) {}
    public void drawRect(float a, float b, float c, float d, Paint p) {}
    public void drawRect(RectF r, Paint p) {}
    public void drawRoundRect(RectF r, float a, float b, Paint p) {}
    public void drawPath(Path path, Paint p) { paths.add(path); }
    public void drawText(String s, float x, float y, Paint p) { texts.add(s); }
    public int save() { return 0; }
    public void restore() {}
    public boolean clipRect(RectF r) { return true; }
    public boolean clipRect(float a, float b, float c, float d) { return true; }
}
