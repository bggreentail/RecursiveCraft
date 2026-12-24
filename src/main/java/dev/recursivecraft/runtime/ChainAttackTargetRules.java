package dev.recursivecraft.runtime;

/** Shared policy for target acquisition, sweep filtering and the final delayed-hit check. */
public final class ChainAttackTargetRules {
    public enum Disposition { HOSTILE, NEUTRAL, UNCLASSIFIED }
    private ChainAttackTargetRules() { }
    /** Affix metadata supplements the declared monster category, never a calm neutral animal. */
    public static Disposition disposition(boolean enemy, boolean affixMonster, boolean neutral) {
        return neutral ? Disposition.NEUTRAL : enemy || affixMonster ? Disposition.HOSTILE : Disposition.UNCLASSIFIED;
    }
    /** Apotheosis invaders can retain universal anger without a player UUID or active AI target. */
    public static boolean angryInvader(boolean invader, int angerTicks, boolean angerHasOwner, boolean hasTarget) {
        return invader && angerTicks > 0 && !angerHasOwner && !hasTarget;
    }
    /** An affix mob's dodge/block can reject damage without rejecting the player's attack. */
    public static boolean launch(boolean damageAccepted, boolean hostileAffixTarget) {
        return damageAccepted || hostileAffixTarget;
    }
    public static boolean mayHit(Disposition disposition, boolean attackingOwner, boolean protectedTarget) {
        if (protectedTarget) return false;
        return disposition == Disposition.HOSTILE || attackingOwner;
    }
}
