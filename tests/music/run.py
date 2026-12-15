#!/usr/bin/env python3
"""Small host JVM checks. No Android toolchain and no audio/network-provider requests."""
import hashlib
import os
from pathlib import Path
import subprocess
import tempfile
import urllib.request
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[2]
SOURCE = ROOT / 'TMessagesProj/src/main/java/soundgram/music'
# Same pinned host org.json artifact as the existing release tests; not an app dependency.
URL = 'https://repo.maven.apache.org/maven2/org/json/json/20240303/json-20240303.jar'
SHA256 = '3cf6cd6892e32e2b4c1c39e0f52f5248a2f5b37646fdfbb79a66b46b618414ed'
STUBS = {
    'android/text/TextUtils.java': 'package android.text; public class TextUtils { public static boolean isEmpty(CharSequence v) {return v==null || v.length()==0;} public static String join(CharSequence d,Object[] a){return String.join(d,java.util.Arrays.copyOf(a,a.length,String[].class));} }',
    'org/telegram/messenger/AndroidUtilities.java': '''package org.telegram.messenger; public class AndroidUtilities {
 public static final java.util.Map<Runnable,Long> delayed=new java.util.concurrent.ConcurrentHashMap<>();
 public static void runOnUIThread(Runnable r){r.run();}public static void runOnUIThread(Runnable r,long ms){if(ms==0)r.run();else delayed.put(r,ms);}
 public static void cancelRunOnUIThread(Runnable r){if(r!=null)delayed.remove(r);}
 public static void drainDelayed(){for(Runnable r:new java.util.ArrayList<>(delayed.keySet()))if(delayed.remove(r)!=null)r.run();}
}''',
    'org/telegram/messenger/FileLog.java': 'package org.telegram.messenger; public class FileLog { public static void e(Object e) {} public static void d(String s) {} public static void w(String s) {} }',
    'org/telegram/messenger/Utilities.java': 'package org.telegram.messenger; public class Utilities { public interface Callback<T> {void run(T value);} }',
    'soundgram/music/ChannelMusicFragment.java': 'package soundgram.music; public class ChannelMusicFragment { public static int parseDuration(String s) { try {String[] p=s.split(":"); return Integer.parseInt(p[0])*60+Integer.parseInt(p[1]);} catch(Exception e) {return 0;} } }',
    'soundgram/music/MusicNetworkHelper.java': '''package soundgram.music;
import java.net.*;import java.io.*;
public class MusicNetworkHelper {
 public static int code=200, calls, audiusCalls; public static String body="", hitmosBody="", deezerBody=""; public static boolean fail;
 public static boolean disconnected; public static URL requested;
 public static String playerBody="", searchBody=""; public static int youtubeCode=200, youtubeCalls;
 public static String requestBody=""; public static java.util.Map<String,java.util.List<String>> requestHeaders;
 public static boolean routeByHost; public static java.util.concurrent.CountDownLatch audiusGate;
 public static HttpURLConnection openConnection(String u) throws IOException {return openConnection(new URL(u));}
 public static HttpURLConnection openConnection(URL u) throws IOException {
  if(u.getHost().equals("music.youtube.com")) youtubeCalls++; else calls++;
  if(u.getHost().equals("api.audius.co")) audiusCalls++;
  requested=u;disconnected=false;
  if(fail) throw new java.net.SocketTimeoutException();
  return new HttpURLConnection(u) {
   public OutputStream getOutputStream(){return new ByteArrayOutputStream() {
    public void close() throws IOException {requestBody=toString("UTF-8");requestHeaders=getRequestProperties();super.close();}
   };}
   public int getResponseCode() {
    if(u.getHost().equals("music.youtube.com")) return youtubeCode;
    if(routeByHost && u.getHost().equals("api.audius.co") && audiusGate!=null) {
     try { if(!audiusGate.await(2, java.util.concurrent.TimeUnit.SECONDS)) throw new AssertionError("gate timeout"); }
     catch(InterruptedException e) {throw new AssertionError(e);}
    }
    return code;
   }
   public InputStream getInputStream(){return new ByteArrayInputStream(
    (u.getHost().equals("music.youtube.com") ? (u.getPath().endsWith("/player") ? playerBody : searchBody) :
     routeByHost && !u.getHost().equals("api.audius.co")
     ? (u.getHost().contains("hitmo") ? hitmosBody : u.getHost().contains("deezer") && !deezerBody.isEmpty() ? deezerBody : "{\\"data\\":[]}") : body).getBytes(java.nio.charset.StandardCharsets.UTF_8));}
   public void disconnect(){disconnected=true;} public boolean usingProxy(){return false;}
   public void connect(){}
  };
 }
}'''
}

