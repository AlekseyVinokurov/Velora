#!/usr/bin/env python3
"""Home JVM checks with real SQLite, controlled catalogs and minimal Android UI doubles."""
import ast
import hashlib
import os
from pathlib import Path
import subprocess
import tempfile
import urllib.request
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[2]
SRC = ROOT / 'TMessagesProj/src/main/java'
# Reuse only the API doubles, without executing unrelated history tests.
module = ast.parse((ROOT / 'tests/music/history_run.py').read_text())
STUBS = next(ast.literal_eval(node.value) for node in module.body
             if isinstance(node, ast.Assign) and any(isinstance(t, ast.Name) and t.id == 'STUBS' for t in node.targets))

def method(source, signature):
    start = source.index(signature)
    opening = source.index('{', start)
    depth, end = 1, opening + 1
    while depth:
        depth += (source[end] == '{') - (source[end] == '}')
        end += 1
    return source[start:end]

resolver = (SRC / 'soundgram/music/MusicSourceResolver.java').read_text()
STUBS.update({
'soundgram/music/MusicSourceResolver.java': 'package soundgram.music;import java.util.Locale;import java.text.Normalizer;public class MusicSourceResolver {' + method(resolver, '    static boolean matches(') + method(resolver, '    private static String normalize(') + '}',
'soundgram/music/MusicWebSearcher.java': '''package soundgram.music;
public class MusicWebSearcher {
 public static volatile boolean failChart;
 public static final java.util.Map<String,String> responses = new java.util.concurrent.ConcurrentHashMap<>();
 public static volatile java.util.concurrent.CountDownLatch gate, entered;
 public static volatile String gateUrl;
 public static String fetchHtml(String url) throws Exception {
  String response=responses.getOrDefault(url, "{\\"data\\":[]}");
  java.util.concurrent.CountDownLatch captured=gateUrl==null || gateUrl.equals(url) ? gate : null;
  if(captured!=null){
   if(entered!=null)entered.countDown();
   boolean waiting=true;
   while(waiting)try{captured.await(3,java.util.concurrent.TimeUnit.SECONDS);waiting=false;}catch(InterruptedException ignored){}
  }
  if(failChart && url.contains("chart"))throw new java.io.IOException("Catalog fixture unavailable");
  return response;
 }
}''',
'soundgram/music/PlaylistSyncManager.java': '''package soundgram.music;import java.io.*;import java.nio.file.*;
public class PlaylistSyncManager {
 public static class PlaylistData {public boolean isDeleted;public String title="";}
 public static PlaylistData readPlaylistFile(File file) {PlaylistData d=new PlaylistData();try{d.title=Files.readString(file.toPath());}catch(IOException e){throw new RuntimeException(e);}return d;}
}''',
'soundgram/music/wave/InnerTubeClient.java': '''package soundgram.music.wave;import java.util.*;import java.util.concurrent.atomic.AtomicBoolean;
public class InnerTubeClient {
 public static final List<String> queries=java.util.Collections.synchronizedList(new ArrayList<>());
 public static int calls; public static List<RawTrack> search=List.of(),radio=List.of();
 public static class RawTrack {public String videoId,title,artist,downloadUrl,coverUrl;public int durationSec;
 public RawTrack(String id,String title,String artist,int duration){videoId=id;this.title=title;this.artist=artist;durationSec=duration;}
 public RawTrack(String id,String title,String artist,int duration,String url,String cover){this(id,title,artist,duration);downloadUrl=url;coverUrl=cover;}}
 public static class NextResult {public List<RawTrack> tracks;NextResult(List<RawTrack> t){tracks=t;}}
 public static List<RawTrack> searchSongs(String q,int n,AtomicBoolean c){calls++;queries.add(q);return search;}
 public static NextResult fetchRadioBatch(String id,String token,AtomicBoolean c){calls++;return new NextResult(radio);}
}''',
'org/telegram/messenger/AndroidUtilities.java': '''package org.telegram.messenger;
public class AndroidUtilities {
 public static final java.util.Queue<Runnable> ui=new java.util.concurrent.ConcurrentLinkedQueue<>();
 public static int dp(float n){return (int)n;} public static Object bold(){return null;}
 public static void runOnUIThread(Runnable r){ui.add(r);}public static void drain(){Runnable r;while((r=ui.poll())!=null)r.run();}
}''',
'org/telegram/messenger/FileLog.java': 'package org.telegram.messenger;public class FileLog {public static void e(String m){}public static void e(String m,Throwable e){}}',
'org/telegram/messenger/UserConfig.java': 'package org.telegram.messenger;public class UserConfig {public static long user=101;public static UserConfig getInstance(int a){return new UserConfig();}public long getClientUserId(){return user;}}',
'org/telegram/messenger/LocaleController.java': 'package org.telegram.messenger;public class LocaleController {public static String getString(int id){return "fixture";}}',
'android/graphics/drawable/ColorDrawable.java': 'package android.graphics.drawable;public class ColorDrawable {public ColorDrawable(int color){}}',
'android/text/TextUtils.java': 'package android.text;public class TextUtils {public static boolean isEmpty(String s){return s==null||s.isEmpty();}public enum TruncateAt {END}}',
'android/view/Gravity.java': 'package android.view;public class Gravity {public static final int CENTER=1;}',
'android/view/View.java': '''package android.view;import android.content.Context;
public class View {public static final int GONE=8,VISIBLE=0;private final Context context;public View(Context c){context=c;}
 public Context getContext(){return context;}public void setVisibility(int v){}public void setPadding(int a,int b,int c,int d){}
 public void setLayoutParams(Object p){}public void setOnClickListener(Click c){}public void setContentDescription(String s){}
 public interface Click {void onClick(View view);}}
''',
'android/view/ViewGroup.java': 'package android.view;import android.content.Context;public class ViewGroup extends View {public ViewGroup(Context c){super(c);}public void addView(View v,Object p){}}',
'android/widget/FrameLayout.java': 'package android.widget;import android.content.Context;public class FrameLayout extends android.view.ViewGroup {public FrameLayout(Context c){super(c);}}',
'android/widget/LinearLayout.java': 'package android.widget;import android.content.Context;public class LinearLayout extends android.view.ViewGroup {public static final int VERTICAL=1;public LinearLayout(Context c){super(c);}public void setOrientation(int n){}}',
'android/widget/TextView.java': '''package android.widget;import android.content.Context;public class TextView extends android.view.View {
 public TextView(Context c){super(c);}public void setText(String s){}public void setTextSize(int n){}public void setTextColor(int c){}
 public void setMaxLines(int n){}public void setEllipsize(Object o){}public void setTypeface(Object o){}public void setSingleLine(boolean b){}
}''',
'androidx/recyclerview/widget/LinearLayoutManager.java': 'package androidx.recyclerview.widget;import android.content.Context;public class LinearLayoutManager {public static final int HORIZONTAL=0;public LinearLayoutManager(Context c){}public LinearLayoutManager(Context c,int d,boolean r){}}',
'androidx/recyclerview/widget/RecyclerView.java': '''package androidx.recyclerview.widget;import android.view.*;import android.content.Context;
public class RecyclerView extends ViewGroup {
 public RecyclerView(Context c){super(c);}public void setLayoutManager(Object o){}public void setAdapter(Adapter<?> a){}
 public void setClipToPadding(boolean b){}public void setItemAnimator(Object o){}
 public static class LayoutParams {public LayoutParams(int a,int b){}}
 public static class ViewHolder {public final View itemView;public ViewHolder(View v){itemView=v;}}
 public abstract static class Adapter<T extends ViewHolder> {
  public abstract int getItemCount(); public abstract T onCreateViewHolder(ViewGroup p,int t);public abstract void onBindViewHolder(T h,int p);
  public long getItemId(int p){return p;}public int getItemViewType(int p){return 0;}
  public void notifyDataSetChanged(){}public void setHasStableIds(boolean b){}
 }
}''',
'org/telegram/ui/Components/RecyclerListView.java': 'package org.telegram.ui.Components;import android.view.*;import android.content.Context;public class RecyclerListView extends androidx.recyclerview.widget.RecyclerView {public RecyclerListView(Context c){super(c);}public static class Holder extends ViewHolder {public Holder(View v){super(v);}}}',
'org/telegram/ui/Components/BackupImageView.java': 'package org.telegram.ui.Components;import android.content.Context;public class BackupImageView extends android.view.View {public BackupImageView(Context c){super(c);}public void setRoundRadius(int r){}public void setImage(String s,String f,android.graphics.drawable.ColorDrawable d){}}',
'org/telegram/ui/Components/LayoutHelper.java': 'package org.telegram.ui.Components;public class LayoutHelper {public static final int MATCH_PARENT=-1,WRAP_CONTENT=-2;public static Object createFrame(int a,int b){return null;}public static Object createLinear(int a,int b){return null;}}',
'soundgram/ui/SoundGramDesignTokens.java': 'package soundgram.ui;public class SoundGramDesignTokens {public static final int COLOR_TEXT=1,COLOR_TEXT_MUTED=2,COLOR_SURFACE_1=3;}',
})
# Execute the actual home section-to-queue adapter without an Android player.
channel = (SRC / 'soundgram/music/ChannelMusicFragment.java').read_text()
STUBS['soundgram/music/MusicWebSearcher.java'] = STUBS['soundgram/music/MusicWebSearcher.java'].replace('public class MusicWebSearcher {', '''public class MusicWebSearcher {
 public static class WebTrack {
  public String title,artist,downloadUrl,duration,coverUrl,catalogId;
  public WebTrack(String t,String a,String u,String d,String c){title=t;artist=a;downloadUrl=u;duration=d;coverUrl=c;}
 }
''')
STUBS['soundgram/music/YouTubeMusicClient.java'] = 'package soundgram.music;public class YouTubeMusicClient {public static String reference(String id){return id!=null && id.matches("[A-Za-z0-9_-]{11}") ? "https://music.youtube.com/watch?v="+id : null;}}'
STUBS['org/telegram/messenger/MessageObject.java'] = '''package org.telegram.messenger;
public class MessageObject {
 public int currentAccount,duration;public String artist,title,reference,catalogId;
 public MessageObject(int a,String artist,String title,int d){currentAccount=a;this.artist=artist;this.title=title;duration=d;}
 public String getMusicAuthor(){return artist;}public String getMusicTitle(){return title;}public int getDuration(){return duration;}
}'''
STUBS['soundgram/music/HomeQueueHarness.java'] = '''package soundgram.music;
import java.util.*;import org.telegram.messenger.MessageObject;
public class HomeQueueHarness {
 public int currentAccount;public final ArrayList<MessageObject> audioMessages=new ArrayList<>();
 public ArrayList<MessageObject> queue;public MessageObject selected;public long context;
 public static final long HOME_CONTEXT_ID=123;
 public static class AudioPlayerAlert {public static final String SOURCE_UNTITLED="untitled";}
 public static class R {public static class string {public static final int sg_home_title=1;}}
 public String getString(int resource){return "home";}
 public static MessageObject createCatalogMessage(int account,MusicWebSearcher.WebTrack track){
  String[] d=track.duration.split(":");MessageObject m=new MessageObject(account,track.artist,track.title,Integer.parseInt(d[0])*60+Integer.parseInt(d[1]));
  m.reference=track.downloadUrl;m.catalogId=track.catalogId;return m;
 }
 private void playCatalogQueue(ArrayList<MessageObject> q,MessageObject t,long id,String source,String label){queue=q;selected=t;context=id;}
''' + method(channel, '    private void playHomeSelection(').replace('private ', 'public ', 1) + '}'
resources = ET.parse(ROOT / 'TMessagesProj/src/main/res/values/strings_soundgram.xml').getroot()
keys = [e.attrib['name'] for e in resources if e.attrib.get('name', '').startswith('sg_home_')]
STUBS['org/telegram/messenger/R.java'] = 'package org.telegram.messenger;public class R {public static class string {' + ''.join(f'public static final int {key}={i};' for i,key in enumerate(keys)) + '}}'
ru = ET.parse(ROOT / 'TMessagesProj/src/main/res/values-ru-rRU/strings_soundgram.xml').getroot()
assert set(keys) == {e.attrib['name'] for e in ru if e.attrib.get('name', '').startswith('sg_home_')}

