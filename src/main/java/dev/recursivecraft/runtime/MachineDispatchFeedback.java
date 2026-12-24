package dev.recursivecraft.runtime;

/** Lack of a scheduler permit is not a failed machine insertion. */
final class MachineDispatchFeedback {
    private String failure;
    void failed(String reason) { failure = reason; }
    String message(boolean hasTime, boolean hasCapacity) {
        return failure != null ? failure : hasTime || !hasCapacity
                ? "order.recursivecraft.waiting_parallel"
                : "order.recursivecraft.waiting_server_budget";
    }
}
