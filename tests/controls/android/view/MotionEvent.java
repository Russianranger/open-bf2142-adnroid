package android.view;

import java.util.HashMap;
import java.util.Map;

public class MotionEvent {
    public static final int ACTION_DOWN = 0, ACTION_UP = 1, ACTION_MOVE = 2, ACTION_CANCEL = 3, ACTION_POINTER_DOWN = 5,
            ACTION_POINTER_UP = 6, ACTION_SCROLL = 8;
    public static final int AXIS_X = 0, AXIS_Y = 1, AXIS_Z = 11, AXIS_RX = 12, AXIS_RY = 13, AXIS_RZ = 14, AXIS_HAT_X = 15,
            AXIS_HAT_Y = 16, AXIS_LTRIGGER = 17, AXIS_RTRIGGER = 18, AXIS_GAS = 22, AXIS_BRAKE = 23;
    public static final int BUTTON_PRIMARY = 1, BUTTON_SECONDARY = 2, TOOL_TYPE_FINGER = 1, TOOL_TYPE_MOUSE = 3;
    private final int action, source;
    private final InputDevice device;
    private final Map<Integer, Float> axes = new HashMap<>();
    private float x, y;

    /** One finger. */
    public MotionEvent(int action, float x, float y) {
        this.action = action;
        this.x = x;
        this.y = y;
        source = InputDevice.SOURCE_TOUCHSCREEN;
        device = null;
    }

    /** A gamepad's axes: axis, value, axis, value ... */
    public MotionEvent(InputDevice device, Map<Integer, Float> axes) {
        action = ACTION_MOVE;
        source = InputDevice.SOURCE_JOYSTICK;
        this.device = device;
        this.axes.putAll(axes);
    }

    public InputDevice getDevice() { return device; }
    public float getAxisValue(int axis) { return axes.getOrDefault(axis, 0f); }
    public int getAction() { return action; }
    public int getActionMasked() { return action; }
    public int getActionIndex() { return 0; }
    public int getPointerId(int i) { return 0; }
    public int getPointerCount() { return 1; }
    public int findPointerIndex(int id) { return 0; }
    public float getX() { return x; }
    public float getY() { return y; }
    public float getX(int i) { return x; }
    public float getY(int i) { return y; }
    public int getToolType(int i) { return TOOL_TYPE_FINGER; }
    public boolean isFromSource(int s) { return (source & s) == s; }
}
