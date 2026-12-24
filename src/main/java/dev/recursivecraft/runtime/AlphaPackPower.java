package dev.recursivecraft.runtime;

import appeng.api.config.Actionable;
import appeng.blockentity.networking.ControllerBlockEntity;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

/** Authorization is position + instance token, never a property of the dropped item. */
@EventBusSubscriber(modid = "recursivecraft")
public final class AlphaPackPower {
    public static final String TOKEN = "recursivecraft_alpha_power";
    public static final double AE_PER_TICK = 128;
    private AlphaPackPower() { }
    @SubscribeEvent public static void target(net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.RightClickBlock event) {
        if (event.getItemStack().getItem() instanceof dev.recursivecraft.content.AlphaPackItem)
            event.setUseBlock(net.neoforged.neoforge.common.util.TriState.FALSE);
    }
    public static Data data(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(new SavedData.Factory<>(Data::new, Data::load, null), "recursivecraft_alpha_power");
    }
    public static void activate(Data data, ControllerBlockEntity controller) {
        data.requireWritable();
        UUID token = UUID.randomUUID(); controller.getPersistentData().putUUID(TOKEN, token);
        controller.setChanged(); data.add(controller.getBlockPos(), token);
        controller.injectAEPower(AE_PER_TICK, Actionable.MODULATE);
    }
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void broken(BlockEvent.BreakEvent event) {
        if (event.getLevel() instanceof ServerLevel level && !event.isCanceled()) data(level).remove(event.getPos());
    }
    @SubscribeEvent public static void tick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        var data = data(level); if (data.locked()) return;
        var iterator = data.controllers.entrySet().iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next(); var pos = BlockPos.of(entry.getKey());
            if (!level.hasChunkAt(pos)) continue;
            if (!(level.getBlockEntity(pos) instanceof ControllerBlockEntity controller)
                    || !controller.getPersistentData().hasUUID(TOKEN)
                    || !entry.getValue().equals(controller.getPersistentData().getUUID(TOKEN))) {
                iterator.remove(); data.setDirty(); continue;
            }
            controller.injectAEPower(AE_PER_TICK, Actionable.MODULATE);
        }
    }
    public static final class Data extends SavedData {
        private final Map<Long, UUID> controllers = new LinkedHashMap<>();
        private CompoundTag unreadable;
        public boolean locked() { return unreadable != null; }
        public void requireWritable() { if (locked()) throw new IllegalStateException("Alpha controller data is unreadable; original data retained"); }
        public void add(BlockPos pos, UUID token) { requireWritable(); controllers.put(pos.asLong(), token); setDirty(); }
        public void remove(BlockPos pos) { if (!locked() && controllers.remove(pos.asLong()) != null) setDirty(); }
        public boolean contains(BlockPos pos, UUID token) { return token.equals(controllers.get(pos.asLong())); }
        public static Data load(CompoundTag tag, HolderLookup.Provider registries) {
            var data = new Data();
            try {
            if (tag.getInt("format") != 1 || !(tag.get("controllers") instanceof ListTag list)
                    || (!list.isEmpty() && list.getElementType() != Tag.TAG_COMPOUND))
                throw new IllegalArgumentException("Invalid alpha power format");
            for (var raw : list) {
                var value = (CompoundTag) raw;
                if (!value.contains("pos", Tag.TAG_LONG) || !value.hasUUID("token")) throw new IllegalArgumentException("Invalid alpha controller entry");
                if (data.controllers.put(value.getLong("pos"), value.getUUID("token")) != null) throw new IllegalArgumentException("Duplicate alpha controller position");
            }
            } catch (RuntimeException error) {
                data.controllers.clear(); data.unreadable = tag.copy();
                dev.recursivecraft.RecursiveCraftMod.LOGGER.error("Alpha controller data frozen; preserving original NBT", error);
            }
            return data;
        }
        @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
            if (locked()) return unreadable.copy();
            tag.putInt("format", 1); var list = new ListTag();
            controllers.forEach((pos, token) -> { var value = new CompoundTag(); value.putLong("pos", pos); value.putUUID("token", token); list.add(value); });
            tag.put("controllers", list); return tag;
        }
    }
}