# Minimal host API surfaces for the existing Media3 ResolvingDataSource interaction.
STUBS.update({
 'android/net/Uri.java': 'package android.net; public final class Uri { private final String v; private Uri(String v){this.v=v;} public static Uri parse(String v){return new Uri(v);} public String toString(){return v;} }',
 'androidx/annotation/Nullable.java': 'package androidx.annotation; public @interface Nullable {}',
 'androidx/media3/common/util/UnstableApi.java': 'package androidx.media3.common.util; public @interface UnstableApi {}',
 'com/google/common/base/Preconditions.java': 'package com.google.common.base; public class Preconditions { public static <T>T checkNotNull(T x){if(x==null)throw new NullPointerException(); return x;} }',
 'androidx/media3/datasource/TransferListener.java': 'package androidx.media3.datasource; public interface TransferListener {}',
 'androidx/media3/datasource/DataSource.java': '''package androidx.media3.datasource;
import java.io.*;import java.util.*;import android.net.Uri;
public interface DataSource {
 interface Factory {DataSource createDataSource();}
 void addTransferListener(TransferListener l); long open(DataSpec d) throws IOException;
 int read(byte[] b,int o,int l) throws IOException; Uri getUri(); void close() throws IOException;
 default Map<String,List<String>> getResponseHeaders(){return Collections.emptyMap();}
}''',
 'androidx/media3/datasource/DataSpec.java': '''package androidx.media3.datasource;
import android.net.Uri;import java.util.*;
public class DataSpec {
 public final Uri uri; public final long position,length; public final String key;
 public final Map<String,String> httpRequestHeaders;
 DataSpec(Builder b){uri=b.uri;position=b.position;length=b.length;key=b.key;httpRequestHeaders=b.headers;}
 public Builder buildUpon(){return new Builder().setUri(uri).setPosition(position).setLength(length).setKey(key).setHttpRequestHeaders(httpRequestHeaders);}
 public static class Builder {
  Uri uri;long position,length=-1;String key;Map<String,String> headers=Collections.emptyMap();
  public Builder setUri(String v){uri=Uri.parse(v);return this;} public Builder setUri(Uri v){uri=v;return this;}
  public Builder setPosition(long v){position=v;return this;} public Builder setLength(long v){length=v;return this;}
  public Builder setKey(String v){key=v;return this;} public Builder setHttpRequestHeaders(Map<String,String> v){headers=v;return this;}
  public DataSpec build(){return new DataSpec(this);}
 }
}''',
 'androidx/media3/datasource/DefaultHttpDataSource.java': '''package androidx.media3.datasource;
import android.net.Uri;import java.io.*;
public class DefaultHttpDataSource implements DataSource {
 public static DataSpec opened; public static int closes;
 public static class Factory implements DataSource.Factory {
  public Factory setConnectTimeoutMs(int v){return this;} public Factory setReadTimeoutMs(int v){return this;}
  public Factory setAllowCrossProtocolRedirects(boolean v){return this;}
  public DataSource createDataSource(){return new DefaultHttpDataSource();}
 }
 public void addTransferListener(TransferListener l){} public long open(DataSpec d){opened=d;return 100;}
 public int read(byte[] b,int o,int l){return -1;} public Uri getUri(){return opened.uri;} public void close(){closes++;}
}''',
})
# Exercise the actual object-construction method without compiling the Android screen.
channel_source = (SOURCE / 'ChannelMusicFragment.java').read_text()
method_start = channel_source.index('    public static MessageObject createWebMessageObject(')
method_end = channel_source.index('    private void syncLocalLibraryDownloads()', method_start)
STUBS['soundgram/music/ChannelMusicFragment.java'] = STUBS['soundgram/music/ChannelMusicFragment.java'].replace(
    'package soundgram.music;', 'package soundgram.music; import java.io.File; import org.telegram.messenger.MessageObject; import org.telegram.tgnet.TLRPC;')
