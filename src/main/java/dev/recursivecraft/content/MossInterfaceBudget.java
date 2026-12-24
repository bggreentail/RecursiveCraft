package dev.recursivecraft.content;

/** Shared across every slot, side and handler generation; reads and simulation never advance the ledger. */
public final class MossInterfaceBudget {
    private final long[] ticks=new long[20];
    private final int[] used=new int[20];
    private final long readyAt;
    public MossInterfaceBudget(long loadedAt){java.util.Arrays.fill(ticks,Long.MIN_VALUE);readyAt=loadedAt+20;}
    public int remaining(long now,int limit){
        if(limit<=0||now<readyAt)return 0;
        long window=0,current=0;
        for(int i=0;i<20;i++)if(ticks[i]<=now&&ticks[i]>now-20){window+=used[i];if(ticks[i]==now)current+=used[i];}
        long burst=Math.max(1,((long)limit+19)/20);
        return (int)Math.max(0,Math.min((long)limit-window,burst-current));
    }
    public void commit(long now,int actual){
        if(actual<=0)return;int i=Math.floorMod(now,20);
        if(ticks[i]!=now){ticks[i]=now;used[i]=0;}
        used[i]=Math.addExact(used[i],actual);
    }
}
