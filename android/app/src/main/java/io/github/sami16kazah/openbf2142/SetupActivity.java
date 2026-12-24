package io.github.sami16kazah.openbf2142;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * The launcher. First start: the game data is not part of the APK; the player picks the folder of their own
 * Battlefield 2142 installer (or installed game), which {@link GameImport} turns into the game folder. After
 * that: the game (mod), bots, unlocks, graphics, touch controls and online settings, and Play.
 */
public class SetupActivity extends Activity {
    private static final int PICK_FOLDER = 1, PICK_MOD = 2;
    /** From the game when its menu switched mods: start it again at once. */
    static final String EXTRA_PLAY = "play";
    private static final int ACCENT = Color.rgb(63, 167, 200);
    private static final int BACKGROUND = Color.rgb(16, 22, 26);
    private TextView status;
    private Button pick, back;
    private File game;

    static File gameDir(Activity a) {
        return new File(a.getExternalFilesDir(null), "game");
    }

    /** The engine's folder (its console tables, symbols/): the working directory of the game. */
    static File engineDir(Activity a) {
        return new File(a.getFilesDir(), "engine");
    }

    /** Python's home: lib/python3.14 holds the standard library. */
    static File pythonHome(Activity a) {
        return new File(a.getFilesDir(), "python");
    }

