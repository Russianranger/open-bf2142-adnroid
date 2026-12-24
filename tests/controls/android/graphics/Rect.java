package android.graphics;

public class Rect {
    public int left, top, right, bottom;

    public Rect() {}
    public Rect(Rect o) { this(o.left, o.top, o.right, o.bottom); }
    public Rect(int l, int t, int r, int b) { left = l; top = t; right = r; bottom = b; }
    public boolean isEmpty() { return left >= right || top >= bottom; }
    @Override public boolean equals(Object o) {
        return o instanceof Rect && ((Rect) o).left == left && ((Rect) o).top == top && ((Rect) o).right == right
                && ((Rect) o).bottom == bottom;
    }
    @Override public int hashCode() { return left * 31 + top; }
}
