package dev.recursivecraft.planner;

/** Arithmetic for recipes that consume their own output but produce a net gain. */
public final class ProductiveSelfLoop {
    private ProductiveSelfLoop() {
    }

    public static boolean supported(long outputPerOperation, long selfInputPerOperation) {
        return outputPerOperation > selfInputPerOperation && selfInputPerOperation > 0;
    }

    public static long operations(
            long requestedNetOutput, long outputPerOperation, long selfInputPerOperation) {
        if (requestedNetOutput <= 0 || !supported(outputPerOperation, selfInputPerOperation)) {
            throw new IllegalArgumentException("recipe must have positive requested and net output");
        }
        long net = outputPerOperation - selfInputPerOperation;
        return 1 + (requestedNetOutput - 1) / net;
    }
}
