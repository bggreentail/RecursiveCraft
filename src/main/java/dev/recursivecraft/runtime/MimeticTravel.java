package dev.recursivecraft.runtime;

import dev.recursivecraft.content.MimeticToolData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityTeleportEvent;

public final class MimeticTravel {
    public static final int COOLDOWN = 5;
    public static final double RANGE = 24;
    private MimeticTravel() { }
    public static boolean nativeAvailable() {
        return ModList.get().isLoaded("enderio") && BuiltInRegistries.ITEM.containsKey(ResourceLocation.parse("enderio:staff_of_travelling"));
    }
    public static void refreshMarker(ItemStack host, boolean active) {
        if (nativeAvailable()) dev.recursivecraft.compat.enderio.EnderIoMimeticTravel.marker(host, active);
    }
    private static CompoundTag root(ItemStack host) {
        return host.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getCompound(MimeticToolData.ROOT);
    }
    public static boolean installed(ItemStack host) { return (root(host).getInt("upgrades") & MimeticToolData.Upgrade.TRAVEL.bit()) != 0; }
    public static boolean active(ItemStack host) {
        var tag = root(host);
        int enabled = tag.contains("enabledUpgrades") ? tag.getInt("enabledUpgrades") : tag.getInt("upgrades");
        return (tag.getInt("upgrades") & enabled & MimeticToolData.Upgrade.TRAVEL.bit()) != 0;
    }
    public static InteractionResult use(ItemStack host, Level level, Player player) {
        if (!active(host)) return InteractionResult.PASS;
        InteractionResult result;
        if (nativeAvailable()) result=dev.recursivecraft.compat.enderio.EnderIoMimeticTravel.use(host, level, player);
        else if (player.isShiftKeyDown()) result=blink(host, level, player);
        else return InteractionResult.PASS;
        if (result == InteractionResult.FAIL && !level.isClientSide)
            player.displayClientMessage(Component.translatable("tooltip.recursivecraft.travel.unavailable"), true);
        return result;
    }
    private static InteractionResult blink(ItemStack host, Level level, Player player) {
        if (player.getCooldowns().isOnCooldown(host.getItem())) return InteractionResult.FAIL;
        Vec3 eye=player.getEyePosition(), direction=player.getLookAngle();
        var hit=level.clip(new ClipContext(eye, eye.add(direction.scale(RANGE)), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        double obstacle=hit.getType()==HitResult.Type.MISS ? Double.POSITIVE_INFINITY : hit.getLocation().distanceTo(eye);
        var distance=TravelBlink.distance(RANGE, obstacle, d -> {
            Vec3 candidate=destination(eye,direction,d,player.getEyeHeight());
            return player.position().distanceToSqr(candidate)<=RANGE*RANGE && safe(level,player,candidate);
        });
        if (distance.isEmpty()) return InteractionResult.FAIL;
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (!(player instanceof ServerPlayer server)) return InteractionResult.FAIL;
        Vec3 target=destination(eye,direction,distance.getAsDouble(),player.getEyeHeight());
        var event=NeoForge.EVENT_BUS.post(new EntityTeleportEvent(player,target.x,target.y,target.z));
        if (event.isCanceled()) return InteractionResult.FAIL;
        target=new Vec3(event.getTargetX(),event.getTargetY(),event.getTargetZ());
        if (!safe(level,player,target) || player.position().distanceToSqr(target)<4) return InteractionResult.FAIL;
        Vec3 origin=player.position();
        server.teleportTo(target.x,target.y,target.z);
        server.connection.resetPosition(); server.fallDistance=0;
        player.getCooldowns().addCooldown(host.getItem(),COOLDOWN);
        for (Vec3 point : java.util.List.of(origin,target)) {
            server.serverLevel().sendParticles(ParticleTypes.PORTAL,point.x,point.y+.9,point.z,24,.35,.7,.35,.05);
            level.playSound(null,point.x,point.y,point.z,SoundEvents.ENDERMAN_TELEPORT,SoundSource.PLAYERS,1,1);
        }
        return InteractionResult.CONSUME;
    }
    private static Vec3 destination(Vec3 eye, Vec3 direction, double distance, double eyeHeight) {
        Vec3 feet=eye.add(direction.scale(distance)).subtract(0,eyeHeight,0);
        // Center in a block, matching the travel staff's landing convention.
        return Vec3.atBottomCenterOf(BlockPos.containing(feet));
    }
    private static boolean safe(Level level, Player player, Vec3 target) {
        if (!Double.isFinite(target.x) || !Double.isFinite(target.y) || !Double.isFinite(target.z)) return false;
        var box=player.getBoundingBox().move(target.subtract(player.position()));
        BlockPos pos=BlockPos.containing(target);
        if (box.minY<level.getMinBuildHeight() || box.maxY>level.getMaxBuildHeight()
                || !level.getWorldBorder().isWithinBounds(box)) return false;
        for (BlockPos cell : BlockPos.betweenClosed(BlockPos.containing(box.minX,box.minY,box.minZ),BlockPos.containing(box.maxX,box.maxY,box.maxZ)))
            if (!level.hasChunkAt(cell) || !level.getFluidState(cell).isEmpty()) return false;
        return player.position().distanceToSqr(target)>=4 && level.noCollision(player,box)
                && !level.getBlockState(pos.below()).is(net.minecraft.world.level.block.Blocks.MAGMA_BLOCK)
                && !level.getBlockState(pos).is(net.minecraft.world.level.block.Blocks.FIRE)
                && !level.getBlockState(pos).is(net.minecraft.world.level.block.Blocks.SOUL_FIRE);
    }
}
