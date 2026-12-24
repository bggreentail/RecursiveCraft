package dev.recursivecraft.integration;

import java.lang.reflect.*;
import java.util.function.Supplier;

/** Native, detached read-only adapters. No tick/recipe execution or arbitrary progress getters. */
public final class FurnaceHeatReaders {
    public record Reading(double ticks, String source) {
        public boolean known() { return Double.isFinite(ticks) && ticks > 0 && Double.isFinite(200d / ticks); }
    }
    private static final Reading UNKNOWN = new Reading(0, "unknown");
    private FurnaceHeatReaders() { }

    public static Reading read(Object machine) {
        return read(machine, null);
    }
    public static Reading read(Object machine, Object registries) {
        if (machine == null) return UNKNOWN;
        if (family(machine, "ironfurnaces.tileentity.furnaces.BlockIronFurnaceTileBase")) {
            double ticks = positive(invoke(machine, "getCookTimeConfig"));
            if (ticks <= 0) return UNKNOWN;
            Object augment = invoke(machine, "getItem", 4);
            Object item = invoke(augment, "getItem");
            if (family(item, "ironfurnaces.items.augments.ItemAugmentSpeed")) ticks = Math.max(1, Math.floor(ticks / 2));
            else if (family(item, "ironfurnaces.items.augments.ItemAugmentFuel")) ticks = Math.ceil(ticks * 1.25);
            return reading(ticks, "ironfurnaces/config+augment");
        }
        if (family(machine, "com.blakebr0.mysticalagriculture.tileentity.EssenceFurnaceTileEntity")) {
            double ticks = positive(field(machine, "OPERATION_TIME"));
            if (ticks <= 0) return UNKNOWN;
            Object tier = invoke(machine, "getMachineTier");
            if (tier != null) {
                double multiplier = positive(invoke(tier, "getOperationTimeMultiplier"));
                if (multiplier <= 0) return UNKNOWN;
                ticks = Math.max(1, Math.floor(ticks * multiplier));
            }
            return reading(ticks, "mysticalagriculture/machine-tier");
        }
        if (family(machine, "mekanism.common.tile.prefab.TileEntityProgressMachine")
                || family(machine, "mekanism.common.tile.factory.TileEntityFactory")) {
            if (!recalculateSpeed(machine)) return UNKNOWN;
            double ticks = positive(invoke(machine, "getTicksRequired"));
            double operations = positive(invoke(machine, "getOperationsPerTick"));
            // Factory lane count is not a speed multiplier for a single terminal input slot.
            return reading(ticks / (operations > 0 ? operations : 1), "mekanism/ticks+operations");
        }
        if (family(machine, "de.ellpeck.actuallyadditions.mod.tile.TileEntityPoweredFurnace"))
            return reading(positive(field(machine, "SMELT_TIME")), "actuallyadditions/SMELT_TIME");
        if (family(machine, "moze_intel.projecte.gameObjs.block_entities.DMFurnaceBlockEntity"))
            return reading(positive(field(machine, "ticksBeforeSmelt")), "projecte/ticksBeforeSmelt");
        if (family(machine, "com.buuz135.industrial.block.resourceproduction.tile.ResourcefulFurnaceTile")) {
            double base = positive(invoke(machine, "getMaxProgress"));
            if (base <= 0) return UNKNOWN;
            double speed = industrialAugment(machine, "SPEED"), efficiency = industrialAugment(machine, "EFFICIENCY");
            if (speed < 1 || efficiency <= 0) return UNKNOWN;
            return reading(Math.ceil(Math.max(1, Math.floor(base * efficiency)) / Math.floor(speed)), "industrialforegoing/progress+augments");
        }
        if (family(machine, "io.github.sapporo1101.appgen.common.blockentities.SmelterBlockEntity")) {
            Object card = staticField(machine, "appeng.core.definitions.AEItems", "SPEED_CARD");
            Object count = invoke(invoke(machine, "getUpgrades"), "getInstalledUpgrades", card);
            if (!(count instanceof Number n) || n.intValue() < 0 || n.intValue() > 4) return UNKNOWN;
            // Native smelting recipe reference is 200; cards increase progress by 1, 2, 4, 8, 16.
            return reading(Math.ceil(200d / (1 << n.intValue())), "appgen/recipe+speed-cards");
        }
        if (family(machine, "com.enderio.enderio.content.machines.alloy.AlloySmelterBlockEntity")
                || family(machine, "com.sakurain.enderio_evolution.common.blockentity.ModAlloySmelterBlockEntity")) {
            return enderIo(machine, registries);
        }
        // These explicitly name a complete operation's duration, not its current progress.
        for (String method : new String[]{"getCookTimeConfig", "getOperationTime", "getTicksRequired", "getTotalCookTime"}) {
            Reading result = reading(positive(invoke(machine, method)), "duration-api/" + method);
            if (result.known()) return result;
        }
        return UNKNOWN;
    }