STUBS['soundgram/music/ChannelMusicFragment.java'] = STUBS['soundgram/music/ChannelMusicFragment.java'][:-1] + '''
 public static File getMusicStorageDir() {return new File(System.getProperty("velora.music.fixture"));}
 public static File getLocalTrackFile(String artist,String title) {return new File(getMusicStorageDir(),artist+"-"+title+".mp3");}
''' + channel_source[method_start:method_end] + '}'
STUBS.update({
 'org/telegram/messenger/MessageObject.java': '''package org.telegram.messenger;
public class MessageObject {public final org.telegram.tgnet.TLRPC.TL_message messageOwner;
 public MessageObject(int account,org.telegram.tgnet.TLRPC.TL_message m,boolean a,boolean b){messageOwner=m;}}
''',
 'org/telegram/tgnet/TLRPC.java': '''package org.telegram.tgnet;
public class TLRPC {
 public static class TL_message {public int id,date;public long dialog_id;public String message,attachPath;public TL_peerChannel peer_id;public TL_messageMediaDocument media;}
 public static class TL_peerChannel {public long channel_id;}
 public static class TL_messageMediaDocument {public TL_document document;}
 public static class TL_document {public long id,size;public int dc_id;public String mime_type;public java.util.ArrayList<TL_documentAttributeAudio> attributes=new java.util.ArrayList<>();}
 public static class TL_documentAttributeAudio {public String title,performer;public int duration;}
}''',
})
STUBS['soundgram/music/MusicNetworkHelper.java'] = STUBS['soundgram/music/MusicNetworkHelper.java'].replace(
    ' public static HttpURLConnection openConnection(String u)', ' public static void init() {}\n public static HttpURLConnection openConnection(String u)')


# Compile the production MediaController resolution adapter independently of Android playback.
def extract_method(source, signature):
    start = source.index(signature)
    opening = source.index('{', start)
    depth, end = 1, opening + 1
    while depth:
        depth += (source[end] == '{') - (source[end] == '}')
        end += 1
    return source[start:end]

