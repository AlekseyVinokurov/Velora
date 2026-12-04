package soundgram.music;

import java.io.IOException;
import java.net.*;
import java.util.*;
import org.telegram.messenger.*;
import soundgram.wsproxy.TgWsProxyService;

/** Actual HTTP policy, simulated Android default routes, and independent transport/VPN/proxy axes. */
public final class MusicNetworkRoutingTest {
    static int checks;
    static Proxy systemProxy = Proxy.NO_PROXY, selected;
    static void check(boolean value, String why) { checks++; if (!value) throw new AssertionError(why); }
    static URL url(String host) throws Exception {
        return new URL(null, "https://" + host + "/fixture", new URLStreamHandler() {
            protected URLConnection openConnection(URL target) {
                selected = ProxySelector.getDefault().select(URI.create(target.toString())).get(0);
                return new HttpURLConnection(target) {
                    public void disconnect() {} public boolean usingProxy() { return selected != Proxy.NO_PROXY; }
                    public void connect() {}
                };
            }
            protected URLConnection openConnection(URL target, Proxy proxy) {
                throw new AssertionError("Explicit direct transport bypassed selector");
            }
        });
    }
    public static void main(String[] args) throws Exception {
        ProxySelector.setDefault(new ProxySelector() {
            public List<Proxy> select(URI uri) { return List.of(systemProxy); }
            public void connectFailed(URI uri, SocketAddress address, IOException e) {}
        });
        MusicNetworkHelper.init();
        android.net.ConnectivityManager manager = android.net.ConnectivityManager.instance;
        int combinations = 0;
        for (boolean wifi : new boolean[]{true, false}) for (boolean vpn : new boolean[]{false, true}) {
            manager.caps.wifi = wifi; manager.caps.vpn = vpn;
            manager.network = new android.net.Network((wifi ? "wifi" : "mobile") + vpn);
            for (int proxy = 0; proxy < 3; proxy++) {
                combinations++;
                SharedConfig.enabled = proxy != 0;
                TgWsProxyService.isRunning = proxy == 2;
                SharedConfig.currentProxy = proxy == 1 ? new SharedConfig.ProxyInfo("proxy.example", 1080)
                        : proxy == 2 ? new SharedConfig.ProxyInfo("127.0.0.1", TgWsProxyService.currentPort) : null;
                MusicNetworkHelper.onNetworkChanged(); AndroidUtilities.drain();
                check(MusicNetworkState.isOnline(), "VPN and proxy do not imply a provider failure or override online route");
                for (String host : List.of("music.youtube.com", "api.deezer.com", "ru.hitmoz.org", "cdn.example", "api.audius.co")) {
                    MusicNetworkHelper.openConnection(url(host));
                    check(proxy == 1 ? selected.type() == Proxy.Type.SOCKS : selected == Proxy.NO_PROXY,
                            "consistent HTTP routing for every provider in combination " + combinations);
                    MusicNetworkHelper.openConnectionDirect(url(host));
                    check(proxy == 1 ? selected.type() == Proxy.Type.SOCKS : selected == Proxy.NO_PROXY,
                            "compatibility alias preserves proxy policy");
                }
            }
        }
        check(combinations == 12, "all transport/VPN/proxy combinations exercised");
        SharedConfig.enabled = false; TgWsProxyService.isRunning = false;
        systemProxy = new Proxy(Proxy.Type.HTTP, InetSocketAddress.createUnresolved("system.proxy", 8080));
        MusicNetworkHelper.openConnection(url("api.deezer.com"));
        check(selected == systemProxy, "Android system HTTP proxy is preserved");
        SharedConfig.enabled = true; SharedConfig.currentProxy = new SharedConfig.ProxyInfo("mtproto.example", 443);
        SharedConfig.currentProxy.secret = "fixture-secret";
        MusicNetworkHelper.openConnection(url("api.deezer.com"));
        check(selected == systemProxy, "MTProto configuration never becomes a generic music HTTP proxy");
        SharedConfig.currentProxy = new SharedConfig.ProxyInfo("proxy.example", 1080);
        SharedConfig.currentProxy.username = "fixture-user";SharedConfig.currentProxy.password = "fixture-password";
        PasswordAuthentication credentials = Authenticator.requestPasswordAuthentication("proxy.example", null, 1080,
                "https", "fixture", "basic", new URL("https://api.deezer.com/"), Authenticator.RequestorType.PROXY);
        check(credentials != null, "credentials are available only for the configured proxy endpoint");
        check(Authenticator.requestPasswordAuthentication("proxy.example", null, 1080, "https", "fixture", "basic",
                new URL("https://proxy.example/"), Authenticator.RequestorType.SERVER) == null,
                "origin server cannot request proxy credentials");
        check(Authenticator.requestPasswordAuthentication("other.example", null, 1080, "https", "fixture", "basic",
                new URL("https://api.deezer.com/"), Authenticator.RequestorType.PROXY) == null,
                "different proxy cannot request configured credentials");
        SharedConfig.currentProxy.port = 0;
        boolean invalid = false;
        try { MusicNetworkHelper.openConnection(url("api.deezer.com")); } catch (IllegalStateException expected) { invalid = true; }
        check(invalid, "invalid explicit SOCKS configuration cannot fall back to direct transport");
        SharedConfig.enabled = false;
        long epoch = MusicNetworkState.epoch();
        MusicNetworkHelper.onProxyChanged();AndroidUtilities.drain();
        check(MusicNetworkState.epoch() > epoch, "explicit proxy changes invalidate old route requests");
        int events = NotificationCenter.events;
        MusicNetworkHelper.onNetworkChanged(); MusicNetworkHelper.onNetworkChanged(); AndroidUtilities.drain();
        MusicNetworkHelper.onNetworkChanged(); AndroidUtilities.drain();
        check(NotificationCenter.events == events, "identical callbacks do not restart playback");
        MusicNetworkHelper.onNetworkBlocked(manager.network, true); AndroidUtilities.drain();
        check(!MusicNetworkState.isOnline(), "Android blocked route becomes unavailable");
        boolean rejected = false;
        try { MusicNetworkHelper.openConnection(url("api.deezer.com")); } catch (IOException expected) { rejected = true; }
        check(rejected, "blocked route never tries a direct connection");
        MusicNetworkHelper.onNetworkBlocked(manager.network, false); AndroidUtilities.drain();
        check(MusicNetworkState.isOnline(), "unblocked route can recover");
        manager.network = null; MusicNetworkHelper.onNetworkChanged(); AndroidUtilities.drain();
        check(!MusicNetworkState.isOnline(), "loss of the default network is observed");
        manager.network = new android.net.Network("restored"); MusicNetworkHelper.onNetworkChanged(); AndroidUtilities.drain();
        check(MusicNetworkState.isOnline(), "default network restoration is observed");
        System.out.println("Music network routing checks: " + checks + " PASS (12 combinations)");
    }
}
