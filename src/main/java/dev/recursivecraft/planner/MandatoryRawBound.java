package dev.recursivecraft.planner;

import java.math.BigInteger;
import java.util.List;
import java.util.Map;
import java.util.function.BiPredicate;
import java.util.function.BooleanSupplier;

/** A necessary raw-input bound, never a plan. No graph, stock or answer is cached. */
public final class MandatoryRawBound {
    private MandatoryRawBound() {}

    /** matches(expected, actual) must include all resources that can satisfy expected.
     * Reverse matching on outputs deliberately overestimates possible production.
     * Any raw producer or target byproduct invalidates this narrow certificate.
     */
    public static <K> boolean attained(List<RecipeSpec<K>> recipes,K target,long amount,K raw,long missing,
            Map<K,Long> stock,BiPredicate<K,K> matches,BooleanSupplier expired) {
        if(amount<=0 || missing<=0 || matches.test(target,raw) || matches.test(raw,target))return false;
        BigInteger have=BigInteger.ZERO;
        for(var e:stock.entrySet()) {
            if(expired.getAsBoolean())return false;
            if(e.getValue()<0)return false;
            if(e.getValue()>0 && (matches.test(target,e.getKey()) || matches.test(e.getKey(),target)))return false;
            if(matches.test(raw,e.getKey()))have=have.add(BigInteger.valueOf(e.getValue()));
        }
        BigInteger numerator=null,denominator=null;
        for(var recipe:recipes) {
            if(expired.getAsBoolean())return false;
            if(matches.test(raw,recipe.output()) || matches.test(recipe.output(),raw))return false;
            for(var side:recipe.byproducts()) {
                if(matches.test(raw,side.resource()) || matches.test(side.resource(),raw)
                        ||matches.test(target,side.resource()) || matches.test(side.resource(),target))return false;
            }
            if(!matches.test(target,recipe.output()) && !matches.test(recipe.output(),target))continue;
            BigInteger mandatory=BigInteger.ZERO;
            for(var input:recipe.ingredients()) {
                // Reusable inputs cannot be charged per operation. Ignore the slot.
                if(input.alternatives().stream().allMatch(k->matches.test(raw,k) && input.usesFor(k)==1))
                    mandatory=mandatory.add(BigInteger.valueOf(input.amount()));
            }
            if(mandatory.signum()==0)return false;
            BigInteger output=BigInteger.valueOf(recipe.outputCount());
            if(numerator==null || mandatory.multiply(denominator).compareTo(numerator.multiply(output))<0) {
                numerator=mandatory;denominator=output;
            }
        }
        if(numerator==null || expired.getAsBoolean())return false;
        // Mixing batch sizes cannot beat the minimum raw/output ratio.
        BigInteger demand=numerator.multiply(BigInteger.valueOf(amount)).add(denominator).subtract(BigInteger.ONE).divide(denominator);
        return demand.subtract(have).equals(BigInteger.valueOf(missing));
    }
}
