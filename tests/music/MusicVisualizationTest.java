package soundgram.ui;

import android.content.Context;
import android.content.Intent;
import android.view.View;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.MediaController;
import org.telegram.messenger.MessageObject;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.Components.VideoPlayer;
import soundgram.music.MusicVisualizationSignal;
import soundgram.music.MusicVisualizationInput;
import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.concurrent.*;
import java.util.concurrent.locks.ReentrantLock;

public final class MusicVisualizationTest {
    private static int checks;
    private static void check(boolean value, String name) {
        checks++;
        if (!value) throw new AssertionError(name);
    }
    private static Object get(Object target, String name) throws Exception {
        Field field = target.getClass().getDeclaredField(name); field.setAccessible(true); return field.get(target);
    }
    private static void set(Object target, String name, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(name); field.setAccessible(true); field.set(target, value);
    }
    private static ByteBuffer tone(int bin, float amplitude, int channels, boolean floating) {
        ByteBuffer data = ByteBuffer.allocate(3 + 512 * channels * (floating ? 4 : 2)).order(ByteOrder.LITTLE_ENDIAN);
        data.position(3);
        for (int i = 0; i < 512; i++) for (int c = 0; c < channels; c++) {
            float value = amplitude * (float) Math.sin(2 * Math.PI * bin * i / 512);
            if (floating) data.putFloat(value); else data.putShort((short) (value * 32767));
        }
        data.flip(); data.position(3);
        return data.asReadOnlyBuffer().order(ByteOrder.BIG_ENDIAN);
    }
    private static int peak(float[] levels) {
        int max = 0;
        for (int i = 1; i < MusicVisualizationSignal.BANDS; i++) if (levels[i] > levels[max]) max = i;
        return max;
    }
    private static void signal() throws Exception {
        MusicVisualizationSignal signal = new MusicVisualizationSignal(0);
        float[] levels = new float[17];
        ByteBuffer pcm = tone(16, .5f, 2, false);
        signal.feed(pcm, 48000, 2, 2, 1000);
        check(!signal.snapshot(levels,1000), "inactive signal ignores PCM");
        signal.start();
        int low = -1;
        for (int bin : new int[]{4,32,100}) {
            pcm = tone(bin, .5f, 2, false);
            int position = pcm.position(), limit = pcm.limit(); ByteOrder order = pcm.order();
            signal.feed(pcm,48000,2,2,1000+bin*100);
            check(pcm.position()==position && pcm.limit()==limit && pcm.order()==order, "playback bytes and bounds untouched");
            check(signal.snapshot(levels,1000+bin*100), "real stereo PCM16 available");
            check(Math.abs(levels[16] - .5 / Math.sqrt(2)) < .002, "RMS of actual sine");
            check(peak(levels)>low, "frequency moves to higher band"); low=peak(levels);
            for (float level:levels) check(level>=0 && level<=1 && Float.isFinite(level), "bounded levels");
            for (float value:(float[])get(signal,"real")) check(value==0,"temporary PCM released after FFT");
        }
        ByteBuffer opposite=ByteBuffer.allocate(512*4).order(ByteOrder.LITTLE_ENDIAN);
        for(int i=0;i<512;i++) {
            short value=(short)(16383*Math.sin(2*Math.PI*16*i/512));opposite.putShort(value).putShort((short)-value);
        }
        opposite.flip();signal.feed(opposite,48000,2,2,19000);
        check(signal.snapshot(levels,19000) && levels[16]>.3 && levels[peak(levels)]>.45,"opposite-phase stereo retains spectrum and amplitude");
        for(float[] channel:(float[][])get(signal,"samples")) for(float value:channel) check(value==0,"channel PCM released after analysis");
        signal.clear();
        check(!signal.snapshot(levels,20000),"flush removes stale audio");
        signal.feed(tone(16,.75f,1,true),44100,1,4,20000);
        check(signal.snapshot(levels,20000) && Math.abs(levels[16]-.75/Math.sqrt(2))<.002,"float PCM supported");
        signal.feed(tone(16,0,1,true),44100,1,4,20033);
        signal.snapshot(levels,20033);
        check(levels[16]>.5,"analysis limited to 34ms");
        signal.feed(tone(16,0,1,true),44100,1,4,20034);
        check(signal.snapshot(levels,20034),"silence remains real available data");
        for(float value:levels) check(value==0,"silence never generates fake energy");
        check(!signal.snapshot(levels,20335),"stale samples fall back after 300ms");
        signal.feed(tone(16,.5f,1,false),48000,1,21,21000);
        check(!signal.snapshot(levels,21000),"unsupported format has no fake data");
        signal.feed(tone(16,.5f,1,false),48000,0,2,22000);
        check(!signal.snapshot(levels,22000),"invalid channel count rejected");
        ByteBuffer split=tone(16,.5f,2,false);int limit=split.limit();split.limit(3+256*4);
        signal.feed(split,48000,2,2,23000);check(!signal.snapshot(levels,23000),"partial block waits");
        split.position(split.limit());split.limit(limit);signal.feed(split,48000,2,2,23001);
        check(signal.snapshot(levels,23001) && levels[16]>.3,"partial interleaved blocks accumulate");
        ByteBuffer invalid=ByteBuffer.allocate(512*4).order(ByteOrder.LITTLE_ENDIAN);
        for(int i=0;i<512;i++)invalid.putFloat(i%2==0?Float.NaN:Float.POSITIVE_INFINITY);
        invalid.flip();signal.feed(invalid,48000,1,4,24000);signal.snapshot(levels,24000);
        for(float value:levels)check(value==0,"nonfinite float input cannot escape analyzer");
        signal.stop();signal.feed(tone(16,1,1,false),48000,1,2,25000);
        check(!signal.isEnabled() && !signal.snapshot(levels,25000),"stop releases and rejects late callback");
    }
    private static void asynchronousInput() throws Exception {
        MusicVisualizationSignal signal = new MusicVisualizationSignal(0);
        signal.start();
        ByteBuffer pcm = tone(16, .5f, 2, false);
        CountDownLatch holding = new CountDownLatch(1);
        Thread holder = new Thread(() -> {
            synchronized(signal) {
                holding.countDown();
                try { Thread.sleep(200); } catch (InterruptedException error) { throw new AssertionError(error); }
            }
        });
        holder.start(); check(holding.await(2,TimeUnit.SECONDS), "analyzer contention installed");
        long start=System.nanoTime();signal.feed(pcm,48000,2,2,1000);
        long synchronous=System.nanoTime()-start; holder.join();
        check(synchronous>=TimeUnit.MILLISECONDS.toNanos(100), "direct decoder feed waits for analyzer monitor");
        signal.clear();
        MusicVisualizationInput input = new MusicVisualizationInput(signal);
        try {
            ReentrantLock lock = (ReentrantLock)get(input,"lock");
            long offerTime;
            synchronized(signal) {
                start=System.nanoTime();input.offer(pcm,48000,2,2,2000);offerTime=System.nanoTime()-start;
                long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(2);
                while(!lock.isLocked() && System.nanoTime()<deadline)Thread.sleep(1);
                check(lock.isLocked(), "worker owns capture and waits for analyzer, never decoder");
                start=System.nanoTime();
                for(int i=0;i<1000;i++)input.offer(pcm,48000,2,2,2100+i);
                input.clear();
                check(System.nanoTime()-start<TimeUnit.MILLISECONDS.toNanos(100), "saturated tap and decoder flush never wait for FFT");
                ThreadPoolExecutor worker=(ThreadPoolExecutor)get(input,"worker");
                check(worker.getQueue().isEmpty(), "no audio analysis backlog under contention");
            }
            long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(2);
            while(lock.isLocked() && System.nanoTime()<deadline)Thread.sleep(1);
            float[] levels=new float[17];
            check(!signal.snapshot(levels,2000), "flush invalidates queued and in-progress old PCM");
            input.offer(pcm,48000,2,2,4000);
            deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(2);
            while(!signal.snapshot(levels,4000) && System.nanoTime()<deadline)Thread.sleep(1);
            check(signal.snapshot(levels,4000) && levels[16]>.3, "fresh decoded samples resume after flush");
            long accepted=(long)get(input,"lastOffer");
            input.offer(pcm,48000,2,2,4033);
            check((long)get(input,"lastOffer")==accepted,"worker wakeups limited to 34ms");
            input.clear();check(!signal.snapshot(levels,4000),"flush invalidates immediately without monitor wait");
            System.out.printf(java.util.Locale.ROOT,"D09 host PCM contention: synchronous callback %.2f ms; bounded offer %.2f ms%n",synchronous/1e6,offerTime/1e6);
        } finally { input.close();signal.stop(); }
        ThreadPoolExecutor worker=(ThreadPoolExecutor)get(input,"worker");
        check(worker.awaitTermination(2,TimeUnit.SECONDS),"analysis worker terminates on release");
        for(byte value:((ByteBuffer)get(input,"pcm")).array()) check(value==0,"captured PCM erased on release");
        input.offer(pcm,48000,2,2,5000);
        check(!signal.snapshot(new float[17],5000),"closed input cannot restart capture");
    }

