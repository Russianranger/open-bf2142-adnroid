package io.github.sami16kazah.openbf2142;

import android.content.Context;
import android.view.MotionEvent;

/** Stands in for the app's GameActivity: what the controls send goes to the engine model (ControlsTest.Engine). */
public class GameActivity extends Context {
    interface Sink {
        void key(int code, boolean down);
        void mouse(int buttons, int action, float x, float y, boolean relative);
        void stick(float forward, float right);
        void keyboard();
    }

    static Sink engine;

    static void log(String line) {}
    static void keyDown(int code) { engine.key(code, true); }
    static void keyUp(int code) { engine.key(code, false); }
    static void padStick(float forward, float right) { engine.stick(forward, right); }
    static boolean hudRightClick() { return false; }
    void showKeyboard() { engine.keyboard(); }

    static void mouse(int buttons, int action, float x, float y, boolean relative) {
        engine.mouse(buttons, action, x, y, relative);
    }

    static void placeHudPointer(float x, float y) { engine.mouse(0, MotionEvent.ACTION_MOVE, x, y, false); }
}
