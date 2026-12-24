package dev.recursivecraft.planner;

import java.util.LinkedHashMap;
import java.util.Map;

/** Request-local monotonic phase durations; never reads world or inventory state. */
public final class PlanningPhaseTimings {
    private long previous=System.nanoTime();
    private final Map<String,Double> milliseconds=new LinkedHashMap<>();
    public void mark(String phase) {
        long now=System.nanoTime();
        milliseconds.merge(phase,(now-previous)/1_000_000.0,Double::sum);
        previous=now;
    }
    public Map<String,Double> milliseconds(){return Map.copyOf(milliseconds);}
}
