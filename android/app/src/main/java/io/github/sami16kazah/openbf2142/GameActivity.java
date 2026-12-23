package io.github.sami16kazah.openbf2142;

import android.content.Context;
import android.content.Intent;
import android.hardware.input.InputManager;
import android.net.wifi.WifiManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.system.Os;
import android.view.KeyEvent;
import android.view.ViewGroup;

import org.libsdl.app.SDLActivity;
import org.libsdl.app.SDLSurface;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * The game: SDL's activity running the engine (libmain.so) with the command line the launcher made, in its
 * own process (":game"; the launcher stays behind it). The touch controls (FpsPad) lie over SDL's surface.
 */
public class GameActivity extends SDLActivity {
    private static native boolean nativeSetup(String engineDir, String log);
    private static native void nativeLog(String line);
    private static native int nativeInGame();
    private static native void nativePlayerStates(int[] out);
    private static native void nativeVisible(boolean visible);
    private static native boolean nativeTextInput();
    private static native void nativePadStick(float forward, float right);

    private static GameActivity current;
    private FpsPad pad;
    private boolean nativeReady;
    private WifiManager.MulticastLock lan;
    private final Handler ui = new Handler(Looper.getMainLooper());

    @Override
    protected String[] getLibraries() {
        return new String[] {"c++_shared", "SDL3", "python3.14", "main"};
    }

    /** The engine's command line: the game folder, the menu in a window, the mod the launcher picked, and
     *  offline play unless online play is on. */
    @Override
    protected String[] getArguments() {
        File game = SetupActivity.gameDir(this);
        List<String> args = new ArrayList<>();
        args.add("--game");
        args.add(game.getAbsolutePath());
        args.add("--menu");
        args.add("--view");
        String mod = SetupActivity.mod(game);
        if (!mod.equalsIgnoreCase("bf2142")) {
            args.add("+modPath");
            args.add("mods/" + mod);
        }
        Settings settings = Settings.load(this);
        if (settings.online == Settings.ONLINE_OFF) {
            // offline: the menu signs in at once as the local account (made with its soldier the first time)
            args.add("--offline");
            args.add("--auto-login");
            args.add(settings.name);
        } else {
            args.add("--online");
        }
        if (!Settings.load(this).movies) args.add("--no-movies");
        // the LAN search (Multiplayer > LOCAL): the broadcast address of each local network (Wi-Fi, the phone's
        // hotspot) besides 255.255.255.255, which leaves by the default network (mobile data, say)
        args.add("--lan");
        args.add(lanAddresses());
        return args.toArray(new String[0]);
    }

