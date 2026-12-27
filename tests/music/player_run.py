#!/usr/bin/env python3
"""D06 production presentation, gesture dispatch and player handlers. No Android build/provider traffic."""
import ast
from pathlib import Path
import re
import subprocess
import tempfile
import xml.etree.ElementTree as ET
ROOT = Path(__file__).resolve().parents[2]
SRC = ROOT / 'TMessagesProj/src/main/java'
fixture = ROOT / 'tests/music/aurora_run.py'
nodes = []
for node in ast.parse(fixture.read_text()).body:
    if isinstance(node, ast.With): break
    nodes.append(node)
namespace = {'__file__': str(fixture)}
exec(compile(ast.Module(body=nodes,type_ignores=[]),str(fixture),'exec'),namespace)
STUBS = namespace['STUBS']
def method(source, signature):
    start = source.index(signature); end = source.index('{',start)+1; depth=1
    while depth:
        depth += (source[end]=='{')-(source[end]=='}'); end+=1
    return source[start:end]
player = (SRC / 'org/telegram/ui/Components/AudioPlayerAlert.java').read_text()
channel = (SRC / 'soundgram/music/ChannelMusicFragment.java').read_text()
media = (SRC / 'org/telegram/messenger/MediaController.java').read_text()
mini = method(channel,'    public static class MiniPlayerView')
STUBS['android/content/Context.java'] = STUBS['android/content/Context.java'].replace('public static final String ACCESSIBILITY_SERVICE=', 'public Object getContentResolver(){return null;}public static final String POWER_SERVICE="power";public static final String ACCESSIBILITY_SERVICE=').replace('return android.view.accessibility.AccessibilityManager.instance;', 'return name.equals(POWER_SERVICE) ? android.os.PowerManager.instance : android.view.accessibility.AccessibilityManager.instance;')
STUBS['android/os/PowerManager.java'] = 'package android.os;public class PowerManager {public static final PowerManager instance=new PowerManager();public boolean interactive=true;public boolean isInteractive(){return interactive;}}'
STUBS['android/provider/Settings.java'] = 'package android.provider;public class Settings {public static class Global {public static final String ANIMATOR_DURATION_SCALE="animator_duration_scale";public static float scale=1;public static float getFloat(Object c,String k,float d){return scale;}}}'
STUBS['android/view/MotionEvent.java'] = '''package android.view;public class MotionEvent {
 public static final int ACTION_DOWN=0,ACTION_MOVE=2,ACTION_UP=1,ACTION_CANCEL=3,ACTION_POINTER_DOWN=5;private int action;private final float x,y;
 public MotionEvent(int a,float x,float y){action=a;this.x=x;this.y=y;}public static MotionEvent obtain(MotionEvent e){return new MotionEvent(e.action,e.x,e.y);}public void setAction(int a){action=a;}public int getActionMasked(){return action;}public float getX(){return x;}public float getY(){return y;}public void recycle(){}
}'''
STUBS['android/view/ViewConfiguration.java'] = 'package android.view;public class ViewConfiguration {public static ViewConfiguration get(android.content.Context c){return new ViewConfiguration();}public int getScaledTouchSlop(){return 8;}}'
STUBS['android/view/ViewParent.java'] = 'package android.view;public class ViewParent {public void requestDisallowInterceptTouchEvent(boolean b){}}'
STUBS['android/view/View.java'] = STUBS['android/view/View.java'].replace('public int invalidations;', 'public float sx=1,sy=1;public void setScaleX(float v){sx=v;}public void setScaleY(float v){sy=v;}public void bringToFront(){}public void requestDisallowInterceptTouchEvent(boolean b){}public android.view.ViewParent getParent(){return new android.view.ViewParent();}public int getLeft(){return 200;}protected void onDetachedFromWindow(){}public int invalidations;')
STUBS['android/view/View.java'] = STUBS['android/view/View.java'].replace('public void detach(){attached=false;', 'public void detach(){attached=false;onDetachedFromWindow();')
STUBS['android/widget/FrameLayout.java'] = STUBS['android/widget/FrameLayout.java'].replace('public static class LayoutParams', 'public int cancelled;public boolean dispatchTouchEvent(android.view.MotionEvent e){if(e.getActionMasked()==3)cancelled++;return true;}protected void onSizeChanged(int a,int b,int c,int d){}protected void dispatchDraw(android.graphics.Canvas c){}public static class LayoutParams')
STUBS['org/telegram/messenger/MessageObject.java'] = 'package org.telegram.messenger;public class MessageObject {public int currentAccount;public int duration=200;public float audioProgress;public int getDuration(){return duration;}public boolean isMusic(){return true;}public boolean isVoice(){return false;}}'
STUBS['org/telegram/messenger/MediaController.java'] = '''package org.telegram.messenger;public class MediaController {
 private static final MediaController instance=new MediaController();public static MediaController getInstance(){return instance;}
 public int next,previous,plays,pauses,seeks;public float sought;public boolean paused,downloading,resolving,buffering;public boolean isBuffering(){return buffering;}public long position=1;public MessageObject track=new MessageObject();
 public MessageObject getPlayingMessageObject(){return track;}public boolean isDownloadingCurrentMessage(){return downloading;}public boolean isMessagePaused(){return paused;}public boolean isResolvingMusic(MessageObject m){return resolving;}public long getProgressMs(MessageObject m){return position;}
 public void playMessage(MessageObject m){plays++;}public void pauseMessage(MessageObject m){pauses++;}public void playNextMessage(){next++;}public void playPreviousMessage(){previous++;}public void seekToProgress(MessageObject m,float f){seeks++;sought=f;}
}'''
STUBS['soundgram/music/SoundGramTTS.java'] = 'package soundgram.music;public class SoundGramTTS {public static void speak(Object v,String s){}}'
# Execute the actual dispatch method, not a separate model of its integration.
dispatch = method(mini,'        public boolean dispatchTouchEvent(')
STUBS['soundgram/ui/MiniHarness.java'] = '''package soundgram.ui;import android.view.*;import org.telegram.messenger.*;public class MiniHarness extends android.widget.FrameLayout {
 private MessageObject gestureTrack;private boolean feedback;public int opens;
 private static class Progress {int getTop(){return 54;}} private Progress playbackProgress;
 public void enableProgress(){playbackProgress=new Progress();}
 public void performClick(){opens++;}private void settleMini(){}private void dragMini(float x,float y){}
 private final MiniPlayerGesture swipe=new MiniPlayerGesture();private boolean consumingSwipe;private View controlRow;private final int currentAccount=0;
 public MiniHarness(){super(ApplicationLoader.applicationContext);}public void control(boolean present){controlRow=present?new View(getContext()):null;}
''' + dispatch + method(mini, '        private MessageObject getAccountPlayingMessage(') + '}'
seek = method(player,'            public void onSeekBarDrag(')
play_start = player.index('        playButton.setOnClickListener(v -> {')
play_end = player.index('\n        });',play_start)
click = player[player.index('\n',play_start)+1:play_end]
STUBS['soundgram/ui/PlayerHarness.java'] = '''package soundgram.ui;import org.telegram.messenger.*;public class PlayerHarness {
 public int progressUpdates;public static class R {public static class string {public static final int AccActionPlay=1,AccActionPause=2;}}
 public String getString(int n){return "fixture";}public void updateProgress(MessageObject m){progressUpdates++;}
 public static class LocaleController {public static String getString(int n){return "fixture";}}
''' + seek + '\npublic void click(){Object v=null;\n'+click+'\n}}'
# Compile and exercise the actual verified-source getter with URI/stream identity doubles.
source = method(media,'    public String getMusicPlaybackSource(')
STUBS['soundgram/ui/SourceHarness.java'] = '''package soundgram.ui;import org.telegram.messenger.*;public class SourceHarness {
 public MessageObject playingMessageObject;public Audio audioPlayer;public static class CastSync {public static boolean active;public static boolean isActive(){return active;}}
 public static class Audio {public Object stream;public java.net.URI uri;public Object getMusicStream(){return stream;}public java.net.URI getCurrentUri(){return uri;}}
''' + source + '}'
STUBS['soundgram/music/YouTubeMusicClient.java'] = 'package soundgram.music;public class YouTubeMusicClient {public static boolean isReference(String s){return s.startsWith("velora-youtube://");}}'
# Existing cache-backed receivers and the real crossfade class, with host-only animation APIs.
cover = method(player,'    private static abstract class CoverContainer').replace('private static abstract class CoverContainer','public static abstract class CoverContainer')
STUBS['android/animation/Animator.java'] = 'package android.animation;public class Animator {}'
STUBS['android/animation/AnimatorListenerAdapter.java'] = 'package android.animation;public class AnimatorListenerAdapter {public void onAnimationEnd(Animator a){}}'
STUBS['android/animation/AnimatorSet.java'] = '''package android.animation;public class AnimatorSet extends Animator {public static int running;private boolean active;private AnimatorListenerAdapter listener;public void playTogether(Animator... a){}public void setDuration(long d){}public void addListener(AnimatorListenerAdapter l){listener=l;}public void start(){active=true;running++;}public void cancel(){if(active){active=false;running--;if(listener!=null)listener.onAnimationEnd(this);}}}'''
STUBS['android/animation/ObjectAnimator.java'] = 'package android.animation;public class ObjectAnimator extends Animator {public static ObjectAnimator ofFloat(Object v,Object p,float n){return new ObjectAnimator();}}'
STUBS['android/view/View.java'] = STUBS['android/view/View.java'].replace('public static final int IMPORTANT', 'public static final String ALPHA="alpha";public static final int IMPORTANT')
STUBS['androidx/annotation/NonNull.java'] = 'package androidx.annotation;public @interface NonNull {}'
STUBS['org/telegram/messenger/ImageReceiver.java'] = 'package org.telegram.messenger;public class ImageReceiver {public interface Delegate {void changed(ImageReceiver r,boolean s,boolean t,boolean m);}public void setDelegate(Delegate d){}public android.graphics.Bitmap getBitmap(){return null;}}'
STUBS['org/telegram/ui/Components/BackupImageView.java'] = 'package org.telegram.ui.Components;public class BackupImageView extends android.view.View {private final org.telegram.messenger.ImageReceiver receiver=new org.telegram.messenger.ImageReceiver();public BackupImageView(android.content.Context c){super(c);}public org.telegram.messenger.ImageReceiver getImageReceiver(){return receiver;}public void setRoundRadius(int n){}public void setImageDrawable(Object d){}}'
STUBS['android/graphics/Path.java'] = STUBS['android/graphics/Path.java'].replace('public void reset()', 'public enum Direction {CW}public void addRoundRect(RectF r,float[] f,Direction d){}public void reset()')
STUBS['android/graphics/RectF.java'] = 'package android.graphics;public class RectF {public void set(float a,float b,float c,float d){}}'
STUBS['android/graphics/Canvas.java'] = STUBS['android/graphics/Canvas.java'].replace('public int draws', 'public int save(){return 1;}public void clipPath(Path p){}public void restoreToCount(int n){}public int draws')
STUBS['soundgram/ui/CoverHarness.java'] = '''package soundgram.ui;import android.content.*;import android.graphics.*;import android.view.View;import android.widget.FrameLayout;import android.animation.*;import androidx.annotation.NonNull;import org.telegram.messenger.ImageReceiver;import org.telegram.ui.Components.BackupImageView;import org.telegram.ui.Components.LayoutHelper;public class CoverHarness {private static int dp(int n){return n;}
''' + cover + '''public static class Cover extends CoverContainer {public Cover(Context c){super(c);}protected void onImageUpdated(ImageReceiver r){}public void stop(){stopTransition();}}}'''
# Compile the actual background transition and stop methods against the same view APIs.
STUBS['android/animation/ValueAnimator.java'] = STUBS['android/animation/ValueAnimator.java'].replace('public static int running,started;', 'public static int running,started;private boolean active;public boolean isRunning(){return active;}').replace('public void start(){running++;', 'public void start(){active=true;running++;').replace('public void cancel(){running--;}', 'public void cancel(){if(active){active=false;running--;}}')
STUBS['android/graphics/drawable/GradientDrawable.java'] = STUBS['android/graphics/drawable/GradientDrawable.java'].replace('public int color;', 'public int color;public int[] colors;public void setColors(int[] c){colors=c;}').replace('public GradientDrawable(Orientation o,int[] c){}', 'public GradientDrawable(Orientation o,int[] c){colors=c;}')
STUBS['soundgram/ui/BackgroundHarness.java'] = '''package soundgram.ui;import android.animation.ValueAnimator;import android.graphics.drawable.GradientDrawable;import android.widget.FrameLayout;import org.telegram.messenger.ApplicationLoader;public class BackgroundHarness {
 public final FrameLayout playerLayout=new FrameLayout(ApplicationLoader.applicationContext);public int artworkTint,displayedPlayerTint,playerTargetTint,playerBaseColor;
 public ValueAnimator playerColorTransition,lyricsAnimator,rightPaddingAnimator;public GradientDrawable auroraBackground;
 public CoverHarness.Cover coverContainer;public Spring seekBarBufferSpring;public Target playButton,prevButton,nextButton,blurredView,bigAlbumConver;
 public static class Spring {public void cancel(){}}public static class Target extends android.view.View {public Target(){super(ApplicationLoader.applicationContext);}public void stopAnimation(){}public Target animate(){return this;}public void cancel(){}}
 private static int dp(int n){return n;}public void stop(){stopPlayerTransitions();}
''' + method(player,'    public void updatePlayerBackground(') + method(player,'    private void stopPlayerTransitions(') + '}'