STUBS['soundgram/music/ChannelMusicFragment.java'] = STUBS['soundgram/music/ChannelMusicFragment.java'][:-1] + extract_method(channel_source, '    public static MessageObject createCatalogMessage(') + '}'
STUBS['org/telegram/messenger/MessageObject.java'] = '''package org.telegram.messenger;
public class MessageObject {
 public final org.telegram.tgnet.TLRPC.TL_message messageOwner;public int currentAccount;public float audioProgress;
 public MessageObject(int account,org.telegram.tgnet.TLRPC.TL_message m,boolean a,boolean b){currentAccount=account;messageOwner=m;}
 public boolean isMusic(){return true;}public int getId(){return messageOwner.id;}public long getDialogId(){return messageOwner.dialog_id;}
 public org.telegram.tgnet.TLRPC.TL_document getDocument(){return messageOwner.media.document;}
 public String getMusicAuthor(){return getDocument().attributes.get(0).performer;}
 public String getMusicTitle(){return getDocument().attributes.get(0).title;}
 public int getDuration(){return getDocument().attributes.get(0).duration;}
}'''
message_source = (ROOT / 'TMessagesProj/src/main/java/org/telegram/messenger/MessageObject.java').read_text()
STUBS['org/telegram/messenger/MessageObject.java'] = STUBS['org/telegram/messenger/MessageObject.java'][:-1] + extract_method(message_source, '    public void updateMusicArtwork(').replace('TextUtils.', 'android.text.TextUtils.') + '}'
STUBS.update({
 'android/content/Context.java': '''package android.content;public class Context {
 public java.io.File getFilesDir(){return new java.io.File(System.getProperty("velora.music.fixture"));} public static final int MODE_PRIVATE=0;public SharedPreferences getSharedPreferences(String key,int mode){return new SharedPreferences(key);}}''',
 'android/content/SharedPreferences.java': '''package android.content;import java.util.*;import java.io.*;
 public class SharedPreferences {
  final Properties data=new Properties();final File file;
  public SharedPreferences(String key){file=new File(System.getProperty("velora.music.fixture"),key+".properties");
   if(file.exists())try(FileInputStream in=new FileInputStream(file)){data.load(in);}catch(IOException e){throw new RuntimeException(e);}}
  public String getString(String k,String d){return data.getProperty(k,d);}public int getInt(String k,int d){return Integer.parseInt(data.getProperty(k,""+d));}
  public float getFloat(String k,float d){return Float.parseFloat(data.getProperty(k,""+d));}public boolean getBoolean(String k,boolean d){return Boolean.parseBoolean(data.getProperty(k,""+d));}
  public Editor edit(){return new Editor();}public class Editor {
   public Editor putInt(String k,int v){data.setProperty(k,""+v);return this;}public Editor putString(String k,String v){data.setProperty(k,v);return this;}
   public Editor putFloat(String k,float v){data.setProperty(k,""+v);return this;}public Editor putBoolean(String k,boolean v){data.setProperty(k,""+v);return this;}
   public void apply(){try(FileOutputStream out=new FileOutputStream(file)){data.store(out,"fixture");}catch(IOException e){throw new RuntimeException(e);}}
  }
 }''',
 'android/widget/Toast.java': 'package android.widget;public class Toast {public static final int LENGTH_SHORT=0,LENGTH_LONG=1;public static final java.util.List<String> shown=new java.util.concurrent.CopyOnWriteArrayList<>();public static java.util.concurrent.CountDownLatch terminal;private String text;public static Toast makeText(android.content.Context c,String s,int d){Toast t=new Toast();t.text=s;return t;}public void show(){shown.add(text);if(text.equals("4")&&terminal!=null)terminal.countDown();}}',
 'org/telegram/messenger/ApplicationLoader.java': 'package org.telegram.messenger;public class ApplicationLoader {public static android.content.Context applicationContext=new android.content.Context();public static boolean isNetworkOnline(){return true;}}',
 'org/telegram/messenger/UserConfig.java': 'package org.telegram.messenger;public class UserConfig {public static volatile long userId=101;public static UserConfig getInstance(int a){return new UserConfig();}public long getClientUserId(){return userId;}}',
 'org/telegram/messenger/LocaleController.java': 'package org.telegram.messenger;public class LocaleController {public static String getString(int r){return String.valueOf(r);}}',
 'org/telegram/messenger/NotificationCenter.java': 'package org.telegram.messenger;public class NotificationCenter {public static int messagePlayingPlayStateChanged;public static NotificationCenter getInstance(int a){return new NotificationCenter();}public void postNotificationName(int id,Object... args){}}',
 'org/telegram/messenger/R.java': 'package org.telegram.messenger;public class R {public static class string {public static final int sg_music_resolving=1,sg_music_network_error=2,sg_music_timeout=3,sg_music_unavailable=4,sg_music_quality_kbps=5;}}',
})
STUBS['androidx/media3/common/Format.java'] = 'package androidx.media3.common;public class Format {public String sampleMimeType;public int averageBitrate=-1,sampleRate=-1;}'
media = (ROOT / 'TMessagesProj/src/main/java/org/telegram/messenger/MediaController.java').read_text()
adapter = '\n'.join(extract_method(media, signature).replace('private ', 'public ', 1) for signature in (
    'private boolean isResolvableMusic(', 'private void cancelMusicResolution(',
    'private boolean recoverMusicPlayback(', 'private void updateMusicBuffering(', 'public String getMusicPlaybackQuality(',
    'private void captureMusicPosition(', 'private boolean waitForMusicNetwork(', 'private void onMusicNetworkChanged(',
    'private boolean resolveMusicPlayback(MessageObject message, boolean failed, boolean routeChanged)',
    'public void cancelPendingCatalogPlayback(', 'private boolean resolveMusicPlayback('))
