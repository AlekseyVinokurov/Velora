package soundgram.music.lyrics;

import org.json.JSONArray;
import org.json.JSONObject;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URLEncoder;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** On-demand metadata lookup only. The caller owns UI consent, account lifetime and callback dispatch. */
public final class LyricsRepository implements AutoCloseable {
    public enum Provider { LRC_RED, LRCLIB }
    public static final class Track {
        public final String artist,title,album;
        public final long durationMs;
        public Track(String artist,String title,String album,long durationMs) {
            this.artist=metadata(artist);this.title=metadata(title);this.album=metadata(album);this.durationMs=durationMs;
        }
        private static String metadata(String text) {
            if(text==null)return "";
            return text.replaceAll("[\\p{Cntrl}]"," ").trim();
        }
        public boolean usable() { return !artist.isEmpty() && !title.isEmpty() && artist.length()<=256 && title.length()<=256 && album.length()<=256 && durationMs>0 && durationMs<=LyricsDocument.MAX_TIME; }
        public String key() { return artist.length()+":"+artist+title.length()+":"+title+album.length()+":"+album+":"+durationMs; }
    }
    public static final class Candidate {
        public final Provider provider;
        public final String id,artist,title,album;
        public final double duration;
        public final LyricsDocument document;
        Candidate(Provider provider,String id,Track track,LyricsDocument document) {
            this.provider=provider;this.id=id;artist=track.artist;title=track.title;album=track.album;duration=track.durationMs/1000.0;this.document=document;
        }
        public String sourceUrl() { return provider==Provider.LRC_RED ? "https://lrc.red/" : "https://lrclib.net/"; }
    }
    public static final class Response {
        public final String body,cacheControl,retryAfter;
        public final int status;
        public Response(int status,String body,String cacheControl,String retryAfter) {this.status=status;this.body=body;this.cacheControl=cacheControl;this.retryAfter=retryAfter;}
    }
    public interface Transport { Response get(String url,Request request) throws Exception; }
    public interface Callback { void complete(Request request,List<Candidate> candidates,boolean failed); }
    public static final class Request {
        private volatile boolean cancelled;
        private volatile HttpURLConnection connection;
        private final long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(12);
        public void cancel() {
            HttpURLConnection current;
            synchronized(this){cancelled=true;current=connection;}
            if(current!=null)current.disconnect();
        }
        public boolean isCancelled() {return cancelled;}
        public void check() throws IOException {
            if(cancelled || Thread.currentThread().isInterrupted() || System.nanoTime()>deadline)throw new IOException("Lyrics request cancelled or expired");
        }
        public void connection(HttpURLConnection value) throws IOException { connection=value;check(); }
    }
    private static final class Cached {
        final List<Candidate> values;final long expires;
        Cached(List<Candidate> values,long expires){this.values=values;this.expires=expires;}
    }
    private static final LinkedHashMap<String,Cached> CACHE=new LinkedHashMap<>(16,.75f,true);
    private static final long[] COOLDOWN=new long[Provider.values().length];
    private static final Object NETWORK_LOCK=new Object();
    private static long lastRequest;
    private final String accountScope;
    private final Transport transport;
    private final ThreadPoolExecutor worker=new ThreadPoolExecutor(1,1,0,TimeUnit.SECONDS,new ArrayBlockingQueue<>(1));
    private Request active;
    private boolean closed;
    public LyricsRepository(String accountScope,Transport transport) {this.accountScope=accountScope;this.transport=transport;}
    public synchronized Request load(Track track,Callback callback) { return load(track,false,callback); }
    public synchronized Request load(Track track,boolean alternatives,Callback callback) {
        if(closed)throw new IllegalStateException("Lyrics repository closed");
        if(active!=null)active.cancel();worker.getQueue().clear();
        Request request=new Request();active=request;
        worker.execute(()->{
            List<Candidate> values=Collections.emptyList();boolean failed=false;
            try { if(track.usable())values=lookup(track,alternatives,request); }
            catch(Exception error) {failed=!request.isCancelled();}
            if(!request.isCancelled())callback.complete(request,values,failed);
        });
        return request;
    }
    public void clearCache() { synchronized(CACHE){CACHE.keySet().removeIf(key->key.startsWith(accountScope+":"));} }
    public synchronized void cancel() {if(active!=null)active.cancel();worker.getQueue().clear();}
    @Override public synchronized void close() {closed=true;cancel();worker.shutdownNow();}

