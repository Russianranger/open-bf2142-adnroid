package io.github.sami16kazah.openbf2142;

import java.io.File;

/**
 * The launcher's graphics quality: BF2142's Low / Medium / High video presets, with texture size and the
 * drawing resolution to match a phone.
 * <ul>
 * <li>BF2142_TEXTURE_SKIP: the phone's GPU has no DXT (BC) textures, so the engine unpacks them on load (4-8
 * times the memory); big textures lose this many top mip levels (Low 2, Medium 1: a quarter of the memory).</li>
 * <li>BF2142_RENDER_SCALE: the frame is drawn at this part of the screen's size and scaled up.</li>
 * <li>Every profile's Video.con takes the preset's quality rows.</li>
 * </ul>
 */
final class Graphics {
    static final String[] NAMES = {"Low", "Medium", "High"};
    static final int DEFAULT = 1;
    private static final int[] TEXTURE_SKIP = {2, 1, 0};
    private static final int[] RENDER_SCALE = {50, 67, 85};
    private static final String[] VIEW_DISTANCE = {"0.7", "0.85", "1"};
    private static final String[] ROWS = {"TerrainQuality", "GeometryQuality", "LightingQuality",
            "DynamicLightingQuality", "DynamicShadowsQuality", "EffectsQuality", "TextureQuality", "TextureFilteringQuality"};
    // the game's presets (MenuBindings::applyVideoScheme), with dynamic shadows off below High
    private static final int[][] VALUES = {
            {1, 1, 1, 0, 0, 1, 2, 1},
            {2, 2, 2, 2, 0, 2, 3, 2},
            {3, 3, 3, 3, 2, 3, 3, 3},
    };

    private Graphics() {}

    static int textureSkip(int preset) { return TEXTURE_SKIP[preset]; }

    /** The launcher's own render scale (per cent) when set, else the preset's. */
    static String renderScale(int preset, int override) {
        int percent = override > 0 ? override : RENDER_SCALE[preset];
        return String.format(java.util.Locale.ROOT, "%.2f", Math.max(30, Math.min(100, percent)) / 100f);
    }

    static int defaultRenderScale(int preset) { return RENDER_SCALE[preset]; }

    /** Every profile (home/bf2142-recomp/Profiles/*) takes the preset (rows not named here stay). */
    static void applyToProfiles(File home, int preset) {
        ProfileFiles.edit(home, "Video.con", (name, line) -> {
            for (int i = 0; i < ROWS.length; i++)
                if (name.equalsIgnoreCase("VideoSettings.set" + ROWS[i])) return "VideoSettings.set" + ROWS[i] + " " + VALUES[preset][i];
            if (name.equalsIgnoreCase("VideoSettings.setVideoOptionScheme")) return "VideoSettings.setVideoOptionScheme " + preset;
            if (name.equalsIgnoreCase("VideoSettings.setViewDistanceScale")) return "VideoSettings.setViewDistanceScale " + VIEW_DISTANCE[preset];
            if (name.equalsIgnoreCase("VideoSettings.setAntialiasing")) return "VideoSettings.setAntialiasing Off";
            return line;
        });
    }
}
