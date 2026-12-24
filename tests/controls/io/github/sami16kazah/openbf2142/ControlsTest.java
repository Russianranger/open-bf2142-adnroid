package io.github.sami16kazah.openbf2142;

import static android.view.KeyEvent.*;
import static android.view.MotionEvent.*;

import android.content.Context;
import android.graphics.Canvas;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.View;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/**
 * Drives the app's real control classes (FpsPad, PadMap, TouchLayout, TouchSettings) with a gamepad and a finger
 * against a small model of the engine: which keys it reads and how (Viewer.cpp, main.cpp), and the words it
 * publishes (publishAndroidState). Needs only a JDK: tools/test_controls.sh.
 */
public final class ControlsTest {
    private static final float W = 2340, H = 1080;
    private static final InputDevice PAD = new InputDevice(7, AXIS_X, AXIS_Y, AXIS_Z, AXIS_RZ, AXIS_LTRIGGER, AXIS_RTRIGGER,
            AXIS_HAT_X, AXIS_HAT_Y);
    private static final int SEL = KEYCODE_BUTTON_SELECT, A = KEYCODE_BUTTON_A, B = KEYCODE_BUTTON_B, X = KEYCODE_BUTTON_X,
            Y = KEYCODE_BUTTON_Y, LB = KEYCODE_BUTTON_L1, RB = KEYCODE_BUTTON_R1, L3 = KEYCODE_BUTTON_THUMBL,
            R3 = KEYCODE_BUTTON_THUMBR, START = KEYCODE_BUTTON_START;
    private static final int[] BUTTONS = {A, B, X, Y, LB, RB, L3, R3, START, SEL};

    private enum Seat { FOOT, TANK, BUGGY, PILOT, AIR_GUNNER }

    /** The engine, as far as the controls can tell. */
    private static final class Engine implements GameActivity.Sink {
        final TreeSet<Integer> keys = new TreeSet<>(), were = new TreeSet<>();
        final TreeSet<String> used = new TreeSet<>();
        final Map<String, Integer> times = new HashMap<>();
        int buttons, buttonsWere;
        float forward, right, viewX, viewY, pointerX = -1, pointerY = -1;
        int wheel, shots, clicks, rightClicks, jumps, keyboards, nextWeapon, reloads, entries;
        boolean alive = true, manDown, menu, spawnScreen, bigMap, commander, commanderScreen, question, zoomed, leader = true, ended;
        Boolean answer;
        Seat seat = Seat.FOOT;
        int seatNumber, seatsTaken, slot = 3, rounds = 30, reloadFrames, frames;
        boolean roseWas;

        @Override public void key(int code, boolean down) {
            if (down) {
                keys.add(code);
                used.add(KeyEvent.name(code));
                if (code == KEYCODE_ESCAPE) {                    // an event, not sampled (onEscape)
                    if (spawnScreen && alive) spawnScreen = false;
                    else menu = !menu;
                }
            } else {
                keys.remove(code);
            }
        }

        @Override public void mouse(int b, int action, float x, float y, boolean relative) {
            if (action == ACTION_MOVE && relative) {
                viewX += x;
                viewY += y;
            } else if (action == ACTION_MOVE) {
                pointerX = x;
                pointerY = y;
            } else if (action == ACTION_SCROLL) {
                wheel += Math.round(y);
            } else {
                buttons = b;
                if (action == MotionEvent.ACTION_DOWN) used.add((b & BUTTON_SECONDARY) != 0 ? "RIGHT MOUSE" : "LEFT MOUSE");
            }
        }

        @Override public void stick(float f, float r) { forward = f; right = r; }
        @Override public void keyboard() { keyboards++; }

        boolean down(int code) { return keys.contains(code); }
        private boolean pressed(int code) { return down(code) && !were.contains(code); }
        boolean rose() { return !menu && alive && (down(KEYCODE_Q) || down(KEYCODE_T)); }
        /** A screen that frees the mouse. The big map and the scoreboard do not. */
        boolean pointer() { return rose() || spawnScreen || !alive || commanderScreen || ended; }
        int heldMs(String key) { return times.getOrDefault(key, 0) * 16 * every; }

        /** One frame: the keys are sampled, so what goes down and up between two frames is lost. */
        void frame() {
            frames++;
            for (int k : keys) times.merge(KeyEvent.name(k), 1, Integer::sum);
            if ((buttons & BUTTON_PRIMARY) != 0) times.merge("LEFT MOUSE", 1, Integer::sum);
            boolean left = (buttons & ~buttonsWere & BUTTON_PRIMARY) != 0, rightDown = (buttons & ~buttonsWere & BUTTON_SECONDARY) != 0;
            if (menu) {
                if (left) clicks++;
            } else {
                if (pressed(KEYCODE_M) && alive) bigMap = !bigMap;
                if (pressed(KEYCODE_ENTER)) { spawnScreen = !spawnScreen; bigMap = false; }
                if (pressed(KEYCODE_CAPS_LOCK)) commanderScreen = !commanderScreen && commander;
                if (question && pressed(KEYCODE_PAGE_UP)) { answer = true; question = false; }
                if (question && pressed(KEYCODE_PAGE_DOWN)) { answer = false; question = false; }
                if (pressed(KEYCODE_SPACE)) jumps++;
                if (pressed(KEYCODE_F)) nextWeapon++;
                if (pressed(KEYCODE_R) && seat == Seat.FOOT && rounds < 30) { reloads++; reloadFrames = 60 / every; zoomed = false; }
                for (int s = 1; s <= 6; s++) if (pressed(KEYCODE_0 + s)) slot = s;
                for (int s = 0; s < 8; s++) if (seat != Seat.FOOT && pressed(KEYCODE_F1 + s)) seatNumber = s;
                if (left && pointer()) clicks++;
                if (left && !pointer() && reloadFrames == 0) shots++;
                if (rightDown && pointer()) rightClicks++;
                if (rightDown && !pointer() && seat == Seat.FOOT && reloadFrames == 0) zoomed = !zoomed;
                if (roseWas && !rose()) entries++;                 // Q / T went up: the entry under the pointer
                roseWas = rose();
            }
            if (reloadFrames > 0 && --reloadFrames == 0) rounds = 30;
            buttonsWere = buttons;
            were.clear();
            were.addAll(keys);
        }

