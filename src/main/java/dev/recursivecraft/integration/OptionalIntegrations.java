package dev.recursivecraft.integration;

import dev.recursivecraft.RecursiveCraftMod;
import java.lang.reflect.InvocationTargetException;
import net.neoforged.fml.ModList;

/** Loads optional integrations without linking their API classes into core startup. */
public final class OptionalIntegrations {
    private static final String OTHER_AE_DETECTOR = "ae2_ftbquest_detector";

    private OptionalIntegrations() {
    }

    public static void bootstrap() {
        ModList mods = ModList.get();
        if (!mods.isLoaded("ftbquests") || !mods.isLoaded("ftbteams")) return;
        if (mods.isLoaded(OTHER_AE_DETECTOR)) {
            RecursiveCraftMod.LOGGER.info(
                    "{} is installed; yielding only the FTB submit hook while keeping "
                            + "Recursive Craft's AE positive-delta tracker enabled",
                    OTHER_AE_DETECTOR);
        }
        try {
            Class.forName("dev.recursivecraft.integration.ftb.FtbAeQuestIntegration")
                    .getMethod("bootstrap").invoke(null);
        } catch (ClassNotFoundException | NoSuchMethodException | IllegalAccessException
                 | InvocationTargetException | LinkageError exception) {
            RecursiveCraftMod.LOGGER.error("Unable to initialize optional FTB quest integration", exception);
        }
    }
}
