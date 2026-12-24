package dev.recursivecraft.planner;

import java.util.concurrent.atomic.AtomicLong;

/** Coalesce proposals still waiting for the client main thread into the latest one. */
public final class PlanningPublicationGate {
    private final AtomicLong latest=new AtomicLong();
    public long next(){return latest.incrementAndGet();}
    public boolean isCurrent(long ticket){return latest.get()==ticket;}
}
