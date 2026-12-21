#!/usr/bin/env python3
"""Wave lifecycle on host JVM: real engine and extracted UI handlers, no SDK/network."""
from pathlib import Path
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[2]
SRC = ROOT / 'TMessagesProj/src/main/java'

def method(source, signature):
    start = source.index(signature)
    opening = source.index('{', start)
    depth = 1
    end = opening + 1
    while depth:
        depth += (source[end] == '{') - (source[end] == '}')
        end += 1
    return source[start:end]

STUBS = {
'android/content/Context.java': 'package android.content; public class Context {}',
'android/content/SharedPreferences.java': '''package android.content;
public class SharedPreferences {
 private final java.util.Map<String,Object> data=new java.util.HashMap<>();
 public String getString(String k,String d){return (String)data.getOrDefault(k,d);}
 public float getFloat(String k,float d){return (Float)data.getOrDefault(k,d);}
 public Editor edit(){return new Editor();}
 public class Editor {
  public Editor putString(String k,String v){data.put(k,v);return this;}
  public Editor putFloat(String k,float v){data.put(k,v);return this;} public void apply(){}
 }
}''',
'org/telegram/messenger/MessagesController.java': '''package org.telegram.messenger;
public class MessagesController {
 static final java.util.Map<Integer,android.content.SharedPreferences> prefs=new java.util.HashMap<>();
 public static android.content.SharedPreferences getMainSettings(int a){return prefs.computeIfAbsent(a,k->new android.content.SharedPreferences());}
}''',
'org/telegram/messenger/AndroidUtilities.java': '''package org.telegram.messenger;
public class AndroidUtilities {
 public static final java.util.Queue<Runnable> ui=new java.util.concurrent.ConcurrentLinkedQueue<>();
 public static final java.util.Map<Runnable,Long> delayed=new java.util.concurrent.ConcurrentHashMap<>();
 public static void runOnUIThread(Runnable r){ui.add(r);}
 public static void runOnUIThread(Runnable r,long ms){delayed.put(r,ms);}
 public static void cancelRunOnUIThread(Runnable r){if(r!=null)delayed.remove(r);}
 public static void drain(){Runnable r;while((r=ui.poll())!=null)r.run();}
}''',
'org/telegram/messenger/FileLog.java': 'package org.telegram.messenger; public class FileLog {public static void e(String s,Exception e){} public static void e(Object o){} public static void d(String s){} public static void w(String s){} }',
'org/telegram/messenger/SharedConfig.java': 'package org.telegram.messenger; public class SharedConfig {public static boolean shuffleMusic,playOrderReversed;}',
'org/telegram/messenger/UserConfig.java': 'package org.telegram.messenger; public class UserConfig { public static final java.util.Map<Integer,Long> users=new java.util.HashMap<>();private int account;public static UserConfig getInstance(int a){UserConfig c=new UserConfig();c.account=a;return c;} public long getClientUserId(){return users.getOrDefault(account,100L+account);} }',
'org/telegram/messenger/MessageObject.java': '''package org.telegram.messenger; public class MessageObject {
 public static class Owner {public String message="SG_STREAM|||fixture";}public Owner messageOwner=new Owner();
 public static class Document {public long id=7;}public Document getDocument(){return new Document();}
 public boolean isMusic(){return true;}public int getId(){return title.hashCode();}public long getDialogId(){return 123;}
 public int currentAccount; public String getMusicAuthor(){return "artist";}public String getMusicTitle(){return title;}public final String title; public MessageObject(String t){title=t;}
}''',
'org/telegram/messenger/MediaController.java': '''package org.telegram.messenger;
import java.util.*;
public class MediaController {
 public static final long WAVE_CONTEXT_ID=-999999999L;
 static final MediaController instance=new MediaController();public static MediaController getInstance(){return instance;}
 public ArrayList<MessageObject> queue=new ArrayList<>(); public MessageObject playing;public boolean paused,playerAvailable=true;public int replacements;public long position;
 public boolean isPlayingMessage(MessageObject m){return playerAvailable && m!=null && playing==m;}public boolean isResolvingMusic(MessageObject m){return false;}
 public MessageObject getPlayingMessageObject(){return playing;} public boolean isMessagePaused(){return paused;}
 public void playMessage(MessageObject m){playing=m;paused=false;position=0;playerAvailable=true;} public void pauseMessage(MessageObject m){paused=true;}
 public void setPlaylist(ArrayList<MessageObject> q,MessageObject first,long id){if(id!=WAVE_CONTEXT_ID)throw new AssertionError();queue=new ArrayList<>(q);replacements++;playMessage(first);}
 public void addTracksToPlaylist(ArrayList<MessageObject> q){queue.addAll(q);}
}''',
'soundgram/music/wave/SeedSelector.java': '''package soundgram.music.wave;
import java.util.*;import java.util.concurrent.*;import java.util.concurrent.atomic.*;import org.telegram.messenger.*;
public class SeedSelector {
 public static volatile String blocked="", failure=""; public static volatile CountDownLatch entered=new CountDownLatch(1), release=new CountDownLatch(1), finished=new CountDownLatch(1);
 public static volatile AtomicBoolean blockedFlag;
 static List<String> select(String name,AtomicBoolean flag){
  if(name.equals(blocked)) {blockedFlag=flag;entered.countDown();while(release.getCount()>0)try{release.await();}catch(InterruptedException ignored){}finished.countDown();}
  if(name.equals(failure))throw new IllegalStateException("search failed");
  return Arrays.asList(name);
 }
 public static List<String> selectSeedsByGenre(String g,String m,AtomicBoolean c){return select(g,c);}
 public static List<String> selectSeedsByArtist(String a,AtomicBoolean c){return select(a,c);}
 public static List<String> selectSeedsByAlbum(String a,String b,ArrayList<MessageObject> t,AtomicBoolean c){return select(b,c);}
 public static List<String> selectSeedsByPlaylist(ArrayList<MessageObject> t,AtomicBoolean c){return select("playlist",c);}
}''',
'soundgram/music/wave/WaveQueueManager.java': '''package soundgram.music.wave;
import java.util.*;import org.telegram.messenger.*;import soundgram.music.*;
public class WaveQueueManager {
 public static final int MODE_GENRE=0,MODE_ARTIST=1,MODE_ALBUM=2,MODE_PLAYLIST=3;
 public static final Map<String,WaveQueueManager> all=new java.util.concurrent.ConcurrentHashMap<>();
 public final SmartRadioEngine.WaveCallback cb;public final String mood;public final float progress;public boolean stopped;public int completed,skips;
 public WaveQueueManager(int a,SmartRadioEngine.WaveCallback cb,String m,float p){this.cb=cb;mood=m;progress=p;}
 public void startSession(List<String> s,int mode,String target){all.put(target,this);}
 public void startSession(List<String> s,int mode,String a,String b,List<MessageObject> t){all.put(b,this);}
 public void startSession(List<String> s,int mode,List<MessageObject> t){all.put("playlist",this);}
 public boolean preparedOnly; public soundgram.music.wave.WaveRecommendationMode recommendationMode;public void setRecommendationMode(soundgram.music.wave.WaveRecommendationMode mode){recommendationMode=mode;}public void prepareOnly(){preparedOnly=true;}public void activatePrepared(){preparedOnly=false;}public boolean awaitStopped(long t,java.util.concurrent.TimeUnit unit){return true;}
 public void stop(){stopped=true;} public void reportSkip(String a,String t,long ms){if(ms<20_000)skips++;} public void reportTrackPlayed(MessageObject m){completed++;}
}''',
'soundgram/ui/RadioGenreScaleView.java': '''package soundgram.ui;public class RadioGenreScaleView {String genre="инди";public String getSelectedGenre(){return genre;}public void setSelectedGenre(String g){genre=g;}}''',
}