        /** publishAndroidState and bf2142AndroidPlayerStates. */
        int[] words() {
            boolean vehicle = seat != Seat.FOOT, air = seat == Seat.PILOT || seat == Seat.AIR_GUNNER, driver = seat != Seat.AIR_GUNNER;
            int player = !alive ? 1 : vehicle ? 3 | 1 << 13 | seatNumber << 16 | 4 << 20 : 2 | 1 << 15;
            if (alive) player |= 1 << 3;
            if (manDown) player |= 1 << 4;
            player |= (air ? 3 : vehicle ? 0 : 4) << 24;
            if (vehicle) player |= 1 << 9 | 1 << 10 | (driver ? 1 << 7 | 1 << 11 : 0);
            int weapon = vehicle ? 255 << 8 : 1 | 1 << 1 | 1 << 6 | rounds << 8 | slot << 24 | (zoomed ? 1 << 2 : 0)
                    | (rounds < 30 ? 1 << 3 : 0) | (reloadFrames > 0 ? 1 << 4 : 0);
            int seats = (frames & 0xffff) << 16 | (vehicle ? 0xf | seatsTaken << 8 : 0);
            int context = (vehicle ? air ? 2 : seat == Seat.BUGGY ? 3 : 0 : 15) << 16 | 0b1111110 | (question ? 1 << 10 : 0)
                    | (commander ? 1 << 11 : 0) | (leader ? 1 << 12 | 1 << 13 : 0) | (seat == Seat.BUGGY ? 1 << 22 : 0);
            int map = !vehicle ? 0 : air ? 3 : 1;
            int hud = commanderScreen ? 16 : spawnScreen ? 2 : down(KEYCODE_TAB) || ended ? 10 : bigMap && alive ? 41 : 0;
            if (rose()) hud = 4;
            else if (pointer() && (hud <= 1 || hud == 10 || hud == 41)) hud = 11;
            return new int[] {player, weapon, seats, context, seat == Seat.PILOT ? 0 : 0x80008000, seat == Seat.PILOT ? 500 : Integer.MIN_VALUE,
                    map, hud};
        }
    }

    private static Engine engine;
    private static FpsPad pad;
    private static InputDevice device = PAD;
    private static final Map<Integer, Float> axes = new HashMap<>();
    /** How the engine runs: a frame every so many of the screen's (60 a second), and how many frames old the words
     *  are that the controls read. */
    private static int every, lag;
    private static final ArrayDeque<int[]> published = new ArrayDeque<>();
    private static long pollAt, steps;
    private static int passed, failed;
    private static String scenario = "";

    private static void begin(String name, Seat seat) {
        scenario = name;
        View.POSTED.clear();
        axes.clear();
        SystemClock.now += 100000;
        engine = new Engine();
        engine.seat = seat;
        engine.seatNumber = seat == Seat.AIR_GUNNER ? 1 : 0;
        engine.seatsTaken = 1 << engine.seatNumber;
        GameActivity.engine = engine;
        TouchSettings s = TouchSettings.load(new Context());
        s.hints = false;                                         // the one-time tips have their own scenario
        s.save(new Context());
        pad = new FpsPad(new GameActivity());
        pad.size((int) W, (int) H);
        published.clear();
        published.add(engine.words());
        pollAt = 0;
        run(1200);
        engine.used.clear();
        engine.times.clear();
    }

    private static void run(long ms) {
        for (long end = SystemClock.now + ms; SystemClock.now < end; ) {
            SystemClock.now += 16;
            List<Runnable> due = new ArrayList<>(View.POSTED);
            View.POSTED.clear();
            for (Runnable r : due) r.run();
            if (steps++ % every == 0) {
                engine.frame();
                published.add(engine.words());
                while (published.size() > lag + 1) published.poll();
            }
            if (SystemClock.now < pollAt) continue;
            pollAt = SystemClock.now + 50;                       // GameActivity.poll
            int[] s = published.peek();
            pad.setControlMap(s[6]);
            pad.setHud(s[7] - 1);
            pad.setAttitude(s[4]);
            pad.setHeight(s[5]);
            pad.setState(s[0], s[1], s[2], s[3]);
            pad.setPlaying(!engine.menu);
        }
    }

    private static void check(String what, boolean ok) {
        if (ok) passed++;
        else {
            failed++;
            System.out.println("FAILED  " + scenario + ": " + what);
        }
    }

