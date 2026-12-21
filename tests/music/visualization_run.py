#!/usr/bin/env python3
"""D07 actual PCM analyzer, view lifecycle and decoder tap on host API doubles. No Android build."""
import ast
from pathlib import Path
import re
import subprocess
import tempfile
import xml.etree.ElementTree as ET
ROOT = Path(__file__).resolve().parents[2]
SRC = ROOT / 'TMessagesProj/src/main/java'
fixture = ROOT / 'tests/music/player_run.py'
nodes = []
for node in ast.parse(fixture.read_text()).body:
    if isinstance(node, ast.With): break
    nodes.append(node)
namespace = {'__file__': str(fixture)}
exec(compile(ast.Module(body=nodes, type_ignores=[]), str(fixture), 'exec'), namespace)
STUBS, method = namespace['STUBS'], namespace['method']
# Only the D07 production classes are exercised here; keep unrelated D06 extracted harnesses out.
for key in list(STUBS):
    if key in ['soundgram/ui/MiniHarness.java','soundgram/ui/PlayerHarness.java','soundgram/ui/SourceHarness.java','soundgram/ui/CoverHarness.java','soundgram/ui/BackgroundHarness.java']:
        del STUBS[key]
STUBS['android/os/SystemClock.java'] = 'package android.os;public class SystemClock {public static long now=100000;public static long elapsedRealtime(){return now;}}'
STUBS['android/graphics/Rect.java'] = 'package android.graphics;public class Rect {}'
STUBS['android/view/ViewTreeObserver.java'] = 'package android.view;public class ViewTreeObserver {public interface OnScrollChangedListener {void onScrollChanged();}public java.util.Set<OnScrollChangedListener> listeners=new java.util.HashSet<>();public boolean isAlive(){return true;}public void addOnScrollChangedListener(OnScrollChangedListener l){listeners.add(l);}public void removeOnScrollChangedListener(OnScrollChangedListener l){listeners.remove(l);}public void scroll(){for(var l:new java.util.ArrayList<>(listeners))l.onScrollChanged();}}'
STUBS['android/content/BroadcastReceiver.java'] = 'package android.content;public abstract class BroadcastReceiver {public abstract void onReceive(Context c,Intent i);}'
STUBS['android/content/Intent.java'] = 'package android.content;public class Intent {public static final String ACTION_SCREEN_OFF="off",ACTION_SCREEN_ON="on";private String action;public Intent(String s){action=s;}public String getAction(){return action;}}'
STUBS['android/content/IntentFilter.java'] = 'package android.content;public class IntentFilter {public IntentFilter(String s){}public void addAction(String s){}}'
STUBS['android/content/Context.java'] = STUBS['android/content/Context.java'].replace('public class Context {','public class Context {public BroadcastReceiver receiver;public int receivers;public void unregisterReceiver(BroadcastReceiver r){if(receiver!=r)throw new AssertionError();receiver=null;receivers--;}')
STUBS['androidx/core/content/ContextCompat.java'] = 'package androidx.core.content;public class ContextCompat {public static final int RECEIVER_NOT_EXPORTED=1;public static Object registerReceiver(android.content.Context c,android.content.BroadcastReceiver r,android.content.IntentFilter f,int flags){c.receiver=r;c.receivers++;return null;}}'
STUBS['android/view/View.java'] = STUBS['android/view/View.java'].replace('public int invalidations;', '''public boolean inViewport=true;private final ViewTreeObserver tree=new ViewTreeObserver();public ViewTreeObserver getViewTreeObserver(){return tree;}public boolean getGlobalVisibleRect(android.graphics.Rect r){return inViewport;}public interface OnLayoutChangeListener {void changed(View v,int a,int b,int c,int d,int e,int f,int g,int h);}public void addOnLayoutChangeListener(OnLayoutChangeListener l){}public java.util.Map<Runnable,Long> callbacks=new java.util.HashMap<>();public void removeCallbacks(Runnable r){callbacks.remove(r);}public boolean postDelayed(Runnable r,long d){if(d<1)throw new AssertionError("unbounded frame");callbacks.put(r,d);return true;}protected void onAttachedToWindow(){}public void focus(boolean f){onWindowFocusChanged(f);}public int invalidations;''').replace('public void attach(){attached=true;', 'public void attach(){attached=true;onAttachedToWindow();')
STUBS['android/graphics/Paint.java'] = STUBS['android/graphics/Paint.java'].replace('enum Style{STROKE}', 'enum Style{STROKE,FILL}')
STUBS['android/graphics/Canvas.java'] = STUBS['android/graphics/Canvas.java'].replace('public class Canvas {', 'public class Canvas {public void drawCircle(float x,float y,float r,Paint p){draws++;lastColor=p.color;}public void drawRoundRect(float a,float b,float c,float d,float e,float f,Paint p){draws++;lastColor=p.color;}')
STUBS['org/telegram/ui/ActionBar/AlertDialog.java'] = '''package org.telegram.ui.ActionBar;public class AlertDialog {public interface Click {void click(Object d,int which);}public static CharSequence[] items;public static Click choice;public static class Builder {public Builder(android.content.Context c){}public Builder setTitle(String s){return this;}public Builder setItems(CharSequence[] a,Click l){items=a;choice=l;return this;}public Builder setNegativeButton(String s,Object o){return this;}public void show(){}}}'''
STUBS['org/telegram/messenger/MessageObject.java'] = STUBS['org/telegram/messenger/MessageObject.java'].replace('public boolean isMusic(){return true;}', 'public boolean music=true;public boolean isMusic(){return music;}')
video = (SRC / 'org/telegram/ui/Components/VideoPlayer.java').read_text()
media = (SRC / 'org/telegram/messenger/MediaController.java').read_text()
interface = method(video, '    public interface AudioVisualizerDelegate')
STUBS['org/telegram/ui/Components/VideoPlayer.java'] = 'package org.telegram.ui.Components;import java.nio.ByteBuffer;public class VideoPlayer {'+interface+'}'
delegate = method(media, 'new VideoPlayer.AudioVisualizerDelegate()')
STUBS['org/telegram/messenger/MediaController.java'] = '''package org.telegram.messenger;import org.telegram.ui.Components.VideoPlayer;import org.telegram.ui.ActionBar.Theme;public class MediaController {
 private static final MediaController instance=new MediaController();public static MediaController getInstance(){return instance;}
 public boolean paused,buffering,downloading,resolving;public MessageObject playingMessageObject=new MessageObject();public VideoPlayer audioPlayer;
 private volatile soundgram.music.MusicVisualizationSignal musicVisualizationSignal;private volatile soundgram.music.MusicVisualizationInput musicVisualizationInput;private int musicVisualizationAccount=-1;
 public MessageObject getPlayingMessageObject(){return playingMessageObject;}public boolean isMessagePaused(){return paused;}public boolean isBuffering(){return buffering;}public boolean isDownloadingCurrentMessage(){return downloading;}public boolean isResolvingMusic(MessageObject m){return resolving;}
 public soundgram.music.MusicVisualizationSignal signal(){return musicVisualizationSignal;}
 public VideoPlayer.AudioVisualizerDelegate install(VideoPlayer visualizedPlayer){audioPlayer=visualizedPlayer;return ''' + delegate + ';}\n'+method(media,'    public void setMusicVisualizationSignal(')+ '\n'+method(media,'    public void clearMusicVisualizationSignal(')+'}'
