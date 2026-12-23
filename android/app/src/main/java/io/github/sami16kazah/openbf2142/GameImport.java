package io.github.sami16kazah.openbf2142;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.DocumentsContract;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * The game data import. The player picks a folder on the phone holding either
 * <ul>
 * <li>their Battlefield 2142 installer (the DVD's Setup folder with data1.hdr, data1.cab and data2.cab, and
 * beside it BF2142_Update_1.50.exe and BF2142_Patch_1.51.exe): the files are read in place (through their
 * descriptors) by libbf2142import (tools/isextract: InstallShield cabinets, RTPatch deltas). Nothing is run; or</li>
 * <li>an installed Battlefield 2142 1.51 (the folder holding "mods" and "python"): copied as it is, without the
 * Windows programs.</li>
 * </ul>
 * The result is the game folder, Android/data/io.github.sami16kazah.openbf2142/files/game.
 */
final class GameImport {
    interface Listener {
        void onLine(String line);
        void onProgress(String part, int done, int total, String file);
    }

    static {
        System.loadLibrary("bf2142import");
    }

    private static native int nativeImport(String[] names, String[] paths, String out, boolean movies, Listener listener);

    static final int OK = 0, NO_INSTALLER = 1, BAD_CABINET = 2, WRITE_FAILED = 3, NO_PATCH = 4;

    private final Context context;
    private final Uri tree;

    GameImport(Context context, Uri tree) {
        this.context = context;
        this.tree = tree;
    }