    // the gamepad
    private static void down(int button) { pad.gamepadKey(new KeyEvent(device, KeyEvent.ACTION_DOWN, button)); }
    private static void up(int button) { pad.gamepadKey(new KeyEvent(device, KeyEvent.ACTION_UP, button)); }
    private static void press(int button) { press(button, 100); }
    private static void press(int button, long ms) {
        down(button);
        run(ms);
        up(button);
        run(300);
    }
    private static void axis(Object... kv) {
        for (int i = 0; i < kv.length; i += 2) axes.put((Integer) kv[i], ((Number) kv[i + 1]).floatValue());
        pad.gamepadMotion(new MotionEvent(device, axes));
    }
    private static void left(double x, double y) { axis(AXIS_X, x, AXIS_Y, y); }
    private static void right(double x, double y) { axis(AXIS_Z, x, AXIS_RZ, y); }
    private static void dpad(int x, int y) {
        axis(AXIS_HAT_X, x, AXIS_HAT_Y, y);
        run(80);
        axis(AXIS_HAT_X, 0, AXIS_HAT_Y, 0);
        run(300);
    }

    // a finger
    private static void touch(int action, float x, float y) { pad.onTouchEvent(new MotionEvent(action, x * W, y * H)); }
    private static void tap(float x, float y) {
        touch(MotionEvent.ACTION_DOWN, x, y);
        run(80);
        touch(MotionEvent.ACTION_UP, x, y);
        run(400);
    }
    private static boolean shows(String label) { return pad.draw().texts.contains(label); }
    private static boolean pointerDrawn() { return !pad.draw().paths.isEmpty(); }

    public static void main(String[] args) {
        for (int[] engine : new int[][] {{1, 0}, {1, 2}, {3, 1}}) {
            every = engine[0];
            lag = engine[1];
            Context.PREFS.clear();
            int before = failed;
            everything();
            if (failed > before) System.out.println("  with the engine at " + 60 / every + " fps, read " + lag + " frames late");
        }
        System.out.println(passed + " checks passed, " + failed + " failed");
        if (failed > 0) System.exit(1);
    }

    private static void everything() {
        seats();
        gyroscope();
        bigMapByTouch();
        touchExtras();
        scoreboard();
        bigMapByPad();
        analogStick();
        lettingGo();
        aiming();
        firing();
        vehicles();
        rose();
        more();
        screens();
        everyKey();
        drivers();
        remap();
        tips();
        chat();
    }

    /** Only the pilot of an aircraft gets the flight stick. */
    private static void seats() {
        scenario = "seats";
        int seated = 3 | 1 << 3, driver = 1 << 7, guns = 1 << 9 | 1 << 10;
        for (int map = 2; map <= 3; map++) {
            int category = map << 24, kind = (map == 2 ? 4 : 2) << 16;
            check("the pilot flies (map " + map + ")", TouchLayout.situation(seated | driver | category, kind, map)
                    == (map == 2 ? TouchLayout.JET : TouchLayout.HELI));
            check("a gunner aims (map " + map + ")", TouchLayout.situation(seated | guns | category | 1 << 16, kind, map) == TouchLayout.GUNNER);
        }
        check("a tank's driver", TouchLayout.situation(seated | driver | guns | 3 << 20, 0, 1) == TouchLayout.TANK);
        check("a tank's gunner", TouchLayout.situation(seated | guns | 1 << 16 | 3 << 20, 0, 1) == TouchLayout.GUNNER);
        check("a boat's gunner", TouchLayout.situation(seated | guns | 1 << 16 | 1 << 24, 6 << 16, 4) == TouchLayout.GUNNER);
        check("on foot", TouchLayout.situation(2 | 1 << 3 | 4 << 24, 15 << 16, 0) == TouchLayout.FOOT);

        // up is up for an air gunner, at the speed of any other turret
        begin("the gunship's gunner", Seat.AIR_GUNNER);
        right(0, -1);
        run(1000);
        float gunner = engine.viewY;
        begin("the tank's turret", Seat.TANK);
        right(0, -1);
        run(1000);
        check("the stick pushed up aims up", gunner < 0 && engine.viewY < 0);
        check("at a turret's speed", Math.abs(gunner - engine.viewY) < 20);
    }

    /** The phone turned right, or its top tipped back, in each way it can be held. */
    private static void gyroscope() {
        TouchSettings s = TouchSettings.load(new Context());
        s.gyro = TouchSettings.GYRO_ALWAYS;
        s.save(new Context());
        // Turning right is clockwise seen from above: minus one about the screen's up axis. The phone's own axes are
        // x to the right and y up when it stands upright; with the display at 90 degrees (the phone turned
        // counter-clockwise) its x axis points up on the screen and its y axis to the left, at 270 the other way.
        float[][] upAxis = {{0, 1}, {1, 0}, {0, -1}, {-1, 0}}, rightAxis = {{1, 0}, {0, -1}, {-1, 0}, {0, 1}};
        String[] names = {"upright", "landscape", "upside down", "landscape, the other way"};
        for (int rotation = Surface.ROTATION_0; rotation <= Surface.ROTATION_270; rotation++) {
            begin("gyroscope, " + names[rotation], Seat.FOOT);
            engine.viewX = engine.viewY = 0;
            pad.gyroReading(rotation, -upAxis[rotation][0], -upAxis[rotation][1], 0.1f);
            check("turning right looks right", engine.viewX > 30 && Math.abs(engine.viewY) < 0.01f);
            engine.viewX = engine.viewY = 0;
            pad.gyroReading(rotation, rightAxis[rotation][0], rightAxis[rotation][1], 0.1f);
            check("tipping the top back looks up", engine.viewY < -30 && Math.abs(engine.viewX) < 0.01f);
        }
        s.gyro = TouchSettings.GYRO_OFF;
        s.save(new Context());
    }

