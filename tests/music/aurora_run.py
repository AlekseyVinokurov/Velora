#!/usr/bin/env python3
"""D05 production Wave screen and motion lifecycle on host Android API doubles. No SDK/build."""
import ast
from pathlib import Path
import re
import subprocess
import tempfile
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[2]
SRC = ROOT / 'TMessagesProj/src/main/java'
fixture = ROOT / 'tests/music/appearance_run.py'
nodes = []
for node in ast.parse(fixture.read_text()).body:
    if isinstance(node, ast.With):
        break
    nodes.append(node)
namespace = {'__file__': str(fixture)}
exec(compile(ast.Module(body=nodes, type_ignores=[]), str(fixture), 'exec'), namespace)
STUBS = namespace['STUBS']
STUBS['android/content/Context.java'] = STUBS['android/content/Context.java'].replace('public class Context {', 'public class Context {public static final String ACCESSIBILITY_SERVICE="accessibility";public Object getSystemService(String name){return android.view.accessibility.AccessibilityManager.instance;}')
STUBS['android/view/accessibility/AccessibilityManager.java'] = 'package android.view.accessibility;public class AccessibilityManager {public static final AccessibilityManager instance=new AccessibilityManager();public boolean exploration;private final java.util.Set<TouchExplorationStateChangeListener> listeners=new java.util.HashSet<>();public interface TouchExplorationStateChangeListener {void changed(boolean b);}public void addTouchExplorationStateChangeListener(TouchExplorationStateChangeListener l){listeners.add(l);}public void removeTouchExplorationStateChangeListener(TouchExplorationStateChangeListener l){listeners.remove(l);}public void explore(boolean value){exploration=value;for(var l:new java.util.ArrayList<>(listeners))l.changed(value);}public boolean isTouchExplorationEnabled(){return exploration;}}'
STUBS['android/os/Build.java'] = 'package android.os;public class Build {public static class VERSION {public static int SDK_INT=36;}}'
STUBS['android/animation/ValueAnimator.java'] = '''package android.animation;public class ValueAnimator {
 public static final int INFINITE=-1,REVERSE=2;public static boolean enabled=true;public static int running,started;
 public static boolean areAnimatorsEnabled(){return enabled;}public static ValueAnimator ofFloat(float... values){return new ValueAnimator();}
 public void setDuration(long n){}public void setRepeatCount(int n){}public void setRepeatMode(int n){}
 public interface Update {void update(ValueAnimator v);}private Update update;public void addUpdateListener(Update listener){update=listener;}
 public float getAnimatedFraction(){return .5f;}public Object getAnimatedValue(){return .5f;}public void start(){running++;started++;update.update(this);}public void cancel(){running--;}
}'''
STUBS['android/view/View.java'] = STUBS['android/view/View.java'].replace('public static int IMPORTANT_FOR_ACCESSIBILITY_NO=2;', '''public static final int IMPORTANT_FOR_ACCESSIBILITY_NO=2,VISIBLE=0,GONE=8,ACCESSIBILITY_LIVE_REGION_POLITE=1;
 public int visibility=VISIBLE;public boolean focused=true;public float alpha=1,translation;private Object params=new android.widget.FrameLayout.LayoutParams();private Click click;
 public boolean isShown(){return visibility==VISIBLE;}public int getWindowVisibility(){return visibility;}public boolean hasWindowFocus(){return focused;}
 public void setAlpha(float a){alpha=a;}public void setTranslationY(float y){translation=y;}public void setVisibility(int v){visibility=v;onVisibilityChanged(this,v);}public void setMinimumHeight(int h){}
 protected void onWindowVisibilityChanged(int v){}public void onWindowFocusChanged(boolean f){focused=f;}protected void onVisibilityChanged(View v,int state){}
 public void setLayoutParams(Object p){params=p;}public Object getLayoutParams(){return params;}public void setFocusable(boolean b){}public void setAccessibilityLiveRegion(int n){}
 public void performClick(){if(click!=null)click.onClick(this);}''').replace('public void setOnClickListener(Click c){}','public void setOnClickListener(Click c){click=c;}')
