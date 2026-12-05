package soundgram.music;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.SocketTimeoutException;
import java.util.EnumMap;
import java.util.Locale;
import javax.net.ssl.SSLException;
import soundgram.music.MusicDiagnostics.Provider;

/** Process-local route generation and bounded provider backoff. Never selects an Android network. */
public final class MusicNetworkState {
    private static final class Failure {
        int count;
        long retryAt;
    }
    private static final EnumMap<Provider, Failure> failures = new EnumMap<>(Provider.class);
    private static final long COOLDOWN_MS = 30_000;
    private static long epoch;
    private static boolean online = true;
    private static String route;

    private MusicNetworkState() {}

    public static synchronized long epoch() { return epoch; }
    public static synchronized boolean isOnline() { return online; }

    public static synchronized boolean update(String fingerprint, boolean available) {
        if (fingerprint.equals(route) && online == available) return false;
        route = fingerprint;
        online = available;
        epoch++;
        failures.clear();
        MusicDiagnostics.record(MusicDiagnostics.Event.NETWORK, epoch, available ? 1 : 0);
        return true;
    }

    static Provider provider(String host) {
        String name = host == null ? "" : host.toLowerCase(Locale.ROOT);
        if (name.equals("ru.hitmoz.org") || name.equals("rus.hitmos.fm") || name.equals("hitmos.me")) return Provider.HITMOS;
        if (name.equals("api.deezer.com")) return Provider.DEEZER;
        if (name.equals("music.youtube.com")) return Provider.YOUTUBE;
        if (name.equals("api.audius.co")) return Provider.AUDIUS;
        if (name.equals("api.piped.private.coffee")) return Provider.COFFEE;
        if (name.equals("pipedapi.ducks.party")) return Provider.DUCKS;
        return Provider.OTHER;
    }

    public static synchronized boolean isAvailable(String host) {
        Failure failure = failures.get(provider(host));
        return online && (failure == null || failure.retryAt <= now());
    }

    public static synchronized void requireAvailable(String host) throws IOException {
        Failure failure = failures.get(provider(host));
        if (!online || (failure != null && failure.retryAt > now())) {
            MusicDiagnostics.record(MusicDiagnostics.Event.COOLDOWN_SKIP, provider(host), 0,
                    failure == null ? 0 : Math.max(0, failure.retryAt - now()), online ? 1 : 0);
            throw new UnavailableException();
        }
    }

    private static final class UnavailableException extends IOException {
        UnavailableException() { super("Music network unavailable or provider cooling down"); }
    }

    public static synchronized void response(String host, int status, long requestEpoch) {
        if (requestEpoch != epoch) return;
        MusicDiagnostics.record(MusicDiagnostics.Event.HTTP_STATUS, provider(host), 0, status, 0);
        if ((status == 429 || status == 503) && provider(host) != Provider.OTHER) {
            Failure failure = failures.computeIfAbsent(provider(host), key -> new Failure());
            failure.count = 2; failure.retryAt = now() + COOLDOWN_MS;
            MusicDiagnostics.record(MusicDiagnostics.Event.COOLDOWN, provider(host), 0, COOLDOWN_MS, status);
        } else if (status == 408 || status >= 500 && status <= 599) failed(host);
        else if (status >= 200 && status < 400) failures.remove(provider(host));
    }

    public static synchronized void failure(String host, Exception error, long requestEpoch) {
        if (requestEpoch != epoch || error instanceof UnavailableException) return;
        MusicDiagnostics.record(MusicDiagnostics.Event.TRANSPORT_FAILURE, provider(host), 0,
                error instanceof SSLException ? 3 : error instanceof SocketTimeoutException ? 1
                : error instanceof InterruptedIOException || Thread.currentThread().isInterrupted() ? 4 : 2, 0);
        if (error instanceof SSLException || error instanceof InterruptedIOException && !(error instanceof SocketTimeoutException)
                || Thread.currentThread().isInterrupted()) return;
        if (error instanceof IOException) failed(host);
    }

    private static void failed(String host) {
        Provider provider = provider(host);
        if (provider == Provider.OTHER) return;
        Failure failure = failures.computeIfAbsent(provider, key -> new Failure());
        if (++failure.count >= 2) {
            failure.retryAt = now() + COOLDOWN_MS;
            MusicDiagnostics.record(MusicDiagnostics.Event.COOLDOWN, provider, 0, COOLDOWN_MS, failure.count);
        }
    }

    private static long now() { return System.nanoTime() / 1_000_000; }
}
