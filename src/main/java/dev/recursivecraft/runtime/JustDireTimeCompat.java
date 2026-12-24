package dev.recursivecraft.runtime;

import appeng.api.stacks.AEFluidKey;
import net.neoforged.fml.ModList;

/** Access to the installed mod's own fluid registration and configurable wand rules. */
public final class JustDireTimeCompat {
    private JustDireTimeCompat(){}
    public static boolean present(){return ModList.get().isLoaded("justdirethings");}
    public static AEFluidKey key(){return present()?Loaded.key():null;}
    /** Recursive Craft drives its own tick runner; the wand's configured limit is not our ceiling. */
    public static int maximum(){return 1024;}
    public static double rate(){return present()?Loaded.rate():.5;}
    private static final class Loaded {
        static AEFluidKey key(){return AEFluidKey.of(com.direwolf20.justdirethings.setup.Registration.TIME_FLUID_SOURCE.get());}
        static int maximum(){return com.direwolf20.justdirethings.setup.Config.TIME_WAND_MAX_MULTIPLIER.get();}
        static double rate(){return com.direwolf20.justdirethings.setup.Config.TIMEWAND_FLUID_COST.get();}
    }
}