    private static double industrialAugment(Object machine, String name) {
        try {
            ClassLoader loader = machine.getClass().getClassLoader();
            Object type = Class.forName("com.hrznstudio.titanium.api.augment.AugmentTypes", true, loader).getField(name).get(null);
            Object installed = invoke(machine, "hasAugmentInstalled", type);
            if (Boolean.FALSE.equals(installed)) return 1;
            if (!Boolean.TRUE.equals(installed)) return 0;
            Object augments = invoke(machine, "getInstalledAugments", type);
            if (!(augments instanceof java.util.List<?> list) || list.isEmpty()) return 0;
            Class<?> wrapper = Class.forName("com.hrznstudio.titanium.item.AugmentWrapper", true, loader);
            double multiplier = positive(invoke(wrapper, "getType", list.getFirst(), type));
            return multiplier;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) { return 0; }
    }
    private static Reading enderIo(Object machine, Object registries) {
        if (!Boolean.TRUE.equals(invoke(invoke(machine, "getMode"), "canSmelt"))) return UNKNOWN;
        Object config = staticField(machine, "com.enderio.enderio.config.machines.MachinesConfig", "COMMON");
        Object energy = field(config, "ENERGY");
        double cost = positive(field(energy, "ALLOY_SMELTER_VANILLA_ITEM_ENERGY"));
        Object capacitor = invoke(machine, "getCapacitorItem");
        double usage;
        Object data;
        String source;
        if (Boolean.TRUE.equals(invoke(capacitor, "isEmpty"))) {
            // An unconfigured marker represents native configured base speed, not stored FE.
            try {
                data = invoke(Class.forName("com.enderio.enderio.api.capacitor.CapacitorData", true, machine.getClass().getClassLoader()), "simple", 1f);
            } catch (ClassNotFoundException | RuntimeException | LinkageError ignored) { return UNKNOWN; }
            source = "enderio/config-base";
        } else {
            Object extension = invoke(capacitor, "getCapability", staticField(machine, "com.enderio.enderio.api.EnderIOCapabilities", "CAPACITOR_EXTENSION"));
            if (extension != null) {
                if (registries == null) return UNKNOWN;
                data = invoke(extension, "getCapacitorData", capacitor, registries);
            } else {
                data = invoke(capacitor, "get", staticField(machine, "com.enderio.enderio.init.EIODataComponents", "CAPACITOR_DATA"));
            }
            source = "enderio/energy+capacitor";
        }
        // Refresh only this detached probe's cache; updateCapacitorData requires an attached world.
        if (data == null || !assign(machine, "capacitorData", data) || !assign(machine, "isCapacitorDataDirty", false)) return UNKNOWN;
        if (family(machine, "com.sakurain.enderio_evolution.common.blockentity.ModAlloySmelterBlockEntity")) {
            // Evolution's public energy limit includes all parallel batches. Its progress uses this
            // unmultiplied scalable rate; normalize a single batch, including integer energy rounding.
            usage = positive(invoke(field(machine, "scalableMaxEnergyUse"), "scaleI", (Supplier<?>) () -> data));
            double penalty = positive(field(machine, "energyPenalty"));
            if (penalty <= 0) return UNKNOWN;
            cost = Math.floor(cost * penalty); usage = Math.floor(usage * penalty);
            source += "+evolution-single-batch";
        } else usage = positive(invoke(machine, "getMaxEnergyUse"));
        return cost > 0 && usage > 0 ? reading(Math.max(1, Math.ceil(cost / usage)), source) : UNKNOWN;
    }
    private static Object staticField(Object machine, String owner, String name) {
        try { return field(Class.forName(owner, true, machine.getClass().getClassLoader()), name); }
        catch (ClassNotFoundException | RuntimeException | LinkageError ignored) { return null; }
    }
    private static boolean recalculateSpeed(Object machine) {
        try {
            Class<?> upgrade = Class.forName("mekanism.api.Upgrade", true, machine.getClass().getClassLoader());
            machine.getClass().getMethod("recalculateUpgrades", upgrade).invoke(machine, upgrade.getField("SPEED").get(null));
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) { return false; }
    }
    static Reading reading(double ticks, String source) { return Double.isFinite(ticks) && ticks > 0 && Double.isFinite(200d / ticks) ? new Reading(ticks, source) : UNKNOWN; }
    public static boolean family(Object target, String name) {
        if (target == null) return false;
        for (Class<?> type = target instanceof Class<?> cls ? cls : target.getClass(); type != null; type = type.getSuperclass())
            if (type.getName().equals(name)) return true;
        return false;
    }
    public static double positive(Object value) {
        try {
            for (int i = 0; i < 4; i++) {
                if (value instanceof Number n) { double d = n.doubleValue(); return Double.isFinite(d) && d > 0 ? d : 0; }
                if (value instanceof Supplier<?> supplier) value = supplier.get();
                else return 0;
            }
        } catch (RuntimeException | LinkageError ignored) { }
        return 0;
    }
    public static Object field(Object target, String name) {
        if (target == null) return null;
        Class<?> type = target instanceof Class<?> cls ? cls : target.getClass();
        for (; type != null; type = type.getSuperclass()) try {
            Field field = type.getDeclaredField(name);
            if (!field.trySetAccessible()) return null;
            return field.get(target instanceof Class<?> ? null : target);
        } catch (NoSuchFieldException ignored) { }
          catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) { return null; }
        return null;
    }
    public static boolean assign(Object target, String name, Object value) {
        if (target == null) return false;
        for (Class<?> type = target.getClass(); type != null; type = type.getSuperclass()) try {
            Field field = type.getDeclaredField(name);
            if (!field.trySetAccessible()) return false;
            field.set(target, value); return true;
        } catch (NoSuchFieldException ignored) { }
          catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) { return false; }
        return false;
    }
    public static Object invoke(Object target, String name, Object... args) {
        if (target == null) return null;
        Class<?> type = target instanceof Class<?> cls ? cls : target.getClass();
        for (Method method : type.getMethods()) {
            if (!method.getName().equals(name) || method.getParameterCount() != args.length) continue;
            Class<?>[] parameters = method.getParameterTypes(); boolean matches = true;
            for (int i = 0; i < args.length; i++) {
                if (args[i] == null ? parameters[i].isPrimitive() : !box(parameters[i]).isInstance(args[i])) { matches = false; break; }
            }
            if (!matches) continue;
            try {
                if (!method.trySetAccessible()) return null;
                return method.invoke(target instanceof Class<?> ? null : target, args);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) { return null; }
        }
        return null;
    }
    private static Class<?> box(Class<?> type) {
        return type == int.class ? Integer.class : type == double.class ? Double.class : type == boolean.class ? Boolean.class
                : type == float.class ? Float.class : type == long.class ? Long.class : type == short.class ? Short.class
                : type == byte.class ? Byte.class : type == char.class ? Character.class : type;
    }
}
