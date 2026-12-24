package android.view;

import java.util.Arrays;
import java.util.List;

/** A gamepad with the given axes. */
public class InputDevice {
    public static final int SOURCE_GAMEPAD = 0x401, SOURCE_TOUCHSCREEN = 0x1002, SOURCE_MOUSE = 0x2002,
            SOURCE_JOYSTICK = 0x1000010;
    private final int id;
    private final List<Integer> axes;

    public InputDevice(int id, Integer... axes) { this.id = id; this.axes = Arrays.asList(axes); }
    public int getId() { return id; }
    public String getName() { return "Test pad " + id; }
    public MotionRange getMotionRange(int axis) { return axes.contains(axis) ? new MotionRange() : null; }

    public static class MotionRange { public float getMin() { return -1f; } }
}
