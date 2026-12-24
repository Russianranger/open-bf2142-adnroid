package android.content;

import java.io.File;
import java.util.HashMap;
import java.util.Map;

public class Context {
    public static final int MODE_PRIVATE = 0;
    public static final Map<String, Object> PREFS = new HashMap<>();

    public android.content.res.Resources getResources() { return new android.content.res.Resources(); }

    public File getFilesDir() { return new File(System.getProperty("java.io.tmpdir"), "no-touch-layout-here"); }

    public SharedPreferences getSharedPreferences(String name, int mode) {
        return new SharedPreferences() {
            private Object get(String key, Object otherwise) {
                Object v = PREFS.get(key);
                return v != null ? v : otherwise;
            }
            @Override public int getInt(String key, int otherwise) { return (Integer) get(key, otherwise); }
            @Override public boolean getBoolean(String key, boolean otherwise) { return (Boolean) get(key, otherwise); }
            @Override public String getString(String key, String otherwise) { return (String) get(key, otherwise); }
            @Override public Editor edit() {
                return new Editor() {
                    @Override public Editor putInt(String key, int v) { PREFS.put(key, v); return this; }
                    @Override public Editor putBoolean(String key, boolean v) { PREFS.put(key, v); return this; }
                    @Override public Editor putString(String key, String v) { PREFS.put(key, v); return this; }
                    @Override public boolean commit() { return true; }
                    @Override public void apply() {}
                };
            }
        };
    }
}
