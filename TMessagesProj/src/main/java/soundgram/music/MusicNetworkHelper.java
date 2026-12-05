package soundgram.music;

import android.text.TextUtils;

import org.telegram.messenger.FileLog;
import org.telegram.messenger.SharedConfig;

import java.io.IOException;
import java.net.Authenticator;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.PasswordAuthentication;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.SocketAddress;
import java.net.URI;
import java.net.URL;
import java.util.Collections;
import java.util.List;


public final class MusicNetworkHelper {

    public static boolean canPrepareNextTrack() {
        try {
            android.content.Context context = org.telegram.messenger.ApplicationLoader.applicationContext;
            android.net.ConnectivityManager connectivity = (android.net.ConnectivityManager) context.getSystemService(android.content.Context.CONNECTIVITY_SERVICE);
            android.os.PowerManager power = (android.os.PowerManager) context.getSystemService(android.content.Context.POWER_SERVICE);
            if (connectivity == null || power == null) return false;
            boolean restricted = power.isPowerSaveMode()
                    || android.os.Build.VERSION.SDK_INT >= 23 && power.isDeviceIdleMode()
                    || android.os.Build.VERSION.SDK_INT >= 24 && connectivity.getRestrictBackgroundStatus()
                    != android.net.ConnectivityManager.RESTRICT_BACKGROUND_STATUS_DISABLED;
            return MusicBufferPolicy.canPrepare(MusicNetworkState.isOnline(), connectivity.isActiveNetworkMetered(),
                    restricted, context.getCacheDir().getUsableSpace() < 32L * 1024 * 1024, MusicAudioQuality.mode());
        } catch (Exception e) { return false; }
    }

    private static final String TAG = "MusicNetworkHelper";
    public static final String DEFAULT_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36";

    private static volatile boolean sInitialized = false;
    private static ProxySelector systemProxySelector;
    private static boolean selectorInstalled;

    static {
        init();
    }

    public static synchronized void init() {
        if (sInitialized) return;
        sInitialized = true;

        try {
            // Setup global authenticator for proxy credentials if configured
            Authenticator.setDefault(new Authenticator() {
                @Override
                protected PasswordAuthentication getPasswordAuthentication() {
                    try {
                        if (SharedConfig.isProxyEnabled() && SharedConfig.currentProxy != null) {
                            SharedConfig.ProxyInfo pi = SharedConfig.currentProxy;
                            if (!TextUtils.isEmpty(pi.username) && !TextUtils.isEmpty(pi.address)) {
                                String host = getRequestingHost();
                                if (getRequestorType() == RequestorType.PROXY && host != null
                                        && host.equalsIgnoreCase(pi.address) && getRequestingPort() == pi.port
                                        && TextUtils.isEmpty(pi.secret)) {
                                    return new PasswordAuthentication(pi.username,
                                            (pi.password != null ? pi.password : "").toCharArray());
                                }
                            }
                        }
                    } catch (Exception e) {
                        FileLog.e(TAG + " proxy auth error: " + e);
                    }
                    return super.getPasswordAuthentication();
                }
            });
        } catch (Exception e) {
            FileLog.e(TAG + " init authenticator failed: " + e);
        }

        installProxySelector();
    }

    /** Java media HTTP and catalog HTTP share one policy; the system keeps control of VPN routing. */
    public static synchronized void installProxySelector() {
        if (selectorInstalled) return;
        systemProxySelector = ProxySelector.getDefault();
        ProxySelector.setDefault(new ProxySelector() {
            @Override
            public List<Proxy> select(URI uri) {
                Proxy proxy = getActiveProxy();
                if (proxy != Proxy.NO_PROXY && uri != null
                        && ("https".equals(uri.getScheme()) || "http".equals(uri.getScheme()))) {
                    return Collections.singletonList(proxy);
                }
                return systemProxySelector == null ? Collections.singletonList(Proxy.NO_PROXY)
                        : systemProxySelector.select(uri);
            }

            @Override
            public void connectFailed(URI uri, SocketAddress address, IOException error) {
                if (systemProxySelector != null) systemProxySelector.connectFailed(uri, address, error);
            }
        });
        selectorInstalled = true;
    }

    private static final Runnable networkUpdate = MusicNetworkHelper::publishNetworkState;
    private static int proxyRevision;
    private static volatile android.net.Network blockedNetwork;

    public static void onNetworkBlocked(android.net.Network network, boolean blocked) {
        if (blocked) blockedNetwork = network;
        else if (network.equals(blockedNetwork)) blockedNetwork = null;
        onNetworkChanged();
    }

    public static void onNetworkChanged() {
        org.telegram.messenger.AndroidUtilities.cancelRunOnUIThread(networkUpdate);
        org.telegram.messenger.AndroidUtilities.runOnUIThread(networkUpdate, 500);
    }

    public static void onProxyChanged() {
        proxyRevision++;
        onNetworkChanged();
    }