    private static void bigMapByTouch() {
        begin("big map by touch", Seat.FOOT);
        tap(0.9f, 0.15f);
        check("a tap on the minimap opens it", engine.bigMap);
        check("CLOSE shows", shows("CLOSE"));
        tap(0.5f, 0.5f);
        check("a tap closes it", !engine.bigMap);
        check("without firing", engine.shots == 0);
        tap(0.9f, 0.15f);
        tap(0.065f, 0.10f);
        check("CLOSE closes it", !engine.bigMap);
        check("without the game menu", !engine.menu);
        check("the controls are back", shows("FIRE") && !shows("CLOSE"));
    }

    private static void touchExtras() {
        begin("a question by touch", Seat.FOOT);
        check("no YES without a question", !shows("YES"));
        engine.question = true;
        run(200);
        check("YES and NO show", shows("YES") && shows("NO"));
        tap(0.44f, 0.27f);
        check("YES answers", engine.answer != null && engine.answer);
        run(600);
        check("they go", !shows("YES"));

        begin("boost by touch", Seat.BUGGY);
        check("BOOST shows in a car", shows("BOOST"));
        touch(MotionEvent.ACTION_DOWN, 0.62f, 0.70f);
        run(500);
        check("it holds Shift", engine.down(KEYCODE_SHIFT_LEFT));
        touch(MotionEvent.ACTION_UP, 0.62f, 0.70f);
        run(300);
        check("until it is let go", !engine.down(KEYCODE_SHIFT_LEFT));
        begin("no boost", Seat.TANK);
        check("BOOST only where Shift does something", !shows("BOOST"));

        begin("spawn screen by touch", Seat.FOOT);
        engine.spawnScreen = true;
        run(200);
        check("its own screen", shows("ESC") && shows("ENTER") && !shows("FIRE"));
        tap(0.5f, 0.5f);
        check("a tap clicks", engine.clicks == 1);

        begin("MORE by touch", Seat.FOOT);
        tap(0.065f, 0.085f);
        check("keys the game does not read are gone", !shows("CONSOLE") && !shows("NEW SQD") && !shows("SQUADS"));
        engine.commander = true;
        run(200);
        check("CMDR for the commander", shows("CMDR"));
    }

    private static void scoreboard() {
        begin("scoreboard", Seat.FOOT);
        down(SEL);
        run(2000);
        check("held Select keeps it open", engine.down(KEYCODE_TAB) && engine.heldMs("TAB") > 1500);
        dpad(0, 1);
        check("the d-pad scrolls it", engine.wheel == -1);
        up(SEL);
        run(300);
        check("letting go closes it", !engine.down(KEYCODE_TAB));
        check("the d-pad did nothing else", !engine.used.contains("G"));
    }

    private static void bigMapByPad() {
        begin("big map by gamepad", Seat.FOOT);
        dpad(1, 0);
        check("d-pad right opens it", engine.bigMap);
        left(0, -1);
        axis(AXIS_RTRIGGER, 1);
        run(300);
        check("walking goes on", engine.forward == 1f);
        check("so does firing", engine.shots == 1);
        axis(AXIS_RTRIGGER, 0);
        left(0, 0);
        dpad(1, 0);
        check("d-pad right closes it", !engine.bigMap);
    }

    private static void analogStick() {
        begin("left stick", Seat.FOOT);
        left(0.05, -0.08);
        run(100);
        check("the dead zone is quiet", engine.forward == 0 && engine.right == 0);
        float last = 0;
        for (double push : new double[] {0.2, 0.35, 0.5, 0.7, 0.9, 1}) {
            left(0, -push);
            run(60);
            check("a further push walks faster (" + push + ")", engine.forward > last);
            last = engine.forward;
        }
        check("a full push is full speed", last == 1f);
        left(-0.7072, 0.7072);
        run(60);
        check("back and left", engine.forward < -0.69f && engine.right < -0.69f);
        check("no keys are pressed for it", !engine.used.contains("W") && !engine.used.contains("A"));

        left(0, -1);
        press(L3);
        run(300);
        check("a click sprints", engine.down(KEYCODE_SHIFT_LEFT));
        left(1, 0);
        run(200);
        check("not sideways", !engine.down(KEYCODE_SHIFT_LEFT));
        left(0, 0);
        run(200);
        left(0, -1);
        run(200);
        check("standing still ended it", !engine.down(KEYCODE_SHIFT_LEFT));

        begin("a pilot's left stick", Seat.PILOT);
        left(0.3, -0.9);
        run(100);
        check("climbing does not turn", engine.forward > 0.8f && engine.right == 0);
    }

