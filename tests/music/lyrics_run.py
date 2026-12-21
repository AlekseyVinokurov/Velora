#!/usr/bin/env python3
"""D08 production parser, providers, transport and accessible sheet with host Android doubles."""
import ast
from pathlib import Path
import subprocess, tempfile, re, os
import xml.etree.ElementTree as ET
ROOT=Path(__file__).resolve().parents[2]
SRC=ROOT/'TMessagesProj/src/main/java'
fixture=ROOT/'tests/music/player_run.py'
nodes=[]
for node in ast.parse(fixture.read_text()).body:
    if isinstance(node,ast.With):break
    nodes.append(node)
ns={'__file__':str(fixture)}
exec(compile(ast.Module(body=nodes,type_ignores=[]),str(fixture),'exec'),ns)
STUBS=ns['STUBS']
for key in list(STUBS):
    if key.startswith('soundgram/ui/') and key.endswith('Harness.java'):del STUBS[key]
STUBS['android/os/SystemClock.java']='package android.os;public class SystemClock {public static long now=100000;public static long elapsedRealtime(){return now;}}'
STUBS['android/content/BroadcastReceiver.java']='package android.content;public abstract class BroadcastReceiver {public abstract void onReceive(Context c,Intent i);}'
STUBS['android/content/Intent.java']='package android.content;public class Intent {public static final String ACTION_SCREEN_OFF="off",ACTION_SCREEN_ON="on";private String action;public Intent(String s){action=s;}public String getAction(){return action;}}'
STUBS['android/content/IntentFilter.java']='package android.content;public class IntentFilter {public IntentFilter(String s){}public void addAction(String s){}}'
STUBS['android/content/Context.java']=STUBS['android/content/Context.java'].replace('public class Context {','public class Context {public int receivers;public BroadcastReceiver receiver;public void unregisterReceiver(BroadcastReceiver r){receivers--;receiver=null;}')
STUBS['androidx/core/content/ContextCompat.java']='package androidx.core.content;public class ContextCompat {public static final int RECEIVER_NOT_EXPORTED=1;public static Object registerReceiver(android.content.Context c,android.content.BroadcastReceiver r,android.content.IntentFilter f,int n){c.receiver=r;c.receivers++;return null;}}'
STUBS['android/text/Spanned.java']='package android.text;public interface Spanned {int SPAN_EXCLUSIVE_EXCLUSIVE=33;}'
STUBS['android/text/SpannableString.java']='package android.text;public class SpannableString implements CharSequence {private final String value;public SpannableString(String s){value=s;}public void setSpan(Object o,int s,int e,int f){}public int length(){return value.length();}public char charAt(int i){return value.charAt(i);}public CharSequence subSequence(int a,int b){return value.substring(a,b);}public String toString(){return value;}}'
STUBS['android/text/style/ForegroundColorSpan.java']='package android.text.style;public class ForegroundColorSpan {public ForegroundColorSpan(int c){}}'
STUBS['android/view/View.java']=STUBS['android/view/View.java'].replace('public int invalidations;', '''public java.util.Map<Runnable,Long> callbacks=new java.util.HashMap<>();public void removeCallbacks(Runnable r){callbacks.remove(r);}public boolean postDelayed(Runnable r,long d){callbacks.put(r,d);return true;}public int getTop(){return 100;}protected void onAttachedToWindow(){}protected void onMeasure(int w,int h){}public static class MeasureSpec {public static final int EXACTLY=1;public static int getSize(int n){return n;}public static int makeMeasureSpec(int n,int m){return n;}}public interface Touch {boolean touch(View v,MotionEvent e);}public void setOnTouchListener(Touch t){}public int invalidations;''').replace('public void attach(){attached=true;','public void attach(){attached=true;onAttachedToWindow();')
STUBS['android/widget/TextView.java']=STUBS['android/widget/TextView.java'].replace('public void setText(String s){text=s;}','public void setText(CharSequence s){text=s.toString();}').replace('public int color;', 'public void setContentDescription(String s){}public int color;')
STUBS['android/widget/LinearLayout.java']=STUBS['android/widget/LinearLayout.java'].replace('public void addView(android.view.View v){}','public java.util.List<android.view.View> children=new java.util.ArrayList<>();public void removeAllViews(){children.clear();}public void addView(android.view.View v){children.add(v);}')
STUBS['android/widget/ScrollView.java']=STUBS['android/widget/ScrollView.java'].replace('public void setFillViewport', 'public int smooth,instant,y;public void smoothScrollTo(int x,int y){this.y=y;smooth++;}public void scrollTo(int x,int y){this.y=y;instant++;}public void setFillViewport')
STUBS['org/telegram/ui/ActionBar/Theme.java']=STUBS['org/telegram/ui/ActionBar/Theme.java'].replace('public class Theme {','public class Theme {public static class ResourcesProvider {}')
STUBS['org/telegram/ui/ActionBar/BottomSheet.java']='''package org.telegram.ui.ActionBar;import android.content.Context;import android.view.View;public class BottomSheet {private final Context context;public View custom;public BottomSheet(Context c,boolean b,Theme.ResourcesProvider p){context=c;}public Context getContext(){return context;}public void show(){custom.attach();}public void dismiss(){if(custom.attached)custom.detach();}public void release(){if(custom.attached)custom.detach();}public void setCustomView(View v){custom=v;}public void setApplyTopPadding(boolean b){}public void setApplyBottomPadding(boolean b){}public void setAllowNestedScroll(boolean b){}protected boolean canDismissWithSwipe(){return true;}}'''
STUBS['org/telegram/ui/ActionBar/AlertDialog.java']='''package org.telegram.ui.ActionBar;public class AlertDialog {public interface Click {void click(Object d,int i);}public static CharSequence[] items;public static Click choice;public static class Builder {public Builder(android.content.Context c){}public Builder setTitle(String s){return this;}public Builder setItems(CharSequence[] i,Click c){items=i;choice=c;return this;}public Builder setNegativeButton(String s,Object c){return this;}public void show(){}}}'''
STUBS['org/telegram/messenger/AndroidUtilities.java']=STUBS['org/telegram/messenger/AndroidUtilities.java'].replace('public static void runOnUIThread(Runnable r){r.run();}','').replace('public class AndroidUtilities {', '''public class AndroidUtilities {private static final java.util.Queue<Runnable> ui=new java.util.concurrent.ConcurrentLinkedQueue<>();public static void runOnUIThread(Runnable r){ui.add(r);}public static void drain(){Runnable r;while((r=ui.poll())!=null)r.run();}public static String formatShortDuration(int n){return ""+n;}''')
STUBS['org/telegram/messenger/MessageObject.java']='''package org.telegram.messenger;public class MessageObject {public int currentAccount;public String title="Original Signal",artist="Test Artist";public int duration=180;public boolean music=true;public boolean isMusic(){return music;}public int getDuration(){return duration;}public String getMusicTitle(){return title;}public String getMusicAuthor(){return artist;}}'''
STUBS['org/telegram/messenger/MediaController.java']='''package org.telegram.messenger;public class MediaController {private static final MediaController instance=new MediaController();public static MediaController getInstance(){return instance;}public MessageObject track=new MessageObject();public long position=1100;public boolean paused,buffering,resolving;public int seeks,plays;public float target;public MessageObject getPlayingMessageObject(){return track;}public boolean isMessagePaused(){return paused;}public boolean isBuffering(){return buffering;}public boolean isResolvingMusic(MessageObject m){return resolving;}public long getProgressMs(MessageObject m){return position;}public static class Info {public String getAlbum(){return "Test Album";}}public Info getAudioInfo(){return new Info();}public void seekToProgress(MessageObject m,float v){seeks++;target=v;} }'''
STUBS['org/telegram/messenger/MessagesController.java']='package org.telegram.messenger;public class MessagesController {public static android.content.SharedPreferences getMainSettings(int a){return ApplicationLoader.applicationContext.prefs;}}'
STUBS['org/telegram/messenger/browser/Browser.java']='package org.telegram.messenger.browser;public class Browser {public static String last;public static void openUrl(android.content.Context c,String s){last=s;}}'
STUBS['soundgram/music/MusicNetworkHelper.java']='''package soundgram.music;public class MusicNetworkHelper {public static java.net.HttpURLConnection next;public static int calls;public static java.net.HttpURLConnection openConnection(java.net.URL u){calls++;return next;}}'''
STUBS['androidx/core/graphics/Insets.java']=STUBS['androidx/core/graphics/Insets.java'].replace('public int left','public int top;public int left')
STUBS['org/telegram/ui/CastSync.java']='package org.telegram.ui;public class CastSync {public static boolean active;public static boolean isActive(){return active;}}'
STUBS['org/telegram/messenger/R.java']=STUBS['org/telegram/messenger/R.java'].replace('public static class string {','public static class string {public static final int Cancel=100000,AudioUnknownArtist=100001;')
production=[SRC/'soundgram/ui'/(name+'.java') for name in ('MusicPalette','MusicAppearance','SoundGramDesignTokens','MusicThemeBinding','MusicPlayerPresentation','MusicPlayerMotion')]
production += list((SRC/'soundgram/music/lyrics').glob('*.java'))+[SRC/'soundgram/music/wave/WaveRecommendationMode.java']
keys=set(re.findall(r'R.string.(sg_lyrics_\w+)', '\n'.join(p.read_text() for p in production)))
for folder in ('values','values-ru','values-ru-rRU'):
    entries=ET.parse(ROOT/'TMessagesProj/src/main/res'/folder/'strings_soundgram.xml').getroot()
    for key in keys:assert len(entries.findall("string[@name='"+key+"']"))==1,(folder,key)
