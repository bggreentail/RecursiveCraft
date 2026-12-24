package dev.recursivecraft.runtime;

import dev.recursivecraft.content.MimeticToolData;
import dev.recursivecraft.content.MimeticToolItem;
import dev.recursivecraft.content.ModContent;
import dev.recursivecraft.network.MimeticChainPayloads;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.monster.Spider;
import net.minecraft.world.entity.monster.piglin.Piglin;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.CommonHooks;
import net.neoforged.neoforge.event.entity.player.CriticalHitEvent;
import net.neoforged.neoforge.event.entity.player.SweepAttackEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/** Server-owned, bounded homing attacks. A branch never becomes another player swing. */
@EventBusSubscriber(modid="recursivecraft")
public final class MimeticChainAttack {
    public static final int MAX_HITS = 12, LIFETIME = 60;
    private static final int SPREAD_TICKS = 3, HOVER_TICKS = 6;
    public static final double HOP_RANGE = 6, ROOT_RANGE = 12, SPEED = 1.5;
    public static final float REBRANCH_CHANCE = .33F;
    /** Pack adapters can protect neutral/friendly mod entities which also implement Enemy. */
    public static final TagKey<EntityType<?>> PROTECTED_TARGETS = TagKey.create(Registries.ENTITY_TYPE,
            ResourceLocation.fromNamespaceAndPath("recursivecraft", "mimetic_chain_protected_entities"));
    private static final int MAX_ACTIVE_PER_PLAYER = 32;
    private static final List<Chain> ACTIVE = new ArrayList<>(), PENDING = new ArrayList<>();
    private static final ThreadLocal<ArrayDeque<Frame>> FRAMES = ThreadLocal.withInitial(ArrayDeque::new);
    private static final ThreadLocal<Snapshot> SECONDARY = new ThreadLocal<>();
    private MimeticChainAttack() { }