    /** The menu switched mods (native exit code 75): the launcher, in its own process, starts the game again. */
    static void relaunch() {
        GameActivity a = current;
        if (a == null) return;
        Intent again = new Intent(a, SetupActivity.class).putExtra(SetupActivity.EXTRA_PLAY, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        a.startActivity(again);
    }

    /** The IPv4 broadcast addresses of the networks the phone is on, then 255.255.255.255 (comma-separated). */
    static String lanAddresses() {
        java.util.LinkedHashSet<String> out = new java.util.LinkedHashSet<>();
        try {
            for (java.net.NetworkInterface ni : java.util.Collections.list(java.net.NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                for (java.net.InterfaceAddress a : ni.getInterfaceAddresses()) {
                    java.net.InetAddress broadcast = a.getBroadcast();
                    if (broadcast instanceof java.net.Inet4Address) out.add(broadcast.getHostAddress());
                }
            }
        } catch (Exception ignored) {
        }
        out.add("255.255.255.255");
        return String.join(",", out);
    }

    @Override
    protected void onCreate(Bundle state) {
        current = this;
        File files = getExternalFilesDir(null);
        File game = SetupActivity.gameDir(this);
        Settings settings = Settings.load(this);
        try {
            // the player's profiles (accounts, soldiers, settings) in the app's files
            File home = new File(files, "home");
            home.mkdirs();
            Os.setenv("HOME", home.getAbsolutePath(), true);
            Os.setenv("XDG_CONFIG_HOME", home.getAbsolutePath(), true);
            // the Python standard library, unpacked by the launcher (SetupActivity.prepareRuntime)
            Os.setenv("BF2142_PYTHON_HOME", SetupActivity.pythonHome(this).getAbsolutePath(), true);
            // graphics: texture size (the phone's GPU has no DXT textures: they are unpacked on load) and
            // the size the frame is drawn at before it is scaled to the screen
            Os.setenv("BF2142_TEXTURE_SKIP", Integer.toString(Graphics.textureSkip(settings.graphics)), true);
            Os.setenv("BF2142_RENDER_SCALE", Graphics.renderScale(settings.graphics, settings.renderScale), true);
            Os.setenv("BF2142_FPS_CAP", Integer.toString(settings.fpsCap), true);
            // online play: the account service (the engine's own default is OpenSpy)
            Os.setenv("BF2142_ONLINE_PROVIDER", settings.online == Settings.ONLINE_NOVGAMES ? "novgames" : "openspy", true);
            // the launcher's "All weapons and unlocks" (the engine gives every human all unlocks unless 0)
            Os.setenv("BF2142_UNLOCKS", settings.allUnlocks ? "1" : "0", true);
            Graphics.applyToProfiles(home, settings.graphics);
            Os.setenv("BF2142_SETTINGS_DEFAULTS", Graphics.profileDefaults(settings.graphics) + ";GeneralSettings.setMaxBots "
                    + settings.bots + ";GeneralSettings.setMaxBotsIncludeHumans 0", true);
            BotSettings.applyToProfiles(home, settings.bots, settings.botSkill);
            // the launcher's bots for every game the menu starts (the singleplayer page's own count stays 16)
            Os.setenv("BF2142_BOTS", Integer.toString(settings.bots), true);
            Os.setenv("BF2142_BIG_MAPS", settings.bigMaps == Settings.BIG_LAYOUT ? "layout" : "botarea", true);
            Os.setenv("BF2142_BOT_SKILL", Integer.toString(settings.botSkill), true);
            // frame timings in the log every 10 s (the phone's speed, for bug reports)
            Os.setenv("BF2142_FRAME_STATS", "10", true);
        } catch (Exception ignored) {
        }
        super.onCreate(state);
        if (mBrokenLibraries || mLayout == null) return;
        nativeSetup(SetupActivity.engineDir(this).getAbsolutePath(), new File(files, "openbf2142.log").getAbsolutePath());
        nativeReady = true;
        logStart();
        try {
            // LAN games are found by broadcast; Wi-Fi drivers drop those without this lock
            WifiManager wifi = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            lan = wifi.createMulticastLock("openbf2142-lan");
            lan.setReferenceCounted(false);
            lan.acquire();
        } catch (Exception ignored) {
        }
        pad = new FpsPad(this);
        mLayout.addView(pad, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        inputs = (InputManager) getSystemService(Context.INPUT_SERVICE);
        if (inputs != null) inputs.registerInputDeviceListener(devices, ui);
        ui.post(poll);
    }

    /** A line in the game's log (touch controls, the launcher's settings). */
    static void log(String line) {
        try {
            nativeLog(line);
        } catch (Throwable ignored) {
        }
    }

    /** The build, the phone's memory and how the previous run ended: Android ends a game that outgrows
     *  memory without a crash report, the next start can still name it. */
    private void logStart() {
        try {
            android.app.ActivityManager am = (android.app.ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
            android.app.ActivityManager.MemoryInfo mem = new android.app.ActivityManager.MemoryInfo();
            am.getMemoryInfo(mem);
            Settings s = Settings.load(this);
            nativeLog("[android] build " + SetupActivity.buildName(this) + ", Android " + android.os.Build.VERSION.RELEASE
                    + ", " + android.os.Build.MODEL + ", RAM " + (mem.totalMem >> 20) + " MB (" + (mem.availMem >> 20)
                    + " MB free), graphics " + Graphics.NAMES[s.graphics] + ", bots " + s.bots + " skill " + s.botSkill
                    + "%, mod " + SetupActivity.mod(SetupActivity.gameDir(this)) + ", online " + Settings.ONLINE_NAMES[s.online]);
            nativeLog("[android] device: " + SetupActivity.deviceSummary(this) + ", frame limit "
                    + (s.fpsCap > 0 ? s.fpsCap + " fps" : "off"));
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                List<android.app.ApplicationExitInfo> exits = am.getHistoricalProcessExitReasons(null, 0, 1);
                if (!exits.isEmpty()) {
                    android.app.ApplicationExitInfo e = exits.get(0);
                    // for "killed by a signal" the status is the signal: 9 (SIGKILL) is Android ending the game
                    // from outside (usually memory), 11 or 6 a crash
                    nativeLog("[android] previous run ended " + new java.util.Date(e.getTimestamp()) + ": " + exitReason(e.getReason())
                            + (e.getReason() == 2 ? " " + e.getStatus() : "")
                            + (e.getDescription() != null ? " (" + e.getDescription() + ")" : "")
                            + ", memory then " + (e.getPss() >> 10) + " MB PSS / " + (e.getRss() >> 10) + " MB resident");
                    if (e.getReason() != 1 && e.getReason() != 10) keepCrashLog(e.getTimestamp());
                }
            }
        } catch (Throwable ignored) {
        }
    }

    /** Each start moves the last log to openbf2142.prev.log. A run that did not end by quitting or by the user
     *  closing it keeps its log as openbf2142.crash-&lt;time&gt;.log beside them (the newest three). */
    private void keepCrashLog(long when) {
        File dir = getExternalFilesDir(null);
        if (dir == null) return;
        File prev = new File(dir, "openbf2142.prev.log");
        if (!prev.isFile()) return;
        String stamp = new java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.ROOT).format(new java.util.Date(when));
        File keep = new File(dir, "openbf2142.crash-" + stamp + ".log");
        if (keep.exists()) return;
        try (java.io.InputStream in = new java.io.FileInputStream(prev); java.io.OutputStream out = new java.io.FileOutputStream(keep)) {
            byte[] buf = new byte[1 << 16];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        } catch (Exception ignored) {
            keep.delete();
            return;
        }
        nativeLog("[android] that run's log is kept as " + keep.getName());
        File[] crashes = dir.listFiles((d, name) -> name.startsWith("openbf2142.crash-") && name.endsWith(".log"));
        if (crashes != null && crashes.length > 3) {
            java.util.Arrays.sort(crashes);
            for (int i = 0; i < crashes.length - 3; i++) crashes[i].delete();
        }
    }

    private static String exitReason(int reason) {
        switch (reason) {
            case 1: return "the game quit";
            case 2: return "killed by a signal";
            case 3: return "LOW MEMORY (Android ended it)";
            case 4: return "Java crash";
            case 5: return "native crash";
            case 6: return "not responding";
            case 9: return "excessive resource use";
            case 10: return "closed by the user";
            default: return "reason " + reason;
        }
    }

    /** The native watchdog logs where the game stopped when frames stop coming; while the game is in the
     *  background SDL holds it on purpose. */
    @Override
    protected void onPause() {
        if (nativeReady) nativeVisible(false);
        stopGyro();
        super.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (nativeReady) nativeVisible(true);
        startGyro();
    }

    // --- gyroscope aiming (TouchSettings.gyro): the phone's rotation rates, as look movement for the touch controls
    private android.hardware.SensorManager sensors;
    private long gyroAt;
    private final android.hardware.SensorEventListener gyroListener = new android.hardware.SensorEventListener() {
        @Override public void onSensorChanged(android.hardware.SensorEvent e) {
            if (gyroAt == 0) {
                gyroAt = e.timestamp;
                return;
            }
            float dt = Math.min((e.timestamp - gyroAt) * 1e-9f, 0.1f);
            gyroAt = e.timestamp;
            if (pad != null) pad.gyroReading(getWindowManager().getDefaultDisplay().getRotation(), e.values[0], e.values[1], dt);
        }
        @Override public void onAccuracyChanged(android.hardware.Sensor s, int accuracy) {}
    };

    private void startGyro() {
        if (TouchSettings.load(this).gyro == TouchSettings.GYRO_OFF) return;
        sensors = (android.hardware.SensorManager) getSystemService(Context.SENSOR_SERVICE);
        android.hardware.Sensor gyro = sensors != null ? sensors.getDefaultSensor(android.hardware.Sensor.TYPE_GYROSCOPE) : null;
        if (gyro == null) {
            if (nativeReady) log("[android] gyroscope aiming is on, but the phone has no gyroscope");
            return;
        }
        gyroAt = 0;
        sensors.registerListener(gyroListener, gyro, android.hardware.SensorManager.SENSOR_DELAY_GAME);
    }

    private void stopGyro() {
        if (sensors != null) sensors.unregisterListener(gyroListener);
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (nativeReady) log("[android] memory pressure (onTrimMemory " + level + ")");
    }

    private final int[] states = new int[8];
    /** 20 times a second: the touch controls follow what the player is doing (the engine publishes it every
     *  frame, Main/AndroidState.cpp). */
    private final Runnable poll = new Runnable() {
        @Override public void run() {
            int inGame;
            try {
                inGame = nativeInGame();
                nativePlayerStates(states);
            } catch (UnsatisfiedLinkError e) {
                inGame = 0;
                java.util.Arrays.fill(states, 0);
                states[4] = 0x80008000;
                states[5] = Integer.MIN_VALUE;
            }
            // states: 0 player, 1 weapon, 2 seats, 3 context, 4 attitude, 5 height, 6 control map, 7 HUD mode + 1
            pad.setControlMap(states[6]);
            pad.setHud(states[7] - 1);
            pad.setAttitude(states[4]);
            pad.setHeight(states[5]);
            pad.setState(states[0], states[1], states[2], states[3]);
            pad.setPlaying(inGame != 0);
            keyboardPoll();
            ui.postDelayed(this, 50);
        }
    };

    private InputManager inputs;
    /** A gamepad that went away sends no "stick centred" or "button up". */
    private final InputManager.InputDeviceListener devices = new InputManager.InputDeviceListener() {
        @Override public void onInputDeviceAdded(int id) {}
        @Override public void onInputDeviceChanged(int id) {}
        @Override public void onInputDeviceRemoved(int id) {
            if (pad != null) pad.gamepadGone(id);
        }
    };

    @Override
    protected void onDestroy() {
        ui.removeCallbacks(poll);
        if (inputs != null) inputs.unregisterInputDeviceListener(devices);
        if (lan != null && lan.isHeld()) lan.release();
        super.onDestroy();
    }

    /** Back: Escape (the game's menu, closing maps and screens). A gamepad's buttons go to the touch controls,
     *  which turn them into the keys BF2142 binds; a keyboard goes to the game as it is. */
    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        boolean back = event.getKeyCode() == KeyEvent.KEYCODE_BACK;
        if (nativeReady && pad != null && back && pad.editorBackKey(event.getAction())) return true;
        if (nativeReady && pad != null && isGamepad(event.getDevice(), event.getSource())
                // a gamepad whose View button is Android's Back (it has no SELECT)
                && (!back || event.getDevice() != null && !event.getDevice().hasKeys(KeyEvent.KEYCODE_BUTTON_SELECT)[0])
                && pad.gamepadKey(event)) return true;
        if (nativeReady && event.getKeyCode() == KeyEvent.KEYCODE_BACK) {
            if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) onNativeKeyDown(KeyEvent.KEYCODE_ESCAPE);
            else if (event.getAction() == KeyEvent.ACTION_UP) onNativeKeyUp(KeyEvent.KEYCODE_ESCAPE);
            return true;
        }
        // a keyboard, not the phone's own keys (volume)
        if (pad != null && event.getDevice() != null && !event.getDevice().isVirtual()
                && event.getDevice().getKeyboardType() == android.view.InputDevice.KEYBOARD_TYPE_ALPHABETIC) pad.peripheralUsed();
        return super.dispatchKeyEvent(event);
    }

