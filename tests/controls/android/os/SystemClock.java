package android.os;

/** The tests move the time. */
public class SystemClock {
    public static long now = 100000;

    public static long uptimeMillis() { return now; }
}
