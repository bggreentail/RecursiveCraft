package dev.recursivecraft.runtime;

/** One closed measurement interval. Unknown is never represented by a zero sample. */
public final class PowerWindow {
    private long start;
    private double generated, input, output, used;
    private double generationRate=Double.NaN, inputRate=Double.NaN, outputRate=Double.NaN, usedRate=Double.NaN;
    private final java.util.ArrayDeque<double[]> demandHistory=new java.util.ArrayDeque<>();
    public PowerWindow(long start) { this.start=start; }
    public void add(int channel, double amount) {
        if (!Double.isFinite(amount) || amount<=0) return;
        switch(channel) { case 0 -> generated+=amount; case 1 -> input+=amount; case 2 -> output+=amount; case 3 -> used+=amount;
            default -> throw new IllegalArgumentException("channel"); }
    }
    public void sample(long now) {
        if(now<=start)return;
        double elapsed=now-start;
        generationRate=generated/elapsed; inputRate=input/elapsed; outputRate=output/elapsed;
        usedRate=used/elapsed;
        // A bounded one-minute peak of actual work, never an estimate from charging or capacity.
        if(usedRate>0)demandHistory.addLast(new double[]{now,usedRate});
        while(!demandHistory.isEmpty() && (demandHistory.peekFirst()[0]<=now-1200 || demandHistory.size()>60))demandHistory.removeFirst();
        generated=input=output=used=0; start=now;
    }
    public double generation(){return generationRate;}
    public double input(){return inputRate;}
    public double output(){return outputRate;}
    public double used(){return usedRate;}
    public double observedDemand(){return demandHistory.stream().mapToDouble(v->v[1]).max().orElse(Double.NaN);}
    // Extra machine ticks/acceleration may exceed a nominal per-tick cost. Keep that observed load.
    static double forecast(double nativeDemand,double observed) {
        return Double.isFinite(nativeDemand)?Double.isFinite(observed)?Math.max(nativeDemand,observed):nativeDemand:observed;
    }
}
