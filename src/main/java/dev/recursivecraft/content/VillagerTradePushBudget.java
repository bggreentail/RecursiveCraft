package dev.recursivecraft.content;

/** Bounds synchronous AE villager trade attempts shared by all CPUs on one provider. */
final class VillagerTradePushBudget {
    private long tick = Long.MIN_VALUE;
    private boolean used;

    boolean isBusy(long gameTime) {
        if (gameTime < 0) return true;
        if (tick != gameTime) {
            tick = gameTime;
            used = false;
        }
        return used;
    }

    boolean tryAcquire(long gameTime) {
        if (isBusy(gameTime)) return false;
        used = true;
        return true;
    }
}