    /** Whatever ends the gamepad's say, nothing stays pressed. */
    private static void lettingGo() {
        begin("disconnected", Seat.FOOT);
        left(0, -1);
        right(1, 0);
        axis(AXIS_RTRIGGER, 1);
        down(LB);
        run(500);
        check("it was all in use", engine.forward == 1f && engine.down(KEYCODE_Q));
        check("touch controls hidden", !shows("MORE"));
        pad.gamepadGone(PAD.getId() + 1);
        check("another device's leaving changes nothing", engine.forward == 1f);
        pad.gamepadGone(PAD.getId());
        run(300);
        float view = engine.viewX;
        run(2000);
        check("the soldier stops", engine.forward == 0);
        check("every key is up", engine.keys.isEmpty() && engine.buttons == 0);
        check("the view stops", engine.viewX == view);
        check("the touch controls are back", shows("MORE"));

        begin("window without focus", Seat.FOOT);
        left(0, -1);
        axis(AXIS_RTRIGGER, 1);
        down(B);
        run(300);
        pad.onWindowFocusChanged(false);
        check("everything up at once", engine.forward == 0 && engine.keys.isEmpty() && engine.buttons == 0);
        run(1000);
        check("and it stays up", engine.forward == 0 && engine.keys.isEmpty() && engine.buttons == 0);
        left(0, -0.9);
        run(100);
        check("then it works again", engine.forward > 0.8f);

        begin("the round ends with the scoreboard up", Seat.FOOT);
        left(0, -1);
        run(100);
        left(0, 0);
        engine.ended = true;
        run(300);
        check("a gamepad gets its pointer", pointerDrawn());
        press(A);
        check("and clicks", engine.clicks == 1 && engine.jumps == 0);

        begin("the game menu opens", Seat.FOOT);
        left(0, -1);
        run(100);
        press(START);
        check("Start opens it", engine.menu);
        check("the walk ends", engine.forward == 0);
    }

    private static void aiming() {
        begin("look", Seat.FOOT);
        right(1, 0);
        run(1000);
        check("about 150 degrees a second", Math.abs(engine.viewX * 0.15f - 150) < 10);
        right(0, 0);
        run(50);
        engine.viewX = engine.viewY = 0;
        right(0, -1);
        run(500);
        check("up is up", engine.viewY < -200 && engine.viewX == 0);

        begin("held aim", Seat.FOOT);
        axis(AXIS_LTRIGGER, 1);
        run(600);
        check("the trigger zooms", engine.zoomed);
        run(1500);
        check("as long as it is held", engine.zoomed);
        axis(AXIS_LTRIGGER, 0);
        run(800);
        check("letting go ends it", !engine.zoomed);

        begin("aim over a reload", Seat.FOOT);
        engine.rounds = 5;
        axis(AXIS_LTRIGGER, 1);
        run(600);
        press(X);
        check("X reloads", engine.reloads == 1 && !engine.zoomed);
        run(2000);
        check("the held trigger zooms again", engine.zoomed);
        axis(AXIS_LTRIGGER, 0);
        run(800);
        check("and lets go", !engine.zoomed);

        TouchSettings s = TouchSettings.load(new Context());
        s.padAimHold = false;
        s.padInvertY = true;
        s.save(new Context());
        begin("toggled aim, inverted look", Seat.FOOT);
        axis(AXIS_LTRIGGER, 1);
        run(200);
        axis(AXIS_LTRIGGER, 0);
        run(1000);
        check("a pull zooms in", engine.zoomed);
        axis(AXIS_LTRIGGER, 1);
        run(200);
        axis(AXIS_LTRIGGER, 0);
        run(1000);
        check("the next one out", !engine.zoomed);
        right(0, -1);
        run(300);
        check("pushing up looks down", engine.viewY > 50);
        s.padAimHold = true;
        s.padInvertY = false;
        s.save(new Context());
    }

    private static void firing() {
        begin("fire", Seat.FOOT);
        for (int i = 0; i < 4; i++) {                            // as fast as a finger pulls: about 6 a second
            axis(AXIS_RTRIGGER, 1);
            run(64);
            axis(AXIS_RTRIGGER, 0);
            run(96);
        }
        run(500);
        // one press waits while the last is still held long enough for the engine to see it: slower at 20 fps
        check("four quick pulls, four shots (" + engine.shots + ")", engine.shots >= (every == 1 ? 3 : 2) && engine.shots <= 4);
        int shots = engine.shots;
        axis(AXIS_RTRIGGER, 0.3);
        run(300);
        check("a resting finger does not fire", engine.shots == shots);

        begin("fire over a reload", Seat.FOOT);
        engine.rounds = 5;
        axis(AXIS_RTRIGGER, 1);
        run(300);
        press(X);
        run(200);
        check("the trigger lets the gun reload", engine.reloadFrames > 0 && (engine.buttons & BUTTON_PRIMARY) == 0);
        run(2000);
        check("then fires on", (engine.buttons & BUTTON_PRIMARY) != 0);
        axis(AXIS_RTRIGGER, 0);
        run(300);
        check("until it is let go", engine.buttons == 0);

        begin("buttons on foot", Seat.FOOT);
        press(A);
        check("A jumps", engine.jumps == 1);
        press(RB);
        check("RB takes the next weapon", engine.nextWeapon == 1);
        press(B);
        run(300);
        check("B crouches", engine.down(KEYCODE_CTRL_LEFT));
        press(B);
        run(300);
        check("and gets up", !engine.down(KEYCODE_CTRL_LEFT));
        dpad(0, -1);
        check("d-pad up lies down", engine.used.contains("Z"));
        check("volume keys are Android's", !pad.gamepadKey(new KeyEvent(PAD, KeyEvent.ACTION_DOWN, KEYCODE_VOLUME_UP)));
    }