    /** The build (date and commit, from tools/build_apk.sh): which APK a log came from. */
    static String buildName(Activity a) {
        try {
            return a.getPackageManager().getPackageInfo(a.getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "?";
        }
    }

    /** The game folder is complete: mods/bf2142 with its archives and python/, and no import left half done. */
    static boolean hasGame(File dir) {
        return new File(dir, "mods/bf2142/Objects").isDirectory() && new File(dir, "python").isDirectory()
                && !new File(dir, ".importing").exists();
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        game = gameDir(this);
        if (hasGame(game)) launcher();
        else importScreen();
        playIfAsked(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        playIfAsked(intent);
    }

    /** The game's process ends right after asking; the new one starts once it is gone. */
    private void playIfAsked(Intent intent) {
        if (intent == null || !intent.getBooleanExtra(EXTRA_PLAY, false) || !hasGame(game)) return;
        intent.removeExtra(EXTRA_PLAY);
        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(
                () -> startActivity(new Intent(this, GameActivity.class)), 1500);
    }

    // ---- first start: the import ------------------------------------------------------------------

    private void importScreen() {
        LinearLayout root = column();
        root.setGravity(Gravity.CENTER);
        root.addView(title());
        status = new TextView(this);
        status.setText("Battlefield 2142 for Android.\n"
                + "The game files are not included.\n\n"
                + "Copy your Battlefield 2142 game files to the phone, then choose their folder below.");
        status.setTextSize(15);
        status.setTextColor(Color.LTGRAY);
        status.setGravity(Gravity.CENTER);
        status.setPadding(0, 32, 0, 32);
        root.addView(status);
        pick = new Button(this);
        pick.setText("Choose Battlefield 2142 folder");
        pick.setOnClickListener(v -> startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), PICK_FOLDER));
        root.addView(pick);
        back = new Button(this);
        back.setText("Back (keep the game files as they are)");
        back.setOnClickListener(v -> launcher());
        back.setVisibility(hasGame(game) ? android.view.View.VISIBLE : android.view.View.GONE);
        root.addView(back);
        show(root);
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == PICK_MOD && res == RESULT_OK && data != null && data.getData() != null) {
            final Uri modTree = data.getData();
            Toast.makeText(this, "Copying the mod...", Toast.LENGTH_LONG).show();
            new Thread(() -> importMod(modTree)).start();
            return;
        }
        if (req != PICK_FOLDER || res != RESULT_OK || data == null || data.getData() == null) return;
        if (pick == null) importScreen();                // the app was restarted behind the folder picker
        final Uri tree = data.getData();
        pick.setEnabled(false);
        back.setEnabled(false);
        status.setText("Looking at the folder...");
        new Thread(() -> runImport(tree)).start();
    }

    /** A mod folder (the one with Mod.desc, or a folder holding it) copied into game/mods; then the launcher
     *  lists it under "Game or mod". */
    private void importMod(Uri tree) {
        String message;
        try {
            GameImport imp = new GameImport(this, tree);
            String[] mod = imp.findMod(imp.root(), imp.rootName(), 0);
            if (mod == null) {
                message = "No Mod.desc in that folder or the two below it: pick the mod's own folder.";
            } else {
                String name = mod[1].replaceAll("[^A-Za-z0-9_.-]", "_");
                if (name.equalsIgnoreCase("bf2142")) {
                    message = "That is the base game's folder (bf2142), not a mod.";
                } else {
                    File dest = new File(new File(game, "mods"), name);
                    imp.fromMod(mod[0], dest, new GameImport.Listener() {
                        @Override public void onLine(String line) {}
                        @Override public void onProgress(String part, int done, int total, String file) {}
                    });
                    message = "Mod added: " + name + ". Choose it under \"Game or mod\".";
                }
            }
        } catch (Exception e) {
            message = "The mod could not be copied: " + e;
        }
        final String shown = message;
        runOnUiThread(() -> {
            Toast.makeText(this, shown, Toast.LENGTH_LONG).show();
            launcher();
        });
    }

    private void runImport(Uri tree) {
        GameImport imp = new GameImport(this, tree);
        final StringBuilder log = new StringBuilder();
        final File logFile = new File(getExternalFilesDir(null), "import.log");
        String result;
        boolean ok = false;
        File mark = new File(game, ".importing");
        try (FileOutputStream logOut = new FileOutputStream(logFile)) {
            GameImport.Listener listener = new GameImport.Listener() {
                long last;
                @Override public void onLine(String line) {
                    log.append(line).append('\n');
                    try {
                        logOut.write((line + "\n").getBytes("UTF-8"));
                    } catch (Exception ignored) {
                    }
                    say(line);
                }
                @Override public void onProgress(String part, int done, int total, String file) {
                    long now = System.currentTimeMillis();
                    if (now - last < 250) return;
                    last = now;
                    if (part.equals("copy")) say("Copying the game files... " + done + " MB\n" + file);
                    else say(label(part) + (total > 0 ? " " + done + " / " + total : "") + "\n" + file);
                }
            };
            if (!game.isDirectory() && !game.mkdirs()) throw new Exception("cannot create " + game);
            // the mark (no game until the import is done) comes only once there is something to import: a wrong
            // folder leaves the game that is there alone
            String installed = imp.findInstalled(imp.root(), 0);
            if (installed != null) {
                mark.mkdirs();
                imp.fromInstalled(installed, game, listener);
                ok = true;
                result = "Copied.";
            } else {
                List<String[]> files = imp.findInstaller(imp.root(), 0, new ArrayList<>());
                if (files.isEmpty()) {
                    result = "That folder holds neither the Battlefield 2142 installer (Setup with data1.hdr) nor an "
                            + "installed game (mods and python). Please choose another folder.";
                } else {
                    mark.mkdirs();
                    int r = imp.fromInstaller(files, game, Settings.load(this).movies, listener);
                    ok = r == GameImport.OK;
                    result = r == GameImport.OK ? "Unpacked."
                            : r == GameImport.NO_INSTALLER ? "The installer's Setup folder (data1.hdr, data1.cab, data2.cab) is not complete."
                            : r == GameImport.NO_PATCH ? "The base game is unpacked, but BF2142_Update_1.50.exe or "
                              + "BF2142_Patch_1.51.exe was not in the folder; both are needed for version 1.51."
                            : r == GameImport.WRITE_FAILED ? "Files could not be written (is the phone's storage full? About 2.5 GB are needed)."
                            : "A part of the installer could not be read (an incomplete copy?).";
                }
            }
        } catch (Exception e) {
            result = "Import failed: " + e;
        }
        if (ok) mark.delete();
        final boolean done = ok;
        final String text = result + "\n\nDetails: " + logFile.getAbsolutePath();
        runOnUiThread(() -> {
            if (done && hasGame(game)) {
                launcher();
            } else {
                pick.setEnabled(true);
                back.setEnabled(true);
                back.setVisibility(hasGame(game) ? android.view.View.VISIBLE : android.view.View.GONE);
                status.setText(text);
            }
        });
    }

    private static String label(String part) {
        switch (part) {
            case "base": return "Unpacking the game...";
            case "update": return "Unpacking update 1.50...";
            case "patch": return "Unpacking patch 1.51...";
            default: return "Patching to 1.50 (" + part + ")...";
        }
    }

    private void say(String text) {
        runOnUiThread(() -> {
            if (status != null) status.setText(text);
        });
    }

    // ---- the launcher -----------------------------------------------------------------------------

    private void launcher() {
        final Settings settings = Settings.load(this);
        final TouchSettings touch = TouchSettings.load(this);
        LinearLayout root = column();
        root.addView(title());
        TextView build = new TextView(this);
        build.setText("build " + buildName(this));
        build.setTextColor(Color.GRAY);
        build.setGravity(Gravity.CENTER);
        root.addView(build);

        heading(root, "Game");
        final String[][] mods = mods(game);
        String current = mod(game);
        int currentIndex = 0;
        String[] names = new String[mods.length];
        for (int i = 0; i < mods.length; i++) {
            names[i] = mods[i][1];
            if (mods[i][0].equalsIgnoreCase(current)) currentIndex = i;
        }
        final int[] modPick = {currentIndex};
        if (mods.length > 1) choice(root, "Game or mod", names, currentIndex, v -> modPick[0] = v);
        else note(root, "Battlefield 2142 (no mods yet)");
        Button addMod = new Button(this);
        addMod.setText("Add a mod (choose its folder, the one with Mod.desc)");
        addMod.setOnClickListener(v -> startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), PICK_MOD));
        root.addView(addMod);
        note(root, "Mods can also be copied over USB into " + new File(game, "mods") + ". A mod made for 1.51 that "
                + "comes as a Windows installer has to be installed on a PC first, then its folder copied.");

        heading(root, "Bots");
        note(root, "Bots fight in Singleplayer and in Multiplayer > Create Game with game mode Co-op, at 16, 32 and 64 "
                + "players; the number below is used for every such game. The retail maps with bot navigation are "
                + "Cerbere Landing, Fall of Berlin, Suez Canal, Verdun and Belgrade, and DICE's bot navigation covers "
                + "only their 16-player area. Many bots slow the phone down.");
        slider(root, "Number of bots (up to 255; a phone keeps up with about 20-40)", 0, 255, settings.bots, v -> settings.bots = v);
        slider(root, "Bot skill (%)", 0, 100, settings.botSkill, v -> settings.botSkill = v);
        choice(root, "Maps at 32 and 64 players", new String[] {
                "Real 32/64 map (bots only at the middle control points, few of them)",
                "16-player bot area with the whole map open (every bot fights)"},
                settings.bigMaps, v -> settings.bigMaps = v);
        final CheckBox unlocks = check(root, "All weapons and unlocks (off: the kits' own weapons; no stats server ranks you up)", settings.allUnlocks);

        heading(root, "Graphics");
        note(root, "The phone's GPU has no DXT textures, so they are unpacked when loaded: Medium (the default) "
                + "loads big textures at half size (a quarter of the memory), Low at a quarter, Very low at an eighth "
                + "with the game's lowest settings and a shorter view. The frame is drawn smaller than the screen and "
                + "scaled up.");
        choice(root, "Graphics", Graphics.shownNames(), Graphics.shownIndex(settings.graphics),
                v -> settings.graphics = Graphics.SHOWN[v]);
        slider(root, "Drawing resolution (% of the screen; 0 = the graphics setting's)", 0, 100, settings.renderScale,
                v -> settings.renderScale = v == 0 ? 0 : Math.max(30, v));
        final int[] caps = {30, 45, 60, 0};
        int capIndex = 2;
        for (int i = 0; i < caps.length; i++) if (caps[i] == settings.fpsCap) capIndex = i;
        choice(root, "Frame rate limit (steadier, cooler, longer battery)", new String[] {"30 fps", "45 fps", "60 fps",
                "Off (the screen's rate)"}, capIndex, v -> settings.fpsCap = caps[v]);

        heading(root, "Touch controls");
        note(root, "Only the buttons that work right now are shown and MORE holds every other key. SPOT and ORDERS: "
                + "tap to spot or for the middle entry; hold, slide to an entry of the commo rose and lift to send it. "
                + "In menus a tap is a click and KEYS opens the keyboard for text fields (account and soldier names, IP "
                + "addresses).");
        choice(root, "Touch controls (Auto hides them while a gamepad, mouse or keyboard is used; a touch shows them)",
                new String[] {"Shown", "Auto", "Hidden"}, touch.touchMode, v -> touch.touchMode = v);
        slider(root, "Look speed (%)", 25, 300, touch.look, v -> touch.look = v);
        slider(root, "Look speed while zoomed (% of look speed)", 30, 100, touch.zoomLook, v -> touch.zoomLook = v);
        choice(root, "AIM button", new String[] {"Toggle", "Hold", "Toggle + peek"}, touch.aimMode, v -> touch.aimMode = v);
        choice(root, "Aiming in tanks, walkers, gunner seats, hover vehicles and boats",
                new String[] {"Stick (hold to keep turning)", "Drag"}, touch.vehicleDrag ? 1 : 0, v -> touch.vehicleDrag = v == 1);
        slider(root, "Turret stick speed (%)", 50, 200, touch.turret, v -> touch.turret = v);
        slider(root, "Turret stick up and down speed (% of sideways)", 40, 100, touch.turretVertical, v -> touch.turretVertical = v);
        slider(root, "Flight stick speed, gunships and transports (%)", 25, 300, touch.flight, v -> touch.flight = v);
        final CheckBox heliTilt = check(root, "Gunships and transports: the right stick tilts them and they level "
                + "themselves when let go (off: the stick turns them, like a mouse)", touch.heliTilt);
        slider(root, "Gunship and transport lean at full stick (degrees)", 5, 35, touch.heliTiltMax, v -> touch.heliTiltMax = v);
        choice(root, "WPN tap", new String[] {"Previous weapon", "Next weapon"}, touch.wpnNext ? 1 : 0, v -> touch.wpnNext = v == 1);
        slider(root, "EXIT hold (ms; ejecting and aircraft seats +100)", 0, 800, touch.exitHold, v -> touch.exitHold = v);
        slider(root, "Shortest key press (ms)", 80, 200, touch.minPress, v -> touch.minPress = v);
        slider(root, "Button size (%)", 80, 120, touch.size, v -> touch.size = v);
        slider(root, "Button visibility (%)", 30, 150, touch.opacity, v -> touch.opacity = v);
        final CheckBox crouchToggle = check(root, "CROUCH stays down until pressed again (also DUCK in turrets)", touch.crouchToggle);
        final CheckBox rezoom = check(root, "Zoom back in after a bolt-action shot", touch.rezoom);
        final CheckBox autoReload = check(root, "Reload a gun whose magazine stays empty", touch.autoReload);
        final CheckBox forwardLock = check(root, "Forward lock: lift the left thumb in the stick's top ring for RUN, CRUISE or THR", touch.forwardLock);
        final CheckBox pedalLand = check(root, "Pedals in tanks, walkers, cars, hover vehicles and boats: hold GAS to "
                + "drive and BRAKE to brake or reverse; the stick only steers (no CRUISE lock)", (touch.pedals & 1) != 0);
        final CheckBox pedalJet = check(root, "Pedals in jets: hold THR+ for throttle, AB for afterburner, THR- to slow "
                + "down; the stick is the rudder (no THR lock)", (touch.pedals & 2) != 0);
        final CheckBox pedalHeli = check(root, "Pedals in gunships and transports: hold UP or DOWN to climb or descend; "
                + "the stick only turns", (touch.pedals & 4) != 0);
        final CheckBox leftFire = check(root, "Left FIRE in seats that cannot move (gunners, passengers)", touch.leftFire);
        boolean hasGyro = ((android.hardware.SensorManager) getSystemService(SENSOR_SERVICE))
                .getDefaultSensor(android.hardware.Sensor.TYPE_GYROSCOPE) != null;
        if (hasGyro) {
            choice(root, "Gyroscope aiming (turn and tilt the phone to aim; on foot and in turrets)",
                    new String[] {"Off", "Always", "Only while zoomed (AIM)"}, touch.gyro, v -> touch.gyro = v);
            slider(root, "Gyroscope speed (%; 100 turns the view as far as the phone)", 25, 300, touch.gyroSpeed,
                    v -> touch.gyroSpeed = v);
        } else {
            note(root, "Gyroscope aiming: this phone has no gyroscope.");
        }
        final CheckBox gyroInvert = check(root, "Invert gyroscope up and down", touch.gyroInvertY);
        final CheckBox hints = check(root, "Control hints (stick legends, one-time tips)", touch.hints);
        final CheckBox invertFlight = check(root, "Flight stick: push up for nose up (off: push up for nose down)", touch.invertFlight);
        final CheckBox haptics = check(root, "Vibrate on button press", touch.haptics);
        Button resetLayout = new Button(this);
        resetLayout.setText("Reset EDIT HUD (every moved, resized, hidden or added touch control goes back)");
        resetLayout.setOnClickListener(v -> {
            File layout = new File(getFilesDir(), TouchLayout.FILE);
            boolean had = layout.exists();
            String text = !had ? "The touch layout had no changes." : layout.delete() ? "Touch layout reset." : "Could not reset.";
            Toast.makeText(this, text, Toast.LENGTH_LONG).show();
        });
        root.addView(resetLayout);

        heading(root, "Controller");
        note(root, "Left stick: move, steer, climb (a part push is slower). Right stick: look, aim, fly. In menus and on "
                + "the spawn screen the left stick moves a pointer: A clicks, B goes back, X is Enter, Y opens the "
                + "keyboard (a right click on the spawn and commander screens) and the right stick scrolls. MORE: the "
                + "d-pad or the left stick picks, A chooses: seats, weapon slots, chat, yes and no, the commander "
                + "screen. A mouse and a keyboard work as on a PC.");
        final TextView padHelp = new TextView(this);
        padHelp.setTextColor(Color.LTGRAY);
        padHelp.setText(touch.pad.describe());
        root.addView(padHelp);
        final Runnable padChanged = () -> {
            padHelp.setText(touch.pad.describe());
            touch.save(this);                            // a changed button is kept without pressing Play
        };
        Button padFoot = new Button(this);
        padFoot.setText("Change the buttons on foot");
        padFoot.setOnClickListener(v -> padButtons(touch.pad, false, padChanged));
        root.addView(padFoot);
        Button padVehicle = new Button(this);
        padVehicle.setText("Change the buttons in vehicles");
        padVehicle.setOnClickListener(v -> padButtons(touch.pad, true, padChanged));
        root.addView(padVehicle);
        Button padReset = new Button(this);
        padReset.setText("Reset the controller's buttons");
        padReset.setOnClickListener(v -> {
            touch.pad.reset();
            padChanged.run();
            Toast.makeText(this, "The controller's buttons are back to the defaults.", Toast.LENGTH_LONG).show();
        });
        root.addView(padReset);
        slider(root, "Right stick look speed on foot (%; turrets and aircraft use the stick speeds above)", 25, 300,
                touch.padLook, v -> touch.padLook = v);
        slider(root, "Stick dead zone (%; raise it if you move or turn without touching the sticks)", 5, 40,
                touch.padDead, v -> touch.padDead = v);
        final CheckBox padAimHold = check(root, "Aim only while the aim button is held (off: a press zooms in, the next one out)", touch.padAimHold);
        final CheckBox padInvertY = check(root, "Right stick: push up to look down (aircraft follow the flight stick setting above)", touch.padInvertY);

        heading(root, "Multiplayer");
        note(root, "LAN games: Multiplayer in the game's menu; phones and PCs on the same Wi-Fi find each other (UDP "
                + "query port 29900). Players need the same game files and app version.");
        note(root, "Online play logs in to an account of the chosen service on the game's login page: create one "
                + "there with CREATE NEW ACCOUNT (use a password you use nowhere else). NovGames runs BF2142's "
                + "online services today; OpenSpy's stopped answering in December 2026. Off: offline and LAN, signed "
                + "in at once as the local player below.");
        choice(root, "Online play", Settings.ONLINE_NAMES, settings.online, v -> settings.online = v);
        TextView nameLabel = new TextView(this);
        nameLabel.setTextColor(Color.WHITE);
        nameLabel.setText("Local player name (offline and LAN; letters, digits, _ - [ ])");
        root.addView(nameLabel);
        final android.widget.EditText nameField = new android.widget.EditText(this);
        nameField.setText(settings.name);
        nameField.setTextColor(Color.WHITE);
        nameField.setSingleLine(true);
        nameField.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        root.addView(nameField);

        heading(root, "Log");
        note(root, "For bug reports: " + new File(getExternalFilesDir(null), "openbf2142.log").getAbsolutePath()
                + " (the run before it is openbf2142.prev.log; a run that crashed or that Android ended also keeps its "
                + "log as openbf2142.crash-<date>.log).");

        final Button play = new Button(this);
        play.setText("Play");
        play.setOnClickListener(v -> {
            touch.crouchToggle = crouchToggle.isChecked();
            touch.rezoom = rezoom.isChecked();
            touch.autoReload = autoReload.isChecked();
            touch.forwardLock = forwardLock.isChecked();
            touch.pedals = (pedalLand.isChecked() ? 1 : 0) | (pedalJet.isChecked() ? 2 : 0) | (pedalHeli.isChecked() ? 4 : 0);
            touch.leftFire = leftFire.isChecked();
            touch.gyroInvertY = gyroInvert.isChecked();
            touch.hints = hints.isChecked();
            touch.haptics = haptics.isChecked();
            touch.invertFlight = invertFlight.isChecked();
            touch.heliTilt = heliTilt.isChecked();
            touch.padAimHold = padAimHold.isChecked();
            touch.padInvertY = padInvertY.isChecked();
            touch.save(this);
            settings.allUnlocks = unlocks.isChecked();
            String typed = nameField.getText().toString().trim();
            if (!typed.matches("[A-Za-z0-9_\\-\\[\\]]{1,20}")) {
                Toast.makeText(this, "Player name: 1-20 letters, digits, _ - [ ]", Toast.LENGTH_LONG).show();
                return;
            }
            settings.name = typed;
            settings.save(this);
            setMod(game, mods.length > 0 ? mods[Math.max(0, Math.min(mods.length - 1, modPick[0]))][0] : "bf2142");
            if (!hasVulkan(this) && !vulkanWarned) {
                // SDL draws through Vulkan on Android; without a driver the game cannot open its window
                vulkanWarned = true;
                new android.app.AlertDialog.Builder(this)
                        .setTitle("No Vulkan driver reported")
                        .setMessage("OpenBF2142 draws with Vulkan (1.0 or newer) and this phone does not report a "
                                + "Vulkan GPU driver, so the game will probably not start. Press Play again to try anyway.")
                        .setPositiveButton("OK", null)
                        .show();
                return;
            }
            play.setEnabled(false);
            play.setText("Preparing...");
            new Thread(() -> {
                String error = null;
                try {
                    prepareRuntime(msg -> runOnUiThread(() -> play.setText(msg)));
                } catch (Exception e) {
                    error = e.toString();
                }
                final String err = error;
                runOnUiThread(() -> {
                    play.setEnabled(true);
                    play.setText("Play");
                    if (err != null) Toast.makeText(this, "Could not prepare the game: " + err, Toast.LENGTH_LONG).show();
                    else startActivity(new Intent(this, GameActivity.class));
                });
            }).start();
        });
        root.addView(play, 2);   // under the title and the build
        String problem = lastRunProblem(new File(getExternalFilesDir(null), "openbf2142.log"));
        if (problem != null) {
            TextView t = new TextView(this);
            t.setText("The last game ended with a problem: " + problem + "\nFor a bug report, attach "
                    + new File(getExternalFilesDir(null), "openbf2142.log").getAbsolutePath());
            t.setTextColor(Color.rgb(255, 170, 120));
            t.setPadding(0, 0, 0, 8);
            root.addView(t, 3);
        }

        Button again = new Button(this);
        again.setText("Import the game files again");
        again.setOnClickListener(v -> importScreen());
        root.addView(again);
        show(root);
    }

    /** The controller's buttons and what they do; a tap on one asks what it should do instead. */
    private void padButtons(PadMap map, boolean inVehicle, Runnable changed) {
        String[] rows = new String[PadMap.BUTTONS];
        for (int b = 0; b < rows.length; b++) rows[b] = PadMap.name(b) + ": " + map.action(b, inVehicle).label;
        new android.app.AlertDialog.Builder(this)
                .setTitle(inVehicle ? "Buttons in vehicles" : "Buttons on foot")
                .setItems(rows, (d, b) -> padAction(map, inVehicle, b, changed))
                .setNegativeButton("Done", null)
                .show();
    }

    private void padAction(PadMap map, boolean inVehicle, int button, Runnable changed) {
        final List<PadMap.Action> actions = PadMap.choices(inVehicle);
        String[] rows = new String[actions.size()];
        for (int i = 0; i < rows.length; i++) rows[i] = actions.get(i).label;
        new android.app.AlertDialog.Builder(this)
                .setTitle(PadMap.name(button) + (inVehicle ? " in vehicles" : " on foot"))
                .setSingleChoiceItems(rows, actions.indexOf(map.action(button, inVehicle)), (d, i) -> {
                    map.set(button, inVehicle, actions.get(i));
                    changed.run();
                    d.dismiss();
                    padButtons(map, inVehicle, changed);
                })
                .setNegativeButton("Cancel", (d, which) -> padButtons(map, inVehicle, changed))
                .show();
    }

    // ---- the runtime the game needs besides the game data --------------------------------------------

    private interface Progress { void say(String text); }

    /** Unpacks the APK's engine tables (assets/engine) and Python's standard library (assets/python-stdlib.zip)
     *  into the app's files, once per build. */
    /** A crash, a GPU that could not be opened, or a game that stopped drawing, from the last run's log. */
    static String lastRunProblem(File log) {
        if (!log.isFile()) return null;
        String found = null;
        try (java.io.RandomAccessFile f = new java.io.RandomAccessFile(log, "r")) {
            long from = Math.max(0, f.length() - 64 * 1024);
            f.seek(from);
            byte[] tail = new byte[(int) (f.length() - from)];
            f.readFully(tail);
            for (String line : new String(tail, java.nio.charset.StandardCharsets.UTF_8).split("\n")) {
                if (line.startsWith("[crash] signal") || line.contains("SDL_CreateGPUDevice:") || line.contains("SDL_ClaimWindowForGPUDevice:")
                        || line.contains(" pipeline: ")
                        || line.startsWith("[watchdog] no frame")) found = line.trim();
                if (line.startsWith("[watchdog] frames again")) found = null;
            }
        } catch (Exception ignored) {
        }
        return found;
    }

    private boolean vulkanWarned;

    /** Vulkan 1.0.3 or newer in hardware (Android's own feature flag). */
    static boolean hasVulkan(android.content.Context context) {
        return context.getPackageManager().hasSystemFeature(
                android.content.pm.PackageManager.FEATURE_VULKAN_HARDWARE_VERSION, 0x400003);
    }

    /** The SoC, CPU ABI and Vulkan version for the log (bug reports from other phones). */
    static String deviceSummary(android.content.Context context) {
        String soc = android.os.Build.HARDWARE;
        if (android.os.Build.VERSION.SDK_INT >= 31) {
            soc = android.os.Build.SOC_MANUFACTURER + " " + android.os.Build.SOC_MODEL + " (" + android.os.Build.HARDWARE + ")";
        }
        String vulkan = "none";
        for (android.content.pm.FeatureInfo f : context.getPackageManager().getSystemAvailableFeatures()) {
            if (android.content.pm.PackageManager.FEATURE_VULKAN_HARDWARE_VERSION.equals(f.name)) {
                vulkan = (f.version >> 22) + "." + ((f.version >> 12) & 0x3ff) + "." + (f.version & 0xfff);
            }
        }
        return android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL + ", SoC " + soc + ", ABI "
                + android.os.Build.SUPPORTED_ABIS[0] + ", Vulkan " + vulkan;
    }

    private void prepareRuntime(Progress progress) throws Exception {
        // singleplayer and co-op at 16, 32 and 64 players in the levels' menus (quick: a few text files)
        MapSizes.apply(game);
        File stamp = new File(getFilesDir(), "runtime.version");
        String version = buildName(this);
        String had = "";
        try (java.io.FileInputStream in = new java.io.FileInputStream(stamp)) {
            had = new String(readAll(in), "UTF-8");
        } catch (Exception ignored) {
        }
        if (had.equals(version) && new File(pythonHome(this), "lib/python3.14/os.py").isFile()) return;
        progress.say("Unpacking the engine...");
        File engine = engineDir(this);
        deleteTree(engine);
        copyAssets("engine", engine);
        progress.say("Unpacking Python...");
        File lib = new File(pythonHome(this), "lib");
        deleteTree(lib);
        lib.mkdirs();
        try (ZipInputStream zip = new ZipInputStream(getAssets().open("python-stdlib.zip"))) {
            byte[] buf = new byte[1 << 16];
            for (ZipEntry e; (e = zip.getNextEntry()) != null; ) {
                File out = new File(lib, e.getName());
                if (!out.getCanonicalPath().startsWith(lib.getCanonicalPath())) continue;
                if (e.isDirectory()) {
                    out.mkdirs();
                    continue;
                }
                out.getParentFile().mkdirs();
                try (OutputStream os = new FileOutputStream(out)) {
                    for (int n; (n = zip.read(buf)) > 0; ) os.write(buf, 0, n);
                }
            }
        }
        try (FileOutputStream out = new FileOutputStream(stamp)) {
            out.write(version.getBytes("UTF-8"));
        }
    }

    private void copyAssets(String path, File dest) throws Exception {
        String[] kids = getAssets().list(path);
        if (kids == null || kids.length == 0) {
            dest.getParentFile().mkdirs();
            try (InputStream in = getAssets().open(path); OutputStream out = new FileOutputStream(dest)) {
                byte[] buf = new byte[1 << 16];
                for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
            }
            return;
        }
        dest.mkdirs();
        for (String k : kids) copyAssets(path + "/" + k, new File(dest, k));
    }

    private static byte[] readAll(InputStream in) throws Exception {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
        return out.toByteArray();
    }

    private static void deleteTree(File f) {
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) deleteTree(k);
        f.delete();
    }

    // ---- mods ------------------------------------------------------------------------------------

    /** The mod the launcher picked (game folder's .mod), "bf2142" by default. */
    static String mod(File game) {
        try (java.io.FileInputStream in = new java.io.FileInputStream(new File(game, ".mod"))) {
            String m = new String(readAll(in), "ISO-8859-1").trim();
            if (m.matches("[A-Za-z0-9_.-]+") && new File(game, "mods/" + m).isDirectory()) return m;
        } catch (Exception ignored) {
        }
        return "bf2142";
    }

    static void setMod(File game, String mod) {
        try (FileOutputStream out = new FileOutputStream(new File(game, ".mod"))) {
            out.write(mod.getBytes("ISO-8859-1"));
        } catch (Exception ignored) {
        }
    }

    /** Every mod of the game folder (mods/&lt;folder&gt; with a Mod.desc), Battlefield 2142 first: {folder, name}. */
    static String[][] mods(File game) {
        List<String[]> out = new ArrayList<>();
        File[] dirs = new File(game, "mods").listFiles();
        if (dirs == null) dirs = new File[0];
        java.util.Arrays.sort(dirs, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
        for (File d : dirs) {
            String folder = d.getName();
            if (!d.isDirectory() || !folder.matches("[A-Za-z0-9_.-]+")) continue;
            boolean desc = false;
            File[] files = d.listFiles();
            if (files != null) for (File f : files) if (f.getName().equalsIgnoreCase("mod.desc")) desc = true;
            if (!desc) continue;
            String[] entry = {folder, folder.equalsIgnoreCase("bf2142") ? "Battlefield 2142" : folder.replace('_', ' ')};
            if (folder.equalsIgnoreCase("bf2142")) out.add(0, entry);
            else out.add(entry);
        }
        return out.toArray(new String[0][]);
    }

    // ---- small UI pieces ---------------------------------------------------------------------------

    private LinearLayout column() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setPadding(64, 32, 64, 32);
        root.setBackgroundColor(BACKGROUND);
        return root;
    }

    private void show(LinearLayout root) {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(BACKGROUND);
        scroll.addView(root);
        setContentView(scroll);
    }

    private TextView title() {
        TextView title = new TextView(this);
        title.setText("OpenBF2142");
        title.setTextSize(26);
        title.setTextColor(ACCENT);
        title.setGravity(Gravity.CENTER);
        return title;
    }

    private void heading(LinearLayout root, String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(ACCENT);
        t.setTextSize(17);
        t.setPadding(0, 28, 0, 4);
        root.addView(t);
    }

    private void note(LinearLayout root, String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(Color.LTGRAY);
        t.setPadding(0, 0, 0, 8);
        root.addView(t);
    }

    private interface IntSink { void set(int value); }

    private void slider(LinearLayout root, final String name, final int min, int max, int value, final IntSink sink) {
        final TextView label = new TextView(this);
        label.setTextColor(Color.WHITE);
        value = Math.max(min, Math.min(max, value));
        label.setText(name + ": " + value);
        root.addView(label);
        SeekBar bar = new SeekBar(this);
        bar.setMax(max - min);
        bar.setProgress(value - min);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar b, int p, boolean user) {
                sink.set(p + min);
                label.setText(name + ": " + (p + min));
            }
            @Override public void onStartTrackingTouch(SeekBar b) {}
            @Override public void onStopTrackingTouch(SeekBar b) {}
        });
        root.addView(bar);
    }

    private int choiceIds = 1000;

    private void choice(LinearLayout root, String name, String[] options, int value, final IntSink sink) {
        TextView label = new TextView(this);
        label.setTextColor(Color.WHITE);
        label.setText(name);
        root.addView(label);
        RadioGroup group = new RadioGroup(this);
        boolean longLabels = false;
        for (String o : options) if (o.length() > 30) longLabels = true;
        group.setOrientation(options.length > 3 || longLabels ? RadioGroup.VERTICAL : RadioGroup.HORIZONTAL);
        final int base = choiceIds;
        choiceIds += 100;
        for (int i = 0; i < options.length; i++) {
            RadioButton r = new RadioButton(this);
            r.setId(base + i);
            r.setText(options[i]);
            r.setTextColor(Color.WHITE);
            group.addView(r);
        }
        group.check(base + Math.max(0, Math.min(options.length - 1, value)));
        group.setOnCheckedChangeListener((g, id) -> sink.set(id - base));
        root.addView(group);
    }

    private CheckBox check(LinearLayout root, String text, boolean checked) {
        CheckBox box = new CheckBox(this);
        box.setText(text);
        box.setTextColor(Color.WHITE);
        box.setChecked(checked);
        root.addView(box);
        return box;
    }
}
