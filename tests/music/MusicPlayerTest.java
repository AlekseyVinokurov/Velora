package soundgram.ui;

import android.animation.AnimatorSet;
import android.animation.ValueAnimator;
import android.os.PowerManager;
import android.view.MotionEvent;
import android.view.View;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.MediaController;
import org.telegram.messenger.MessageObject;
import java.net.URI;

public final class MusicPlayerTest {
    private static int checks;
    private static void check(boolean ok, String message) { checks++; if (!ok) throw new AssertionError(message); }
    private static void event(MiniHarness view, int action, float x, float y) { view.dispatchTouchEvent(new MotionEvent(action,x,y)); }
    public static void main(String[] args) {
        MediaController media = MediaController.getInstance();
        MiniHarness mini = new MiniHarness();
        event(mini,0,150,10);event(mini,2,30,12);event(mini,1,20,12);
        check(media.next==1 && media.previous==0 && mini.cancelled==1, "left swipe skips once and cancels child click");
        event(mini,0,20,10);event(mini,2,150,10);event(mini,1,160,10);
        check(media.previous==1, "right swipe uses previous");
        event(mini,0,150,10);event(mini,2,30,10);event(mini,3,20,10);
        check(media.next==1, "CANCEL never skips");
        event(mini,0,150,10);event(mini,2,145,60);event(mini,2,20,60);event(mini,1,10,60);
        check(media.next==1, "initial vertical scrolling cannot turn into a skip");
        event(mini,0,150,10);event(mini,2,120,10);event(mini,1,115,10);
        check(media.next==1, "short drag does not skip");
        event(mini,0,150,10);event(mini,2,20,12);event(mini,5,10,12);event(mini,1,10,12);
        check(media.next==1, "multiple pointers cancel skip intent");
        mini.control(true);event(mini,0,250,10);event(mini,2,30,10);event(mini,1,10,10);
        check(media.next==1, "drag starting on playback buttons is excluded");
        mini.control(false);media.track.currentAccount=1;
        event(mini,0,150,10);event(mini,2,30,12);event(mini,1,20,12);
        check(media.next==1 && media.previous==1, "stale mini-player cannot skip another account's track");
        media.track.currentAccount=0;
        event(mini,0,90,40);event(mini,2,92,-30);event(mini,1,93,-45);
        check(mini.opens==1 && media.next==1, "upward expansion preserves queue position");
        event(mini,0,90,40);event(mini,2,92,-30);event(mini,3,93,-45);
        check(mini.opens==1, "cancelled expansion stays collapsed");
        event(mini,0,150,10);event(mini,2,20,12);media.track=new MessageObject();event(mini,1,10,12);
        check(media.next==1, "changed track invalidates swipe");
        mini.enableProgress();event(mini,0,150,60);event(mini,2,20,60);event(mini,1,10,60);
        check(media.next==1, "scrubbing cannot skip");
        MiniPlayerGesture gesture=new MiniPlayerGesture();gesture.begin(0,0,false);gesture.move(100,60,8);
        check(gesture.finish(100,60,320,72)==0, "diagonal motion does not commit");
        gesture.begin(0,0,false);gesture.move(150,0,8);
        check(gesture.finish(150,0,0,72)==0, "unmeasured view cannot skip");

        PlayerHarness player = new PlayerHarness();
        player.click();check(media.pauses==1 && media.plays==0, "active playback pauses through MediaController");
        media.paused=true;player.click();check(media.plays==1, "paused playback resumes through MediaController");
        media.paused=false;media.position=-1;player.click();check(media.plays==2, "unavailable playback retries the existing recovery path");
        media.resolving=true;player.click();check(media.pauses==2, "resolving playback can be cancelled through existing pause");
        media.downloading=true;player.click();check(media.plays==2 && media.pauses==2, "download state does not dispatch an invalid playback action");
        media.downloading=false;media.track=null;player.click();check(media.plays==2, "missing track is safe");
        media.track=new MessageObject();media.resolving=false;
        player.onSeekBarDrag(false,.4f);check(media.seeks==0, "seek preview does not commit playback");
        player.onSeekBarDrag(true,.4f);check(media.seeks==1 && media.sought==.4f, "seek release commits the selected position");
        player.onSeekBarDrag(true,2f);check(media.sought==1f, "seek input is bounded");
        media.resolving=true;player.onSeekBarDrag(true,.5f);check(media.seeks==2, "resolution state cannot seek a different stream");
        media.resolving=false;media.track.duration=0;player.onSeekBarDrag(true,.5f);check(media.seeks==2, "unknown duration does not seek");
        check(MusicPlayerPresentation.progress(Float.NaN)==0 && MusicPlayerPresentation.progress(-2)==0, "invalid progress cannot corrupt presentation");
        check(MusicPlayerPresentation.elapsed(200,.4f)==80 && MusicPlayerPresentation.remaining(200,80)==120, "elapsed and remaining agree");
        check(MusicPlayerPresentation.remaining(200,220)==0 && MusicPlayerPresentation.remaining(-1,10)==0, "remaining time stays nonnegative");
        check(MusicPlayerPresentation.artworkSize(400)==360 && MusicPlayerPresentation.artworkSize(320)==280, "bounded square artwork fits phone widths");

        SourceHarness source=new SourceHarness();source.playingMessageObject=new MessageObject();source.audioPlayer=new SourceHarness.Audio();
        source.audioPlayer.uri=URI.create("velora-youtube://track/id");
        check(source.getMusicPlaybackSource().isEmpty(), "reference alone does not claim resolved source");
        source.audioPlayer.stream=new Object();check(source.getMusicPlaybackSource().equals("YouTube"), "active data source and resolved stream identify provider");
        source.audioPlayer.uri=URI.create("https://unknown.example/track.mp3");check(source.getMusicPlaybackSource().isEmpty(), "stale stream cannot label another source");
        SourceHarness.CastSync.active=true;check(source.getMusicPlaybackSource().isEmpty(), "remote cast format/source is not fabricated");

        for (boolean dark : new boolean[]{true,false}) for (MusicPalette.Preset preset : MusicPalette.Preset.values()) {
            MusicPalette palette=new MusicPalette(dark,0xfff7f8fc,0xffffffff,preset.color);
            for(int art:new int[]{0xff000000,0xffffffff,0xffff0000,0xff00ff00,0xff0000ff,0xffff00ff}) {
                int tint=MusicPlayerPresentation.artworkBackground(palette,art);
                for(int step=0;step<=10;step++) {
                    int color=MusicPalette.blend(palette.background,tint,step/10.0);
                    check(MusicPalette.contrast(palette.primary,color)>=4.5 && MusicPalette.contrast(palette.secondary,color)>=4.5
                            && MusicPalette.contrast(palette.control,color)>=3, "artwork gradient and transition contrast: "+preset+" "+dark);
                }
            }
        }
        View view=new View(ApplicationLoader.applicationContext);
        check(!MusicPlayerMotion.allowed(view), "detached view has static transitions");
        view.attach();check(MusicPlayerMotion.allowed(view), "visible focused interactive view permits finite transitions");
        PowerManager.instance.interactive=false;check(!MusicPlayerMotion.allowed(view), "screen-off forbids transitions");PowerManager.instance.interactive=true;
        ValueAnimator.enabled=false;check(!MusicPlayerMotion.allowed(view), "system reduced motion is respected");ValueAnimator.enabled=true;
        android.view.accessibility.AccessibilityManager.instance.exploration=true;check(!MusicPlayerMotion.allowed(view), "TalkBack disables decorative transitions");android.view.accessibility.AccessibilityManager.instance.exploration=false;
        android.os.Build.VERSION.SDK_INT=24;android.provider.Settings.Global.scale=0;check(!MusicPlayerMotion.allowed(view), "reduced motion works on API 24");android.os.Build.VERSION.SDK_INT=36;
        view.onWindowFocusChanged(false);check(!MusicPlayerMotion.allowed(view), "hidden/unfocused player does not animate");
        CoverHarness.Cover cover=new CoverHarness.Cover(ApplicationLoader.applicationContext);cover.attach();
        cover.switchImageViews();check(AnimatorSet.running==1, "cover changes use one finite crossfade");
        cover.stop();check(AnimatorSet.running==0 && cover.getImageView().alpha==1, "stopping a cover transition restores a stable visible image");
        ValueAnimator.enabled=false;cover.switchImageViews();check(AnimatorSet.running==0, "cover reduced-motion fallback is static");ValueAnimator.enabled=true;
        cover.switchImageViews();cover.detach();check(AnimatorSet.running==0, "cover detach cancels animation");
        BackgroundHarness background=new BackgroundHarness();background.playerLayout.attach();
        background.updatePlayerBackground();int initial=background.displayedPlayerTint;
        background.artworkTint=0xffffffff;background.updatePlayerBackground();
        check(background.playerColorTransition!=null && background.playerColorTransition.isRunning()
                && background.playerTargetTint!=initial, "new artwork starts one finite background transition");
        background.stop();check(!background.playerColorTransition.isRunning() && background.displayedPlayerTint==background.playerTargetTint,
                "stopping the player completes a stable background without playback calls");
        ValueAnimator.enabled=false;background.artworkTint=0xff000000;background.updatePlayerBackground();
        check(!background.playerColorTransition.isRunning() && background.displayedPlayerTint==background.playerTargetTint,
                "reduced-motion background changes immediately");ValueAnimator.enabled=true;
        org.telegram.ui.ActionBar.Theme.dark=false;background.updatePlayerBackground();
        check(!background.playerColorTransition.isRunning(), "light/dark theme switch avoids an unsafe intermediate background");
        MusicAppearance.select(MusicPalette.Preset.INDIGO);check(MusicAppearance.palette().accent==MusicPalette.Preset.INDIGO.color, "player consumes immediate runtime palette updates");
        System.out.println("D06 player checks passed: "+checks);
    }
}
