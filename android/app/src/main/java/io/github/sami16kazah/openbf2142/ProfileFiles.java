package io.github.sami16kazah.openbf2142;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;

/** Rewrites rows of the game's profile files (home/bf2142-recomp/Profiles/&lt;profile&gt;/&lt;file&gt;). */
final class ProfileFiles {
    interface Row {
        /** The row to write for `line`, whose first word is `name`. */
        String rewrite(String name, String line);
    }

    private ProfileFiles() {}

    static File profiles(File home) {
        return new File(home, "bf2142-recomp/Profiles");
    }

    static void edit(File home, String file, Row row) {
        File[] profiles = profiles(home).listFiles();
        if (profiles == null) return;
        for (File profile : profiles) {
            File con = new File(profile, file);
            if (!con.isFile()) continue;
            try {
                List<String> lines = new ArrayList<>();
                try (java.io.BufferedReader in = new java.io.BufferedReader(
                        new java.io.InputStreamReader(new FileInputStream(con), "ISO-8859-1"))) {
                    for (String line; (line = in.readLine()) != null; ) lines.add(line);
                }
                StringBuilder out = new StringBuilder();
                for (String line : lines) {
                    String name = line.trim().split("\\s+")[0];
                    out.append(row.rewrite(name, line)).append('\n');
                }
                try (FileOutputStream w = new FileOutputStream(con)) {
                    w.write(out.toString().getBytes("ISO-8859-1"));
                }
            } catch (Exception ignored) {
            }
        }
    }
}