    private static void publishNetworkState() {
        try {
            android.net.ConnectivityManager manager = (android.net.ConnectivityManager)
                    org.telegram.messenger.ApplicationLoader.applicationContext.getSystemService(
                            android.content.Context.CONNECTIVITY_SERVICE);
            String route;
            boolean online;
            if (android.os.Build.VERSION.SDK_INT >= 23) {
                android.net.Network network = manager.getActiveNetwork();
                android.net.NetworkCapabilities capabilities = network == null ? null : manager.getNetworkCapabilities(network);
                android.net.LinkProperties properties = network == null ? null : manager.getLinkProperties(network);
                online = network != null && !network.equals(blockedNetwork) && capabilities != null
                        && capabilities.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET);
                route = network + ":" + online + ":" + (capabilities == null ? "" :
                        capabilities.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) + ":"
                        + capabilities.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR) + ":"
                        + capabilities.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN) + ":"
                        + capabilities.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED))
                        + ":" + properties;
            } else {
                android.net.NetworkInfo info = manager.getActiveNetworkInfo();
                online = info != null && info.isConnected();
                route = info == null ? "offline" : info.getType() + ":" + info.getSubtype() + ":" + online;
            }
            if (MusicNetworkState.update(route + ":" + proxyRevision, online)) {
                recordDiagnosticRoute();
                org.telegram.messenger.NotificationCenter.getGlobalInstance().postNotificationName(
                        org.telegram.messenger.NotificationCenter.musicNetworkChanged, online);
            }
        } catch (Exception e) {
            // An observation failure does not authorize a different network or a direct connection.
            FileLog.e("Music connectivity observation failed: " + e.getClass().getSimpleName());
        }
    }

    /** Export route categories only. Addresses, credentials and Android network identities stay private. */
    public static void recordDiagnosticRoute() {
        if (!MusicDiagnostics.enabled()) return;
        try {
            android.net.ConnectivityManager manager = (android.net.ConnectivityManager)
                    org.telegram.messenger.ApplicationLoader.applicationContext.getSystemService(android.content.Context.CONNECTIVITY_SERVICE);
            android.net.NetworkCapabilities caps = manager.getNetworkCapabilities(manager.getActiveNetwork());
            int flags = caps == null ? 0 : (caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) ? 1 : 0)
                    | (caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR) ? 2 : 0)
                    | (caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN) ? 4 : 0);
            int proxy = 0;
            if (SharedConfig.isProxyEnabled() && SharedConfig.currentProxy != null) {
                SharedConfig.ProxyInfo info = SharedConfig.currentProxy;
                proxy = !TextUtils.isEmpty(info.secret) ? 3 : getActiveProxy() != Proxy.NO_PROXY ? 1 : 2;
            }
            if (systemProxySelector != null) {
                List<Proxy> proxies = systemProxySelector.select(URI.create("https://music.youtube.com"));
                if (proxies != null && proxies.stream().anyMatch(item -> item != null && item.type() != Proxy.Type.DIRECT)) proxy |= 4;
            }
            MusicDiagnostics.record(MusicDiagnostics.Event.ROUTE, flags, proxy);
        } catch (RuntimeException e) { MusicDiagnostics.record(MusicDiagnostics.Event.ROUTE, -1, -1); }
    }

    public static void ensureBypassServiceRunning() {
        // Network requests must never start the manually controlled MTProto service.
    }

    /**
     * Returns an explicit generic SOCKS proxy; MTProto and WS retain the system HTTP policy.
     */
    public static Proxy getActiveProxy() {
        try {
            if (SharedConfig.isProxyEnabled() && SharedConfig.currentProxy != null) {
                SharedConfig.ProxyInfo pi = SharedConfig.currentProxy;
                if (TextUtils.isEmpty(pi.secret) && (TextUtils.isEmpty(pi.address) || pi.port <= 0 || pi.port > 65535)) {
                    throw new IllegalStateException("Invalid music SOCKS proxy configuration");
                }
                if (!TextUtils.isEmpty(pi.address) && pi.port > 0) {
                    if (TextUtils.isEmpty(pi.secret)
                            && !(soundgram.wsproxy.TgWsProxyService.isRunning
                            && pi.port == soundgram.wsproxy.TgWsProxyService.currentPort
                            && ("127.0.0.1".equals(pi.address) || "localhost".equalsIgnoreCase(pi.address)))) {
                        return new Proxy(Proxy.Type.SOCKS, InetSocketAddress.createUnresolved(pi.address, pi.port));
                    }
                }
            }
        } catch (Exception e) {
            throw new IllegalStateException("Music proxy configuration unavailable", e);
        }
        return Proxy.NO_PROXY;
    }

    public static boolean isBypassOrMirrorHost(String host) {
        if (host == null) return false;
        String h = host.toLowerCase(java.util.Locale.ROOT);
        return h.contains("jina.ai")
                || h.contains("allorigins")
                || h.contains("codetabs")
                || h.contains("corsproxy")
                || h.contains("nadeko.net")
                || h.contains("nerdvpn.de")
                || h.contains("yewtu.be")
                || h.contains("pipedapi")
                || h.contains("piped")
                || h.contains("spotifydown")
                || h.contains("hitmo")
                || h.contains("deezer")
                || h.contains("cdn")
                || h.contains("cloudflare")
                || h.contains("github")
                || h.contains("raw.githubusercontent.com");
    }

    /**
     * Checks whether a generic SOCKS proxy is selected, without probing its availability.
     */
    public static boolean isProxyActive() {
        return getActiveProxy() != Proxy.NO_PROXY;
    }

    /**
     * Opens a HttpURLConnection strictly using the active proxy setting (or direct if disabled).
     */
    public static HttpURLConnection openConnection(URL url) throws IOException {
        MusicNetworkState.requireAvailable(url.getHost());
        // The installed selector honors explicit SOCKS and the existing system HTTP proxy.
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();

        conn.setConnectTimeout(15000);
        conn.setReadTimeout(20000);
        return conn;
    }

    /**
     * Compatibility alias; preserves explicit proxy and Android routing policies.
     */
    public static HttpURLConnection openConnectionDirect(URL url) throws IOException {
        return openConnection(url);
    }

    /**
     * Compatibility alias for a URL string; never overrides routing restrictions.
     */
    public static HttpURLConnection openConnectionDirect(String urlStr) throws IOException {
        return openConnectionDirect(new URL(urlStr));
    }

    /**
     * Opens a HttpURLConnection for a given URL string.
     */
    public static HttpURLConnection openConnection(String urlStr) throws IOException {
        return openConnection(new URL(urlStr));
    }
}
