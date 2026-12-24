package dev.recursivecraft.planner;

import java.util.concurrent.Callable;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** Shared, bounded CPU assistance. No game objects or unbounded request queue. */
public final class PlanningReplayExecutor {
    private static final int HELPERS=Math.min(2,Math.max(0,Runtime.getRuntime().availableProcessors()-2));
    private static final AtomicInteger IDS=new AtomicInteger();
    private static final ThreadPoolExecutor POOL=HELPERS==0?null:new ThreadPoolExecutor(
            0,HELPERS,30,TimeUnit.SECONDS,new SynchronousQueue<>(),action->{
                var thread=new Thread(action,"RecursiveCraft candidate "+IDS.incrementAndGet());
                thread.setDaemon(true);thread.setPriority(Thread.NORM_PRIORITY-1);return thread;
            });
    private PlanningReplayExecutor() {}
    public static int helpers(){return HELPERS;}
    /** A busy pool falls back to the existing planning worker, never queues more work. */
    public static <T> Future<T> trySubmit(Callable<T> action) {
        if(POOL==null)return null;
        try{return POOL.submit(action);}catch(RejectedExecutionException busy){return null;}
    }
}