STUBS['soundgram/music/SmartRadioEngine.java'] = 'package soundgram.music;public class SmartRadioEngine {public static long session=1;public static long getSessionId(int a){return session;}}'
STUBS['soundgram/music/MediaResolutionHarness.java'] = '''package soundgram.music;
import org.telegram.messenger.*;
public class MediaResolutionHarness {
 public static final long WAVE_CONTEXT_ID=-999999999L;
 public MusicDiagnostics.Playback musicDiagnostics;
 public long playlistMergeDialogId=123,musicResolutionEpoch;public MessageObject resolvingMusicMessage,playingMessageObject,started;
 public String musicRecoveryKey;public int musicRecoveryAttempts,historyEnds,serviceStarts;
 public boolean musicYouTubeRefreshed,musicResolutionIsRecovery,isPaused,isSilent,playMusicAgain,waitingMusicNetwork;
 public Runnable musicNetworkTimeout,musicNetworkRecovery,musicQualityRecovery;public long musicNetworkUserId,musicNetworkWaveSession,musicPlaybackNetworkEpoch;
 public float seekToProgressPending;
 public VideoPlayer audioPlayer;public boolean isStreamingCurrentAudio=true;
 public static class VideoPlayer {public long position=80000,duration=200000;public int state=3;
  public YouTubeMusicClient.Stream stream;public androidx.media3.common.Format format;
  public YouTubeMusicClient.Stream getMusicStream(){return stream;}public androidx.media3.common.Format getAudioFormat(){return format;}
  public long getCurrentPosition(){return position;}public long getDuration(){return duration;}public int getPlaybackState(){return state;}}
 public static class ExoPlayer {public static final int STATE_READY=3,STATE_BUFFERING=2;}
 public final java.util.Set<String> failedMusicStreams=new java.util.HashSet<>();
 public final MusicResolutionSession musicResolution;public java.util.concurrent.CountDownLatch played;
 public MediaResolutionHarness(MusicResolutionSession.Resolver resolver){musicResolution=new MusicResolutionSession(resolver,1000);}
 public String musicHistoryKey(MessageObject m){return m.currentAccount+":"+m.getId()+":"+m.getDocument().id;}
 public void cancelNextMusicPreparation(){}
 public void finishMusicHistory(String reason){historyEnds++;}
 public void startMusicResolutionService(){serviceStarts++;}
 public void cleanupPlayer(boolean notify,boolean stop){cleanupPlayer(notify,stop,false,false);}
 public void cleanupPlayer(boolean notify,boolean stop,boolean a,boolean b){cancelMusicResolution();playingMessageObject=null;}
 public boolean playMessage(MessageObject m,boolean silent){started=m;isPaused=false;if(played!=null)played.countDown();return true;}
 public static class CastSync {public static boolean isActive(){return false;}}
''' + adapter.replace('TextUtils.', 'android.text.TextUtils.') + '}'


