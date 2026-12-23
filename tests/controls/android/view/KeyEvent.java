package android.view;

public class KeyEvent {
    public static final int ACTION_DOWN = 0, ACTION_UP = 1;
    public static final int KEYCODE_BACK = 4, KEYCODE_0 = 7, KEYCODE_1 = 8, KEYCODE_2 = 9, KEYCODE_3 = 10,
            KEYCODE_4 = 11, KEYCODE_5 = 12, KEYCODE_6 = 13, KEYCODE_7 = 14, KEYCODE_8 = 15, KEYCODE_9 = 16,
            KEYCODE_DPAD_UP = 19, KEYCODE_DPAD_DOWN = 20, KEYCODE_DPAD_LEFT = 21, KEYCODE_DPAD_RIGHT = 22,
            KEYCODE_VOLUME_UP = 24, KEYCODE_A = 29, KEYCODE_B = 30, KEYCODE_C = 31, KEYCODE_D = 32,
            KEYCODE_E = 33, KEYCODE_F = 34, KEYCODE_G = 35, KEYCODE_H = 36, KEYCODE_I = 37, KEYCODE_J = 38,
            KEYCODE_K = 39, KEYCODE_L = 40, KEYCODE_M = 41, KEYCODE_N = 42, KEYCODE_O = 43, KEYCODE_P = 44,
            KEYCODE_Q = 45, KEYCODE_R = 46, KEYCODE_S = 47, KEYCODE_T = 48, KEYCODE_U = 49, KEYCODE_V = 50,
            KEYCODE_W = 51, KEYCODE_X = 52, KEYCODE_Y = 53, KEYCODE_Z = 54, KEYCODE_ALT_LEFT = 57,
            KEYCODE_SHIFT_LEFT = 59, KEYCODE_TAB = 61, KEYCODE_SPACE = 62, KEYCODE_ENTER = 66,
            KEYCODE_GRAVE = 68, KEYCODE_PAGE_UP = 92, KEYCODE_PAGE_DOWN = 93, KEYCODE_BUTTON_A = 96,
            KEYCODE_BUTTON_B = 97, KEYCODE_BUTTON_X = 99, KEYCODE_BUTTON_Y = 100, KEYCODE_BUTTON_L1 = 102,
            KEYCODE_BUTTON_R1 = 103, KEYCODE_BUTTON_L2 = 104, KEYCODE_BUTTON_R2 = 105,
            KEYCODE_BUTTON_THUMBL = 106, KEYCODE_BUTTON_THUMBR = 107, KEYCODE_BUTTON_START = 108,
            KEYCODE_BUTTON_SELECT = 109, KEYCODE_BUTTON_MODE = 110, KEYCODE_ESCAPE = 111,
            KEYCODE_CTRL_LEFT = 113, KEYCODE_CAPS_LOCK = 115, KEYCODE_INSERT = 124, KEYCODE_F1 = 131;
    private final int action, code;
    private final InputDevice device;

    public KeyEvent(InputDevice device, int action, int code) {
        this.device = device;
        this.action = action;
        this.code = code;
    }

    public InputDevice getDevice() { return device; }
    public int getAction() { return action; }
    public int getKeyCode() { return code; }

    /** As Android's: the BUTTON_ codes. */
    public static boolean isGamepadButton(int code) { return code >= 96 && code <= 110 || code >= 188 && code <= 203; }

    /** "W", "F1", "SHIFT_LEFT" ... */
    public static String name(int code) {
        if (code >= KEYCODE_F1 && code < KEYCODE_F1 + 12) return "F" + (code - KEYCODE_F1 + 1);
        try {
            for (java.lang.reflect.Field f : KeyEvent.class.getFields()) {
                if (f.getName().startsWith("KEYCODE_") && f.getInt(null) == code) return f.getName().substring(8);
            }
        } catch (IllegalAccessException ignored) {
        }
        return "key " + code;
    }
}