    public static boolean isSecondary() { return SECONDARY.get() != null; }
    public static Float secondaryStrength(Player player) {
        Snapshot snapshot = SECONDARY.get();
        return snapshot != null && snapshot.player == player ? snapshot.strength : null;
    }
    public static void attackScope(Player player, Entity target, Runnable original) {
        if (player.level().isClientSide || isSecondary() || !player.getMainHandItem().is(ModContent.MIMETIC_TOOL.get())) {
            original.run(); return;
        }
        var frames = FRAMES.get(); Frame frame = new Frame(player, target); frames.push(frame);
        try {
            original.run();
            if (frame.chain != null) start(frame.chain);
        } finally {
            frames.pop(); if (frames.isEmpty()) FRAMES.remove();
        }
    }
    private static Frame frame(Player player) {
        var frames = FRAMES.get();
        Frame frame = frames.peek();
        if (frame == null) FRAMES.remove();
        return frame != null && frame.player == player ? frame : null;
    }
    public static void critical(Player player, CriticalHitEvent event) {
        Frame frame = frame(player);
        if (frame != null && frame.target == event.getTarget()) {
            frame.critical = event.isCriticalHit();
            frame.multiplier = frame.critical ? event.getDamageMultiplier() : 1;
        }
    }
    public static void sweepDecision(Player player, SweepAttackEvent event) {
        Frame frame = frame(player);
        if (frame != null && frame.target == event.getTarget()) frame.sweeping = event.isSweeping();
    }
    public static boolean primaryHit(Player player, Entity target, DamageSource source, float damage,
                                     java.util.function.BiFunction<DamageSource,Float,Boolean> original) {
        Frame frame = frame(player);
        Snapshot snapshot = frame == null || frame.target != target ? null : snapshot(frame);
        if (snapshot == null || !(target instanceof LivingEntity)) return original.apply(source, damage);
        boolean hit = original.apply(new AttackSource(source, snapshot, null), damage);
        // Apotheosis dodge/shield hooks may return false from hurt(): the melee attempt
        // still reached its target. Preserve that result and all damage events, but allow
        // the upgrade to launch against a hostile affix mob instead of disappearing.
        boolean hostileAffix = target instanceof LivingEntity living && affixMob(living)
                && mayHitIndirectly(player, living);
        if (ChainAttackTargetRules.launch(hit, hostileAffix))
            frame.chain = new Chain(snapshot, point(target), target.getUUID());
        return hit;
    }
    public static boolean sweepHit(Player player, LivingEntity target, DamageSource source, float damage,
                                   java.util.function.BiFunction<DamageSource,Float,Boolean> original) {
        Frame frame = frame(player);
        Chain chain = frame == null ? null : frame.chain;
        if (chain == null) return original.apply(source, damage);
        if (!mayHitIndirectly(player, target)) return false;
        boolean hit = original.apply(new AttackSource(source, chain.snapshot, null), damage);
        if (hit) chain.budget.markHit(target.getUUID());
        return hit;
    }
    /** Filter before vanilla sweep knockback and enchantment effects, not just before hurt(). */
    public static <T extends Entity> List<T> sweepTargets(Player player, List<T> targets) {
        Frame frame = frame(player);
        if (frame == null || frame.chain == null) return targets;
        return targets.stream().filter(target -> target instanceof LivingEntity living && mayHitIndirectly(player, living)).toList();
    }
    private static boolean mayHitIndirectly(Player player, LivingEntity target) {
        if (!(target instanceof Mob mob)) return false;
        boolean protectedTarget = target.getType().is(PROTECTED_TARGETS) || player.isAlliedTo(target)
                || target.isAlliedTo(player) || target instanceof TamableAnimal pet
                && player.getUUID().equals(pet.getOwnerUUID());
        boolean attackingOwner = mob.getTarget() == player
                || mob.getBrain().isMemoryValue(MemoryModuleType.ATTACK_TARGET, player)
                || target instanceof NeutralMob neutral && neutral.getRemainingPersistentAngerTime() > 0
                && neutral.isAngryAt(player);
        // Read native persistent markers rather than the translated name or rarity colour.
        // No Apotheosis class needs to load when the optional mod is absent.
        var affix = target.getPersistentData();
        boolean invader = affix.getBoolean("apoth.boss");
        boolean elite = affix.getBoolean("apoth.miniboss") || !affix.getString("apoth.miniboss").isEmpty();
        if (target instanceof NeutralMob neutral) {
            attackingOwner |= ChainAttackTargetRules.angryInvader(invader,
                    neutral.getRemainingPersistentAngerTime(), neutral.getPersistentAngerTarget() != null,
                    mob.getTarget() != null || mob.getBrain().hasMemoryValue(MemoryModuleType.ATTACK_TARGET));
        }
        boolean neutralKind = target instanceof NeutralMob || target instanceof Piglin
                || target instanceof Spider spider && spider.getLightLevelDependentMagicValue() >= .5F
                || target instanceof TamableAnimal;
        var disposition = ChainAttackTargetRules.disposition(target instanceof Enemy,
                (invader || elite) && target.getType().getCategory() == MobCategory.MONSTER, neutralKind);
        return ChainAttackTargetRules.mayHit(disposition, attackingOwner, protectedTarget);
    }
    private static boolean affixMob(LivingEntity target) {
        var tag = target.getPersistentData();
        return tag.getBoolean("apoth.boss") || tag.getBoolean("apoth.miniboss")
                || !tag.getString("apoth.miniboss").isEmpty();
    }
    private static Snapshot snapshot(Frame frame) {
        if (!(frame.player instanceof ServerPlayer player)) return null;
        ItemStack host = player.getMainHandItem();
        if (!host.is(ModContent.MIMETIC_TOOL.get())) return null;
        MimeticToolData data = MimeticToolData.load(host, player.registryAccess());
        if (!data.chainEnabled() || data.selected().isEmpty()) return null;
        float strength = player.getAttackStrengthScale(.5F);
        float base = (float) player.getAttributeValue(Attributes.ATTACK_DAMAGE);
        if (!Float.isFinite(base) || !Float.isFinite(frame.multiplier) || !Float.isFinite(strength)) return null;
        return new Snapshot(player, data.id, data.selected, data.selected().copy(), data.chainLevel(),
                base, strength, frame.multiplier, frame.critical, frame.sweeping,
                (float) player.getAttributeValue(Attributes.ATTACK_KNOCKBACK), player.isSprinting() && strength > .9F);
    }
    private static void start(Chain chain) {
        ServerPlayer player = chain.snapshot.player;
        ItemStack host = player.getMainHandItem();
        if (!host.is(ModContent.MIMETIC_TOOL.get())) return;
        var data = MimeticToolData.load(host, player.registryAccess());
        var used = data.tools.get(chain.snapshot.slot);
        if (!data.id.equals(chain.snapshot.host) || used.isEmpty() || used.getItem() != chain.snapshot.weapon.getItem()) return;
        // The primary hit has already charged durability/energy and may have changed components.
        chain.expected = used.copy();
        long count = ACTIVE.stream().filter(value -> value.snapshot.player == player).count()
                + PENDING.stream().filter(value -> value.snapshot.player == player).count();
        if (count >= MAX_ACTIVE_PER_PLAYER || currentTool(chain) == null) return;
        branch(chain, chain.origin, chain.snapshot.level == 1 ? 1 : 2);
        if (chain.rays.isEmpty()) return;
        PENDING.add(chain);
        player.serverLevel().playSound(null, chain.origin.x, chain.origin.y, chain.origin.z,
                SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, .25F, 1.3F);
    }
    @SubscribeEvent public static void tick(ServerTickEvent.Post event) {
        ACTIVE.addAll(PENDING); PENDING.clear();
        var iterator = ACTIVE.iterator();
        while (iterator.hasNext()) {
            Chain chain = iterator.next();
            if (!chain.snapshot.player.isAlive() || chain.snapshot.player.isRemoved()
                    || chain.snapshot.player.level() != chain.world || chain.snapshot.level < 4 && chain.world.getGameTime() >= chain.expires
                    || currentTool(chain) == null) { iterator.remove(); continue; }
            List<Ray> rays = List.copyOf(chain.rays); chain.rays.clear();
            // Defer excess work; this is a tick budget, not a pursuit limit.
            for (int i=0;i<rays.size();i++) {
                Ray ray=rays.get(i);
                if(i<64) advance(chain,ray); else chain.rays.add(ray);
                if(ray.target!=null && !chain.rays.contains(ray) && !ray.finished) chain.budget.release(ray.target);
            }
            if (chain.rays.isEmpty()) iterator.remove();
        }
    }
    @SubscribeEvent public static void stopped(ServerStoppedEvent event) {
        ACTIVE.clear(); PENDING.clear(); FRAMES.remove(); SECONDARY.remove();
    }
    private static Tool currentTool(Chain chain) {
        ServerPlayer player = chain.snapshot.player;
        ItemStack host = player.getMainHandItem();
        if (!host.is(ModContent.MIMETIC_TOOL.get())) return null;
        MimeticToolData data = MimeticToolData.load(host, player.registryAccess());
        if (!data.id.equals(chain.snapshot.host) || !data.chainEnabled()) return null;
        ItemStack tool = data.tools.get(chain.snapshot.slot);
        if (!sameTool(tool, chain.expected) || !MimeticToolSafety.safe(data, tool, MimeticToolSafety.attackCost(tool))) return null;
        return new Tool(host, data, tool);
    }
    private static boolean sameTool(ItemStack left, ItemStack right) {
        ItemStack a = left.copy(), b = right.copy();
        a.remove(DataComponents.DAMAGE); b.remove(DataComponents.DAMAGE);
        return !a.isEmpty() && ItemStack.isSameItemSameComponents(a, b);
    }
    private static boolean valid(Chain chain, LivingEntity target, Vec3 from) {
        ServerPlayer player = chain.snapshot.player;
        if (!target.isAlive() || target.isRemoved() || target.isSpectator() || !target.isAttackable()
                || !mayHitIndirectly(player, target)
                || chain.snapshot.level < 4 && point(target).distanceToSqr(chain.origin) > ROOT_RANGE * ROOT_RANGE
                || point(target).distanceToSqr(from) > HOP_RANGE * HOP_RANGE) return false;
        return true;
    }
    private static List<LivingEntity> nearest(Chain chain, Vec3 from) {
        return chain.world.getEntitiesOfClass(LivingEntity.class,
                AABB.ofSize(from, HOP_RANGE * 2, HOP_RANGE * 2, HOP_RANGE * 2),
                entity -> valid(chain, entity, from) && chain.budget.available(entity.getUUID())
                        && chain.world.clip(new ClipContext(from, point(entity), ClipContext.Block.COLLIDER,
                                ClipContext.Fluid.NONE, chain.snapshot.player)).getType() == HitResult.Type.MISS).stream()
                .sorted(Comparator.comparingInt((LivingEntity entity)->chain.budget.priority(entity.getUUID()))
                        .thenComparingDouble(entity -> point(entity).distanceToSqr(from))
                        .thenComparingInt(Entity::getId)).toList();
    }
    private static void branch(Chain chain, Vec3 from, int count) {
        Vec3 look = chain.snapshot.player.getLookAngle().multiply(1, 0, 1).normalize();
        if (look.lengthSqr() < .01) look = new Vec3(0, 0, 1);
        Vec3 side = new Vec3(-look.z, 0, look.x);
        for (int i=0; i<count; i++) {
            if (!chain.budget.launch()) break;
            int turn = i % 2 == 0 ? 1 : -1;
            Vec3 perch = from.add(side.scale(turn * 1.1)).add(look.scale(.3)).add(0, .75, 0);
            chain.rays.add(new Ray(from, perch, turn));
        }
    }
    private static void advance(Chain chain, Ray ray) {
        if (ray.target == null) { hover(chain, ray); return; }
        Entity entity = chain.world.getEntity(ray.target);
        LivingEntity target = entity instanceof LivingEntity living && valid(chain, living, ray.launch) ? living : null;
        if (target == null) {
            var targets = nearest(chain, ray.position);
            if (targets.isEmpty()) return;
            target = targets.getFirst();
            if (!chain.budget.retarget(ray.target, target.getUUID())) return;
            ray.target = target.getUUID();
            ray.launch = ray.position;
        }
        Vec3 goal = point(target), from = ray.position;
        Vec3 delta = goal.subtract(from);
        boolean arrives = ray.flightTicks++ >= 1 && delta.lengthSqr() <= SPEED * SPEED;
        Vec3 direction = delta.normalize();
        double bend = Math.max(0, 1 - ray.flightTicks / 4.0) * .6;
        Vec3 curved = direction.add(-direction.z * ray.turn * bend, bend * .2, direction.x * ray.turn * bend)
                .normalize().scale(SPEED);
        ray.velocity = ray.velocity.scale(.25).add(curved.scale(.75));
        Vec3 next = arrives ? goal : from.add(ray.velocity);
        HitResult block = chain.world.clip(new ClipContext(from, next, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, chain.snapshot.player));
        if (block.getType() != HitResult.Type.MISS) { trace(chain.world, from, block.getLocation(), false); return; }
        if (!arrives) { trace(chain.world, from, next, false); ray.position = next; chain.rays.add(ray); return; }
        chain.budget.markHit(target.getUUID());
        ray.finished=true;
        boolean hit = hit(chain, target, ray.launch);
        trace(chain.world, from, goal, hit);
        chain.world.playSound(null, goal.x, goal.y, goal.z,
                !hit ? SoundEvents.PLAYER_ATTACK_NODAMAGE : chain.snapshot.critical ? SoundEvents.PLAYER_ATTACK_CRIT
                        : chain.snapshot.sweeping ? SoundEvents.PLAYER_ATTACK_SWEEP
                        : chain.snapshot.strength > .9F ? SoundEvents.PLAYER_ATTACK_STRONG : SoundEvents.PLAYER_ATTACK_WEAK,
                SoundSource.PLAYERS, hit ? .65F : .4F, 1.1F);
        if (hit && chain.snapshot.sweeping) {
            chain.world.sendParticles(ParticleTypes.SWEEP_ATTACK, goal.x, goal.y, goal.z, 1, 0, 0, 0, 0);
            if (chain.snapshot.critical) chain.world.playSound(null, goal.x, goal.y, goal.z,
                    SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.PLAYERS, .5F, 1.1F);
        }
        if (hit && chain.snapshot.level >= 3 && chain.world.random.nextFloat() < REBRANCH_CHANCE)
            branch(chain, goal, 2);
    }
    private static void hover(Chain chain, Ray ray) {
        Vec3 from = ray.position, next;
        if (ray.age < SPREAD_TICKS) {
            double t = (ray.age + 1.0) / SPREAD_TICKS;
            Vec3 control = ray.launch.add(0, 1.3, 0);
            next = ray.launch.scale((1-t)*(1-t)).add(control.scale(2*(1-t)*t)).add(ray.perch.scale(t*t));
        } else {
            double angle = (ray.age - SPREAD_TICKS + 1) * .75 * ray.turn;
            next = ray.perch.add(Math.sin(angle)*.1, Math.sin(angle*.7)*.06, Math.cos(angle)*.1);
        }
        HitResult block = chain.world.clip(new ClipContext(from, next, ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, chain.snapshot.player));
        if (block.getType() != HitResult.Type.MISS) { trace(chain.world, from, block.getLocation(), false); return; }
        trace(chain.world, from, next, false);
        ray.position = next;
        if (++ray.age >= HOVER_TICKS) {
            List<LivingEntity> targets = nearest(chain, next);
            if (targets.isEmpty()) return;
            LivingEntity target = targets.getFirst();
            if (!chain.budget.claim(target.getUUID())) return;
            ray.target = target.getUUID(); ray.launch = next;
            ray.velocity = point(target).subtract(next).normalize().scale(SPEED * .4);
        }
        chain.rays.add(ray);
    }
    private static boolean hit(Chain chain, LivingEntity target, Vec3 from) {
        Tool tool = currentTool(chain); if (tool == null) return false;
        Snapshot snapshot = chain.snapshot;
        return withSecondary(snapshot, () -> {
            boolean hit = MimeticToolItem.invokeAdditional(snapshot.player, tool.host, tool.data, snapshot.slot, active -> {
                if (!CommonHooks.onPlayerAttackTarget(snapshot.player, target) || target.skipAttackInteraction(snapshot.player)
                        || !mayHitIndirectly(snapshot.player, target)) return false;
                DamageSource source = new AttackSource(snapshot.player.damageSources().playerAttack(snapshot.player), snapshot, from);
                float scaled = ChainAttackDamage.chargedBase(snapshot.base, snapshot.strength);
                float enchantedBase = EnchantmentHelper.modifyDamage(chain.world, snapshot.weapon, target, source, snapshot.base);
                float enchantment = (enchantedBase - snapshot.base) * snapshot.strength;
                float damage = ChainAttackDamage.total(snapshot.base, snapshot.strength, snapshot.multiplier,
                        snapshot.weapon.getItem().getAttackDamageBonus(target, scaled, source), enchantedBase);
                if (!Float.isFinite(damage) || damage <= 0) return false;
                float health = target.getHealth();
                Vec3 previousMotion = target.getDeltaMovement();
                if (!target.hurt(source, damage)) return false;
                float knockback = EnchantmentHelper.modifyKnockback(chain.world, snapshot.weapon, target, source, snapshot.knockback)
                        + (snapshot.sprinting ? 1 : 0);
                if (knockback > 0) target.knockback(knockback * .5, from.x - target.getX(), from.z - target.getZ());
                if (target instanceof ServerPlayer other && target.hurtMarked) {
                    other.connection.send(new ClientboundSetEntityMotionPacket(target));
                    target.hurtMarked = false;
                    target.setDeltaMovement(previousMotion);
                }
                snapshot.player.setLastHurtMob(target);
                boolean post = active.hurtEnemy(target, snapshot.player);
                // Bind post-attack enchantment item effects to the real stored stack, so any
                // durability/energy consumption uses the same protection and write-back path.
                EnchantmentHelper.doPostAttackEffectsWithItemSource(chain.world, target, source, active);
                if (post && !active.isEmpty()) active.postHurtEnemy(target, snapshot.player);
                if (snapshot.critical) snapshot.player.crit(target);
                if (enchantment > 0) snapshot.player.magicCrit(target);
                float dealt = health - target.getHealth();
                if (dealt > 0) snapshot.player.awardStat(net.minecraft.stats.Stats.DAMAGE_DEALT, Math.round(dealt * 10));
                if (dealt > 2) chain.world.sendParticles(ParticleTypes.DAMAGE_INDICATOR,
                        target.getX(), target.getY(.5), target.getZ(), Math.clamp((int)(dealt * .5F), 1, 32), .1, 0, .1, .2);
                snapshot.player.causeFoodExhaustion(.1F);
                return true;
            });
            chain.expected = tool.data.tools.get(snapshot.slot).copy();
            return hit;
        });
    }
    private static <T> T withSecondary(Snapshot snapshot, Supplier<T> action) {
        Snapshot previous = SECONDARY.get(); SECONDARY.set(snapshot);
        try { return action.get(); }
        finally { if (previous == null) SECONDARY.remove(); else SECONDARY.set(previous); }
    }
    private static Vec3 point(Entity entity) { return entity.position().add(0, entity.getBbHeight() * .5, 0); }
    private static void trace(ServerLevel world, Vec3 from, Vec3 to, boolean impact) {
        PacketDistributor.sendToPlayersNear(world, null, to.x, to.y, to.z, 48, new MimeticChainPayloads.Trace(from, to, impact));
    }
    /** Preserve player melee attribution and every normal tag except the cooldown gate. */
    private static final class AttackSource extends DamageSource {
        private final ItemStack weapon;
        AttackSource(DamageSource source, Snapshot snapshot, Vec3 position) {
            super(source.typeHolder(), snapshot.player, snapshot.player, position); weapon = snapshot.weapon;
        }
        @Override public boolean is(TagKey<DamageType> tag) { return tag.equals(DamageTypeTags.BYPASSES_COOLDOWN) || super.is(tag); }
        @Override public ItemStack getWeaponItem() { return weapon; }
    }
    private static final class Frame {
        final Player player; final Entity target;
        boolean critical, sweeping; float multiplier = 1; Chain chain;
        Frame(Player player, Entity target) { this.player = player; this.target = target; }
    }
    private record Snapshot(ServerPlayer player, UUID host, int slot, ItemStack weapon,
                            int level, float base, float strength, float multiplier, boolean critical, boolean sweeping,
                            float knockback, boolean sprinting) { }
    private record Tool(ItemStack host, MimeticToolData data, ItemStack tool) { }
    private static final class Chain {
        final Snapshot snapshot; final ServerLevel world; final Vec3 origin; final long expires;
        final ChainAttackBudget<UUID> budget; final List<Ray> rays = new ArrayList<>(); ItemStack expected;
        Chain(Snapshot snapshot, Vec3 origin, UUID root) {
            this.snapshot = snapshot; world = snapshot.player.serverLevel(); this.origin = origin;
            expires = world.getGameTime() + LIFETIME; expected = snapshot.weapon.copy();
            budget = new ChainAttackBudget<>(root, snapshot.level >= 4 ? -1 : MAX_HITS, true);
        }
    }
    private static final class Ray {
        UUID target; Vec3 launch, position, velocity;
        final Vec3 perch; final int turn; int age, flightTicks; boolean finished;
        Ray(Vec3 launch, Vec3 perch, int turn) {
            this.launch = launch; position = launch; velocity = Vec3.ZERO; this.perch = perch; this.turn = turn;
        }
    }
}
