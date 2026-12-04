package soundgram.music;

import java.io.File;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.json.*;

/** Stable identity, strict fallback, request deadlines and the production MediaController adapter. */
public class MusicReliabilityTest {
    private static int checks;
    static void check(boolean ok, String why) { checks++; if (!ok) throw new AssertionError(why); }
    static MusicWebSearcher.WebTrack track(String url) { return new MusicWebSearcher.WebTrack("Song (Live)", "Artist", url, "3:20", ""); }
    static MusicResolutionSession.Request request() { return new MusicResolutionSession.Request("Artist", "Song (Live)", 200, "", Set.of(), false); }
    static void await(CountDownLatch latch) throws Exception { check(latch.await(3, TimeUnit.SECONDS), "bounded callback wait"); }
    static void ignoreInterrupt(CountDownLatch latch) {
        while (latch.getCount() != 0) { try { latch.await(); } catch (InterruptedException ignored) {} }
    }
    public static void main(String[] args) throws Exception {
        MusicWebSearcher.WebTrack a=track("https://CDN.example/a?q=1#fragment"), b=track("https://cdn.example/a?q=1"), c=track("https://cdn.example/a?q=2");
        check(MusicTrackIdentity.key(a).equals(MusicTrackIdentity.key(b)), "same provider URL ignores fragment");
        check(!MusicTrackIdentity.key(a).equals(MusicTrackIdentity.key(c)), "signed query stays distinct");
        check(MusicTrackIdentity.unique(List.of(a,b,c)).size()==2, "deduplicate identified recordings");
        MusicWebSearcher.WebTrack catalog=track("");catalog.catalogId="deezer:42";
        MusicWebSearcher.WebTrack copy=track("");copy.catalogId="deezer:42";
        check(MusicTrackIdentity.unique(List.of(catalog,copy)).size()==1, "stable catalog ID");
        check(MusicTrackIdentity.unique(List.of(track(""),track(""))).size()==2, "names alone do not prove identity");
        check(MusicTrackIdentity.messageId(catalog)==MusicTrackIdentity.messageId(copy), "stable document identity");
        check(MusicTrackIdentity.messageId(a)!=MusicTrackIdentity.messageId(c), "independent source identities");
        org.telegram.messenger.MessageObject pending=ChannelMusicFragment.createCatalogMessage(0,catalog);
        check(pending.messageOwner.attachPath.isEmpty(), "catalog object does not claim audio availability");
        check(pending.getDuration()==200 && pending.getMusicTitle().equals("Song (Live)"), "queue keeps metadata needed for restore");
        Set<String> excludes=new HashSet<>();excludes.add("https://hitmos.example/failed");
        MusicResolutionSession.Request frozen=new MusicResolutionSession.Request("Artist","Song (Live)",200,"",excludes,false);
        excludes.clear();check(frozen.excluded.size()==1,"request captures failure snapshot");
        JSONObject upload=new JSONObject().put("id","Ab123").put("title","Song (Live)").put("duration",200)
                .put("user",new JSONObject().put("name","Artist")).put("is_streamable",true).put("is_stream_gated",false)
                .put("access",new JSONObject().put("stream",true)).put("is_available",true);
        MusicNetworkHelper.routeByHost=true;MusicNetworkHelper.hitmosBody="";MusicNetworkHelper.body=new JSONObject().put("data",new JSONArray().put(upload)).toString();
        MusicNetworkHelper.youtubeCode=200;MusicNetworkHelper.searchBody="{}";MusicNetworkHelper.playerBody="{}";
        MusicWebSearcher.WebTrack resolved=MusicSourceResolver.resolveRequest(frozen,()->false);
        check(resolved!=null && AudiusClient.isStreamUrl(resolved.downloadUrl),"failed primary falls back to exact Audius match");
        check(MusicSourceResolver.resolveRequest(new MusicResolutionSession.Request("Artist","Song",200,"",Set.of("https://hitmos.example/failed"),false),()->false)==null,"version mismatch is not fallback audio");
        check(MusicSourceResolver.resolveRequest(new MusicResolutionSession.Request("Artist","Song (Live)",0,"",Set.of(),false),()->false)==null,"insufficient duration does not guess a cross-catalog recording");
        check(MusicSourceResolver.resolveRequest(new MusicResolutionSession.Request("Artist","Song (Live)",200,"",Set.of("https://hitmos.example/failed",resolved.downloadUrl),false),()->false)==null,"failed provider cannot retry indefinitely");
        int before=MusicNetworkHelper.calls;
        check(MusicSourceResolver.resolveRequest(request(),()->true)==null && before==MusicNetworkHelper.calls,"cancellation prevents source requests");
        sessions();
        mediaAdapter();
        searchAndRefresh();
        System.out.println("Music reliability checks: "+checks+" PASS");
        System.exit(0); // Existing provider search executors are process-scoped.
    }
    static void searchAndRefresh() throws Exception {
        MusicNetworkHelper.deezerBody="{\"data\":[{\"id\":42,\"title\":\"Song (Live)\",\"duration\":200,\"artist\":{\"name\":\"Artist\"}}]}";
        CountDownLatch found=new CountDownLatch(1);
        java.util.concurrent.atomic.AtomicReference<List<MusicWebSearcher.WebTrack>> results=new java.util.concurrent.atomic.AtomicReference<>();
        MusicWebSearcher.SearchRequest search=MusicWebSearcher.searchCancellable("Song",1,(tracks,artists,albums)->{results.set(tracks);found.countDown();},null);
        await(found);
        MusicWebSearcher.WebTrack catalog=results.get().stream().filter(t->"deezer:42".equals(t.catalogId)).findFirst().orElse(null);
        check(catalog!=null && catalog.downloadUrl.isEmpty(),"unified search returns catalog metadata without preview audio");
        search.cancel();check(search.isCancelled(),"search handle cancels subsequent delivery");
        java.lang.reflect.Method fixture=YouTubeMusicTest.class.getDeclaredMethod("player",long.class);fixture.setAccessible(true);
        long now=System.currentTimeMillis();String response=((JSONObject)fixture.invoke(null,now)).toString();
        AtomicInteger loads=new AtomicInteger();
        YouTubeMusicClient.Cache cache=new YouTubeMusicClient.Cache(id->{loads.incrementAndGet();return response;},()->now);
        String id=new JSONObject(response).getJSONObject("videoDetails").getString("videoId");
        check(cache.resolve(id)!=null && cache.resolve(id)!=null && loads.get()==1,"valid stream reused before expiration");
        cache.invalidate(id);
        check(cache.resolve(id)!=null && loads.get()==2,"revoked stream explicitly refreshed once by adapter");
    }
    static void sessions() throws Exception {
        CountDownLatch started=new CountDownLatch(1), release=new CountDownLatch(1), fresh=new CountDownLatch(1);
        AtomicInteger calls=new AtomicInteger(), stale=new AtomicInteger();
        MusicResolutionSession session=new MusicResolutionSession((r,c)->{
            if(calls.incrementAndGet()==1){started.countDown();ignoreInterrupt(release);}return track("https://cdn.example/audio");
        },1000);
        session.resolve(request(), result->stale.incrementAndGet());await(started);
        session.resolve(request(), result->{check(result.status==MusicResolutionSession.Status.READY,"new selection resolves");fresh.countDown();});
        await(fresh);release.countDown();Thread.sleep(30);
        check(stale.get()==0,"old blocking request cannot deliver after new selection");session.cancel();
        CountDownLatch timeout=new CountDownLatch(1), blocked=new CountDownLatch(1);AtomicInteger delivered=new AtomicInteger();
        MusicResolutionSession slow=new MusicResolutionSession((r,c)->{ignoreInterrupt(blocked);return track("https://cdn.example/late");},40);
        slow.resolve(request(), result->{check(result.status==MusicResolutionSession.Status.TIMEOUT,"deadline distinguishes timeout");delivered.incrementAndGet();timeout.countDown();});
        await(timeout);blocked.countDown();Thread.sleep(30);
        check(delivered.get()==1,"late result cannot deliver twice after timeout");slow.cancel();
    }
    static void mediaAdapter() throws Exception {
        AtomicInteger resolves=new AtomicInteger();CountDownLatch delivered=new CountDownLatch(1);
        MediaResolutionHarness media=new MediaResolutionHarness((r,c)->{resolves.incrementAndGet();return track("https://cdn.example/recovered");});
        org.telegram.messenger.MessageObject message=ChannelMusicFragment.createCatalogMessage(0,track(""));
        media.played=delivered;message.audioProgress=.4f;
        check(media.resolveMusicPlayback(message,false),"metadata-only queue entry resolves before player creation");
        await(delivered);check(media.started==message && message.messageOwner.attachPath.endsWith("recovered"),"resolved source uses same queue object");
        check(Math.abs(message.audioProgress-.4f)<.001,"time progress survives restart without reusing byte offsets");
        check(media.serviceStarts==1,"resolution uses existing background service before waiting");
        check(media.historyEnds==0,"technical recovery does not fabricate a new completion or skip");
        media.playlistMergeDialogId=MediaResolutionHarness.WAVE_CONTEXT_ID;
        check(!media.resolveMusicPlayback(message,true),"Wave bypasses new recovery path");
        media.playlistMergeDialogId=123;
        media.musicRecoveryAttempts=3;
        check(!media.resolveMusicPlayback(message,true),"automatic recovery has a hard attempt limit");
        CountDownLatch entered=new CountDownLatch(1), release=new CountDownLatch(1);
        MediaResolutionHarness stale=new MediaResolutionHarness((r,c)->{entered.countDown();ignoreInterrupt(release);return track("https://cdn.example/stale");});
        org.telegram.messenger.MessageObject old=ChannelMusicFragment.createCatalogMessage(0,track(""));
        stale.resolveMusicPlayback(old,false);await(entered);stale.cancelPendingCatalogPlayback(stale.playlistMergeDialogId);release.countDown();Thread.sleep(30);
        check(stale.started==null,"navigation cancels pending catalog start");
        CountDownLatch accountEntered=new CountDownLatch(1), accountRelease=new CountDownLatch(1);
        MediaResolutionHarness switched=new MediaResolutionHarness((r,c)->{accountEntered.countDown();ignoreInterrupt(accountRelease);return track("https://cdn.example/private");});
        switched.resolveMusicPlayback(ChannelMusicFragment.createCatalogMessage(0,track("")),false);await(accountEntered);
        org.telegram.messenger.UserConfig.userId=202;accountRelease.countDown();Thread.sleep(30);
        check(switched.started==null,"late resolution cannot cross Telegram user IDs");
        org.telegram.messenger.UserConfig.userId=101;
        media.cancelMusicResolution();stale.cancelMusicResolution();switched.cancelMusicResolution();
    }
}