with tempfile.TemporaryDirectory(prefix='velora-home-') as directory:
    work = Path(directory)
    jar = work / 'json.jar'
    cached_jar = os.environ.get('VELORA_TEST_JSON_JAR')
    jar.write_bytes(Path(cached_jar).read_bytes() if cached_jar else urllib.request.urlopen(
            'https://repo.maven.apache.org/maven2/org/json/json/20240303/json-20240303.jar', timeout=30).read())
    assert hashlib.sha256(jar.read_bytes()).hexdigest() == '3cf6cd6892e32e2b4c1c39e0f52f5248a2f5b37646fdfbb79a66b46b618414ed'
    for name, body in STUBS.items():
        target = work / name
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(body)
    files = list(work.rglob('*.java')) + [SRC / ('soundgram/music/' + name) for name in (
        'MusicDiagnostics.java', 'MusicMetadataCache.java', 'MusicHomeRepository.java', 'MusicHomeView.java', 'wave/MusicPlaybackTracker.java',
        'wave/WaveHistoryDao.java', 'wave/WavePreferences.java', 'wave/TrackSanitizer.java')]
    files += [ROOT / 'tests/music/MusicHomeTest.java', ROOT / 'tests/music/WaveSyntaxCheck.java']
    subprocess.run(['javac', '--release', '17', '-cp', str(jar), '-d', str(work), *map(str, files)], check=True)
    subprocess.run(['java', f'-Dwave.bridge={ROOT / "tests/music/sqlite_bridge.py"}', f'-Dwave.db={work / "history.db"}',
                    '-cp', f'{work}:{jar}', 'soundgram.music.MusicHomeTest', str(work)], check=True, timeout=35)
    subprocess.run(['java', '-cp', str(work), 'WaveSyntaxCheck',
                    str(SRC / 'soundgram/music/ChannelMusicFragment.java'),
                    str(SRC / 'soundgram/ui/RadioSectionStripView.java')], check=True)
print('Home production JVM compilation, SQLite, lifecycle, Java syntax and RU/EN resources: PASS')
