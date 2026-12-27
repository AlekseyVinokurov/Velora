package soundgram.music.lyrics;

import android.content.Context;
import android.widget.TextView;
import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.messenger.*;
import org.telegram.ui.ActionBar.AlertDialog;
import java.io.ByteArrayInputStream;
import java.lang.reflect.Field;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

public final class LyricsTest {
    private static int checks;
    private static final String TTML="<tt xmlns=\"http://www.w3.org/ns/ttml\"><body><div><p begin=\"1.0\" end=\"2.0\"><span begin=\"1.0\" end=\"1.5\">First </span><span begin=\"1.5\" end=\"2.0\">line</span></p><p begin=\"3.0\" end=\"4.0\">Second line</p></div></body></tt>";
    private static final LyricsRepository.Track TRACK=new LyricsRepository.Track("Test Artist","Original Signal","Test Album",180000);
    private static void check(boolean value,String message){checks++;if(!value)throw new AssertionError(message);}
    private static Object get(Object value,String name)throws Exception{Field field=value.getClass().getDeclaredField(name);field.setAccessible(true);return field.get(value);}
    private static void invoke(Object value,String name)throws Exception{var method=value.getClass().getDeclaredMethod(name);method.setAccessible(true);method.invoke(value);}
    private static void resetCooldown()throws Exception{Field field=LyricsRepository.class.getDeclaredField("COOLDOWN");field.setAccessible(true);Arrays.fill((long[])field.get(null),0);}
    private static JSONObject lib(String album,long seconds,String synced)throws Exception{return new JSONObject().put("id",42).put("trackName",TRACK.title).put("artistName",TRACK.artist).put("albumName",album).put("duration",seconds).put("syncedLyrics",synced);}
    private static String red()throws Exception{return new JSONObject().put("hits",new JSONArray().put(new JSONObject().put("isrc","USAAA2600001").put("title",TRACK.title).put("artist",TRACK.artist).put("album",TRACK.album).put("duration",180))).toString();}
    private static final class Fixture implements LyricsRepository.Transport {
        final AtomicInteger calls=new AtomicInteger();final List<String> urls=Collections.synchronizedList(new ArrayList<>());
        boolean redMissing,limited,noStore;
        @Override public LyricsRepository.Response get(String url,LyricsRepository.Request request)throws Exception{
            calls.incrementAndGet();urls.add(url);
            String cache=noStore?"no-store":"public, max-age=300";
            if(url.contains("lrc.red/search"))return new LyricsRepository.Response(limited?429:200,redMissing?"{\"hits\":[]}":red(),cache,"3600");
            if(url.endsWith(".ttml"))return new LyricsRepository.Response(200,TTML,cache,null);
            return new LyricsRepository.Response(200,new JSONArray().put(lib("Test Album",180,"[00:01]First line\n[00:03]Second line")).put(lib("Other Album",182,"[00:01]Alternative line")).put(lib("Test Album",200,"[00:01]Wrong duration")).toString(),cache,null);
        }
    }
    private static List<LyricsRepository.Candidate> load(LyricsRepository repo,LyricsRepository.Track track,boolean alternatives)throws Exception{
        CountDownLatch ready=new CountDownLatch(1);AtomicReference<List<LyricsRepository.Candidate>> result=new AtomicReference<>();
        repo.load(track,alternatives,(token,values,failed)->{result.set(values);ready.countDown();});
        check(ready.await(5,TimeUnit.SECONDS),"bounded asynchronous completion");return result.get();
    }
    private static void parser()throws Exception{
        LyricsDocument lrc=LyricsParser.lrc("[offset:250]\n[00:01.00]First line\n[00:03.5][00:05.123]Repeated line\n[99:99]Invalid line");
        check(lrc.lines.size()==3 && lrc.lines.get(0).start==1250 && lrc.lines.get(2).start==5373,"LRC offsets, repeated stamps and invalid seconds");
        check(lrc.lineAt(999,250)==-1 && lrc.lineAt(1000,250)==0,"actual position with explicit offset");
        check(lrc.seekPosition(0,250,180000)==1000,"tap uses inverse offset");
        check(lrc.seekPosition(0,10000,180000)==0 && lrc.seekPosition(0,-10000,500)==500,"seek bounded to playback duration");
        LyricsDocument enhanced=LyricsParser.lrc("[00:01]<00:01>First <00:01.5>line");
        check(LyricsParser.lrc("[00:01]Prefix <00:01>word").quality==2,"unmatched word text falls back to line timing");
        check(enhanced.quality==3 && enhanced.lines.get(0).wordAt(1600)==1,"enhanced LRC uses real word times");
        LyricsDocument plain=LyricsParser.plain("First line\nSecond line");
        check(plain.quality==1 && plain.lineAt(5000,0)==-1 && plain.seekPosition(0,0,180000)==-1,"plain text never receives fabricated timing or seek");
        LyricsDocument ttml=LyricsParser.ttml(TTML);
        check(ttml.quality==3 && ttml.lines.get(0).words.size()==2,"TTML preserves word timestamps");
        check(ttml.lineAt(2000,0)==-1 && ttml.lineAt(3000,0)==1,"explicit end gaps and seek positions");
        check(ttml.lines.get(0).wordAt(1500)==1 && ttml.lines.get(0).wordAt(2000)==-1,"word boundary and end");
        check(LyricsParser.ttml(TTML.replace("1.0","00:00:01.000")).lines.get(0).start==1000,"TTML clock time");
        check(LyricsParser.ttml(TTML.replace("begin=\"1.0\"","begin=\"30f\"")).lines.get(0).start==-1,"unsupported frame syntax never becomes a fabricated timestamp");
        try{LyricsParser.ttml("<!DOCTYPE tt [<!ENTITY x SYSTEM 'file:///etc/passwd'>]>"+TTML);throw new AssertionError("DTD accepted");}catch(IllegalArgumentException expected){checks++;}
        try{LyricsParser.ttml(TTML.replace("<tt ","<tt xmlns:ttp=\"http://www.w3.org/ns/ttml#parameter\" ttp:timeBase=\"clock\" "));throw new AssertionError("unsupported time base accepted");}catch(IllegalArgumentException expected){checks++;}
        String yaml="version: '1.0'\nmetadata:\n  title: 'Original Signal'\nlines:\n  - text: 'First line'\n    start_ms: 1000\n    end_ms: 2000\n    words:\n      - text: 'First '\n        start_ms: 1000\n        end_ms: 1500\n      - text: 'line'\n        start_ms: 1500\n        end_ms: 2000\nplain: |\n  First line\n";
        LyricsDocument file=LyricsParser.lyricsfile(yaml);
        check(LyricsParser.lyricsfile(yaml.replaceAll("(?m)^  ","")).quality==3,"unindented YAML sequence is supported");
        check(file.quality==3 && file.lines.get(0).words.get(1).start==1500,"canonical Lyricsfile 1.0 word sync");
        try{LyricsParser.lyricsfile(yaml.replace("'1.0'","'2.0'"));throw new AssertionError("unknown version accepted");}catch(IllegalArgumentException expected){checks++;}
        JSONObject fallback=lib("Test Album",180,"[00:01]First line").put("lyricsfile",yaml.replace("'1.0'","'2.0'"));
        check(LyricsRepository.lrclibDocument(fallback).quality==2,"unknown YAML version falls back to independent LRC");
        check(LyricsRepository.lrclibDocument(fallback.put("instrumental",true)).instrumental,"instrumental is explicit, not a failed search");
        try{LyricsParser.plain("x".repeat(LyricsParser.MAX_CHARS+1));throw new AssertionError("size unbounded");}catch(IllegalArgumentException expected){checks++;}
        check(LyricsRepository.matches(TRACK,new LyricsRepository.Track("TEST ARTIST","Original—Signal","Different Album",182000)),"normalized title/artist and duration match");
        check(!LyricsRepository.matches(TRACK,new LyricsRepository.Track("Cover Artist",TRACK.title,TRACK.album,180000)),"cover artist rejected");
        check(!LyricsRepository.matches(TRACK,new LyricsRepository.Track(TRACK.artist,TRACK.title+" (Live)",TRACK.album,180000)),"recording variant is preserved");
        check(!LyricsRepository.matches(TRACK,new LyricsRepository.Track(TRACK.artist,TRACK.title,TRACK.album,184000)),"duration mismatch rejected");
        check(!LyricsRepository.matches(new LyricsRepository.Track("",TRACK.title,"",180000),TRACK),"unknown artist cannot auto-match");
        check(LyricsRepository.cacheMillis("private, max-age=300")==300000 && LyricsRepository.cacheMillis("max-age=999999999")==21600000,"header-driven bounded cache TTL");
        check(LyricsRepository.cacheMillis("no-store, max-age=300")==0 && LyricsRepository.cacheMillis("no-cache")==0 && LyricsRepository.cacheMillis(null)==0,"no-store and unknown cache policy retained only for current display");
        check(LyricsRepository.retryMillis("3600",0)>=3600000,"Retry-After honored");
        String query=LyricsRepository.searchUrl(LyricsRepository.Provider.LRCLIB,TRACK);
        check(query.contains("track_name=Original+Signal") && query.contains("artist_name=Test+Artist") && !query.contains("album") && !query.contains("duration"),"only necessary search metadata transmitted");
    }
    private static void providers()throws Exception{
        resetCooldown();Fixture first=new Fixture();
        try(var repo=new LyricsRepository("auto",first)){
            var values=load(repo,TRACK,false);check(values.size()==1 && values.get(0).provider==LyricsRepository.Provider.LRC_RED && values.get(0).document.quality==3,"automatic word provider wins");
            check(first.calls.get()==2,"automatic lookup stops without unnecessary fallback");
            load(repo,TRACK,false);check(first.calls.get()==2,"permitted memory cache prevents duplicate requests");
            var all=load(repo,TRACK,true);check(all.size()==3 && all.get(0).album.equals("Test Album"),"explicit alternatives include reliable records only");
            repo.clearCache();load(repo,TRACK,false);check(first.calls.get()==7,"explicit cache clear refetches");
        }
        Fixture account=new Fixture();try(var repo=new LyricsRepository("other-account",account)){load(repo,TRACK,false);check(account.calls.get()==2,"account scope isolates cached lookup");}
        Fixture missing=new Fixture();missing.redMissing=true;
        try(var repo=new LyricsRepository("fallback",missing)){var values=load(repo,TRACK,false);check(values.get(0).provider==LyricsRepository.Provider.LRCLIB && values.get(0).document.quality==2,"empty primary provider falls back to LRCLIB");}
        Fixture limited=new Fixture();limited.limited=true;
        try(var repo=new LyricsRepository("cooldown",limited)){check(!load(repo,TRACK,false).isEmpty(),"rate-limited provider does not block usable fallback");repo.clearCache();load(repo,TRACK,false);check(limited.calls.get()==3,"provider cooldown skips repeated primary request");}
        resetCooldown();Fixture noStore=new Fixture();noStore.noStore=true;
        try(var repo=new LyricsRepository("no-store",noStore)){load(repo,TRACK,false);load(repo,TRACK,false);check(noStore.calls.get()==4,"no-store response is never reused by cache");}
        CountDownLatch entered=new CountDownLatch(1),release=new CountDownLatch(1),fresh=new CountDownLatch(1);AtomicInteger stale=new AtomicInteger();Fixture normal=new Fixture();
        try(var repo=new LyricsRepository("cancel",(url,request)->{if(entered.getCount()>0){entered.countDown();release.await(3,TimeUnit.SECONDS);}return normal.get(url,request);})){
            var old=repo.load(TRACK,(token,values,failed)->stale.incrementAndGet());check(entered.await(3,TimeUnit.SECONDS),"old request entered transport");
            repo.load(TRACK,(token,values,failed)->fresh.countDown());release.countDown();check(fresh.await(5,TimeUnit.SECONDS),"new request completes after cancellation");
            check(old.isCancelled() && stale.get()==0,"stale response cannot publish or cache");
        }
    }
    private static final class Http extends HttpURLConnection {
        final byte[] data;String cache="no-store";boolean disconnected;
        Http(String data)throws Exception{super(new URL("https://lrc.red/test"));this.data=data.getBytes("UTF-8");}
        @Override public void disconnect(){disconnected=true;}@Override public boolean usingProxy(){return false;}@Override public void connect(){}
        @Override public int getResponseCode(){return 200;}@Override public String getContentType(){return "application/json";}
        @Override public int getContentLength(){return data.length;}@Override public String getHeaderField(String key){return key.equals("Cache-Control")?cache:null;}
        @Override public java.io.InputStream getInputStream(){return new ByteArrayInputStream(data);}
    }
    private static void http()throws Exception{
        Http connection=new Http("{\"hits\":[]}");soundgram.music.MusicNetworkHelper.next=connection;
        new LyricsHttp().get("https://lrc.red/search.json?q=Original+Signal",new LyricsRepository.Request());
        check(connection.disconnected && connection.getConnectTimeout()==3000 && connection.getReadTimeout()==3000,"transport deadlines and final disconnect");
        check(!connection.getInstanceFollowRedirects() && !connection.getUseCaches(),"redirects and implicit disk caching disabled");
        check(connection.getRequestProperty("User-Agent").contains("@") && connection.getRequestProperty("Cookie").isEmpty(),"lrc.red identification and no cookies");
        connection=new Http("[]");soundgram.music.MusicNetworkHelper.next=connection;
        new LyricsHttp().get("https://lrclib.net/api/search?track_name=Original",new LyricsRepository.Request());
        check(!connection.getRequestProperty("User-Agent").contains("@"),"contact email sent only where required");
        try{new LyricsHttp().get("https://untrusted.example/",new LyricsRepository.Request());throw new AssertionError("untrusted host accepted");}catch(java.io.IOException expected){checks++;}
        connection=new Http("x".repeat(LyricsParser.MAX_CHARS+1));soundgram.music.MusicNetworkHelper.next=connection;
        try{new LyricsHttp().get("https://lrclib.net/api/search",new LyricsRepository.Request());throw new AssertionError("oversized body accepted");}catch(java.io.IOException expected){check(connection.disconnected,"oversized response releases connection");}
        var cancelled=new LyricsRepository.Request();connection=new Http("[]");cancelled.connection(connection);cancelled.cancel();check(connection.disconnected,"cancel disconnects active HTTP operation");
    }
    private static void waitUi(AuroraLyricsSheet sheet)throws Exception{
        long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);
        while(get(sheet,"document")==null && System.nanoTime()<until){AndroidUtilities.drain();Thread.sleep(10);}
        AndroidUtilities.drain();check(get(sheet,"document")!=null,"actual sheet receives asynchronous result");
    }
    @SuppressWarnings("unchecked")
    private static void ui()throws Exception{
        resetCooldown();Context context=ApplicationLoader.applicationContext;MediaController media=MediaController.getInstance();Fixture fixture=new Fixture();
        AuroraLyricsSheet sheet=new AuroraLyricsSheet(context,0,0xffcc6699,null,fixture);sheet.show();
        check(fixture.calls.get()==0,"opening default-disabled lyrics discloses metadata before requests");
        ((TextView)get(sheet,"online")).performClick();waitUi(sheet);
        check((int)get(sheet,"activeLine")==0 && (int)get(sheet,"activeWord")==0,"actual playback position drives word synchronization");
        media.paused=true;media.position=1600;sheet.playbackChanged();check((int)get(sheet,"activeWord")==1,"pause uses actual retained position");
        check(((android.view.View)get(sheet,"root")).callbacks.isEmpty(),"paused view has no ticking loop");
        var labels=(ArrayList<TextView>)get(sheet,"labels");labels.get(1).performClick();
        check(media.seeks==1 && Math.abs(media.target-3000/180000f)<.00001 && media.plays==0,"tap seeks through MediaController without starting playback");
        invoke(sheet,"offsetDialog");AlertDialog.choice.click(null,0);
        check((int)get(sheet,"offset")==250,"manual earlier offset advances lyrics");labels.get(0).performClick();
        check(Math.abs(media.target-750/180000f)<.00001,"tap seeks with inverse persisted offset");
        media.position=2500;sheet.playbackChanged();check((int)get(sheet,"activeLine")==-1,"seek into explicit instrumental gap clears highlight");
        media.buffering=true;sheet.playbackChanged();check(((android.view.View)get(sheet,"root")).callbacks.isEmpty(),"buffering suspends sync polling");
        media.buffering=false;media.paused=false;media.position=3100;sheet.playbackChanged();check((int)get(sheet,"activeLine")==1,"recovery reads real position");
        android.animation.ValueAnimator.enabled=false;media.position=1100;sheet.playbackChanged();
        check(((android.widget.ScrollView)get(sheet,"scroll")).instant>0,"reduced motion uses immediate scroll");
        ((TextView)get(sheet,"source")).performClick();check(org.telegram.messenger.browser.Browser.last.equals("https://lrc.red/"),"visible source opens required attribution link");
        org.telegram.ui.CastSync.active=true;sheet.playbackChanged();int seeks=media.seeks;labels.get(0).performClick();
        check((int)get(sheet,"activeLine")==-1 && media.seeks==seeks,"unknown remote position never fakes local sync or seek");
        org.telegram.ui.CastSync.active=false;media.position=1100;sheet.playbackChanged();
        String key=(String)get(sheet,"preferenceKey");check(context.prefs.getInt(key+"_offset",0)==250,"offset persisted in existing preferences");
        UserConfig.uid=101;sheet.playbackChanged();check((boolean)get(sheet,"closed") && context.receivers==0,"account UID change closes view and releases resources");
        Fixture isolated=new Fixture();AuroraLyricsSheet second=new AuroraLyricsSheet(context,0,0,null,isolated);second.show();check(isolated.calls.get()==0,"reused account slot cannot inherit online consent");second.dismiss();
        UserConfig.uid=100;Fixture resumed=new Fixture();AuroraLyricsSheet third=new AuroraLyricsSheet(context,0,0,null,resumed);third.show();waitUi(third);
        check((int)get(third,"offset")==250,"reopening restores account recording offset");third.show();
        check(context.receivers==1,"show does not duplicate receiver registration");
        ((org.telegram.ui.ActionBar.BottomSheet)third).release();third.dismiss();third.release();
        check(!third.custom.attached,"framework release detaches the lyrics view");
        check(context.receivers==0 && ((android.view.View)get(third,"root")).callbacks.isEmpty(),"dismiss releases receiver, jobs and UI callbacks");
        int before=media.seeks;
        ((ArrayList<TextView>)get(third,"labels")).get(0).performClick();
        check(media.seeks==before,"detached lyric rows cannot seek");
        int count=resumed.calls.get();third.playbackChanged();check(resumed.calls.get()==count,"closed view cannot request another track");
        try(var clear=new LyricsRepository("100",resumed)){clear.clearCache();}
        CountDownLatch entered=new CountDownLatch(1),release=new CountDownLatch(1);Fixture slow=new Fixture();
        AuroraLyricsSheet switched=new AuroraLyricsSheet(context,0,0,null,(url,token)->{
            if(entered.getCount()>0){entered.countDown();release.await(3,TimeUnit.SECONDS);}return slow.get(url,token);
        });
        switched.show();check(entered.await(3,TimeUnit.SECONDS),"visible sheet request entered transport");
        MessageObject next=new MessageObject();next.title="Other Recording";media.track=next;switched.playbackChanged();release.countDown();
        long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);
        while(get(switched,"request")!=null && System.nanoTime()<until){AndroidUtilities.drain();Thread.sleep(10);}
        AndroidUtilities.drain();
        check(get(switched,"document")==null && ((TextView)get(switched,"heading")).text.startsWith("Other Recording"),"old UI response cannot overwrite a new recording");
        context.receiver.onReceive(context,new android.content.Intent(android.content.Intent.ACTION_SCREEN_OFF));
        check(((android.view.View)get(switched,"root")).callbacks.isEmpty(),"screen off stops lyrics polling");
        switched.dismiss();media.track=new MessageObject();
    }
    public static void main(String[] args)throws Exception{
        if(args[0].equals("restore")){
            Fixture fixture=new Fixture();AuroraLyricsSheet sheet=new AuroraLyricsSheet(ApplicationLoader.applicationContext,0,0,null,fixture);sheet.show();
            check((int)get(sheet,"offset")==250,"process restart restores recording offset");
            check(ApplicationLoader.applicationContext.prefs.getBoolean("music_lyrics_online_100",false),"process restart restores explicit online consent");sheet.dismiss();
        }else{parser();providers();http();ui();}
        System.out.println("D08 "+args[0]+" checks passed: "+checks);
    }
}