    /** SDL's surface, with the mouse buttons fixed for the game: while SDL holds the mouse (pointer capture, in
     *  game) Android reports a click only as ACTION_BUTTON_PRESS / ACTION_BUTTON_RELEASE, which SDL's native side
     *  does not know: they are passed on as down and up. */
    @Override
    protected SDLSurface createSDLSurface(Context context) {
        return new SDLSurface(context) {
            @Override
            public boolean onCapturedPointerEvent(android.view.MotionEvent event) {
                int action = event.getActionMasked();
                if (action == android.view.MotionEvent.ACTION_BUTTON_PRESS
                        || action == android.view.MotionEvent.ACTION_BUTTON_RELEASE) {
                    onNativeMouse(event.getButtonState(), action == android.view.MotionEvent.ACTION_BUTTON_PRESS
                            ? android.view.MotionEvent.ACTION_DOWN : android.view.MotionEvent.ACTION_UP, 0, 0, true);
                    if (pad != null) pad.peripheralUsed();
                    return true;
                }
                return super.onCapturedPointerEvent(event);
            }
        };
    }

    /** A gamepad's sticks and triggers go to the touch controls, which know the seat, the screen and MORE; the
     *  engine's own controller bindings never see them. A mouse's moves go to the game. */
    @Override
    public boolean dispatchGenericMotionEvent(android.view.MotionEvent event) {
        if (nativeReady && pad != null && event.isFromSource(android.view.InputDevice.SOURCE_JOYSTICK)
                && event.getActionMasked() == android.view.MotionEvent.ACTION_MOVE) {
            return pad.gamepadMotion(event);
        }
        if (pad != null && event.isFromSource(android.view.InputDevice.SOURCE_MOUSE)) pad.peripheralUsed();
        return super.dispatchGenericMotionEvent(event);
    }

