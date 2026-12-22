package io.github.sami16kazah.openbf2142;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Singleplayer and co-op at 16, 32 and 64 players. The retail levels ship their bot layers (gpm_sp, gpm_coop)
 * at 16 players only; the engine plays a missing 32 or 64 bot layer with the 16 one and more bots (main.cpp,
 * "[OpenBF2142 port] Bot games at every size"). This lists those sizes in each level's Info/&lt;level&gt;.desc so
 * the game's menus offer them. The archives stay untouched (LAN and online content checks see the retail
 * files). Idempotent; the same edit as tools/map_sizes.py on a PC.
 */
final class MapSizes {
    private static final String[] SIZES = {"16", "32", "64"};
    private static final Pattern MODE = Pattern.compile("(<mode\\s+type=\"(gpm_sp|gpm_coop)\"\\s*>)(.*?)(</mode>)",
            Pattern.DOTALL | Pattern.CASE_INSENSITIVE);
    private static final Pattern MAPTYPE = Pattern.compile(
            "[ \\t]*<maptype\\b[^>]*players=\"(\\d+)\"[^>]*>.*?</maptype>[ \\t]*\\r?\\n?", Pattern.DOTALL | Pattern.CASE_INSENSITIVE);

    private MapSizes() {}

    /** Edits every level of every mod; returns how many changed. */
    static int apply(File game) {
        int changed = 0;
        File[] mods = new File(game, "mods").listFiles();
        if (mods == null) return 0;
        for (File mod : mods) {
            File levels = child(mod, "levels");
            File[] list = levels != null ? levels.listFiles() : null;
            if (list == null) continue;
            for (File level : list) {
                File info = child(level, "info");
                File desc = info != null ? child(info, level.getName() + ".desc") : null;
                if (desc == null || !desc.isFile()) continue;
                try {
                    String text = read(desc);
                    String edited = edit(text);
                    if (!edited.equals(text)) {
                        try (FileOutputStream out = new FileOutputStream(desc)) {
                            out.write(edited.getBytes(StandardCharsets.ISO_8859_1));
                        }
                        changed++;
                    }
                } catch (Exception ignored) {
                }
            }
        }
        return changed;
    }

    static String edit(String text) {
        Matcher m = MODE.matcher(text);
        StringBuffer out = new StringBuffer();
        while (m.find()) {
            String body = m.group(3);
            Matcher t = MAPTYPE.matcher(body);
            Set<String> sizes = new HashSet<>();
            String base = null;
            while (t.find()) {
                sizes.add(t.group(1));
                if (t.group(1).equals("16") && base == null) base = t.group(0);
            }
            String replacement = m.group(0);
            if (base != null) {
                StringBuilder add = new StringBuilder();
                for (String size : SIZES)
                    if (!sizes.contains(size)) add.append(base.replaceFirst("players=\"16\"", "players=\"" + size + "\""));
                if (add.length() > 0) {
                    if (add.charAt(add.length() - 1) != '\n') add.append('\n');
                    String end = rstripBlanks(body);
                    String indent = body.substring(end.length());
                    replacement = m.group(1) + end + add + indent + m.group(4);
                }
            }
            m.appendReplacement(out, Matcher.quoteReplacement(replacement));
        }
        m.appendTail(out);
        return out.toString();
    }

    private static String rstripBlanks(String s) {
        int n = s.length();
        while (n > 0 && (s.charAt(n - 1) == ' ' || s.charAt(n - 1) == '\t')) n--;
        return s.substring(0, n);
    }

    private static File child(File dir, String name) {
        File[] kids = dir.listFiles();
        if (kids != null) for (File k : kids) if (k.getName().equalsIgnoreCase(name)) return k;
        return null;
    }

    private static String read(File f) throws Exception {
        try (FileInputStream in = new FileInputStream(f)) {
            byte[] b = new byte[(int) f.length()];
            int off = 0;
            for (int n; off < b.length && (n = in.read(b, off, b.length - off)) > 0; ) off += n;
            return new String(b, 0, off, StandardCharsets.ISO_8859_1);
        }
    }

    static List<String> sizes() {
        List<String> l = new ArrayList<>();
        for (String s : SIZES) l.add(s);
        return l;
    }
}
