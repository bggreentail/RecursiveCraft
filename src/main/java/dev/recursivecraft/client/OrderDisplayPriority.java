package dev.recursivecraft.client;

import java.util.*;
import java.util.function.Predicate;

/** Stable groups keep active processing visible ahead of idle future dependencies. */
final class OrderDisplayPriority {
    static <T> List<T> arrange(List<T> steps,Predicate<T> active,Predicate<T> recent){
        var result=new ArrayList<T>();
        for(var step:steps)if(active.test(step))result.add(step);
        for(var step:steps)if(!active.test(step)&&recent.test(step))result.add(step);
        for(var step:steps)if(!active.test(step)&&!recent.test(step))result.add(step);
        return result;
    }
}