# Resource and action contracts supplement executable handlers; no menu/engine replacement.
res = ROOT / 'TMessagesProj/src/main/res'
keys = set(re.findall(r'R.string.(sg_player_\w+)',player+mini))
for folder in ('values','values-ru','values-ru-rRU'):
    entries=ET.parse(res/folder/'strings_soundgram.xml').getroot()
    for key in keys: assert len(entries.findall("string[@name='"+key+"']"))==1,(folder,key)
for signature in ('    private void openSearch(', '    private void closeSearch(', '    private void refreshFilteredLibrary(',
                  '    public void onPause(', '    public void onResume(', '    private void onSearchInputChanged('):
    body = method(channel, signature)
    assert not re.search(r'\b(playMessage|setPlaylist|pauseMessage|cancelPendingCatalogPlayback|cleanupPlayer|startGenreWave)\(', body), signature
assert 'searchField.setText(' not in method(channel,'    private void closeSearch(')
assert 'libraryPosition' in method(channel,'    private void closeSearch(')
assert 'searchPosition' in method(channel,'    private void openSearch(')
assert 'if (musicSurface) continue;' in player and 'else if (!musicSurface)' in player
assert 'cleanupPlayer' not in dispatch and 'ACTION_CANCEL' in dispatch
assert player.count('queueButton = new RLottieImageView') == 1
assert 'utilityControls.addView(queueButton' in player and 'showQueueSheet();' in player
assert 'new SoundGramEQAlert(parentActivity).show();' in player
assert 'setPlaybackOrderType' in player and 'SharedConfig.setRepeatMode' in player
assert 'seekBarView.setWavy(false)' in player and 'new soundgram.ui.RadioWaveProgressView' not in player
assert 'playerScroll.setPadding(bars.left' in player and 'fontScale' in player
assert 'setAudioCover(imageView, messageObject' in player and 'setAudioCover(coverImage, playing' in mini
assert 'favButton.setContentDescription(getString(R.string.sg_menu_to_library))' in player
assert 'R.string.AddToFavorites' not in method(player,'    public AudioPlayerAlert(')
assert 'if (!focused) stopPlayerTransitions()' in player and 'visibility != VISIBLE) stopPlayerTransitions()' in player
assert 'stopPlayerTransitions();' in method(player,'    public void dismiss(')
assert 'onVisibilityChanged(View changedView, int visibility)' in player
assert 'fullSize ? 800 : 360' in channel and 'msg.getArtworkUrl(!fullSize)' in channel
assert 'updateTitle(false);' in method(player,'    public void onFailedDownload(')
assert 'MusicPlayerMotion.allowed(seekBarView)' in player
production=[SRC/'soundgram/ui'/(name+'.java') for name in ('MusicPalette','MusicAppearance','SoundGramDesignTokens','MusicThemeBinding','MusicPlayerPresentation','MiniPlayerGesture','MusicPlayerMotion')]
production.append(SRC/'soundgram/music/wave/WaveRecommendationMode.java')
with tempfile.TemporaryDirectory(prefix='velora-player-') as directory:
    work=Path(directory)
    for name,body in STUBS.items():
        path=work/name;path.parent.mkdir(parents=True,exist_ok=True);path.write_text(body)
    subprocess.run(['javac','--release','17','-d',str(work),*map(str,work.rglob('*.java')),*map(str,production),str(ROOT/'tests/music/MusicPlayerTest.java')],check=True)
    subprocess.run(['java','-Dvelora.appearance.prefs='+str(work/'prefs.properties'),'-cp',str(work),'soundgram.ui.MusicPlayerTest'],check=True)
subprocess.run(['java',str(ROOT/'tests/music/WaveSyntaxCheck.java'),str(SRC/'org/telegram/ui/Components/AudioPlayerAlert.java'),str(SRC/'soundgram/music/ChannelMusicFragment.java'),str(SRC/'org/telegram/messenger/MediaController.java')],check=True)
print('D06 player/mini action, seek, gesture, source, motion, palette and resource checks: PASS')