STUBS['android/content/SharedPreferences.java'] = (ROOT / 'tests/music/fixtures/SharedPreferences.java').read_text()
STUBS['org/telegram/messenger/MessagesController.java'] = STUBS['org/telegram/messenger/MessagesController.java'].replace('new android.content.SharedPreferences()', 'new android.content.SharedPreferences(a==0 ? "mainconfig" : "mainconfig"+a)')

ui = (SRC / 'soundgram/music/ChannelMusicFragment.java').read_text()
helpers = '\n'.join(method(ui, sig).replace('private ', 'public ', 1) for sig in (
    'private boolean isWaveSettingsOwner(', 'private void restoreWaveSettings(', 'private String waveMoodLabel(',
    'private String selectedWaveGenre(', 'private void selectWaveGenre(', 'private void cancelWaveGenreDraft(',
    'private void updateWaveGenreDisplay(', 'private void applyWaveGenre(', 'private void startGenreWave(',
    'private SmartRadioEngine.WaveCallback genreWaveCallback(', 'private void updateWavePlayButton('))
click_start = ui.index('        liveBtnContainer.setOnClickListener(v -> {')
click_end = ui.index('\n        });', click_start)
click = ui[ui.index('\n', click_start)+1:click_end]
# Exercise the real click body, substituting only Android widgets/services.
STUBS['soundgram/music/WaveUi.java'] = '''package soundgram.music;
import android.content.Context;import org.telegram.messenger.*;import java.util.*;
public class WaveUi {
 public int currentAccount; public TextView waveLiveText=new TextView(),waveGenreTitle=new TextView(),playWaveBtn=new TextView();
 public long waveSettingsUserId=100;public TextView waveMoodSlider,waveMoodCaption;public String waveDraftGenre;
 public Runnable waveGenreDisplay; public soundgram.ui.RadioGenreScaleView waveGenreScale;
 public final Runnable waveStatusUpdater=this::updateWavePlayButton;
 public static class TextView {public String text="";public int progress,imageResource;public void setProgress(int p){progress=p;}public void setText(String s){text=s;}public void setTextColor(int c){} public void setImageResource(int r){imageResource=r;}}
 public static class AudioPlayerAlert extends org.telegram.ui.Components.AudioPlayerAlert {}
 public static class SoundGramDesignTokens {public static final int COLOR_ACCENT=1,COLOR_ACCENT_TEXT=1,COLOR_TEXT=2;public static void text(TextView v,java.util.function.IntSupplier c){v.setTextColor(c.getAsInt());}}
 public static class Toast {public static int errors;public static final int LENGTH_SHORT=0;public static Toast makeText(Context c,String s,int n){errors++;return new Toast();}public void show(){}}
 public static class R {public static class string {public static int sg_wave_save_failed=9,sg_mood_calm=10,sg_mood_steady=11,sg_mood_energetic=12,sg_mood_max=13,sg_wave_error=1,sg_home_wave_play=101,sg_home_wave_pause=102,sg_wave_switching=2,sg_wave_genre_preparing=3,sg_wave_genre_queued=4,sg_wave_genre_ready=5;} public static class drawable {public static int ic_pause=1,ic_play=2;}}
 public String getString(int id){return id==2 ? "Переключаем волну…" : "resource-"+id;}public void applySpringClick(Object v){}
''' + helpers + '\n public void click(Context context){Object v=null;TextView liveBtnText=waveLiveText;\n' + click.replace('soundgram.ui.SoundGramDesignTokens.', 'SoundGramDesignTokens.') + '\n}}'

