import android.content.Context;
import app.nimarkogram.messenger.InheritedPrivacyCleanup;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;

import java.nio.file.Files;
import java.nio.file.Path;

public final class PrivacyCleanupTest {
    private static int checks;

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }

    private static Path put(Path path) throws Exception {
        Files.createDirectories(path.getParent());
        Files.writeString(path, "private fixture");
        return path;
    }

    public static void main(String[] args) throws Exception {
        Path root = Path.of(args[0]);
        Path files = Files.createDirectories(root.resolve("files"));
        ApplicationLoader.files = files.toFile();
        Context context = new Context();
        context.getSharedPreferences("nimarko_banners", 0).values.put("auth_token_account_0_uid_10", "retired");
        context.getSharedPreferences("nimarko_banners", 0).values.put("enabled", true);
        context.getSharedPreferences("push", 0).values.put("token", "keep");
        context.getSharedPreferences("soundgram_style", 0).values.put("music_accent", "keep");
        Path banner = files.resolve("nimarkobanner");
        put(banner.resolve("cache/0_10_20.mp4"));
        put(banner.resolve("server_status_0_10.json"));
        put(banner.resolve("local_banner_0_10.jpg"));
        Path original = put(root.resolve("user-original.jpg"));
        Files.createSymbolicLink(banner.resolve("user-link"), original);
        Path outside = Files.createDirectories(root.resolve("outside"));
        Path outsideContent = put(outside.resolve("untouched.jpg"));
        Files.createSymbolicLink(banner.resolve("outside-directory"), outside);
        Files.createSymbolicLink(banner.resolve("dangling"), root.resolve("missing"));
        Path shared = root.resolve("cache/ettacent_shared");
        for (String suffix : new String[]{"", ".bak", ".new"}) put(shared.resolve("zaglus.mp4" + suffix));
        Path otherCache = put(shared.resolve("other-feature.jpg"));
        Path musicCache = put(root.resolve("cache/music/cover.jpg"));
        InheritedPrivacyCleanup.run(context);
        check(context.getSharedPreferences("nimarko_banners", 0).values.isEmpty(), "retired token and enabled flag removed");
        check(context.getSharedPreferences("push", 0).values.size() == 1, "push preferences preserved");
        check(context.getSharedPreferences("soundgram_style", 0).values.size() == 1, "appearance preferences preserved");
        check(!Files.exists(banner), "all owned banner cache, metadata and local copies removed");
        check(Files.exists(original) && Files.exists(outsideContent), "symlink destinations preserved");
        for (String suffix : new String[]{"", ".bak", ".new"}) {
            check(!Files.exists(shared.resolve("zaglus.mp4" + suffix)), "placeholder and atomic leftovers removed");
        }
        check(Files.exists(otherCache) && Files.exists(musicCache), "unrelated caches preserved");
        InheritedPrivacyCleanup.run(context);
        check(FileLog.errors == 0, "idempotent migration with no diagnostics");
        Files.createSymbolicLink(banner, outside);
        InheritedPrivacyCleanup.run(context);
        check(!Files.exists(banner) && Files.exists(outsideContent), "root symlink removed without traversal");
        Files.delete(otherCache);
        Files.delete(shared);
        Files.createSymbolicLink(shared, outside);
        Path unrelatedPlaceholder = put(outside.resolve("zaglus.mp4"));
        InheritedPrivacyCleanup.run(context);
        check(Files.exists(unrelatedPlaceholder), "shared directory symlink never followed");
        context.getSharedPreferences("nimarko_banners", 0).commitSucceeds = false;
        InheritedPrivacyCleanup.run(context);
        check(FileLog.errors == 1, "preference write failure reported locally");
        context.getSharedPreferences("nimarko_banners", 0).commitSucceeds = true;
        context.getSharedPreferences("nimarko_banners", 0).values.put("auth_token", "retry");
        InheritedPrivacyCleanup.run(context);
        check(context.getSharedPreferences("nimarko_banners", 0).values.isEmpty(), "migration retries after failed preference write");
        System.out.println("PASS: " + checks + " privacy cleanup checks");
        org.telegram.messenger.voip.VoIPDebugToSend debug = new org.telegram.messenger.voip.VoIPDebugToSend(0);
        org.telegram.messenger.voip.Instance.FinalState state = new org.telegram.messenger.voip.Instance.FinalState();
        state.debugLog = "private local call log";
        debug.push(10, 20, state, original.toString());
        debug.done(10, true);
        debug.done(10, false);
        debug.done(99, true);
        check("private local call log".equals(state.debugLog), "call state remains unchanged");
        check(Files.readString(original).equals("private fixture"), "server debug request cannot modify local logs");
        System.out.println("PASS: VoIP server debug requests stay local (production class compiled without network dependencies)");
    }
}
