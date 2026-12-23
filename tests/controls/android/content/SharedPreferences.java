package android.content;

public interface SharedPreferences {
    int getInt(String key, int otherwise);
    boolean getBoolean(String key, boolean otherwise);
    String getString(String key, String otherwise);
    Editor edit();

    interface Editor {
        Editor putInt(String key, int v);
        Editor putBoolean(String key, boolean v);
        Editor putString(String key, String v);
        boolean commit();
        void apply();
    }
}
