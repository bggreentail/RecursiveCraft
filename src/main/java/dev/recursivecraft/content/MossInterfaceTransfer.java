package dev.recursivecraft.content;

/** Pure policy shared by simulated and actual extraction, with an authoritative backend for the exact key. */
public final class MossInterfaceTransfer {
    private MossInterfaceTransfer(){}
    public interface Backend{
        long available();
        long powered(int amount,boolean simulate);
    }
    public static int extract(boolean eligible,int requested,int maxStack,long reserve,long now,int rate,
                              MossInterfaceBudget budget,boolean simulate,Backend backend){
        if(!eligible||requested<=0||maxStack<=0)return 0;
        int quota=budget.remaining(now,rate);if(quota==0)return 0;
        long live=Math.max(0,backend.available());
        int amount=(int)Math.min(Math.min(requested,maxStack),Math.min(quota,Math.max(0,live-Math.max(0,reserve))));
        if(amount<=0)return 0;
        int actual=(int)Math.clamp(backend.powered(amount,simulate),0L,(long)amount);
        if(!simulate)budget.commit(now,actual);return actual;
    }
}
