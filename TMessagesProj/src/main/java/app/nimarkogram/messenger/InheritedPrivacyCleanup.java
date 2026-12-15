package app.nimarkogram.messenger;

import android.content.Context;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;

import java.io.File;
import java.io.IOException;

/** Retires only storage owned by the removed banner service. Run on the global queue. */
public final class InheritedPrivacyCleanup {
    private InheritedPrivacyCleanup() {}

    public static void run(Context context) {
        try {
            if (!context.getSharedPreferences("nimarko_banners", Context.MODE_PRIVATE)
                    .edit().clear().commit()) {
                FileLog.e("Retired banner preferences could not be cleared; retry next launch");
            }
            File files = ApplicationLoader.getFilesDirFixed().getCanonicalFile();
            deleteOwned(new File(files, "nimarkobanner"));
            File shared = new File(files.getParentFile(), "cache/ettacent_shared");
            // This folder can contain other features' files. Remove only the banner placeholder.
            if (shared.getCanonicalFile().equals(shared.getAbsoluteFile())) {
                for (String suffix : new String[]{"", ".bak", ".new"}) {
                    deleteOwned(new File(shared, "zaglus.mp4" + suffix));
                }
            }
        } catch (IOException | SecurityException e) {
            FileLog.e("Retired banner storage cleanup failed; retry next launch", e);
        }
    }

    private static void deleteOwned(File file) throws IOException {
        // Delete symlinks themselves. Never traverse into another feature's or user's storage.
        if (file.getCanonicalFile().equals(file.getAbsoluteFile()) && file.isDirectory()) {
            File[] children = file.listFiles();
            if (children == null) throw new IOException("Cannot list retired banner storage");
            for (File child : children) deleteOwned(child);
        }
        if (!file.delete() && file.exists()) {
            throw new IOException("Cannot delete retired banner storage");
        }
    }
}
