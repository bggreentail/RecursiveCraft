package dev.recursivecraft.planner;

import java.util.concurrent.CancellationException;
import java.util.concurrent.locks.LockSupport;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/** Cooperative worker slices retain the Java stack and search frontier between yields. */
public final class PlanningWorkSession {
    private static final ThreadLocal<PlanningWorkSession> CURRENT=new ThreadLocal<>();
    private final LongSupplier clock;
    private final Runnable yield;
    private final long deadline,quantum;
    private long nextSlice;
    private int slices;
    public static final class Limit extends RuntimeException {
        public Limit(){super("time_limit",null,false,false);}
    }
    public PlanningWorkSession(long maximum,long quantum,LongSupplier clock,Runnable yield) {
        this(maximum,quantum,clock,yield,false);
    }
    private PlanningWorkSession(long limit,long quantum,LongSupplier clock,Runnable yield,boolean absolute) {
        this.clock=clock;this.yield=yield;this.quantum=quantum;
        long now=clock.getAsLong();deadline=absolute?limit:now+limit;nextSlice=now+quantum;
    }
    public static boolean active(){return CURRENT.get()!=null;}
    /** Auxiliary threads inherit the request's absolute deadline, not a fresh timeout. */
    public static long deadlineNanos(){var session=CURRENT.get();return session==null?Long.MAX_VALUE:session.deadline;}
    public static void checkpoint(){var session=CURRENT.get();if(session!=null)session.check();}
    public void check() {
        if(Thread.currentThread().isInterrupted())throw new CancellationException();
        long now=clock.getAsLong();if(now>=deadline)throw new Limit();
        if(now>=nextSlice){slices++;yield.run();nextSlice=clock.getAsLong()+quantum;}
    }
    public int slices(){return slices;}
    public static <T> T run(long maximum,Supplier<T> action) {
        var previous=CURRENT.get();
        if(previous!=null)return action.get();
        CURRENT.set(new PlanningWorkSession(maximum,20_000_000L,System::nanoTime,()->LockSupport.parkNanos(1_000_000L)));
        try{return action.get();}finally{CURRENT.remove();}
    }
    public static <T> T runUntil(long deadline,Supplier<T> action) {
        var previous=CURRENT.get();
        if(previous!=null && previous.deadline<=deadline)return action.get();
        long now=System.nanoTime();
        if(now>=deadline)throw new Limit();
        CURRENT.set(new PlanningWorkSession(deadline,20_000_000L,System::nanoTime,
                ()->LockSupport.parkNanos(1_000_000L),true));
        try{return action.get();}finally{if(previous==null)CURRENT.remove();else CURRENT.set(previous);}
    }
}
