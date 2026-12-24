package dev.recursivecraft.content;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerEntity;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;

/**
 * 加速状态**只读**的显示载体：一个挂在被加速方块上的无形实体，把「倍率 / 剩余秒数」同步给客户端，
 * 由 {@code AccelerationLabelRenderer} 画在方块六个面上。
 *
 * <p>它<b>不驱动任何 tick</b> —— 机器推进仍然由 {@code ExperienceAccelerationService} 按原来的
 * 预算 / 轮转 / 计费口径跑，这里只换掉「怎么显示」这一层（原来是在机器上方挂一个原版盔甲架名牌）。
 *
 * <p>为什么用实体渲染器而不是世界渲染阶段：本模组常跑在带光影的整合包里，客户端世界渲染阶段的
 * 事件与矩阵会被替换掉（见 {@code WorldFeatureOverlay} 的注释），实体渲染走的是原版
 * {@code EntityRenderDispatcher}，光影包一律接得上。
 *
 * <p>不入存档（{@link #shouldBeSaved()} 为 {@code false}）：加速状态本身就是内存里的，
 * 重新上线时由 {@code AccelerationMarker} 按当前加速重新挂。
 */
public class AccelerationLabelEntity extends Entity {
    private static final EntityDataAccessor<Integer> FACTOR =
            SynchedEntityData.defineId(AccelerationLabelEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> SECONDS =
            SynchedEntityData.defineId(AccelerationLabelEntity.class, EntityDataSerializers.INT);

    /** 贴哪一格（大型机器取玩家点的那一格，与原来的名牌位置同源）。 */
    private BlockPos anchor;

    public AccelerationLabelEntity(EntityType<? extends AccelerationLabelEntity> type, Level level) {
        super(type, level);
        this.noPhysics = true;
        this.setNoGravity(true);
        this.setInvisible(true);
        this.setInvulnerable(true);
    }

    public AccelerationLabelEntity(Level level, BlockPos anchor) {
        this(ModContent.ACCELERATION_LABEL.get(), level);
        setAnchor(anchor);
    }

    /** 锚点没变就不碰坐标：{@code setPos} 每次调用都会把实体标记成待同步。 */
    public void setAnchor(BlockPos pos) {
        if (anchor != null && anchor.equals(pos)) return;
        anchor = pos.immutable();
        setPos(anchor.getX() + .5, anchor.getY() + .5, anchor.getZ() + .5);
    }

    public BlockPos anchor() {
        return anchor != null ? anchor : blockPosition();
    }

    @Override
    public void tick() {
        super.tick();
        // 显示载体没有自己的寿命：活着与否由 AccelerationMarker 每 5 tick 的 retain 说了算。
        if (!level().isClientSide() && anchor == null) discard();
    }

    @Override
    public boolean shouldBeSaved() {
        return false;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(FACTOR, 1);
        builder.define(SECONDS, 0);
    }

    public int getFactor() {
        return entityData.get(FACTOR);
    }

    public void setFactor(int factor) {
        entityData.set(FACTOR, factor);
    }

    public int getSeconds() {
        return entityData.get(SECONDS);
    }

    public void setSeconds(int seconds) {
        entityData.set(SECONDS, Math.max(-1, seconds));
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
    }

    @Override
    public Packet<ClientGamePacketListener> getAddEntityPacket(ServerEntity serverEntity) {
        return new ClientboundAddEntityPacket(this, serverEntity);
    }
}