    private List<Candidate> lookup(Track track,boolean alternatives,Request request) throws Exception {
        String key=accountScope+":"+track.key()+":"+alternatives;
        synchronized(CACHE){Cached cached=CACHE.get(key);if(cached!=null && cached.expires>System.currentTimeMillis())return cached.values;CACHE.remove(key);}
        ArrayList<Candidate> results=new ArrayList<>();long ttl=Long.MAX_VALUE;boolean failed=false;
        for(Provider provider:Provider.values()) {
            request.check();
            try {
                Response response=get(provider,searchUrl(provider,track),request);ttl=Math.min(ttl,cacheMillis(response.cacheControl));
                if(response.status==404)continue;
                if(response.status!=200){failed=true;continue;}
                JSONArray records=provider==Provider.LRC_RED?new JSONObject(response.body).getJSONArray("hits"):new JSONArray(response.body);
                ArrayList<JSONObject> matches=new ArrayList<>();
                for(int i=0;i<Math.min(50,records.length());i++) {
                    JSONObject value=records.getJSONObject(i);
                    if(matches(track,recordTrack(provider,value)))matches.add(value);
                }
                matches.sort(Comparator.comparingInt((JSONObject value)->albumMatches(track,recordTrack(provider,value))?0:1)
                        .thenComparingDouble(value->Math.abs(recordTrack(provider,value).durationMs-track.durationMs)));
                for(int i=0;i<Math.min(8,matches.size());i++) {
                    JSONObject value=matches.get(i);LyricsDocument document;
                    String id=provider==Provider.LRC_RED?value.optString("isrc"):value.optString("id");
                    if(provider==Provider.LRC_RED) {
                        if(i>=2)break; // At most two content downloads, no pagination or broad query expansion.
                        if(!id.matches("[A-Z]{2}[A-Z0-9]{3}[0-9]{7}"))continue;
                        Response content=get(provider,"https://lrc.red/s/"+id+".ttml",request);
                        ttl=Math.min(ttl,cacheMillis(content.cacheControl));
                        if(content.status!=200){failed=true;continue;}
                        document=LyricsParser.ttml(content.body);
                    } else document=lrclibDocument(value);
                    if(document.instrumental || document.quality>0)results.add(new Candidate(provider,id,recordTrack(provider,value),document));
                    if(!alternatives && !results.isEmpty() && results.get(0).document.quality==3
                            && (track.album.isEmpty() || albumMatches(track,recordTrack(provider,value))))break;
                }
                if(!alternatives && !results.isEmpty() && results.get(0).document.quality==3
                        && (track.album.isEmpty() || normalize(track.album).equals(normalize(results.get(0).album))))break;
            } catch(Exception error) {
                request.check();failed=true;
                synchronized(NETWORK_LOCK){long now=System.currentTimeMillis();if(COOLDOWN[provider.ordinal()]<=now)COOLDOWN[provider.ordinal()]=now+30000;}
            }
        }
        request.check();
        // Recording agreement outranks timing richness; retain usable alternatives for explicit selection.
        results.sort(Comparator.comparingInt((Candidate value)->albumMatches(track,new Track(value.artist,value.title,value.album,Math.round(value.duration*1000)))?0:1)
                .thenComparingInt(value->-value.document.quality));
        List<Candidate> immutable=Collections.unmodifiableList(results);
        if(!results.isEmpty() && ttl>0 && ttl!=Long.MAX_VALUE) synchronized(request) {
            request.check();
            synchronized(CACHE) {
                CACHE.put(key,new Cached(immutable,System.currentTimeMillis()+ttl));
                while(CACHE.size()>16)CACHE.remove(CACHE.keySet().iterator().next());
            }
        }
        if(results.isEmpty() && failed)throw new IOException("Lyrics providers unavailable");
        return immutable;
    }
    private Response get(Provider provider,String url,Request request) throws Exception {
        synchronized(NETWORK_LOCK) {
            request.check();long now=System.currentTimeMillis();
            if(COOLDOWN[provider.ordinal()]>now)throw new IOException("Lyrics provider cooldown");
            long wait=250-(now-lastRequest);if(wait>0)Thread.sleep(wait);
            request.check();lastRequest=System.currentTimeMillis();
            Response response=transport.get(url,request);
            if(response.status==429 || response.status==503 || response.status==401 || response.status==403) {
                now=System.currentTimeMillis();
                long delay=response.status==401 || response.status==403?900000:retryMillis(response.retryAfter,now);
                COOLDOWN[provider.ordinal()]=now+delay+java.util.concurrent.ThreadLocalRandom.current().nextLong(Math.max(1,Math.min(30000,delay/4)));
            }
            return response;
        }
    }
    public static String searchUrl(Provider provider,Track track) throws Exception {
        if(provider==Provider.LRC_RED)return "https://lrc.red/search.json?q="+URLEncoder.encode(track.title+" "+track.artist,"UTF-8");
        return "https://lrclib.net/api/search?track_name="+URLEncoder.encode(track.title,"UTF-8")
                +"&artist_name="+URLEncoder.encode(track.artist,"UTF-8");
    }
    private static Track recordTrack(Provider provider,JSONObject value) {
        boolean red=provider==Provider.LRC_RED;
        return new Track(value.optString(red?"artist":"artistName"),value.optString(red?"title":"trackName"),
                value.optString(red?"album":"albumName"),Math.round(value.optDouble("duration",0)*1000));
    }
    public static boolean matches(Track requested,Track found) {
        return requested.usable() && found.usable() && normalize(requested.title).equals(normalize(found.title))
                && normalize(requested.artist).equals(normalize(found.artist)) && Math.abs(requested.durationMs-found.durationMs)<=3000;
    }
    private static boolean albumMatches(Track a,Track b){return !a.album.isEmpty() && normalize(a.album).equals(normalize(b.album));}
    private static String normalize(String text){return Normalizer.normalize(text,Normalizer.Form.NFKC).toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]"," ").trim().replaceAll("\\s+"," ");}
    public static LyricsDocument lrclibDocument(JSONObject value) throws Exception {
        if(value.optBoolean("instrumental"))return new LyricsDocument(Collections.emptyList(),true);
        String file=value.optString("lyricsfile","");
        if(!file.isEmpty())try{LyricsDocument parsed=LyricsParser.lyricsfile(file);if(parsed.quality>0)return parsed;}catch(Exception unsupported){ /* Use the independent LRC/plain fields. */ }
        String synced=value.optString("syncedLyrics","");
        if(!synced.isEmpty() && !synced.equals("null")){LyricsDocument parsed=LyricsParser.lrc(synced);if(parsed.quality>0)return parsed;}
        String plain=value.optString("plainLyrics","");return LyricsParser.plain(plain.equals("null")?"":plain);
    }
    public static long cacheMillis(String control) {
        if(control==null)return 0;String lower=control.toLowerCase(Locale.ROOT);
        if(lower.contains("no-store") || lower.contains("no-cache"))return 0;
        var matcher=java.util.regex.Pattern.compile("(?:^|,)\\s*max-age=(\\d{1,9})(?:\\s*,|$)").matcher(lower);
        return matcher.find()?Math.min(21600000,Long.parseLong(matcher.group(1))*1000):0;
    }
    public static long retryMillis(String value,long now) {
        try {return Math.max(60000,Math.min(Long.MAX_VALUE-now-30000,Math.multiplyExact(Long.parseLong(value),1000)));}
        catch(Exception ignored) {
            try {return Math.max(60000,new java.text.SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz",Locale.US).parse(value).getTime()-now);}
            catch(Exception invalid){return 60000;}
        }
    }
}
