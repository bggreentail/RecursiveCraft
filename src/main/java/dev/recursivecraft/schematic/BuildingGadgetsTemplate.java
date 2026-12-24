package dev.recursivecraft.schematic;

import net.neoforged.fml.ModList;

/** Optional bridge to Building Gadgets 2; the concrete implementation is only loaded when BG2 is present. */
public abstract class BuildingGadgetsTemplate {
    public static final BuildingGadgetsTemplate INSTANCE = load();

    public static String toJson(Schematic schematic, String name) {
        return INSTANCE.toJson0(schematic, name);
    }

    protected abstract String toJson0(Schematic schematic, String name);

    private static BuildingGadgetsTemplate load() {
        if (!ModList.get().isLoaded("buildinggadgets2")) return Missing.INSTANCE;
        try {
            Class<?> type = Class.forName(
                    "dev.recursivecraft.schematic.BuildingGadgetsTemplateImpl");
            return (BuildingGadgetsTemplate) type.getConstructor().newInstance();
        } catch (ReflectiveOperationException | LinkageError error) {
            return Missing.INSTANCE;
        }
    }

    private static final class Missing extends BuildingGadgetsTemplate {
        static final Missing INSTANCE = new Missing();

        @Override
        protected String toJson0(Schematic schematic, String name) {
            return null;
        }
    }
}