    private static void vehicles() {
        begin("a car", Seat.BUGGY);
        down(A);
        run(400);
        check("A boosts", engine.down(KEYCODE_SHIFT_LEFT));
        down(L3);
        run(100);
        up(L3);
        run(400);
        check("a second boost button does not end it", engine.down(KEYCODE_SHIFT_LEFT));
        up(A);
        run(300);
        check("until A is let go", !engine.down(KEYCODE_SHIFT_LEFT));
        press(X);
        check("X is flares or smoke", engine.used.contains("X"));
        engine.seatsTaken = 0b0011;
        run(300);
        dpad(0, -1);
        check("d-pad up takes the next free seat", engine.seatNumber == 2);
        engine.seatsTaken = 0b0110;
        run(300);
        dpad(0, 1);
        check("d-pad down the free one before it", engine.seatNumber == 0);
        press(Y);
        check("Y gets out", engine.used.contains("E"));

        begin("a pilot's free look", Seat.PILOT);
        right(0, 0);
        run(300);
        engine.viewX = engine.viewY = 0;
        down(B);
        right(1, 0);
        run(1000);
        check("B holds the free look", engine.down(KEYCODE_CTRL_LEFT));
        check("the stick turns the camera", engine.viewX > 500 && Math.abs(engine.viewY) < 5);
        up(B);
        run(300);
        check("until it is let go", !engine.down(KEYCODE_CTRL_LEFT));
    }

    private static void rose() {
        begin("radio", Seat.FOOT);
        down(LB);
        run(200);
        engine.viewX = 0;
        right(1, 0);
        run(300);
        check("the right stick points", engine.viewX > 100);
        right(0, 0);
        up(LB);
        run(300);
        check("letting go sends one entry", engine.entries == 1 && engine.shots == 0);

        begin("radio sent with the trigger", Seat.FOOT);
        down(LB);
        run(300);
        axis(AXIS_RTRIGGER, 1);
        run(300);
        axis(AXIS_RTRIGGER, 0);
        up(LB);
        run(300);
        check("one entry, no shot", engine.entries == 1 && engine.shots == 0 && engine.clicks == 0);

        begin("orders", Seat.FOOT);
        axis(AXIS_HAT_X, -1);
        run(300);
        check("d-pad left holds the orders rose", engine.down(KEYCODE_T));
        axis(AXIS_HAT_X, 0);
        run(300);
        check("and sends", engine.entries == 1);
    }

    private static void more() {
        begin("MORE", Seat.FOOT);
        press(SEL);
        Canvas c = pad.draw();
        check("a tap on Select opens it with the touch controls hidden", c.texts.contains("MAP") && !c.texts.contains("FIRE"));
        check("not the scoreboard", !engine.used.contains("TAB"));
        left(0, -1);
        run(400);
        check("the left stick does not walk now", engine.forward == 0);
        left(0, 0);
        press(B);
        check("B closes it", !shows("MAP") && !engine.used.contains("CTRL_LEFT"));

        begin("MORE, the map", Seat.FOOT);
        press(SEL);
        dpad(1, 0);
        press(A);
        check("one to the right is MAP", engine.bigMap && engine.jumps == 0);
        check("and MORE has closed", !shows("MENU"));

        begin("MORE, a question", Seat.FOOT);
        press(RB);
        engine.question = true;
        run(200);
        check("it says how", pad.draw().texts.toString().contains("View / Select: answer yes or no"));
        press(SEL);
        press(A);
        check("View, A says yes", engine.answer != null && engine.answer);
        engine.question = true;
        engine.answer = null;
        run(200);
        press(SEL);
        dpad(1, 0);
        press(A);
        check("one to the right says no", engine.answer != null && !engine.answer);

        begin("MORE, the scoreboard", Seat.FOOT);
        press(SEL);
        for (int i = 0; i < 4; i++) dpad(1, 0);
        press(A);
        run(1500);
        check("SCORE stays", engine.down(KEYCODE_TAB));
        press(A);
        check("any button ends it", !engine.down(KEYCODE_TAB) && engine.jumps == 0);

        begin("MORE while walking", Seat.FOOT);
        press(SEL);                                              // the cell it was on last time
        dpad(-1, 0);
        for (int i = 0; i < 4; i++) dpad(-1, 0);
        dpad(0, 1);
        press(B);
        left(0, -1);
        run(200);
        press(SEL);
        run(500);
        dpad(0, -1);
        press(A);
        check("the stick that walked picks nothing, the d-pad does", engine.menu);

        begin("MORE under fire", Seat.FOOT);
        press(SEL);
        axis(AXIS_RTRIGGER, 1);
        run(300);
        check("the trigger closes it and fires", engine.shots == 1 && !shows("MENU"));

        begin("MORE, held", Seat.FOOT);
        press(SEL);
        axis(AXIS_HAT_X, 1);
        run(1500);
        axis(AXIS_HAT_X, 0);
        run(100);
        press(A);
        check("a held d-pad runs along the row to its end", engine.down(KEYCODE_TAB));
    }