    private static void lifecycle() throws Exception {
        Context context=ApplicationLoader.applicationContext;
        MediaController media=MediaController.getInstance();
        MusicVisualizationView view=new MusicVisualizationView(context,0);
        view.attach();
        check(media.signal()==null && view.callbacks.isEmpty(),"Off default owns no capture or loop");
        ((View)get(view,"settings")).performClick();
        check(AlertDialog.items.length==5,"four signal modes and reduced motion setting");
        AlertDialog.choice.click(null,MusicAppearance.VISUALIZATION_SPECTRUM);
        check(MusicAppearance.visualizationMode()==2 && media.signal()!=null,"native settings enable actual tap");
        MusicVisualizationSignal first=media.signal();
        VideoPlayer oldPlayer=new VideoPlayer();
        VideoPlayer.AudioVisualizerDelegate delegate=media.install(oldPlayer);
        TapHarness tap=new TapHarness();tap.audioVisualizerDelegate=delegate;
        TapHarness.VisualizerBufferSink sink=tap.new VisualizerBufferSink();
        sink.flush(48000,2,2);
        ByteBuffer bytes=tone(16,.5f,2,false);int position=bytes.position();
        check(!delegate.needUpdate() && delegate.needsMusicPcm(),"D07 independent of legacy random drawable");
        sink.handleBuffer(bytes);
        check(bytes.position()==position,"actual decoder tap does not consume playback buffer");
        float[] levels=new float[17];
        long waitUntil=System.nanoTime()+TimeUnit.SECONDS.toNanos(2);
        while(!first.snapshot(levels,android.os.SystemClock.elapsedRealtime()) && System.nanoTime()<waitUntil) Thread.sleep(1);
        check(first.snapshot(levels,android.os.SystemClock.elapsedRealtime()) && levels[16]>.3,"actual tap publishes decoded audio");
        set(view,"lastSnapshot",0L);view.updatePlayback();
        check(((float[])get(view,"levels"))[16]>.3,"player reads actual signal");
        long snapshot=(long)get(view,"lastSnapshot");
        for(int i=0;i<10;i++)view.updatePlayback();
        check((long)get(view,"lastSnapshot")==snapshot,"notifications cannot exceed frame rate");
        check(view.callbacks.size()==1 && view.callbacks.values().iterator().next()<=34,"only one bounded callback");
        int frames=0;
        for(int ms=0;ms<1000;ms++) {
            long previous=(long)get(view,"lastSnapshot");
            android.os.SystemClock.now++;
            view.updatePlayback();
            if((long)get(view,"lastSnapshot")!=previous)frames++;
        }
        check(frames<=30,"external notifications also respect maximum 30 data frames per second");
        media.paused=true;view.updatePlayback();
        check(media.signal()==null && !first.isEnabled() && view.callbacks.isEmpty(),"pause releases capture and frame callbacks");
        delegate.onMusicPcm(tone(16,1,2,false),48000,2,2);
        check(!first.snapshot(levels,android.os.SystemClock.elapsedRealtime()),"late paused data ignored");
        media.paused=false;view.updatePlayback();MusicVisualizationSignal second=media.signal();
        media.clearMusicVisualizationSignal(first);
        check(media.signal()==second && second.isEnabled(),"old owner cannot release new owner");
        media.audioPlayer=new VideoPlayer();
        check(!delegate.needsMusicPcm(),"retired decoder cannot publish new track data");
        MessageObject replacement=new MessageObject();media.playingMessageObject=replacement;view.updatePlayback();
        check(!second.isEnabled() && media.signal()!=second,"track changes discard old samples");
        replacement.currentAccount=1;view.updatePlayback();
        check(media.signal()==null && view.callbacks.isEmpty(),"account mismatch releases data");
        replacement.currentAccount=0;view.updatePlayback();
        view.focus(false);check(media.signal()==null && view.callbacks.isEmpty(),"unfocused sheet releases data");
        view.focus(true);check(media.signal()!=null,"focus restoration resumes observation only");
        view.setVisibility(View.GONE);check(media.signal()==null && view.callbacks.isEmpty(),"hidden sheet releases data");
        view.setVisibility(View.VISIBLE);check(media.signal()!=null,"visible sheet can recover");
        view.inViewport=false;view.getViewTreeObserver().scroll();
        check(media.signal()==null && view.callbacks.isEmpty(),"scrolled-out visualization stops capture");
        view.inViewport=true;view.getViewTreeObserver().scroll();
        check(media.signal()!=null,"scrolling into viewport resumes observation");
        context.receiver.onReceive(context,new Intent(Intent.ACTION_SCREEN_OFF));
        check(media.signal()==null && view.callbacks.isEmpty(),"screen off stops without waiting for PCM");
        view.updatePlayback();check(media.signal()==null,"progress notification cannot undo screen-off release");
        context.receiver.onReceive(context,new Intent(Intent.ACTION_SCREEN_ON));
        check(media.signal()!=null,"screen on rechecks visibility");
        android.os.PowerManager.instance.interactive=false;view.updatePlayback();
        check(media.signal()==null,"noninteractive device cannot capture");
        android.os.PowerManager.instance.interactive=true;view.updatePlayback();
        MusicAppearance.visualizationMotion(false);
        check(media.signal()==null && view.callbacks.isEmpty(),"explicit reduced motion stops signal");
        MusicAppearance.visualizationMotion(true);
        android.view.accessibility.AccessibilityManager.instance.explore(true);
        check(media.signal()==null,"TalkBack changes stop immediately");
        android.view.accessibility.AccessibilityManager.instance.explore(false);
        android.animation.ValueAnimator.enabled=false;view.updatePlayback();
        check(media.signal()==null,"system reduced motion respected");
        android.animation.ValueAnimator.enabled=true;view.updatePlayback();
        media.buffering=true;view.updatePlayback();
        check(media.signal()==null && view.callbacks.isEmpty(),"buffering releases rather than fakes data");
        media.buffering=false;view.updatePlayback();
        MusicAppearance.select(MusicPalette.Preset.AMBER);view.setArtworkColor(0xff993344);
        View graphic=(View)get(view,"graphic");android.graphics.Canvas canvas=new android.graphics.Canvas();
        var draw=graphic.getClass().getDeclaredMethod("onDraw",android.graphics.Canvas.class);draw.setAccessible(true);
        for(int mode=1;mode<=3;mode++) {
            MusicAppearance.visualizationMode(mode);draw.invoke(graphic,canvas);
            check(canvas.draws>0,"all modes render actual or static zero levels");
            check(MusicPalette.contrast(canvas.lastColor,MusicAppearance.palette().background)>=3,"artwork color remains readable");
        }
        view.detach();check(media.signal()==null && view.callbacks.isEmpty() && context.receivers==0
                && view.getViewTreeObserver().listeners.isEmpty(),"detach releases receiver, samples, listeners and callbacks");
        view.attach();view.dispose();view.refresh();
        check(media.signal()==null && view.callbacks.isEmpty(),"dismissed player cannot restart observation");
        view.detach();
        MusicAppearance.visualizationMode(3);MusicAppearance.visualizationMotion(false);
        MusicAppearance.custom(0xff223344);
        try {MusicAppearance.visualizationMode(4);throw new AssertionError("invalid selection accepted");}
        catch(IllegalArgumentException expected){checks++;}
    }
    public static void main(String[] args) throws Exception {
        if(args[0].equals("restore")) {
            check(MusicAppearance.visualizationMode()==3,"mode survives process restart");
            check(!MusicAppearance.isVisualizationMotionEnabled(),"reduced motion survives restart");
            check(MusicAppearance.selectedColor()==0xff223344,"other appearance preferences preserved");
            ApplicationLoader.applicationContext.prefs.edit().putInt("music_visualization_mode",99).apply();
            check(MusicAppearance.visualizationMode()==0,"unknown stored mode safely falls back to Off");
        } else {signal();asynchronousInput();lifecycle();}
        System.out.println("D07 "+args[0]+" checks passed: "+checks);
    }
}