    private static boolean isGamepad(android.view.InputDevice device, int source) {
        int sources = device != null ? device.getSources() : source;
        return (sources & android.view.InputDevice.SOURCE_GAMEPAD) == android.view.InputDevice.SOURCE_GAMEPAD
                || (sources & android.view.InputDevice.SOURCE_JOYSTICK) == android.view.InputDevice.SOURCE_JOYSTICK;
    }

    /** The HUD pointer (deployment screen, commander screen, the big map) follows the mouse: put it at a point
     *  of the screen (0..1 across and down). */
    static void placeHudPointer(float x, float y) {
        GameActivity a = current;
        if (a == null || a.pad == null) return;
        onNativeMouse(0, android.view.MotionEvent.ACTION_MOVE, x * a.pad.getWidth(), y * a.pad.getHeight(), false);
    }

    /** No direct right click into the HUD here: the caller presses the right mouse button. */
    static boolean hudRightClick() {
        return false;
    }

    /** A gamepad's left stick for the game, -1..1: walking, driving and flying take it as an axis. */
    static void padStick(float forward, float right) {
        try {
            nativePadStick(forward, right);
        } catch (UnsatisfiedLinkError ignored) {
        }
    }

    static void keyDown(int code) { onNativeKeyDown(code); }
    static void keyUp(int code) { onNativeKeyUp(code); }
    static void mouse(int button, int action, float x, float y, boolean relative) {
        onNativeMouse(button, action, x, y, relative);
    }

    /** The Android keyboard for the game's text fields (account and soldier names, chat, Connect to IP): a plain
     *  text field with no suggestions, so every key is committed at once and reaches the game as SDL text input. */
    private boolean keyboardShown, textInputWas;

    /** The keyboard KEYS opened goes once the game stops taking text (the chat line sent or closed). */
    private void keyboardPoll() {
        boolean typing;
        try {
            typing = nativeTextInput();
        } catch (UnsatisfiedLinkError e) {
            return;
        }
        pad.setTyping(typing);
        if (keyboardShown && textInputWas && !typing) {
            keyboardShown = false;
            sendCommand(COMMAND_TEXTEDIT_HIDE, null);
        }
        textInputWas = typing;
    }

    void showKeyboard() {
        keyboardShown = true;
        showTextInput(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                | android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD, 0, 0, 1, 1);
    }
}