    private static void screens() {
        begin("menus", Seat.FOOT);
        engine.menu = true;
        run(200);
        check("no pointer without a gamepad", !pointerDrawn());
        left(1, 0);
        run(50);
        check("the gamepad's pointer shows", pointerDrawn());
        run(3000);
        check("it stops at the edge", engine.pointerX > 0.99f && engine.pointerX <= 1f);
        left(0, 0.5);
        run(300);
        left(0, 0);
        run(50);
        float y = pad.draw().paths.get(0).y / H;
        check("it is drawn where the game has it", y > 0.5f && Math.abs(y - engine.pointerY) < 0.001f);
        press(A);
        check("A clicks", engine.clicks == 1);
        press(Y);
        check("Y opens the keyboard", engine.keyboards == 1);
        right(0, 1);
        run(1000);
        check("the right stick scrolls down (" + engine.wheel + ")", engine.wheel <= -10 && engine.wheel >= -16);
        right(0, 0);
        run(100);
        press(B);
        check("B goes back", !engine.menu);
        check("no pointer in play", !pointerDrawn());
        check("nothing fired", engine.shots == 0);

        begin("spawn screen", Seat.FOOT);
        engine.alive = false;
        engine.spawnScreen = true;
        run(200);
        left(0.6, 0.6);
        run(300);
        left(0, 0);
        check("the pointer moves", engine.pointerX > 0.52f && engine.pointerY > 0.55f && pointerDrawn());
        press(A);
        check("A clicks", engine.clicks == 1);
        engine.question = true;
        run(200);
        dpad(0, -1);
        check("d-pad up answers yes there", engine.answer != null && engine.answer);
        down(SEL);
        run(500);
        check("Select shows the scores", engine.down(KEYCODE_TAB));
        up(SEL);
        run(300);
        press(X);
        check("X is Enter", !engine.spawnScreen);

        begin("commander screen", Seat.FOOT);
        engine.commander = true;
        run(100);
        press(SEL);
        dpad(0, 1);
        dpad(0, 1);
        press(A);
        run(200);
        check("MORE opens it", engine.commanderScreen);
        check("it draws its own pointer", !pointerDrawn());
        left(-1, 0);
        run(300);
        left(0, 0);
        check("which the stick moves", engine.pointerX < 0.45f);
        press(RB);
        check("RB zooms in", engine.wheel == 1);
        press(LB);
        check("LB zooms out", engine.wheel == 0);
        press(Y);
        check("Y right-clicks", engine.rightClicks == 1);
        press(B);
        check("B closes it", !engine.commanderScreen && !engine.menu);

        begin("man down", Seat.FOOT);
        left(0, -1);
        run(100);
        left(0, 0);
        engine.manDown = true;
        engine.alive = false;
        run(200);
        check("it says what to press", pad.draw().texts.toString().contains("A: call a medic"));
        press(A);
        check("A calls", engine.clicks == 1 && engine.jumps == 0);
        press(X);
        check("X opens the spawn screen", engine.spawnScreen);

        begin("a finger takes over", Seat.FOOT);
        engine.menu = true;
        run(100);
        left(1, 0);
        run(100);
        left(0, 0);
        touch(MotionEvent.ACTION_DOWN, 0.5f, 0.5f);
        touch(MotionEvent.ACTION_UP, 0.5f, 0.5f);
        run(100);
        check("the gamepad's pointer goes", !pointerDrawn());
        check("the touch controls are back", shows("KEYS"));
    }

    /** Everything the game binds that the touch controls offer can be done from a gamepad. */
    private static void everyKey() {
        TreeSet<String> used = new TreeSet<>();
        for (Seat seat : Seat.values()) {
            for (int b : BUTTONS) {
                begin("every button", seat);
                engine.rounds = 5;
                press(b);
                used.addAll(engine.used);
            }
            for (int[] d : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                begin("every button", seat);
                dpad(d[0], d[1]);
                used.addAll(engine.used);
            }
            for (int trigger : new int[] {AXIS_LTRIGGER, AXIS_RTRIGGER}) {
                begin("every button", seat);
                axis(trigger, 1);
                run(300);
                used.addAll(engine.used);
            }
            for (int row = 0; row < 6; row++) {
                for (int col = 0; col < 5; col++) {
                    begin("every cell of MORE", seat);
                    engine.commander = true;
                    run(100);
                    press(SEL);
                    for (int i = 0; i < row; i++) dpad(0, 1);
                    for (int i = 0; i < col; i++) dpad(1, 0);
                    press(A);
                    used.addAll(engine.used);
                }
            }
        }
        scenario = "every key";
        for (String key : new String[] {"E", "R", "G", "F", "X", "Z", "C", "M", "N", "Q", "T", "J", "K", "L", "TAB", "ENTER",
                "CAPS_LOCK", "PAGE_UP", "PAGE_DOWN", "ALT_LEFT", "SPACE", "CTRL_LEFT", "SHIFT_LEFT", "ESCAPE", "1", "2", "3",
                "4", "5", "6", "F1", "F2", "F3", "F4", "LEFT MOUSE", "RIGHT MOUSE"}) {
            check(key + " can be reached", used.contains(key));
        }
    }