player=(SRC/'org/telegram/ui/Components/AudioPlayerAlert.java').read_text()
assert 'new soundgram.music.lyrics.AuroraLyricsSheet' in player
assert 'makeHttpGetInternal' not in player and 'lyricsInMemoryCache' not in player
assert 'setHostnameVerifier' not in player and 'checkServerTrusted' not in player
assert 'auroraLyricsSheet.dismiss()' in ns['method'](player,'    public void dismiss(')
http=(SRC/'soundgram/music/lyrics/LyricsHttp.java').read_text()
assert 'MusicNetworkHelper.openConnection(url)' in http and 'setInstanceFollowRedirects(false)' in http
assert not any(term in http for term in ['Proxy.NO_PROXY','setHostnameVerifier','setSSLSocketFactory','getClientUserId','messageOwner','Authorization'])
jar=Path(os.environ.get('VELORA_TEST_JSON_JAR',str(ROOT/'.local-build/test-libs/json-20240303.jar')))
assert jar.is_file(),'Pinned JSON host fixture required'
with tempfile.TemporaryDirectory(prefix='velora-lyrics-') as directory:
    work=Path(directory)
    for name,source in STUBS.items():
        target=work/name;target.parent.mkdir(parents=True,exist_ok=True);target.write_text(source)
    subprocess.run(['javac','--release','17','-cp',str(jar),'-d',str(work),*map(str,work.rglob('*.java')),*map(str,production),str(ROOT/'tests/music/LyricsTest.java')],check=True)
    for stage in ('run','restore'):
        subprocess.run(['java','-Dvelora.appearance.prefs='+str(work/'prefs.properties'),'-cp',str(work)+':'+str(jar),'soundgram.music.lyrics.LyricsTest',stage],check=True)
subprocess.run(['java',str(ROOT/'tests/music/WaveSyntaxCheck.java'),str(SRC/'org/telegram/ui/Components/AudioPlayerAlert.java'),*map(str,(SRC/'soundgram/music/lyrics').glob('*.java'))],check=True)
print('D08 lyrics parser/providers/matching/sync/transport/privacy/UI/localization: PASS')
