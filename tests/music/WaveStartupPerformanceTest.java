package soundgram.music;

import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.*;
import org.telegram.messenger.*;
import soundgram.music.wave.*;

/** Real queue orchestration with deterministic local provider delays, not device latency estimates. */
public final class WaveStartupPerformanceTest {
    private static int checks;
    private static void check(boolean value, String reason) {
        checks++;
        if (!value) throw new AssertionError(reason);
    }
    private static Object get(Object target, String name) throws Exception {
        Field field=target.getClass().getDeclaredField(name);field.setAccessible(true);return field.get(target);
    }
    private static long startup(List<String> seeds, boolean fixed) throws Exception {
        CountDownLatch ready=new CountDownLatch(1);
        WaveQueueManager manager=new WaveQueueManager(0,new SmartRadioEngine.WaveCallback() {
            public void onTracksFound(ArrayList<MessageObject> tracks) {ready.countDown();}
            public void onMoreTracksAdded(ArrayList<MessageObject> tracks) {throw new AssertionError("preparation refilled before activation");}
            public void onError() {throw new AssertionError("available radio tracks lost");}
        },"mood",.2f);
        manager.prepareOnly();
        long started=System.nanoTime();
        try {
            manager.startSession(seeds,WaveQueueManager.MODE_GENRE,"fixture");
            long deadline=started+TimeUnit.SECONDS.toNanos(6);
            while(ready.getCount()!=0 && System.nanoTime()<deadline) {AndroidUtilities.drain();Thread.sleep(1);}
            check(ready.getCount()==0,"first available track delivered");
            long elapsed=System.nanoTime()-started;
            if(fixed && seeds.contains("fast")) {
                Map<?,?> tokens=(Map<?,?>)get(manager,"seedContinuationTokens");
                check("token-fast".equals(tokens.get("fast")),"out-of-order radio result retains its own seed continuation");
                check(!"token-fast".equals(tokens.get("slow")),"fast continuation never assigned to slow seed");
            }
            return elapsed;
        } finally {
            manager.stop();check(manager.awaitStopped(2,TimeUnit.SECONDS),"startup resources released");AndroidUtilities.drain();
        }
    }
    private static void refill() throws Exception {
        MusicWebSearcher.entered=new CountDownLatch(1);MusicWebSearcher.release=new CountDownLatch(1);
        MusicWebSearcher.slowCalls.set(0);
        WaveQueueManager manager=new WaveQueueManager(0,null,"mood",.2f);
        Field running=WaveQueueManager.class.getDeclaredField("isRunning");running.setAccessible(true);running.setBoolean(manager,true);
        Method schedule=WaveQueueManager.class.getDeclaredMethod("scheduleCandidateRefill",boolean.class);schedule.setAccessible(true);
        try {
            schedule.invoke(manager,false);
            check(MusicWebSearcher.entered.await(2,TimeUnit.SECONDS),"slow refill entered");
            for(int i=0;i<100;i++)schedule.invoke(manager,i%2==0);
            check(MusicWebSearcher.slowCalls.get()==1,"overlapping refill and reseed requests coalesce");
            ThreadPoolExecutor executor=(ThreadPoolExecutor)get(manager,"executor");
            check(executor.getQueue().isEmpty(),"no pending duplicate refills");
            manager.stop();
            schedule.invoke(manager,false);
        } finally {
            MusicWebSearcher.release.countDown();manager.stop();
            check(manager.awaitStopped(2,TimeUnit.SECONDS),"blocked refill releases on stop");
            MusicWebSearcher.entered=null;MusicWebSearcher.release=null;
        }
    }
    public static void main(String[] args) throws Exception {
        boolean fixed=args[0].equals("fixed");
        long[] samples=new long[3];
        for(int i=0;i<samples.length;i++) samples[i]=startup(List.of("fast"),fixed);
        Arrays.sort(samples);
        System.out.printf(Locale.ROOT,"D09 host Wave %s: median %.2f ms (optional provider delay 500 ms, n=3)%n",args[0],samples[1]/1e6);
        if(!fixed)check(samples[1]>=TimeUnit.MILLISECONDS.toNanos(450),"baseline confirms sequential refill delay");
        else {
            check(samples[1]<TimeUnit.MILLISECONDS.toNanos(400),"optional refill does not gate available first track");
            startup(List.of("slow","fast"),true);
            startup(List.of("mobile"),true);
            refill();
        }
        System.out.println("D09 "+args[0]+" Wave checks passed: "+checks);
    }
}