    /** Pads differ in where their driver puts the right stick, the triggers and the d-pad. */
    private static void drivers() {
        device = new InputDevice(8, AXIS_X, AXIS_Y, AXIS_Z, AXIS_RZ);
        begin("a pad with buttons only", Seat.FOOT);
        down(KEYCODE_BUTTON_R2);
        run(200);
        check("a trigger that is a button fires", engine.shots == 1);
        up(KEYCODE_BUTTON_R2);
        down(KEYCODE_DPAD_RIGHT);
        left(0.5, 0);                                            // no hat: the stick's events say nothing of the d-pad
        run(200);
        up(KEYCODE_DPAD_RIGHT);
        run(200);
        check("so does the d-pad", engine.bigMap);

        device = new InputDevice(9, AXIS_X, AXIS_Y, AXIS_Z, AXIS_RZ, AXIS_RX, AXIS_RY, AXIS_HAT_X, AXIS_HAT_Y);
        begin("a pad with its triggers on Z and RZ", Seat.FOOT);
        left(0.5, 0);
        run(300);
        check("triggers at rest (0 before they move)", engine.buttons == 0);
        axis(AXIS_Z, -1, AXIS_RZ, -1);
        run(300);
        check("triggers at rest (-1)", engine.buttons == 0 && engine.viewX == 0);
        axis(AXIS_RX, 1);
        run(300);
        check("the right stick is RX and RY", engine.viewX > 100);
        axis(AXIS_RX, 0, AXIS_RZ, 1);
        run(300);
        check("RZ fires", engine.shots == 1);

        device = PAD;
        begin("a trigger that is an axis and a button", Seat.FOOT);
        down(KEYCODE_BUTTON_R2);
        axis(AXIS_RTRIGGER, 1);
        run(300);
        up(KEYCODE_BUTTON_R2);
        run(300);
        check("is one trigger", engine.shots == 1 && (engine.buttons & BUTTON_PRIMARY) != 0);
        axis(AXIS_RTRIGGER, 0);
        run(300);
        check("and lets go once", engine.shots == 1 && engine.buttons == 0);

        begin("a pad whose View button is Back", Seat.FOOT);
        press(KEYCODE_BACK);
        check("it opens MORE", shows("MAP"));
        check("other buttons are swallowed", pad.gamepadKey(new KeyEvent(PAD, KeyEvent.ACTION_DOWN, KEYCODE_BUTTON_MODE)));
    }

    private static void remap() {
        scenario = "changed buttons";
        PadMap map = new PadMap();
        check("nothing to write for the defaults", map.write().isEmpty());
        for (boolean vehicle : new boolean[] {false, true}) {
            for (int b = 0; b < PadMap.BUTTONS; b++) {
                check(PadMap.name(b) + "'s default is offered", PadMap.choices(vehicle).contains(map.action(b, vehicle)));
            }
        }
        map.set(PadMap.A, false, PadMap.Action.FLARES);
        map.set(PadMap.X, true, PadMap.Action.SLOT4);
        PadMap back = PadMap.read(map.write());
        check("written and read back", back.write().equals(map.write())
                && back.action(PadMap.A, false) == PadMap.Action.FLARES && back.action(PadMap.X, true) == PadMap.Action.SLOT4
                && back.action(PadMap.X, false) == PadMap.Action.RELOAD);
        PadMap odd = PadMap.read("a=wrong/boost zz=fire/fire x b= =/ y=fire/none  lb=/");
        check("an unknown action or button keeps its default", odd.write().equals("y=fire/none"));

        TouchSettings s = TouchSettings.load(new Context());
        s.pad.set(PadMap.A, false, PadMap.Action.RELOAD);
        s.padDead = 30;
        s.save(new Context());
        begin("changed buttons in play", Seat.FOOT);
        engine.rounds = 5;
        press(A);
        check("A reloads now", engine.reloads == 1 && engine.jumps == 0);
        left(0.25, 0);
        run(100);
        check("the dead zone is wider", engine.right == 0);
        s.pad.reset();
        s.padDead = 12;
        s.save(new Context());
        check("reset", TouchSettings.load(new Context()).pad.write().isEmpty());
    }

    private static void chat() {
        begin("chat", Seat.FOOT);
        press(SEL);
        dpad(0, 1);
        press(A);
        run(300);
        check("ALL opens the line and the keyboard", engine.used.contains("J") && engine.keyboards == 1);
        pad.setTyping(true);
        press(A);
        check("A sends", engine.used.contains("ENTER") && engine.jumps == 0);
        engine.spawnScreen = false;                              // (the model has no chat line to take the Enter)
        run(200);
        press(B);
        check("B closes", engine.used.contains("ESCAPE") && !engine.used.contains("CTRL_LEFT"));
        pad.setTyping(false);
    }

    private static void tips() {
        TouchSettings s = TouchSettings.load(new Context());
        s.hints = true;
        s.tips = 0;
        begin("tips", Seat.FOOT);
        pad = null;
        s.save(new Context());
        s.saveTips(new Context());
        pad = new FpsPad(new GameActivity());
        pad.size((int) W, (int) H);
        engine.menu = true;
        left(0.5, 0);
        run(200);
        check("the menu's", pad.draw().texts.toString().contains("A: click"));
        left(0, 0);
        run(7000);
        check("goes away", !pad.draw().texts.toString().contains("A: click"));
        engine.menu = false;
        run(200);
        check("and the one for MORE", pad.draw().texts.toString().contains("View / Select: every other action"));
        check("no tip for fingers", !pad.draw().texts.toString().contains("minimap"));
    }
}
