package dev.recursivecraft.runtime;

/** Distribute only the incoming items; never pull existing machine contents back out. */
final class EvenSlotDistribution {
    static int[] plan(int[] counts,int[] capacities,int amount) {
        if(counts.length!=capacities.length || amount<0)throw new IllegalArgumentException();
        int[] allocation=new int[counts.length];
        for(int item=0;item<amount;item++) {
            int best=-1;
            for(int i=0;i<counts.length;i++) if(allocation[i]<capacities[i]
                    && (best<0 || (long)counts[i]+allocation[i]<(long)counts[best]+allocation[best]))best=i;
            if(best<0)break;
            allocation[best]++;
        }
        return allocation;
    }
}
