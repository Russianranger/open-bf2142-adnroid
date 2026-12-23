package android.graphics;

public class Paint {
    public static final int ANTI_ALIAS_FLAG = 1;
    public enum Style { FILL, STROKE }
    public enum Align { LEFT, CENTER, RIGHT }
    private float size = 10;

    public Paint() {}
    public Paint(int flags) {}
    public void setStyle(Style s) {}
    public void setTextAlign(Align a) {}
    public void setFakeBoldText(boolean on) {}
    public void setStrokeWidth(float w) {}
    public void setColor(int c) {}
    public void setTextSize(float s) { size = s; }
    public float measureText(String s) { return s.length() * size * 0.6f; }
    public PathEffect setPathEffect(PathEffect p) { return p; }
}
