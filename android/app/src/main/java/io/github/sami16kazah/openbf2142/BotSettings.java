package io.github.sami16kazah.openbf2142;

import java.io.File;

/** The launcher's bots: every profile's General.con gets the count and skill the game's singleplayer and
 *  co-op games use (GeneralSettings.MaxBots, BotSkill; the count is of bots, without the human players). */
final class BotSettings {
    private BotSettings() {}

    static void applyToProfiles(File home, int bots, int skillPercent) {
        final String skill = String.format(java.util.Locale.ROOT, "%.2f", skillPercent / 100f);
        ProfileFiles.edit(home, "General.con", (name, line) -> {
            if (name.equalsIgnoreCase("GeneralSettings.setMaxBots")) return "GeneralSettings.setMaxBots " + bots;
            if (name.equalsIgnoreCase("GeneralSettings.setMaxBotsIncludeHumans")) return "GeneralSettings.setMaxBotsIncludeHumans 0";
            if (name.equalsIgnoreCase("GeneralSettings.setBotSkill")) return "GeneralSettings.setBotSkill " + skill;
            if (name.equalsIgnoreCase("GeneralSettings.setUseBots")) return "GeneralSettings.setUseBots 1";
            return line;
        });
    }
}
