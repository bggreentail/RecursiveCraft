package dev.recursivecraft.schematic;

import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import java.util.function.Supplier;

/** Reserve one matrix and commit only when a build was actually queued. */
final class ProjectionMatrixPayment {
    private ProjectionMatrixPayment() { }

    static <T> T run(BooleanSupplier reserve, Runnable refund, Supplier<T> build, Predicate<T> accepted) {
        if (!reserve.getAsBoolean()) throw new IllegalStateException("AE 网络缺少所选矩阵");
        boolean committed = false;
        try {
            T result = build.get();
            committed = accepted.test(result);
            return result;
        } finally {
            if (!committed) refund.run();
        }
    }
}