    /** {document id, display name, mime type} of a folder's children. */
    String[][] list(String docId) {
        Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId);
        String[] cols = {DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE};
        try (Cursor c = context.getContentResolver().query(children, cols, null, null, null)) {
            if (c == null) return new String[0][];
            String[][] out = new String[c.getCount()][];
            int i = 0;
            while (c.moveToNext()) out[i++] = new String[] {c.getString(0), c.getString(1), c.getString(2)};
            return out;
        }
    }

    static boolean isDir(String[] k) {
        return DocumentsContract.Document.MIME_TYPE_DIR.equals(k[2]);
    }

    String root() {
        return DocumentsContract.getTreeDocumentId(tree);
    }

    /** An installed game: a folder with "mods" (holding bf2142) and "python", the picked one or up to two below. */
    String findInstalled(String docId, int depth) {
        String[][] kids = list(docId);
        boolean mods = false, python = false;
        for (String[] k : kids) {
            if (!isDir(k)) continue;
            if (k[1].equalsIgnoreCase("mods")) mods = true;
            if (k[1].equalsIgnoreCase("python")) python = true;
        }
        if (mods && python) return docId;
        if (depth >= 2) return null;
        for (String[] k : kids) {
            if (!isDir(k)) continue;
            String hit = findInstalled(k[0], depth + 1);
            if (hit != null) return hit;
        }
        return null;
    }

    /** The installer's files by name (searched up to four folders deep): {name, document id}. */
    List<String[]> findInstaller(String docId, int depth, List<String[]> out) {
        for (String[] k : list(docId)) {
            if (isDir(k)) {
                if (depth < 4) findInstaller(k[0], depth + 1, out);
                continue;
            }
            String n = k[1].toLowerCase(java.util.Locale.ROOT);
            boolean cab = n.equals("data1.hdr") || n.equals("data1.cab") || n.equals("data2.cab");
            boolean exe = n.endsWith(".exe") && ((n.contains("1.50") && n.contains("update")) || (n.contains("1.51") && n.contains("patch")));
            if (cab || exe) out.add(new String[] {k[1], k[0]});
        }
        return out;
    }

    /** Unpacks the installer into `out`; returns the native result (OK, NO_INSTALLER, ...). */
    int fromInstaller(List<String[]> files, File out, boolean movies, Listener listener) throws Exception {
        List<ParcelFileDescriptor> open = new ArrayList<>();
        try {
            String[] names = new String[files.size()];
            String[] paths = new String[files.size()];
            for (int i = 0; i < files.size(); i++) {
                Uri doc = DocumentsContract.buildDocumentUriUsingTree(tree, files.get(i)[1]);
                ParcelFileDescriptor fd = context.getContentResolver().openFileDescriptor(doc, "r");
                if (fd == null) throw new Exception("cannot open " + files.get(i)[0]);
                open.add(fd);
                names[i] = files.get(i)[0];
                paths[i] = "fd:" + fd.getFd();   // read through the descriptor (scoped storage)
            }
            return nativeImport(names, paths, out.getAbsolutePath(), movies, listener);
        } finally {
            for (ParcelFileDescriptor fd : open) {
                try {
                    fd.close();
                } catch (Exception ignored) {
                }
            }
        }
    }

    /** Copies an installed game (its folder `docId`) into `out`, without the Windows programs. */
    void fromInstalled(String docId, File out, Listener listener) throws Exception {
        long[] copied = new long[1];
        for (String[] k : list(docId)) {
            if (isDir(k)) {
                String n = k[1].toLowerCase(java.util.Locale.ROOT);
                if (n.equals("mods") || n.equals("python") || n.equals("settings") || n.equals("admin"))
                    copyTree(k[0], new File(out, k[1]), copied, listener);
            } else if (!isWindowsProgram(k[1])) {
                copyFile(k, new File(out, k[1]), copied, listener);
            }
        }
    }

    /** A mod: the picked folder, or one up to two below it, holding a Mod.desc: {document id, folder name}. */
    String[] findMod(String docId, String name, int depth) {
        String[][] kids = list(docId);
        for (String[] k : kids) if (!isDir(k) && k[1].equalsIgnoreCase("mod.desc")) return new String[] {docId, name};
        if (depth >= 2) return null;
        for (String[] k : kids) {
            if (!isDir(k)) continue;
            String[] hit = findMod(k[0], k[1], depth + 1);
            if (hit != null) return hit;
        }
        return null;
    }

    /** The picked folder's own name. */
    String rootName() {
        Uri doc = DocumentsContract.buildDocumentUriUsingTree(tree, root());
        try (Cursor c = context.getContentResolver().query(doc,
                new String[] {DocumentsContract.Document.COLUMN_DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) return c.getString(0);
        } catch (Exception ignored) {
        }
        return "mod";
    }

    /** Copies a mod's folder into `dest` (game/mods/<name>), without Windows programs. */
    void fromMod(String docId, File dest, Listener listener) throws Exception {
        copyTree(docId, dest, new long[1], listener);
    }

    private static boolean isWindowsProgram(String name) {
        String n = name.toLowerCase(java.util.Locale.ROOT);
        return n.endsWith(".exe") || n.endsWith(".dll") || n.endsWith(".ocx") || n.endsWith(".sys");
    }

    private void copyTree(String docId, File dest, long[] copied, Listener listener) throws Exception {
        if (!dest.isDirectory() && !dest.mkdirs()) throw new Exception("cannot create " + dest);
        for (String[] k : list(docId)) {
            File out = new File(dest, k[1]);
            if (isDir(k)) copyTree(k[0], out, copied, listener);
            else if (!isWindowsProgram(k[1])) copyFile(k, out, copied, listener);
        }
    }

    private void copyFile(String[] k, File out, long[] copied, Listener listener) throws Exception {
        Uri doc = DocumentsContract.buildDocumentUriUsingTree(tree, k[0]);
        try (InputStream in = context.getContentResolver().openInputStream(doc); OutputStream os = new FileOutputStream(out)) {
            byte[] buf = new byte[1 << 20];
            int n;
            while ((n = in.read(buf)) > 0) {
                os.write(buf, 0, n);
                copied[0] += n;
            }
        }
        listener.onProgress("copy", (int) (copied[0] >> 20), 0, k[1]);
    }
}
