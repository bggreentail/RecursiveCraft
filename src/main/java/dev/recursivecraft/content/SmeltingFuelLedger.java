package dev.recursivecraft.content;

import java.util.function.DoubleSupplier;

/** Purchasing and consuming one network fuel unit are separate transactions. */
public final class SmeltingFuelLedger {
    public record Payment(double work,double remaining) { }
    private SmeltingFuelLedger() { }
    public static Payment pay(double requested,double credit,DoubleSupplier purchase) {
        if(requested<=0)return new Payment(0,credit);
        double paid=Math.min(requested,credit);
        credit-=paid;
        for(int i=0;i<99 && paid+1e-7<requested;i++) {
            double burn=purchase.getAsDouble();
            if(!Double.isFinite(burn) || burn<=0)break;
            double consumed=Math.min(requested-paid,burn);
            paid+=consumed;credit+=burn-consumed;
        }
        return new Payment(paid,credit);
    }
}
