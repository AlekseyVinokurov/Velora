package soundgram.music.lyrics;

import android.content.Context;
import android.content.BroadcastReceiver;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.drawable.GradientDrawable;
import android.os.SystemClock;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityManager;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MediaController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BottomSheet;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;
import soundgram.ui.MusicAppearance;
import soundgram.ui.MusicPalette;
import soundgram.ui.MusicPlayerMotion;
import soundgram.ui.SoundGramDesignTokens;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Accessible native lyrics UI. Opening playback never enables metadata requests by itself. */
public final class AuroraLyricsSheet extends BottomSheet {
    private final int account,artwork;
    private final long accountUid;
    private final LyricsRepository repository;
    private final FrameLayout root;
    private final ScrollView scroll;
    private final LinearLayout content,rows;
    private final TextView status,source,online,heading;
    private final ArrayList<TextView> labels=new ArrayList<>();
    private final Runnable tick=this::playbackChanged;
    private MessageObject track;
    private LyricsRepository.Track metadata;
    private LyricsRepository.Request request;
    private List<LyricsRepository.Candidate> candidates=Collections.emptyList();
    private LyricsDocument document;
    private int selected,activeLine=-1,activeWord=-1,offset;
    private long resumeScrollAt;
    private String preferenceKey="";
    private boolean closed,screenOff,receiverRegistered,attempted,positionAvailable=true;
    private final BroadcastReceiver screen=new BroadcastReceiver() {
        @Override public void onReceive(Context context,Intent intent) {
            screenOff=Intent.ACTION_SCREEN_OFF.equals(intent.getAction());
            if(screenOff)suspend();
            else playbackChanged();
        }
    };
    public AuroraLyricsSheet(Context context,int account,int artwork,Theme.ResourcesProvider provider) {
        this(context,account,artwork,provider,new LyricsHttp());
    }
    AuroraLyricsSheet(Context context,int account,int artwork,Theme.ResourcesProvider provider,LyricsRepository.Transport transport) {
        super(context,false,provider);this.account=account;this.artwork=artwork;
        accountUid=UserConfig.getInstance(account).getClientUserId();
        repository=new LyricsRepository(Long.toString(accountUid),transport);
        root=new FrameLayout(context) {
            @Override protected void onMeasure(int width,int height) {
                super.onMeasure(width,MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(height),MeasureSpec.EXACTLY));
            }
            @Override protected void onAttachedToWindow(){super.onAttachedToWindow();playbackChanged();}
            @Override protected void onDetachedFromWindow(){closeLyrics();super.onDetachedFromWindow();}
            @Override public void onWindowFocusChanged(boolean focus){super.onWindowFocusChanged(focus);playbackChanged();}
            @Override protected void onWindowVisibilityChanged(int visibility){super.onWindowVisibilityChanged(visibility);if(visibility!=VISIBLE)suspend();playbackChanged();}
            @Override protected void onVisibilityChanged(View view,int visibility){super.onVisibilityChanged(view,visibility);if(visibility!=VISIBLE)suspend();playbackChanged();}
        };
        scroll=new ScrollView(context);scroll.setFillViewport(true);scroll.setClipToPadding(false);
        content=new LinearLayout(context);content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(20),dp(12),dp(20),dp(32));scroll.addView(content);
        root.addView(scroll,LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT,LayoutHelper.MATCH_PARENT));
        scroll.setOnTouchListener((view,event)->{if(event.getActionMasked()==MotionEvent.ACTION_DOWN || event.getActionMasked()==MotionEvent.ACTION_MOVE)resumeScrollAt=SystemClock.elapsedRealtime()+5000;return false;});
        content.addView(action(R.string.sg_lyrics_close,this::dismiss));
        heading=label(SoundGramDesignTokens.TYPE_SECTION);content.addView(heading);
        TextView disclosure=label(SoundGramDesignTokens.TYPE_CAPTION);disclosure.setText(text(R.string.sg_lyrics_privacy));content.addView(disclosure);
        online=action(R.string.sg_lyrics_online,this::toggleOnline);content.addView(online);
        HorizontalScrollView controls=new HorizontalScrollView(context);controls.setHorizontalScrollBarEnabled(false);
        LinearLayout buttons=new LinearLayout(context);
        buttons.addView(action(R.string.sg_lyrics_retry,()->load(false)));
        buttons.addView(action(R.string.sg_lyrics_alternatives,()->load(true)));
        buttons.addView(action(R.string.sg_lyrics_offset, this::offsetDialog));
        buttons.addView(action(R.string.sg_lyrics_follow,()->{resumeScrollAt=0;center(activeLine,false);}));
        controls.addView(buttons);content.addView(controls);
        status=label(SoundGramDesignTokens.TYPE_BODY);content.addView(status);
        source=label(SoundGramDesignTokens.TYPE_CAPTION);source.setMinHeight(dp(48));content.addView(source);
        rows=new LinearLayout(context);rows.setOrientation(LinearLayout.VERTICAL);content.addView(rows);
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(root,(view,insets)->{
            androidx.core.graphics.Insets bars=insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars()|androidx.core.view.WindowInsetsCompat.Type.displayCutout());
            root.setPadding(bars.left,bars.top,bars.right,bars.bottom);return insets;
        });
        setApplyTopPadding(false);setApplyBottomPadding(false);setAllowNestedScroll(false);setCustomView(root);
        SoundGramDesignTokens.refreshWithTheme(root,this::colors);
    }
    @Override protected boolean canDismissWithSwipe(){return false;}
    private int dp(int value){return AndroidUtilities.dp(value);}
    private static String text(int key){return LocaleController.getString(key);}
    private TextView label(int size){TextView view=new TextView(getContext());view.setTextSize(size);view.setPadding(0,dp(8),0,dp(8));SoundGramDesignTokens.text(view,SoundGramDesignTokens.TextRole.PRIMARY);return view;}
    private TextView action(int resource,Runnable callback){TextView view=label(SoundGramDesignTokens.TYPE_BODY);view.setMinHeight(dp(48));view.setPadding(dp(12),dp(8),dp(12),dp(8));view.setText(text(resource));view.setOnClickListener(v->callback.run());SoundGramDesignTokens.background(view,SoundGramDesignTokens::makeCardDrawable);return view;}
    private android.content.SharedPreferences preferences(){return MessagesController.getMainSettings(account);}
    private String enabledKey(){return "music_lyrics_online_"+accountUid;}
    private boolean allowed(){return preferences().getBoolean(enabledKey(),false);}
    private boolean visible(){return !closed && !screenOff && root.isAttachedToWindow() && root.isShown() && root.getWindowVisibility()==View.VISIBLE
            && root.hasWindowFocus() && UserConfig.getInstance(account).getClientUserId()==accountUid;}
    private void toggleOnline(){
        if (closed || !visible()) return;
        boolean enabled=!allowed();preferences().edit().putBoolean(enabledKey(),enabled).apply();
        online.setText(text(enabled?R.string.sg_lyrics_disable:R.string.sg_lyrics_online));
        if(enabled)load(false);else{repository.cancel();request=null;repository.clearCache();document=null;candidates=Collections.emptyList();render();status.setText(text(R.string.sg_lyrics_privacy));}
    }
    public void playbackChanged(){
        if(closed || root==null || heading==null)return;root.removeCallbacks(tick);
        MediaController media=MediaController.getInstance();MessageObject current=media.getPlayingMessageObject();
        if(UserConfig.getInstance(account).getClientUserId()!=accountUid || current!=null && current.currentAccount!=account){dismiss();return;}
        if(current==null || !current.isMusic()){repository.cancel();request=null;track=null;metadata=null;document=null;candidates=Collections.emptyList();heading.setText("");render();status.setText(text(R.string.sg_lyrics_track_unavailable));return;}
        if(current!=track){
            attempted=false;
            resumeScrollAt=0;
            scroll.scrollTo(0,0);
            repository.cancel();request=null;track=current;document=null;candidates=Collections.emptyList();activeLine=activeWord=-1;
            String album=media.getAudioInfo()==null?"":media.getAudioInfo().getAlbum();
            String artist=current.getMusicAuthor();if(text(R.string.AudioUnknownArtist).equals(artist))artist="";
            metadata=new LyricsRepository.Track(artist,current.getMusicTitle(),album,(long)(current.getDuration()*1000));
            preferenceKey="music_lyrics_"+accountUid+"_"+digest(metadata.key());offset=Math.max(-10000,Math.min(10000,preferences().getInt(preferenceKey+"_offset",0)));
            heading.setText(metadata.title+" · "+metadata.artist);render();
            online.setText(text(allowed()?R.string.sg_lyrics_disable:R.string.sg_lyrics_online));
        }
        if(allowed() && visible() && !attempted)load(!preferences().getString(preferenceKey+"_source","").isEmpty());
        if(!visible()){root.removeCallbacks(tick);return;}
        if(document!=null){
            long position=org.telegram.ui.CastSync.isActive()?-1:media.getProgressMs(track);
            if(positionAvailable!=(position>=0)) {
                positionAvailable=position>=0;
                status.setText(text(positionAvailable?timingLabel():R.string.sg_lyrics_sync_unavailable));
            }
            int line=document.lineAt(position,offset);
            int word=line<0?-1:document.lines.get(line).wordAt(position+offset);
            if(line!=activeLine || word!=activeWord){int old=activeLine;activeLine=line;activeWord=word;highlight(old);highlight(line);if(old!=line && SystemClock.elapsedRealtime()>=resumeScrollAt)center(line,true);}
        }
        if(document!=null && document.quality>1 && !media.isMessagePaused() && !media.isBuffering() && !media.isResolvingMusic(track))root.postDelayed(tick,100);
    }
    private void load(boolean alternatives){
        if(closed || !visible())return;
        if(!allowed() || metadata==null){status.setText(text(R.string.sg_lyrics_privacy));return;}
        if(!metadata.usable()){status.setText(text(R.string.sg_lyrics_metadata_missing));return;}
        attempted=true;
        status.setText(text(R.string.sg_lyrics_searching));
        MessageObject expected=track;
        request=repository.load(metadata,alternatives,(token,values,failed)->AndroidUtilities.runOnUIThread(()->{
            if(closed || token.isCancelled() || request!=token || track!=expected || MediaController.getInstance().getPlayingMessageObject()!=expected
                    || UserConfig.getInstance(account).getClientUserId()!=accountUid || !allowed())return;
            request=null;
            candidates=values;
            if(values.isEmpty()){status.setText(text(failed?R.string.sg_lyrics_network_error:R.string.sg_lyrics_not_found));return;}
            selected=0;String saved=preferences().getString(preferenceKey+"_source","");
            for(int i=0;i<values.size();i++)if(candidateKey(values.get(i)).equals(saved))selected=i;
            choose(selected);
            if(alternatives && visible())chooseDialog();
        }));
    }
    private String candidateKey(LyricsRepository.Candidate candidate){return candidate.provider.name()+":"+candidate.id;}
    private void choose(int index){selected=index;document=candidates.get(index).document;activeLine=activeWord=-1;render();playbackChanged();}
    private void chooseDialog(){
        if(!visible() || candidates.isEmpty())return;
        final MessageObject expectedTrack=track;
        final List<LyricsRepository.Candidate> options=candidates;
        CharSequence[] items=new CharSequence[candidates.size()];
        for(int i=0;i<items.length;i++){var value=candidates.get(i);items[i]=(value.provider==LyricsRepository.Provider.LRC_RED?"lrc.red":"LRCLIB")+" · "+value.album+" · "+AndroidUtilities.formatShortDuration((int)Math.round(value.duration))+" · "+text(value.document.instrumental?R.string.sg_lyrics_instrumental:value.document.quality==3?R.string.sg_lyrics_words:value.document.quality==2?R.string.sg_lyrics_lines:R.string.sg_lyrics_plain);}
        new AlertDialog.Builder(getContext()).setTitle(text(R.string.sg_lyrics_alternatives)).setItems(items,(dialog,which)->{
            if(closed || which<0 || which>=options.size() || track!=expectedTrack || candidates!=options || !allowed() || UserConfig.getInstance(account).getClientUserId()!=accountUid)return;
            preferences().edit().putString(preferenceKey+"_source",candidateKey(candidates.get(which))).apply();choose(which);
        }).setNegativeButton(text(R.string.Cancel),null).show();
    }
    private void offsetDialog(){
        if(!visible() || metadata==null)return;
        final MessageObject expectedTrack=track;
        CharSequence[] items={text(R.string.sg_lyrics_earlier),text(R.string.sg_lyrics_later),text(R.string.sg_lyrics_reset)};
        new AlertDialog.Builder(getContext()).setTitle(text(R.string.sg_lyrics_offset)+" "+offset+" ms").setItems(items,(dialog,which)->{
            if(closed || track!=expectedTrack || UserConfig.getInstance(account).getClientUserId()!=accountUid)return;
            offset=which==2?0:Math.max(-10000,Math.min(10000,offset+(which==0?250:-250)));
            preferences().edit().putInt(preferenceKey+"_offset",offset).apply();playbackChanged();
        }).setNegativeButton(text(R.string.Cancel),null).show();
    }
    private int timingLabel(){return document.instrumental?R.string.sg_lyrics_instrumental:document.quality==3?R.string.sg_lyrics_words:document.quality==2?R.string.sg_lyrics_lines:R.string.sg_lyrics_plain;}
    private void render(){
        if(rows==null)return;rows.removeAllViews();labels.clear();source.setText("");source.setOnClickListener(null);
        if(document==null){status.setText(text(R.string.sg_lyrics_privacy));return;}
        positionAvailable=true;
        status.setText(text(timingLabel()));
        var candidate=candidates.get(selected);source.setText((candidate.provider==LyricsRepository.Provider.LRC_RED?"lrc.red":"LRCLIB")+" · "+text(R.string.sg_lyrics_credit));
        source.setContentDescription(text(R.string.sg_lyrics_source)+" "+candidate.sourceUrl());
        source.setOnClickListener(v->org.telegram.messenger.browser.Browser.openUrl(getContext(),candidate.sourceUrl()));
        for(int i=0;i<document.lines.size();i++){
            final int index=i;var line=document.lines.get(i);TextView row=label(22);row.setText(line.text);row.setPadding(dp(16),dp(16),dp(16),dp(16));
            row.setMinHeight(dp(48));if(line.start>=0){row.setContentDescription(line.text+" · "+text(R.string.sg_lyrics_seek));row.setOnClickListener(v->seek(index));}
            rows.addView(row);labels.add(row);
        }
        colors();
    }
    private void seek(int index){
        MediaController media=MediaController.getInstance();
        if(!visible() || track==null || document==null || index<0 || index>=document.lines.size() || org.telegram.ui.CastSync.isActive() || UserConfig.getInstance(account).getClientUserId()!=accountUid || media.getPlayingMessageObject()!=track || track.currentAccount!=account || media.isResolvingMusic(track))return;
        long duration=(long)(track.getDuration()*1000);long target=document.seekPosition(index,offset,duration);
        if(duration>0 && target>=0){media.seekToProgress(track,target/(float)duration);resumeScrollAt=0;playbackChanged();}
    }
    private void colors(){
        MusicPalette palette=MusicAppearance.palette();
        int tint=soundgram.ui.MusicPlayerPresentation.artworkBackground(palette,artwork==0?palette.accent:artwork);
        root.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{tint,palette.background}));
        for(int i=0;i<labels.size();i++)highlight(i);
        if(source!=null)source.setTextColor(palette.accentText);
    }
    private void highlight(int index){
        if(document==null || index<0 || index>=labels.size() || index>=document.lines.size())return;
        TextView row=labels.get(index);var line=document.lines.get(index);MusicPalette palette=MusicAppearance.palette();
        row.setTextColor(index==activeLine?palette.primary:palette.secondary);
        row.setBackground(index==activeLine?SoundGramDesignTokens.makeCardDrawable():null);
        if(index!=activeLine || activeWord<0 || activeWord>=line.words.size()){row.setText(line.text);return;}
        int start=0;for(int i=0;i<activeWord;i++)start+=line.words.get(i).text.length();
        int end=start+line.words.get(activeWord).text.length();
        if(end>line.text.length())return;
        SpannableString styled=new SpannableString(line.text);styled.setSpan(new ForegroundColorSpan(palette.accentText),start,end,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);row.setText(styled);
    }
    private void center(int index,boolean animated){
        if(index<0 || index>=labels.size())return;
        AccessibilityManager manager=(AccessibilityManager)getContext().getSystemService(Context.ACCESSIBILITY_SERVICE);
        if(animated && manager!=null && manager.isTouchExplorationEnabled())return;
        TextView row=labels.get(index);int y=Math.max(0,rows.getTop()+row.getTop()-scroll.getHeight()/2+row.getHeight()/2);
        if(animated && MusicPlayerMotion.allowed(root))scroll.smoothScrollTo(0,y);else scroll.scrollTo(0,y);
    }
    private static String digest(String value){
        try {byte[] hash=java.security.MessageDigest.getInstance("SHA-256").digest(value.getBytes("UTF-8"));StringBuilder key=new StringBuilder();for(byte b:hash)key.append(String.format(java.util.Locale.ROOT,"%02x",b&255));return key.toString();}
        catch(Exception error){throw new IllegalStateException("Lyrics key unavailable",error);}
    }
    @Override public void show(){if(closed || receiverRegistered)return;super.show();if(closed)return;IntentFilter filter=new IntentFilter(Intent.ACTION_SCREEN_OFF);filter.addAction(Intent.ACTION_SCREEN_ON);androidx.core.content.ContextCompat.registerReceiver(getContext(),screen,filter,androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED);receiverRegistered=true;playbackChanged();}
    private void suspend(){
        if(root==null || closed)return;
        root.removeCallbacks(tick);repository.cancel();
        if(request!=null){request=null;attempted=false;if(document==null && status!=null)status.setText(text(R.string.sg_lyrics_network_error));}
    }
    private void closeLyrics() {
        if (closed) return;
        closed = true;
        if(root!=null)root.removeCallbacks(tick);
        repository.close();
        if (receiverRegistered) {
            getContext().unregisterReceiver(screen);
            receiverRegistered = false;
        }
    }

    @Override public void release(){closeLyrics();super.release();}
    @Override public void dismiss(){closeLyrics();super.dismiss();}
}