STUBS['org/telegram/ui/ActionBar/Theme.java'] = STUBS['org/telegram/ui/ActionBar/Theme.java'].replace('public class Theme {', 'public class Theme {public static class Visual {public void setWaveform(boolean a,boolean b,float[] c){}public Object getParentView(){return null;}}public static Visual getCurrentAudiVisualizerDrawable(){return new Visual();}')
sink = method(video, '    private class VisualizerBufferSink').replace('private class VisualizerBufferSink', 'public class VisualizerBufferSink')
STUBS['soundgram/ui/TapHarness.java'] = '''package soundgram.ui;import java.nio.ByteBuffer;import org.telegram.ui.Components.VideoPlayer;public class TapHarness {
 public VideoPlayer.AudioVisualizerDelegate audioVisualizerDelegate;public boolean mixedPlayWhenReady=true;public Handler audioUpdateHandler=new Handler();public static class Handler {public void removeCallbacksAndMessages(Object o){}public void postDelayed(Runnable r,long d){}}
 public static class AudioProcessor {public static final ByteBuffer EMPTY_BUFFER=ByteBuffer.allocate(0);}public static class TeeAudioProcessor {public interface AudioBufferSink {void flush(int r,int c,int f);void handleBuffer(ByteBuffer b);}}
 public static class FourierTransform {public static class FFT {public FFT(int n,int r){}public void forward(float[] a){}public float[] getSpectrumReal(){return new float[1024];}public float[] getSpectrumImaginary(){return new float[1024];}}}
''' + sink + '}'
res = ROOT / 'TMessagesProj/src/main/res'
keys = set(re.findall(r'R.string.(sg_visualization_\w+)', (SRC / 'soundgram/ui/MusicVisualizationView.java').read_text()))
localized = {}
for folder in ('values','values-ru','values-ru-rRU'):
    entries = ET.parse(res / folder / 'strings_soundgram.xml').getroot()
    localized[folder] = {}
    for key in keys:
        found = entries.findall("string[@name='"+key+"']")
        assert len(found)==1 and found[0].text, (folder,key)
        localized[folder][key] = found[0].text
