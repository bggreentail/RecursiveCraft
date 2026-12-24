package dev.recursivecraft.runtime;

/** Bookkeeping for virtual products; it never examines a machine inventory. */
final class VirtualRecipeOrderFlow {
    static int physicalWaits(CraftOrder order) {
        return (int) order.machineWaits().stream().filter(receipt -> {
            String family = order.steps().get(receipt.stepIndex()).family();
            return !family.equals("enderio:enchanting") && !family.equals("mysticalagriculture:enchanter");
        }).count();
    }
    static boolean settle(CraftOrder order, CraftOrder.MachineWait receipt,
            long collected, boolean empty, long nextTick) {
        if (collected < 0 || collected > receipt.expectedAmount())
            throw new IllegalArgumentException("Invalid virtual receipt amount");
        if (empty && collected == receipt.expectedAmount()) {
            order.completeMachineWait(receipt, nextTick);
            return true;
        }
        if (collected > 0) order.recordMachineOutput(receipt, collected);
        return false;
    }

    static void missingReceipt(CraftOrder order, CraftOrder.MachineWait receipt, long nextTick) {
        long per = order.steps().get(receipt.stepIndex()).outputPerCraft();
        long outstanding = per <= 0 ? receipt.operations()
                : receipt.expectedAmount() / per + (receipt.expectedAmount() % per == 0 ? 0 : 1);
        long delivered = Math.max(0, receipt.operations() - outstanding);
        order.requeueMachineWait(receipt, nextTick);
        if (delivered > 0) {
            int previous = order.executionStepIndex();
            order.selectExecutionStep(receipt.stepIndex());
            order.completeOperations(delivered, nextTick);
            order.selectExecutionStep(previous);
        }
    }
    private VirtualRecipeOrderFlow() {}
}