STUBS['android/widget/TextView.java'] = STUBS['android/widget/TextView.java'].replace('public int color;', 'public int color;public String text="";public CharSequence getText(){return text;}').replace('public void setText(String s){}','public void setText(String s){text=s;}')
STUBS['android/widget/FrameLayout.java'] = '''package android.widget;public class FrameLayout extends LinearLayout {public FrameLayout(android.content.Context c){super(c);}public static class LayoutParams {public int leftMargin,rightMargin,bottomMargin;}}'''
STUBS['android/widget/ScrollView.java'] = 'package android.widget;public class ScrollView extends FrameLayout {public ScrollView(android.content.Context c){super(c);}public void setFillViewport(boolean b){}public void setClipToPadding(boolean b){}}'
STUBS['android/widget/HorizontalScrollView.java'] = 'package android.widget;public class HorizontalScrollView extends ScrollView {public HorizontalScrollView(android.content.Context c){super(c);}public void setHorizontalScrollBarEnabled(boolean b){}}'
STUBS['android/widget/SeekBar.java'] = '''package android.widget;public class SeekBar extends android.view.View {public SeekBar(android.content.Context c){super(c);}public void setMax(int m){}public void setContentDescription(String s){}public void setProgress(int p){}public boolean isPressed(){return false;}public void setProgressTintList(Object t){}public void setThumbTintList(Object t){}public void setOnSeekBarChangeListener(OnSeekBarChangeListener l){}public interface OnSeekBarChangeListener {void onProgressChanged(SeekBar b,int n,boolean u);void onStartTrackingTouch(SeekBar b);void onStopTrackingTouch(SeekBar b);}}'''
STUBS['android/widget/Toast.java'] = 'package android.widget;public class Toast {public static int errors;public static final int LENGTH_SHORT=0;public static Toast makeText(android.content.Context c,String t,int length){errors++;return new Toast();}public void show(){}}'
STUBS['android/view/Gravity.java'] = 'package android.view;public class Gravity {public static final int CENTER=1,CENTER_VERTICAL=2,BOTTOM=3;}'
STUBS['org/telegram/ui/Components/LayoutHelper.java'] = 'package org.telegram.ui.Components;public class LayoutHelper {public static final int MATCH_PARENT=-1,WRAP_CONTENT=-2;public static Object createFrame(int a,int b){return new android.widget.FrameLayout.LayoutParams();}public static Object createFrame(int a,int b,int g){return createFrame(a,b);}public static Object createLinear(int a,int b){return null;}public static Object createLinear(int a,int b,float... margins){return null;}}'
STUBS['androidx/core/graphics/Insets.java'] = 'package androidx.core.graphics;public class Insets {public int left,right,bottom;}'
STUBS['androidx/core/view/WindowInsetsCompat.java'] = 'package androidx.core.view;public class WindowInsetsCompat {public androidx.core.graphics.Insets getInsets(int n){return new androidx.core.graphics.Insets();}public static class Type {public static int systemBars(){return 1;}public static int displayCutout(){return 2;}}}'
STUBS['androidx/core/view/ViewCompat.java'] = 'package androidx.core.view;public class ViewCompat {public interface Listener{WindowInsetsCompat apply(android.view.View v,WindowInsetsCompat i);}public static void setAccessibilityHeading(android.view.View v,boolean b){}public static void setStateDescription(android.view.View v,String s){}public static void setOnApplyWindowInsetsListener(android.view.View v,Listener l){l.apply(v,new WindowInsetsCompat());}}'
STUBS['org/telegram/ui/ActionBar/BaseFragment.java'] = '''package org.telegram.ui.ActionBar;public class BaseFragment {
 public int currentAccount;public android.view.View fragmentView;public ActionBar actionBar=new ActionBar();
 public void setCurrentAccount(int a){currentAccount=a;}public android.view.View createView(android.content.Context c){return null;}
 public void onResume(){}public void onPause(){}public void onFragmentDestroy(){}public void finishFragment(){}
 public android.content.Context getParentActivity(){return org.telegram.messenger.ApplicationLoader.applicationContext;}
}'''
STUBS['org/telegram/ui/ActionBar/ActionBar.java'] = 'package org.telegram.ui.ActionBar;public class ActionBar {public void setBackButtonImage(int r){}public void setTitle(String s){}public void setActionBarMenuOnItemClick(ActionBarMenuOnItemClick l){}public static class ActionBarMenuOnItemClick {public void onItemClick(int id){}}}'
STUBS['org/telegram/messenger/AndroidUtilities.java'] = STUBS['org/telegram/messenger/AndroidUtilities.java'].replace('public static int samples;', '''public static int navigationBarHeight=24;public static final java.util.Set<Runnable> delayed=new java.util.HashSet<>();public static void runOnUIThread(Runnable r,long n){delayed.add(r);}public static void cancelRunOnUIThread(Runnable r){delayed.remove(r);}public static int samples;''')
STUBS['org/telegram/messenger/UserConfig.java'] = 'package org.telegram.messenger;public class UserConfig {public static long uid=100;public static UserConfig getInstance(int a){return new UserConfig();}public long getClientUserId(){return uid;}}'
STUBS['org/telegram/messenger/FileLog.java'] = 'package org.telegram.messenger;public class FileLog {public static void e(Exception e){throw new AssertionError(e);}}'
STUBS['org/telegram/messenger/MessageObject.java'] = 'package org.telegram.messenger;public class MessageObject {public int currentAccount;public boolean isMusic(){return true;}public String getMusicTitle(){return "Title";}public String getMusicAuthor(){return "Artist";}}'
STUBS['org/telegram/messenger/MediaController.java'] = '''package org.telegram.messenger;public class MediaController {private static final MediaController instance=new MediaController();public static MediaController getInstance(){return instance;}public MessageObject getPlayingMessageObject(){return null;}public boolean isMessagePaused(){return false;}public boolean isPlayingMessage(MessageObject m){return false;}public boolean isResolvingMusic(MessageObject m){return false;}public void playMessage(MessageObject m){}public void pauseMessage(MessageObject m){}}'''
STUBS['org/telegram/ui/Components/AudioPlayerAlert.java'] = 'package org.telegram.ui.Components;public class AudioPlayerAlert {public static final int SOURCE_WAVE=1;public static int currentSource;}'
mini_declaration = re.search(r'public (?:static )?class MiniPlayerView', (SRC / 'soundgram/music/ChannelMusicFragment.java').read_text()).group()
STUBS['soundgram/music/ChannelMusicFragment.java'] = 'package soundgram.music;public class ChannelMusicFragment {'+mini_declaration+' extends android.view.View {public MiniPlayerView(android.content.Context c,org.telegram.ui.ActionBar.BaseFragment f){super(c);}}}'
STUBS['soundgram/music/SmartRadioEngine.java'] = '''package soundgram.music;import soundgram.music.wave.WaveRecommendationMode;public class SmartRadioEngine {
 public static class Config {public float moodProgress=.75f;}public static Config currentConfig=new Config();public static void setMood(int a,String m,float f){}public static void saveSettings(int a){}public static boolean isWaveActive,isLoading;public static int preparations;public static boolean fail;public static String genre="инди";public static WaveRecommendationMode mode=WaveRecommendationMode.MY_WAVE;
 public interface WaveCallback {}public static void restoreSettings(int a){}public static String confirmedGenre(int a){return genre;}public static WaveRecommendationMode confirmedMode(int a){return mode;}
 public static boolean hasPreparationError(int a){return false;}public static boolean isCurrentWaveSettings(int a){return false;}public static boolean hasPendingGenre(int a){return false;}public static boolean isGenrePreparing(int a){return false;}public static long getSessionId(int a){return 0;}
 public static boolean prepareWave(int a,String g,WaveRecommendationMode m,WaveCallback c,Runnable r,boolean reset){if(fail)return false;genre=g;mode=m;preparations++;return true;}
}'''
STUBS['soundgram/music/WavePlayback.java'] = 'package soundgram.music;public class WavePlayback {public static int starts;public static SmartRadioEngine.WaveCallback callback(Runnable r,Runnable e){return new SmartRadioEngine.WaveCallback(){};}public static void start(int a,SmartRadioEngine.WaveCallback c){starts++;}}'
STUBS['soundgram/music/wave/WavePreferences.java'] = 'package soundgram.music.wave;public class WavePreferences {public static final int HISTORY_LIMIT=500;public static WavePreferences empty(){return new WavePreferences();}public static WavePreferences fromHistory(Object h,long n){return empty();}public boolean supports(WaveRecommendationMode m){return m!=WaveRecommendationMode.FAMILIAR && m!=WaveRecommendationMode.FAVORITES;}}'
STUBS['soundgram/music/wave/WaveHistoryDao.java'] = 'package soundgram.music.wave;public class WaveHistoryDao {public static WaveHistoryDao getInstance(){return new WaveHistoryDao();}public Object readHistory(long u,int n){return null;}}'
scale = (SRC / 'soundgram/ui/RadioGenreScaleView.java').read_text()
genres = re.search(r'public static final String\[\] GENRES = (\{.*?\});', scale, re.S).group(1)
STUBS['soundgram/ui/RadioGenreScaleView.java'] = 'package soundgram.ui;public class RadioGenreScaleView {public static final String[] GENRES='+genres+';}'
strings = {e.get('name'): e.text for e in ET.parse(ROOT / 'TMessagesProj/src/main/res/values/strings_soundgram.xml').getroot() if e.tag == 'string'}
STUBS['org/telegram/messenger/R.java'] = 'package org.telegram.messenger;public class R {public static class id {public static int velora_music_theme_binding=1;}public static class drawable {public static int ic_ab_back=1;}public static class string {'+''.join('public static final int '+key+'='+str(i)+';' for i,key in enumerate(strings))+'}}'
STUBS['org/telegram/messenger/LocaleController.java'] = 'package org.telegram.messenger;public class LocaleController {public static String getString(int n){return "resource-"+n;}}'
for folder in ('values-ru', 'values-ru-rRU'):
    localized = {e.get('name'): e.text for e in ET.parse(ROOT / 'TMessagesProj/src/main/res' / folder / 'strings_soundgram.xml').getroot() if e.tag == 'string'}
    for key in strings:
        if key.startswith('sg_wave_') and (key.startswith('sg_wave_mode') or key.startswith('sg_wave_genre_') and key not in ['sg_wave_genre_preparing','sg_wave_genre_queued','sg_wave_genre_ready'] or key in ['sg_wave_motion','sg_wave_motion_hint','sg_wave_selected','sg_wave_confirmed']):
            assert localized.get(key), (folder, key)
production = [SRC / 'soundgram/ui' / (name+'.java') for name in ('MusicPalette','MusicAppearance','SoundGramDesignTokens','MusicThemeBinding','AuroraWaveView','AuroraMotionView')]
production += [SRC / 'soundgram/music/AuroraWaveFragment.java', SRC / 'soundgram/music/wave/WaveRecommendationMode.java']
with tempfile.TemporaryDirectory(prefix='velora-aurora-') as directory:
    work = Path(directory)
    for name, source in STUBS.items():
        path = work / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(source)
    subprocess.run(['javac','--release','17','-d',str(work),*map(str,work.rglob('*.java')),*map(str,production),str(ROOT/'tests/music/AuroraWaveTest.java')], check=True)
    subprocess.run(['java','-Dvelora.appearance.prefs='+str(work/'prefs.properties'),'-cp',str(work),'soundgram.music.AuroraWaveTest'],check=True,timeout=20)
print('D05 screen production compilation, draft actions, motion lifecycle and RU/EN: PASS')
