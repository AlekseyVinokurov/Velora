package android.content;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.Properties;

/** Host-only preference double: editor transactions, failed commits and separate JVM restoration. */
public class SharedPreferences {
    private final Properties values = new Properties();
    private final File file;
    public boolean failCommits, deferApplyWrites;
    public int commits, applies;

    public SharedPreferences() { this("default"); }
    public SharedPreferences(String name) {
        String directory = System.getProperty("velora.preferences.dir");
        file = directory == null ? null : new File(directory, name + ".properties");
        if (file != null && file.exists()) {
            try (FileInputStream input = new FileInputStream(file)) { values.load(input); }
            catch (IOException error) { throw new IllegalStateException(error); }
        }
    }

    public synchronized boolean contains(String key) { return values.containsKey(key); }
    public synchronized String getString(String key, String fallback) { return values.getProperty(key, fallback); }
    public int getInt(String key, int fallback) { return Integer.parseInt(getString(key, "" + fallback)); }
    public long getLong(String key, long fallback) { return Long.parseLong(getString(key, "" + fallback)); }
    public float getFloat(String key, float fallback) { return Float.parseFloat(getString(key, "" + fallback)); }
    public boolean getBoolean(String key, boolean fallback) { return Boolean.parseBoolean(getString(key, "" + fallback)); }
    public Editor edit() { return new Editor(); }

    private boolean store() {
        if (file == null) return true;
        file.getParentFile().mkdirs();
        try (FileOutputStream output = new FileOutputStream(file)) { values.store(output, "host preferences"); return true; }
        catch (IOException error) { throw new IllegalStateException(error); }
    }

    public final class Editor {
        private final Map<String, String> updates = new HashMap<>();
        public Editor putString(String key, String value) { updates.put(key, value); return this; }
        public Editor putInt(String key, int value) { return putString(key, "" + value); }
        public Editor putLong(String key, long value) { return putString(key, "" + value); }
        public Editor putFloat(String key, float value) { return putString(key, "" + value); }
        public Editor putBoolean(String key, boolean value) { return putString(key, "" + value); }
        public Editor remove(String key) { updates.put(key, null); return this; }
        private void applyMemory() {
            for (Map.Entry<String, String> entry : updates.entrySet()) {
                if (entry.getValue() == null) values.remove(entry.getKey());
                else values.setProperty(entry.getKey(), entry.getValue());
            }
        }
        public boolean commit() {
            synchronized (SharedPreferences.this) {
                commits++;
                applyMemory();
                return !failCommits && store();
            }
        }
        public void apply() {
            synchronized (SharedPreferences.this) {
                applies++;
                applyMemory();
                if (!deferApplyWrites && !failCommits) store();
            }
        }
    }
}
