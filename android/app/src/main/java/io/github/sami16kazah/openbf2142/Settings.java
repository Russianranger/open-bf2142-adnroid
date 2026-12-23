package io.github.sami16kazah.openbf2142;

import android.content.Context;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.Properties;

/** The launcher's settings (files/launcher.properties): what the game and the touch controls read at start. */
final class Settings {
    int bots = 15;          // bots in singleplayer and co-op games the phone hosts (GeneralSettings.MaxBots)
    int botSkill = 75;      // per cent (GeneralSettings.BotSkill); at 50 bots hit 5 % of their shots, at 90 9 %
    boolean allUnlocks = true;
    int graphics = Graphics.DEFAULT;
    int renderScale = 0;    // per cent of the screen the frame is drawn at; 0: the graphics setting's
    /** Online play: ONLINE_OFF (offline and LAN, signed in at once as the local account `name`), or an account
     *  service the game's login page logs in to. OpenSpy's BF2142 services stopped answering in December 2026. */
    static final int ONLINE_OFF = 0, ONLINE_NOVGAMES = 1, ONLINE_OPENSPY = 2;
    static final String[] ONLINE_NAMES = {"Off (offline and LAN)", "NovGames", "OpenSpy"};
    int online = ONLINE_OFF;
    /** Singleplayer and co-op at 32 and 64 players: BIG_LAYOUT plays the map's real 32/64 layout (its control
     *  points, bases and vehicles; bots only where DICE's bot navigation leads, around the middle control points),
     *  BIG_BOT_AREA the 16-player bot layer, more bots, with the whole map open to the player. */
    static final int BIG_LAYOUT = 0, BIG_BOT_AREA = 1;
    int bigMaps = BIG_LAYOUT;
    /** The local account and soldier name for offline play (made the first time). */
    String name = "Player";
    int fpsCap = 60;        // frames a second at most (0: the screen's rate); a 120 Hz screen draws menus at 120
    boolean movies = false; // the intro movies (not played on Android yet: no Bink decoder)

    private static File file(Context c) {
        return new File(c.getExternalFilesDir(null), "launcher.properties");
    }

    static Settings load(Context c) {
        Settings s = new Settings();
        Properties p = new Properties();
        try (FileInputStream in = new FileInputStream(file(c))) {
            p.load(in);
        } catch (Exception ignored) {
            return s;
        }
        s.bots = clamp(num(p, "bots", s.bots), 0, 255); // BF2142's own limit (BF2: 63)
        s.botSkill = clamp(num(p, "botSkill", s.botSkill), 0, 100);
        s.allUnlocks = num(p, "allUnlocks", 1) != 0;
        s.graphics = clamp(num(p, "graphics", s.graphics), 0, Graphics.NAMES.length - 1);
        s.renderScale = clamp(num(p, "renderScale", 0), 0, 100);
        s.online = clamp(num(p, "online", 0), 0, ONLINE_NAMES.length - 1);
        s.bigMaps = clamp(num(p, "bigMaps", BIG_LAYOUT), BIG_LAYOUT, BIG_BOT_AREA);
        String n = p.getProperty("name", s.name).trim();
        if (n.matches("[A-Za-z0-9_\\-\\[\\]]{1,20}")) s.name = n;
        s.movies = num(p, "movies", 0) != 0;
        s.fpsCap = num(p, "fpsCap", s.fpsCap);
        if (s.fpsCap != 0 && s.fpsCap != 30 && s.fpsCap != 45 && s.fpsCap != 60) s.fpsCap = 60;
        return s;
    }

    void save(Context c) {
        Properties p = new Properties();
        p.setProperty("bots", Integer.toString(bots));
        p.setProperty("botSkill", Integer.toString(botSkill));
        p.setProperty("allUnlocks", allUnlocks ? "1" : "0");
        p.setProperty("graphics", Integer.toString(graphics));
        p.setProperty("renderScale", Integer.toString(renderScale));
        p.setProperty("online", Integer.toString(online));
        p.setProperty("bigMaps", Integer.toString(bigMaps));
        p.setProperty("name", name);
        p.setProperty("movies", movies ? "1" : "0");
        p.setProperty("fpsCap", Integer.toString(fpsCap));
        try (FileOutputStream out = new FileOutputStream(file(c))) {
            p.store(out, "OpenBF2142 launcher");
        } catch (Exception ignored) {
        }
    }

    private static int num(Properties p, String key, int fallback) {
        try {
            return Integer.parseInt(p.getProperty(key, Integer.toString(fallback)).trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
