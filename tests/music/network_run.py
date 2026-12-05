#!/usr/bin/env python3
"""Compile the production music routing policy with local Android connectivity doubles."""
from pathlib import Path
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[2]
SRC = ROOT / 'TMessagesProj/src/main/java'
STUBS = {
    'android/text/TextUtils.java': 'package android.text;public class TextUtils {public static boolean isEmpty(String s){return s==null||s.isEmpty();}}',
    'android/content/Context.java': 'package android.content;public class Context {public static final String CONNECTIVITY_SERVICE="connectivity",POWER_SERVICE="power";public java.io.File getCacheDir(){return new java.io.File(System.getProperty("java.io.tmpdir"));}public Object getSystemService(String s){return s.equals(POWER_SERVICE) ? new android.os.PowerManager() : android.net.ConnectivityManager.instance;}}',
    'android/os/PowerManager.java': 'package android.os;public class PowerManager {public boolean isPowerSaveMode(){return false;}public boolean isDeviceIdleMode(){return false;}}',
    'android/os/Build.java': 'package android.os;public class Build {public static class VERSION {public static int SDK_INT=35;}}',
    'android/net/Network.java': 'package android.net;public class Network {public final String id;public Network(String id){this.id=id;}public String toString(){return id;}}',
    'android/net/NetworkCapabilities.java': '''package android.net;public class NetworkCapabilities {
 public static final int NET_CAPABILITY_INTERNET=1,NET_CAPABILITY_VALIDATED=2,TRANSPORT_WIFI=3,TRANSPORT_CELLULAR=4,TRANSPORT_VPN=5;
 public boolean wifi=true,vpn,internet=true;public boolean hasCapability(int c){return internet;}
 public boolean hasTransport(int t){return t==TRANSPORT_WIFI ? wifi : t==TRANSPORT_CELLULAR ? !wifi : vpn;}}''',
    'android/net/LinkProperties.java': 'package android.net;public class LinkProperties {public String toString(){return "system-route";}}',
    'android/net/NetworkInfo.java': 'package android.net;public class NetworkInfo {public boolean isConnected(){return true;}public int getType(){return 1;}public int getSubtype(){return 0;}}',
    'android/net/ConnectivityManager.java': '''package android.net;public class ConnectivityManager {
 public static final int RESTRICT_BACKGROUND_STATUS_DISABLED=1;public boolean isActiveNetworkMetered(){return !caps.wifi;}public int getRestrictBackgroundStatus(){return RESTRICT_BACKGROUND_STATUS_DISABLED;}
 public static final ConnectivityManager instance=new ConnectivityManager();public Network network=new Network("wifi");public NetworkCapabilities caps=new NetworkCapabilities();
 public Network getActiveNetwork(){return network;}public NetworkCapabilities getNetworkCapabilities(Network n){return n==null ? null : caps;}
 public LinkProperties getLinkProperties(Network n){return n==null ? null : new LinkProperties();}public NetworkInfo getActiveNetworkInfo(){return new NetworkInfo();}}''',
    'org/telegram/messenger/ApplicationLoader.java': 'package org.telegram.messenger;public class ApplicationLoader {public static final android.content.Context applicationContext=new android.content.Context();}',
    'org/telegram/messenger/AndroidUtilities.java': '''package org.telegram.messenger;public class AndroidUtilities {
 public static final java.util.Set<Runnable> pending=new java.util.HashSet<>();
 public static void runOnUIThread(Runnable r,long ms){pending.add(r);}public static void cancelRunOnUIThread(Runnable r){pending.remove(r);}
 public static void drain(){for(Runnable r:new java.util.ArrayList<>(pending)){pending.remove(r);r.run();}}}''',
    'org/telegram/messenger/NotificationCenter.java': '''package org.telegram.messenger;public class NotificationCenter {
 public static final int musicNetworkChanged=1;public static int events;public static boolean online;
 public static NotificationCenter getGlobalInstance(){return new NotificationCenter();}
 public void postNotificationName(int id,Object... args){events++;online=(Boolean)args[0];}}''',
    'org/telegram/messenger/FileLog.java': 'package org.telegram.messenger;public class FileLog {public static void e(String s){}}',
    'org/telegram/messenger/SharedConfig.java': '''package org.telegram.messenger;public class SharedConfig {
 public static boolean enabled;public static ProxyInfo currentProxy;public static boolean isProxyEnabled(){return enabled;}
 public static class ProxyInfo {public String address,username="",password="",secret="";public int port;
 public ProxyInfo(String a,int p){address=a;port=p;}}}''',
    'soundgram/wsproxy/TgWsProxyService.java': 'package soundgram.wsproxy;public class TgWsProxyService {public static boolean isRunning;public static int currentPort=19000;}',
}

with tempfile.TemporaryDirectory(prefix='velora-music-network-') as directory:
    work = Path(directory)
    for name, source in STUBS.items():
        path = work / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(source)
    sources = list(work.rglob('*.java')) + [SRC / 'soundgram/music/MusicNetworkHelper.java',
            SRC / 'soundgram/music/MusicDiagnostics.java', SRC / 'soundgram/music/MusicNetworkState.java', SRC / 'soundgram/music/MusicAudioQuality.java', SRC / 'soundgram/music/MusicBufferPolicy.java', ROOT / 'tests/music/MusicNetworkRoutingTest.java']
    subprocess.run(['javac', '--release', '17', '-d', str(work), *map(str, sources)], check=True)
    subprocess.run(['java', '-cp', str(work), 'soundgram.music.MusicNetworkRoutingTest'], check=True, timeout=15)

# Android callback and TLS wiring supplement the executable policy tests.
application = (SRC / 'org/telegram/messenger/ApplicationLoader.java').read_text()
for callback in ('onAvailable', 'onLost', 'onCapabilitiesChanged', 'onLinkPropertiesChanged', 'onBlockedStatusChanged'):
    assert callback in application
assert 'MusicNetworkHelper.onNetworkChanged();' in application
player = (SRC / 'org/telegram/ui/Components/VideoPlayer.java').read_text()
assert 'setDefaultSSLSocketFactory' not in player
assert 'setDefaultHostnameVerifier' not in player
helper = (SRC / 'soundgram/music/MusicNetworkHelper.java').read_text()
assert 'bindProcessToNetwork' not in helper and '.openConnection(Proxy.NO_PROXY)' not in helper
print('Music connectivity callbacks, TLS and routing wiring: PASS')
