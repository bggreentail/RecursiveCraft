package dev.recursivecraft.runtime;

/** The same ordering as Player.attack: charge base, item bonus, critical, then charged enchantment delta. */
public final class ChainAttackDamage {
    private ChainAttackDamage() { }
    public static float chargedBase(float base, float strength) { return base * (.2F + strength * strength * .8F); }
    public static float total(float base, float strength, float critical, float bonus, float enchantedBase) {
        return (chargedBase(base, strength) + bonus) * critical + (enchantedBase - base) * strength;
    }
}
