package io.github.sami16kazah.openbf2142;

import static io.github.sami16kazah.openbf2142.PadMap.Action.*;

import java.util.ArrayList;
import java.util.List;

/**
 * What a gamepad's buttons do, on foot and in vehicles (the launcher's Controller section), and how its sticks are
 * read. FpsPad does the actions. Pure Java, so tools/test_controls.sh runs it on a PC.
 */
final class PadMap {
    private static final int F = 1, V = 2, FV = 3;      // it makes sense on foot, in vehicles, in both

    /** What a button can do; `id` is its name in the settings, `label` the launcher's. */
    enum Action {
        NONE("none", "Nothing", FV),
        FIRE("fire", "Fire", FV),
        AIM("aim", "Aim / second weapon", FV),
        JUMP("jump", "Jump (opens the parachute in a fall)", F),
        CROUCH("crouch", "Crouch", F),
        PRONE("prone", "Lie down / get up", F),
        SPRINT("sprint", "Sprint until you stop / steady the scope", F),
        BOOST("boost", "Boost / walker run (hold)", V),
        RELOAD("reload", "Reload", FV),
        USE("use", "Use, enter / leave a vehicle", FV),
        NEXT_WEAPON("next", "Next weapon", FV),
        LAST_WEAPON("last", "Previous weapon", FV),
        FLARES("flares", "Flares / smoke (reload in seats without)", V),
        NEXT_SEAT("seatup", "Next free seat", V),
        PREV_SEAT("seatdown", "Previous free seat", V),
        LOOK("look", "Free look / walker crouch (hold)", V),
        CAMERA("camera", "Camera", FV),
        KIT("kit", "Pick up / drop a kit", F),
        RADIO("radio", "Radio (hold, point, let go)", FV),
        ORDERS("orders", "Squad orders (hold, point, let go)", FV),
        MAP("map", "Big map", FV),
        MAP_ZOOM("mapzoom", "Minimap zoom", FV),
        MORE("more", "MORE: every other action", FV),
        SCORE("score", "Scoreboard (hold)", FV),
        MORE_SCORE("morescore", "MORE (tap) / scoreboard (hold)", FV),
        SPAWN("spawn", "Kit, squad and spawn screen", FV),
        COMMANDER("commander", "Commander screen", FV),
        YES("yes", "Answer yes", FV),
        NO("no", "Answer no", FV),
        MENU("menu", "Game menu", FV),
        SLOT1("slot1", "Weapon slot 1", FV), SLOT2("slot2", "Weapon slot 2", FV), SLOT3("slot3", "Weapon slot 3", FV),
        SLOT4("slot4", "Weapon slot 4", FV), SLOT5("slot5", "Weapon slot 5", FV), SLOT6("slot6", "Weapon slot 6", FV),
        SLOT7("slot7", "Weapon slot 7", FV), SLOT8("slot8", "Weapon slot 8", FV);

        final String id, label;
        private final int where;

        Action(String id, String label, int where) {
            this.id = id;
            this.label = label;
            this.where = where;
        }

        /** The weapon slot of SLOT1..SLOT8, else 0. */
        int slot() { return ordinal() >= SLOT1.ordinal() ? ordinal() - SLOT1.ordinal() + 1 : 0; }

        static Action byId(String id) {
            for (Action a : values()) if (a.id.equals(id)) return a;
            return null;
        }
    }

    static final int A = 0, B = 1, X = 2, Y = 3, LB = 4, RB = 5, LT = 6, RT = 7, LS = 8, RS = 9, VIEW = 10, START = 11,
            UP = 12, DOWN = 13, LEFT = 14, RIGHT = 15, BUTTONS = 16;
    static final String[] NAMES = {"A (Cross)", "B (Circle)", "X (Square)", "Y (Triangle)", "LB (L1)", "RB (R1)",
            "LT (L2)", "RT (R2)", "Left stick click", "Right stick click", "View / Select", "Menu / Start", "D-pad up",
            "D-pad down", "D-pad left", "D-pad right"};
    private static final String[] IDS = {"a", "b", "x", "y", "lb", "rb", "lt", "rt", "ls", "rs", "view", "start", "up",
            "down", "left", "right"};
    private static final Action[] FOOT = {JUMP, CROUCH, RELOAD, USE, RADIO, NEXT_WEAPON, AIM, FIRE, SPRINT, LAST_WEAPON,
            MORE_SCORE, MENU, PRONE, KIT, ORDERS, MAP};
    private static final Action[] VEHICLE = {BOOST, LOOK, FLARES, USE, RADIO, NEXT_WEAPON, AIM, FIRE, BOOST, CAMERA,
            MORE_SCORE, MENU, NEXT_SEAT, PREV_SEAT, ORDERS, MAP};

