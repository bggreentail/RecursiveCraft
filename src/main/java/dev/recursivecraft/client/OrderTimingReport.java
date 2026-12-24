package dev.recursivecraft.client;

import dev.recursivecraft.network.CraftlinePayloads;

/** Measured order time accounting, shared by the execution header and final report. */
final class OrderTimingReport {
    private OrderTimingReport() { }

    static long estimatedRemainingTicks(CraftlinePayloads.OrderDetail detail) {
        if (detail.status().equals("COMPLETE")) return 0;
        double total = 0, done = 0;
        for (var step : detail.steps()) {
            long operations = Math.max(0, step.operations());
            total += operations;
            // Completed batches can lag behind the returned output shown by the
            // execution cards. Count that measured partial progress as well.
            double returned = step.outputAmount() <= 0 ? 0
                    : Math.min(operations, step.returnedAmount() / (double) step.outputAmount() * operations);
            done += Math.max(Math.clamp(step.completedOperations(), 0, operations), returned);
        }
        if (total <= 0) return -1;
        if (total <= done) return 0;
        if (done <= 0) return -1;
        long active = detail.inputWaitTicks() + detail.machineWaitTicks()
                + detail.networkWaitTicks() + detail.runningTicks();
        if (active < 20) return -1;
        return (long) Math.min(51_840_000d, Math.ceil((total - done) * active / done));
    }

    static String time(long ticks) {
        if (ticks < 0) return "--";
        long seconds = (ticks + 19) / 20;
        if (seconds < 60) return seconds + " 秒";
        if (seconds < 3600) return seconds / 60 + " 分 " + seconds % 60 + " 秒";
        return seconds / 3600 + " 时 " + seconds % 3600 / 60 + " 分";
    }

    static String bottleneck(CraftlinePayloads.OrderDetail detail) {
        long input = detail.inputWaitTicks();
        long machine = detail.machineWaitTicks();
        long network = detail.networkWaitTicks();
        long working = detail.runningTicks();
        long max = Math.max(Math.max(input, machine), Math.max(network, working));
        if (max == 0) return "暂无运行数据";
        if (max == input) return "材料补给";
        if (max == machine) return "机器加工 / 回传";
        if (max == network) return "AE 网络";
        return "机器加工";
    }
}