def main():
    with tempfile.TemporaryDirectory(prefix='velora-music-') as tmp:
        work = Path(tmp)
        jar = work / 'json.jar'
        cached_jar = os.environ.get('VELORA_TEST_JSON_JAR')
        jar.write_bytes(Path(cached_jar).read_bytes() if cached_jar else urllib.request.urlopen(URL, timeout=30).read())
        assert hashlib.sha256(jar.read_bytes()).hexdigest() == SHA256
        sources = []
        for name, body in STUBS.items():
            path = work / name
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(body)
            sources.append(path)
        subprocess.run(['javac', '--release', '17', '-cp', str(jar), '-d', str(work),
                        *map(str, sources), str(SOURCE / 'AudiusClient.java'),
                        str(SOURCE / 'MusicSourceResolver.java'), str(SOURCE / 'MusicWebSearcher.java'),
                        str(SOURCE / 'MusicTrackIdentity.java'), str(SOURCE / 'MusicResolutionSession.java'),
                        str(SOURCE / 'MusicDiagnostics.java'), str(SOURCE / 'MusicPlaybackDataSource.java'), str(SOURCE / 'MusicMetadataCache.java'), str(SOURCE / 'MusicBufferPolicy.java'), str(SOURCE / 'MusicNextTrackPreparation.java'), str(SOURCE / 'MusicNetworkState.java'), str(SOURCE / 'MusicAudioQuality.java'), str(SOURCE / 'SoundGramConfig.java'),
                        str(SOURCE / 'YouTubeMusicClient.java'), str(SOURCE / 'YouTubeMusicDataSource.java'),
                        str(SOURCE / 'wave/InnerTubeClient.java'),
                        str(ROOT / 'TMessagesProj_Modules/media/libraries/datasource/src/main/java/androidx/media3/datasource/ResolvingDataSource.java'),
                        str(ROOT / 'tests/music/YouTubeMusicTest.java'),
                        str(ROOT / 'tests/music/MusicSourcesTest.java'),
                        str(ROOT / 'tests/music/MusicReliabilityTest.java'), str(ROOT / 'tests/music/MusicAudioQualityTest.java'), str(ROOT / 'tests/music/MusicCachingTest.java'), str(ROOT / 'tests/music/MusicPerformanceTest.java')], check=True)
        subprocess.run(['java', '-cp', f'{work}:{jar}', 'soundgram.music.MusicSourcesTest'], check=True, timeout=20)
        subprocess.run(['java', f'-Dvelora.music.fixture={work}', '-cp', f'{work}:{jar}', 'soundgram.music.YouTubeMusicTest'], check=True, timeout=20)
        subprocess.run(['java', f'-Dvelora.music.fixture={work}', '-cp', f'{work}:{jar}', 'soundgram.music.MusicReliabilityTest'], check=True, timeout=25)
        subprocess.run(['java', '-cp', f'{work}:{jar}', 'soundgram.music.MusicCachingTest'], check=True, timeout=20)
        subprocess.run(['java', f'-Dvelora.music.fixture={work}', '-cp', f'{work}:{jar}', 'soundgram.music.MusicPerformanceTest'], check=True, timeout=25)
        quality_command = ['java', f'-Dvelora.music.fixture={work}', '-cp', f'{work}:{jar}', 'soundgram.music.MusicAudioQualityTest']
        subprocess.run(quality_command, check=True, timeout=20)
        subprocess.run(quality_command + ['restore'], check=True, timeout=20)
        # Syntax-only parsing of all changed Java files, including large Android callers.
        parser = work / 'Parse.java'
        parser.write_text('''import javax.tools.*;import com.sun.source.util.*;
public class Parse { public static void main(String[] args) throws Exception {
 DiagnosticCollector<JavaFileObject> ds=new DiagnosticCollector<>();
 JavaCompiler c=ToolProvider.getSystemJavaCompiler();
 try(StandardJavaFileManager fm=c.getStandardFileManager(ds,null,null)) {
  JavacTask t=(JavacTask)c.getTask(null,fm,ds,java.util.List.of("-proc:none"),null,fm.getJavaFileObjects(args));
  t.parse();
  for(Diagnostic<?> d:ds.getDiagnostics()) if(d.getKind()==Diagnostic.Kind.ERROR) throw new AssertionError(d);
 }
 System.out.println("Changed Java syntax: PASS");
}}''')
        subprocess.run(['javac', '-d', str(work), str(parser)], check=True)
        callers = [SOURCE / name for name in ['AudiusClient.java', 'MusicSourceResolver.java',
                   'MusicWebSearcher.java', 'ChannelMusicFragment.java', 'wave/WaveQueueManager.java',
                   'YouTubeMusicClient.java', 'YouTubeMusicDataSource.java', 'wave/InnerTubeClient.java']]
        callers.append(ROOT / 'TMessagesProj/src/main/java/org/telegram/messenger/MediaController.java')
        callers.append(ROOT / 'TMessagesProj/src/main/java/org/telegram/messenger/MusicPlayerService.java')
        callers.append(ROOT / 'TMessagesProj/src/main/java/org/telegram/messenger/ApplicationLoader.java')
        callers.append(ROOT / 'TMessagesProj/src/main/java/org/telegram/messenger/NotificationCenter.java')
        callers.append(SOURCE / 'MusicNetworkHelper.java')
        callers.append(SOURCE / 'MusicNetworkState.java')
        callers.append(SOURCE / 'MusicAudioQuality.java')
        callers.append(SOURCE / 'SoundGramConfig.java')
        callers.append(ROOT / 'TMessagesProj/src/main/java/soundgram/ui/SoundGramStyleSettingsFragment.java')
        callers.append(SOURCE / 'MusicResolutionSession.java')
        callers.append(SOURCE / 'MusicTrackIdentity.java')
        callers.append(ROOT / 'TMessagesProj/src/main/java/org/telegram/ui/Components/AudioPlayerAlert.java')
        callers.append(ROOT / 'TMessagesProj/src/main/java/org/telegram/ui/Components/VideoPlayer.java')
        subprocess.run(['java', '-cp', str(work), 'Parse', *map(str, callers)], check=True)
        expected_quality_keys = {'sg_music_quality_' + key for key in ('title', 'auto', 'maximum', 'saver', 'hint', 'kbps')}
        for language in ('values', 'values-ru-rRU'):
            resources = ET.parse(ROOT / 'TMessagesProj/src/main/res' / language / 'strings_soundgram.xml').getroot()
            for key in expected_quality_keys:
                assert len(resources.findall(f"string[@name='{key}']")) == 1
        player_source = (ROOT / 'TMessagesProj/src/main/java/org/telegram/ui/Components/VideoPlayer.java').read_text()
        assert 'onBandwidthEstimate(' in player_source and 'MusicAudioQuality.sample(' in player_source
        assert 'setMusicQualityMonitoring(isResolvableMusic(messageObject))' in media
        for language in ('values', 'values-ru'):
            resources = ET.parse(ROOT / 'TMessagesProj/src/main/res' / language / 'strings_soundgram.xml').getroot()
            for key in ('sg_music_cache_clear', 'sg_music_cache_cleared', 'sg_music_cache_clear_failed'):
                assert len(resources.findall(f"string[@name='{key}']")) == 1
        cache_media = (ROOT / 'TMessagesProj/src/main/java/org/telegram/messenger/MediaController.java').read_text()
        for signature in ('private void onMusicNetworkChanged(', 'private void clearPlaylist(', 'public void setPlaybackOrderType(', 'private void cancelMusicResolution(', 'public boolean pauseMessage(MessageObject messageObject, boolean smoothFade)'):
            assert 'cancelNextMusicPreparation();' in extract_method(cache_media, signature)
        prefetch = extract_method(cache_media, 'private void preloadNextTrack(')
        assert 'openConnection' not in prefetch and 'getInputStream' not in prefetch
        assert 'canPrepareNextTrack()' in prefetch and 'networkEpoch ==' in prefetch
        assert 'musicBuffer.maxBytes' in player_source and 'monitorMusicQuality ? musicBuffer' in player_source
        diagnostics_state = player_source[player_source.rindex('public void onPlayerStateChanged('):]
        assert 'musicDiagnostics.buffering(' in extract_method(diagnostics_state, 'public void onPlayerStateChanged(')
        for callback in ('onAudioPositionAdvancing(', 'onAudioInputFormatChanged('):
            assert callback in player_source
        settings = (ROOT / 'TMessagesProj/src/main/java/soundgram/ui/SoundGramStyleSettingsFragment.java').read_text()
        assert 'ACTION_CREATE_DOCUMENT' in settings and 'MusicDiagnostics.export(report ->' in settings
        assert 'MusicDiagnostics.clear(' in settings and 'MusicDiagnostics.setEnabled(' in settings
        for language in ('values', 'values-ru'):
            resources = ET.parse(ROOT / 'TMessagesProj/src/main/res' / language / 'strings_soundgram.xml').getroot()
            for suffix in ('', '_enabled', '_hint', '_export', '_clear', '_done', '_failed'):
                assert len(resources.findall(f"string[@name='sg_music_diagnostics{suffix}']")) == 1
        print('Music diagnostic playback callbacks, TXT/cleanup and RU/EN wiring: PASS')
        print('Music caching RU/EN, buffer and cancellation wiring: PASS')
        print('Audio quality RU/EN resources and measured bandwidth wiring: PASS')


if __name__ == '__main__':
    main()
