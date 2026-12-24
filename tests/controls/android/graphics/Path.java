package android.graphics;

public class Path {
    public float x, y;                 // where it starts

    public void rewind() {}
    public void moveTo(float x, float y) { this.x = x; this.y = y; }
    public void lineTo(float x, float y) {}
    public void close() {}
}