STUBS['org/telegram/ui/Components/AudioPlayerAlert.java'] = 'package org.telegram.ui.Components;public class AudioPlayerAlert {public static final int SOURCE_WAVE=1;public static int currentSource;public static String currentSourceLabel;}'

# Compile and execute the actual MediaController history adapter methods too.
media = (SRC / 'org/telegram/messenger/MediaController.java').read_text()
STUBS['android/os/SystemClock.java'] = 'package android.os;public class SystemClock {public static long elapsed;public static long elapsedRealtime(){return elapsed;}}'
STUBS['org/telegram/messenger/Utilities.java'] = """package org.telegram.messenger;public class Utilities {
 public static final Queue globalQueue=new Queue();public static class Queue {
  public final java.util.Queue<Runnable> pending=new java.util.ArrayDeque<>();public void postRunnable(Runnable r){pending.add(r);}
  public void drain(){Runnable r;while((r=pending.poll())!=null)r.run();}
 }}"""
STUBS['soundgram/music/wave/WaveHistoryDao.java'] = """package soundgram.music.wave;public class WaveHistoryDao {
 public static final java.util.List<MusicPlaybackTracker.Snapshot> rows=new java.util.ArrayList<>();
 public static WaveHistoryDao getInstance(){return new WaveHistoryDao();}public void recordPlayback(MusicPlaybackTracker.Snapshot s){rows.add(s);}
 }"""
adapter = '\n'.join(method(media, sig).replace('private ', 'public ', 1) for sig in (
    'private String musicHistoryKey(', 'private void selectMusicHistory(', 'private void sampleMusicHistory(',
    'private void suspendMusicHistory(', 'private void finishMusicHistory('))