assert localized['values-ru']==localized['values-ru-rRU']
assert all(localized['values'][k]!=localized['values-ru'][k] for k in keys)
STUBS['org/telegram/messenger/R.java'] = STUBS['org/telegram/messenger/R.java'].replace('public static class string {', 'public static class string {public static final int Cancel=100000;')
production = [SRC/'soundgram/ui'/(name+'.java') for name in ('MusicPalette','MusicAppearance','SoundGramDesignTokens','MusicThemeBinding','MusicPlayerMotion','MusicVisualizationView')]
production += [SRC/'soundgram/music/MusicVisualizationSignal.java', SRC/'soundgram/music/MusicVisualizationInput.java', SRC/'soundgram/music/wave/WaveRecommendationMode.java']
# Boundaries not covered by host doubles: real Tee preserves playback bytes; no microphone/platform Visualizer.
tee = (ROOT/'TMessagesProj_Modules/media/libraries/exoplayer/src/main/java/androidx/media3/exoplayer/audio/TeeAudioProcessor.java').read_text()
assert 'handleBuffer(Util.createReadOnlyByteBuffer(inputBuffer))' in tee
assert 'replaceOutputBuffer(remaining).put(inputBuffer).flip()' in tee
assert video.index('audioVisualizerDelegate.onMusicPcm(buffer,') < video.index('if (!audioVisualizerDelegate.needUpdate())')
assert 'if (musicVisualizationSignal != null) clearMusicVisualizationSignal(musicVisualizationSignal);\n                audioPlayer = new VideoPlayer();' in media
player = (SRC/'org/telegram/ui/Components/AudioPlayerAlert.java').read_text()
assert 'musicVisualizationView.dispose();' in method(player,'    public void dismiss(')
assert 'musicVisualizationView.updatePlayback();' in method(player,'    private void updateAudioQuality(')
assert 'musicVisualizationView.setArtworkColor(artworkTint)' in player
for path in [SRC/'soundgram/ui/MusicVisualizationView.java', SRC/'soundgram/music/MusicVisualizationSignal.java']:
    source=path.read_text()
    assert not re.search(r'RECORD_AUDIO|requestPermissions|android.media.audiofx.Visualizer|Random|Http|FileOutputStream',source)
with tempfile.TemporaryDirectory(prefix='velora-visualization-') as directory:
    work = Path(directory)
    for name,body in STUBS.items():
        path=work/name;path.parent.mkdir(parents=True,exist_ok=True);path.write_text(body)
    subprocess.run(['javac','--release','17','-d',str(work),*map(str,work.rglob('*.java')),*map(str,production),str(ROOT/'tests/music/MusicVisualizationTest.java')],check=True)
    for stage in ('run','restore'):
        subprocess.run(['java','-Dvelora.appearance.prefs='+str(work/'prefs.properties'),'-cp',str(work),'soundgram.ui.MusicVisualizationTest',stage],check=True)
subprocess.run(['java',str(ROOT/'tests/music/WaveSyntaxCheck.java'),*[str(SRC/p) for p in ('soundgram/ui/MusicVisualizationView.java','soundgram/music/MusicVisualizationSignal.java','org/telegram/ui/Components/VideoPlayer.java','org/telegram/messenger/MediaController.java','org/telegram/ui/Components/AudioPlayerAlert.java')]],check=True)
print('D07 PCM tap, lifecycle, signal, persistence, limits and RU/EN contracts: PASS')