    private final Action[] foot = FOOT.clone(), vehicle = VEHICLE.clone();

    Action action(int button, boolean inVehicle) { return (inVehicle ? vehicle : foot)[button]; }

    void set(int button, boolean inVehicle, Action action) { (inVehicle ? vehicle : foot)[button] = action; }

    /** The first button that does one of these there, or -1. */
    int find(boolean inVehicle, Action... any) {
        for (int b = 0; b < BUTTONS; b++) for (Action a : any) if (action(b, inVehicle) == a) return b;
        return -1;
    }

    /** A button's name on an Xbox and a PlayStation pad; null for no button (-1). */
    static String name(int button) { return button < 0 ? null : NAMES[button]; }

    void reset() {
        System.arraycopy(FOOT, 0, foot, 0, BUTTONS);
        System.arraycopy(VEHICLE, 0, vehicle, 0, BUTTONS);
    }

    /** What the launcher offers for a button there. */
    static List<Action> choices(boolean inVehicle) {
        List<Action> out = new ArrayList<>();
        for (Action a : Action.values()) if ((a.where & (inVehicle ? V : F)) != 0) out.add(a);
        return out;
    }

    /** Every button and what it does, a line each. */
    String describe() {
        StringBuilder out = new StringBuilder();
        for (int b = 0; b < BUTTONS; b++) {
            out.append(b > 0 ? "\n" : "").append(NAMES[b]).append(": ").append(foot[b].label);
            if (vehicle[b] != foot[b]) out.append(" \u00B7 in vehicles: ").append(vehicle[b].label);
        }
        return out.toString();
    }

    /** The buttons that differ from the defaults, for the settings: "a=jump/boost x=reload/flares". */
    String write() {
        StringBuilder out = new StringBuilder();
        for (int b = 0; b < BUTTONS; b++) {
            if (foot[b] == FOOT[b] && vehicle[b] == VEHICLE[b]) continue;
            if (out.length() > 0) out.append(' ');
            out.append(IDS[b]).append('=').append(foot[b].id).append('/').append(vehicle[b].id);
        }
        return out.toString();
    }

    /** What write() gave; a button or action it does not know (another version's) keeps its default. */
    static PadMap read(String text) {
        PadMap map = new PadMap();
        for (String item : (text == null ? "" : text).trim().split("\\s+")) {
            int eq = item.indexOf('='), slash = item.indexOf('/');
            if (eq < 0 || slash < eq) continue;
            for (int b = 0; b < BUTTONS; b++) {
                if (!IDS[b].equals(item.substring(0, eq))) continue;
                Action f = Action.byId(item.substring(eq + 1, slash)), v = Action.byId(item.substring(slash + 1));
                if (f != null) map.foot[b] = f;
                if (v != null) map.vehicle[b] = v;
            }
        }
        return map;
    }

    /** A stick past a round dead zone, the rest of its travel stretched to the full 0..1: {x, y}. */
    static float[] stick(float x, float y, float dead) {
        float len = (float) Math.sqrt(x * x + y * y);
        if (len <= dead) return new float[] {0f, 0f};
        float k = Math.min(1f, (len - dead) / (1f - dead)) / len;
        return new float[] {x * k, y * k};
    }

    /** What to multiply a stick by to aim with it: a push u then gives 0.3 u + 0.7 u^3, fine near the centre and
     *  full at the rim, along its own direction. */
    static float curve(float x, float y) {
        return 0.3f + 0.7f * Math.min(1f, x * x + y * y);
    }
}