STUBS['soundgram/music/HistoryMediaHarness.java'] = """package soundgram.music;
import org.telegram.messenger.*;import android.os.SystemClock;
public class HistoryMediaHarness {
 public static final long WAVE_CONTEXT_ID=MediaController.WAVE_CONTEXT_ID;
 public long playlistMergeDialogId=WAVE_CONTEXT_ID;public MessageObject playingMessageObject;
 public VideoPlayer audioPlayer=new VideoPlayer(),videoPlayer;public boolean isPaused;public float seekToProgressPending;
 public final soundgram.music.wave.MusicPlaybackTracker musicHistory=new soundgram.music.wave.MusicPlaybackTracker();
 public static class ExoPlayer {public static final int STATE_READY=3;}
 public static class CastSync {public static boolean active;public static boolean isActive(){return active;}}
 public static class VideoPlayer {
  public long position,duration=10_000;public int state=3;public boolean playing=true;
  public long getCurrentPosition(){return position;}public long getDuration(){return duration;}
  public boolean isPlaying(){return playing;}public int getPlaybackState(){return state;}public float getPlaybackSpeed(){return 1;}
 }
""" + adapter + '}'

STUBS['org/telegram/messenger/MediaController.java'] = STUBS['org/telegram/messenger/MediaController.java'][:-1] + """
 public MessageObject playingMessageObject;public long playlistMergeDialogId=WAVE_CONTEXT_ID;public final List<String> reasons=new ArrayList<>();
 public static class CastSync {public static boolean isActive(){return false;}}
 public void finishMusicHistory(String reason){reasons.add(reason);}public void cancelNextMusicPreparation(){}
 public boolean boundary(boolean natural){playingMessageObject=playing;if(natural)finishMusicHistory("transition");return playPreparedWaveGenre(natural);}
""" + method(media, 'private boolean playPreparedWaveGenre(').replace('private ', 'public ', 1) + '}'

# Static wiring checks supplement execution of the extracted handlers.
assert ui.index('SmartRadioEngine.restoreSettings(currentAccount);') < ui.index('scaleView.setSelectedGenre(SmartRadioEngine.currentConfig.query);')
assert 'waveBars.setProgress(Math.round(SmartRadioEngine.currentConfig.moodProgress * 100))' in ui
assert 'android.widget.SeekBar waveBars' in ui
assert 'waveBars.setContentDescription(getString(R.string.sg_home_mood))' in ui
assert 'moodCenter.setText(waveMoodLabel(SmartRadioEngine.currentConfig.moodProgress))' in ui
assert 'if (!bar.isPressed()) SmartRadioEngine.saveSettings(currentAccount)' in ui
assert 'onStopTrackingTouch(android.widget.SeekBar bar) { SmartRadioEngine.saveSettings(currentAccount); }' in ui
sheet = method(ui, 'private void showWaveGenreSheet(')
assert 'currentConfig.query =' not in sheet
assert 'sg_wave_cancel' in sheet
assert 'applyWaveGenre(context, genre);' not in ui
assert 'playPreparedWaveGenre(byStop)' in method(media, 'private void playNextMessageWithoutOrder(')
assert 'hasPendingGenre(currentPlayingMessageObject.currentAccount)' in media
assert 'applyWaveGenre(context, selectedGenre[0]);' in sheet
assert 'restoreWaveSettings();' in method(ui, 'public void onResume(')
scale = method((SRC / 'soundgram/ui/RadioGenreScaleView.java').read_text(), 'public void setSelectedGenre(')
assert 'listener.' not in scale and 'snapToIndex' not in scale

with tempfile.TemporaryDirectory(prefix='velora-wave-') as temp:
    base = Path(temp)
    for name, source in STUBS.items():
        target = base / name
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(source)
    sources = list(base.rglob('*.java')) + [SRC / 'soundgram/music/SmartRadioEngine.java', SRC / 'soundgram/music/wave/WaveRecommendationMode.java', SRC / 'soundgram/music/wave/MusicPlaybackTracker.java', SRC / 'soundgram/music/wave/TrackSanitizer.java', SRC / 'soundgram/music/WavePlayback.java', ROOT / 'tests/music/WaveSessionTest.java', ROOT / 'tests/music/MusicPlaybackIntegrationTest.java']
    subprocess.run(['javac', '-encoding', 'UTF-8', '-d', str(base / 'classes'), *map(str, sources)], check=True)
    subprocess.run(['java', '-cp', str(base / 'classes'), 'soundgram.music.WaveSessionTest'], check=True, timeout=20)
    subprocess.run(['java', '-cp', str(base / 'classes'), 'soundgram.music.MusicPlaybackIntegrationTest'], check=True, timeout=20)
print('Wave UI initialization/draft wiring checks passed')

# Compile the actual queue manager too; providers return empty results locally.
STUBS.pop('soundgram/music/wave/WaveQueueManager.java')
STUBS.pop('soundgram/music/WaveUi.java')
STUBS.pop('soundgram/music/HistoryMediaHarness.java')
STUBS['android/os/SystemClock.java'] = '''package android.os;public class SystemClock {
 public static long uptimeMillis(){return System.nanoTime()/1000000;}public static void sleep(long ms){try{Thread.sleep(ms);}catch(InterruptedException ignored){}}
}'''
STUBS['org/telegram/messenger/MessageObject.java'] = '''package org.telegram.messenger;public class MessageObject {
 public int currentAccount;public static class Owner {public String message="";}public Owner messageOwner=new Owner();
 public String getMusicAuthor(){return "artist";}public String getMusicTitle(){return "title";}public long getDuration(){return 180;}
}'''
STUBS['org/telegram/messenger/MediaController.java'] = '''package org.telegram.messenger;import java.util.*;
public class MediaController {public static final long WAVE_CONTEXT_ID=-999999999L;static final MediaController instance=new MediaController();
 public static MediaController getInstance(){return instance;}public long getPlaylistMergeDialogId(){return WAVE_CONTEXT_ID;}
 public ArrayList<MessageObject> getPlaylist(){return new ArrayList<>();}public int getPlayingMessageObjectNum(){return 0;}public MessageObject getPlayingMessageObject(){return null;}
}'''
seed = STUBS['soundgram/music/wave/SeedSelector.java']
STUBS['soundgram/music/wave/SeedSelector.java'] = seed.replace(' public static volatile String blocked=', ''' public static boolean explode;
 public static class CanonicalSeed {public String artist,title;}
 public static List<CanonicalSeed> getCanonicalSeedsForGenre(String g,int m){if(explode)throw new IllegalStateException();return Collections.emptyList();}
 public static String normalizeGenre(String g){return "default";}public static int parseMoodIndex(String m,float p){return 0;}
 public static String getDeezerGenreQuery(String g){return "";}
 public static List<String> selectSeedsByGenre(String g,AtomicBoolean c){return Collections.emptyList();}
 public static volatile String blocked=''')
STUBS.update({
'soundgram/music/wave/InnerTubeClient.java': '''package soundgram.music.wave;import java.util.*;import java.util.concurrent.atomic.*;
public class InnerTubeClient {
 public static class RawTrack {public String videoId,title,artist,downloadUrl,coverUrl;public int durationSec;
  public RawTrack(String v,String t,String a,int d){videoId=v;title=t;artist=a;durationSec=d;}
  public RawTrack(String v,String t,String a,int d,String u,String c){this(v,t,a,d);downloadUrl=u;coverUrl=c;}}
 public static class NextResult {public List<RawTrack> tracks=new ArrayList<>();public String continuationToken;}
 public static NextResult fetchRadioBatch(String s,String t,AtomicBoolean c){return new NextResult();}
 public static List<RawTrack> searchSongs(String s,int n,AtomicBoolean c){return Collections.emptyList();}
}''',
'soundgram/music/wave/WaveHistoryDao.java': '''package soundgram.music.wave;public class WaveHistoryDao {
 public static class HistoryEntry {
  public String attemptId,hash,artist,title,endReason,replayOf;public long startedAt,listenedMs,listenedAt,completedAt,skippedAt;
 }
 public static final java.util.Map<Long,java.util.List<HistoryEntry>> histories=new java.util.HashMap<>();public static int reads;
 public static WaveHistoryDao getInstance(){return new WaveHistoryDao();}public boolean isRecentlyPlayed(long a,String h){return false;}
 public java.util.ArrayList<HistoryEntry> readHistory(long a,int limit){reads++;return new java.util.ArrayList<>(histories.getOrDefault(a,java.util.Collections.emptyList()));}
}''',
'soundgram/music/ChannelMusicFragment.java': '''package soundgram.music;import org.telegram.messenger.*;
public class ChannelMusicFragment {public static int parseDuration(String s){return 180;}
 public static MessageObject createWebMessageObject(int a,String t,String art,String u,int d,long id,String c){return new MessageObject();}}
''',
'soundgram/music/MusicWebSearcher.java': '''package soundgram.music;import java.util.*;
public class MusicWebSearcher {public static class WebTrack {public String title,artist,duration,coverUrl,downloadUrl;}
 public static ArrayList<WebTrack> getGenreTracksSync(String q){return new ArrayList<>();}public static ArrayList<String> getSimilarArtistsSync(String s){return new ArrayList<>();}
 public static boolean isArtistMatch(String a,String b){return true;}public static WebTrack searchTrackStrict(String a,String t,int d){return null;}
 public static WebTrack resolveHitmosSync(String t,String a){return null;}}
''',
'soundgram/music/MusicDiagnostics.java': '''package soundgram.music;public class MusicDiagnostics {public enum Event {WAVE_CANDIDATES_MS,WAVE_FIRST_READY_MS}public static long now(){return System.nanoTime()/1000000;}public static void record(Event e,long v,long d){}}''',
'soundgram/music/MusicSourceResolver.java': '''package soundgram.music;import soundgram.music.wave.*;
public class MusicSourceResolver {public static final java.util.List<String> attempted=new java.util.concurrent.CopyOnWriteArrayList<>();public static MusicWebSearcher.WebTrack resolveYouTubeCandidate(InnerTubeClient.RawTrack t){attempted.add(t.artist+"/"+t.title);return null;}
 public static MusicWebSearcher.WebTrack resolveAudius(String a,String t,int d){return null;}}
''',
})
with tempfile.TemporaryDirectory(prefix='velora-wave-queue-') as temp:
    base = Path(temp)
    for name, source in STUBS.items():
        target = base / name
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(source)
    sources = list(base.rglob('*.java')) + [SRC / 'soundgram/music/SmartRadioEngine.java', SRC / 'soundgram/music/wave/WaveRecommendationMode.java', SRC / 'soundgram/music/wave/WaveQueueManager.java', SRC / 'soundgram/music/wave/MusicPlaybackTracker.java', SRC / 'soundgram/music/wave/WavePreferences.java', SRC / 'soundgram/music/wave/TrackSanitizer.java', ROOT / 'tests/music/WaveQueueFailureTest.java', ROOT / 'tests/music/WavePreferencesQueueTest.java']
    subprocess.run(['javac', '-encoding', 'UTF-8', '-d', str(base / 'classes'), *map(str, sources)], check=True)
    subprocess.run(['java', '-cp', str(base / 'classes'), 'soundgram.music.WaveQueueFailureTest'], check=True, timeout=20)
    subprocess.run(['java', '-cp', str(base / 'classes'), 'soundgram.music.WavePreferencesQueueTest'], check=True, timeout=20)

subprocess.run(['java', str(ROOT / 'tests/music/WaveSyntaxCheck.java'), *[str(SRC / name) for name in (
    'soundgram/music/SmartRadioEngine.java', 'soundgram/music/wave/WaveQueueManager.java',
    'soundgram/music/ChannelMusicFragment.java', 'soundgram/ui/RadioGenreScaleView.java',
    'soundgram/music/wave/WavePreferences.java')]], check=True)
import xml.etree.ElementTree as ET
for directory in ('values', 'values-ru-rRU'):
    strings = ET.parse(SRC.parent / 'res' / directory / 'strings_soundgram.xml').getroot()
    for name in ('sg_wave_switching', 'sg_wave_error'):
        assert len(strings.findall(f"string[@name='{name}']")) == 1
print('Wave RU/EN resources passed')

for directory in ('values', 'values-ru'):
    strings = ET.parse(SRC.parent / 'res' / directory / 'strings_soundgram.xml').getroot()
    for name in ('sg_wave_cancel', 'sg_wave_genre_preparing', 'sg_wave_genre_queued', 'sg_wave_genre_ready'):
        assert len(strings.findall(f"string[@name='{name}']")) == 1
print('Wave draft/apply/cancel RU/EN resources passed')
