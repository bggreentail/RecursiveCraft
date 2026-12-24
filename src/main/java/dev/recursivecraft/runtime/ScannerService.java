package dev.recursivecraft.runtime;

import dev.recursivecraft.content.ModContent;
import dev.recursivecraft.data.EntityScanSavedData;
import dev.recursivecraft.network.ScannerViewPayload;
import java.util.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

@EventBusSubscriber(modid="recursivecraft")
public final class ScannerService {
    public static final int RANGE = 16;
    private static final Map<ServerPlayer, Session> SESSIONS = new WeakHashMap<>();
    private static final class Session {
        final ArrayDeque<UUID> queue = new ArrayDeque<>();
        final Map<UUID,String> queuedNames = new HashMap<>();
        final ResourceLocation dimension;
        int total, done, failed;
        long lastStart = -100;
        final Map<UUID,Boolean> known = new HashMap<>();
        List<LivingEntity> visible = List.of();
        int cursor;
        boolean authorized;
        long bindingChecked = Long.MIN_VALUE;
        Session(ServerPlayer p) { dimension=p.level().dimension().location(); }
    }
    public static boolean holding(Player p) {
        return p.getMainHandItem().is(ModContent.ENTITY_SCANNER.get())
                || p.getOffhandItem().is(ModContent.ENTITY_SCANNER.get());
    }
    public static boolean eligible(Player p, LivingEntity e) {
        return !(e instanceof Player) && !(e instanceof ArmorStand) && e.isAlive()
                && !e.isRemoved() && p.distanceToSqr(e)<=RANGE*RANGE && p.hasLineOfSight(e);
    }
    private static List<LivingEntity> nearby(ServerPlayer p) {
        return p.level().getEntitiesOfClass(LivingEntity.class,p.getBoundingBox().inflate(RANGE), e->eligible(p,e));
    }
    public static void start(ServerPlayer p) {
        if (!holding(p) || !LinkedToolAccess.require(p,p.getMainHandItem().is(ModContent.ENTITY_SCANNER.get())
                ? p.getMainHandItem() : p.getOffhandItem())) return;
        Session s=SESSIONS.computeIfAbsent(p,Session::new);
        if (!s.dimension.equals(p.level().dimension().location())) {
            s=new Session(p); SESSIONS.put(p,s);
        }
        long tick=p.level().getGameTime();
        if (!s.queue.isEmpty() || tick-s.lastStart<20) return;
        s.authorized=true; s.bindingChecked=tick;
        s.lastStart=tick; s.done=0; s.failed=0;
        refresh(p,s);
        s.queuedNames.clear();
        for (var e:s.visible) {
            s.queue.add(e.getUUID());
            s.queuedNames.put(e.getUUID(),e.hasCustomName()?e.getName().getString():e.getType().getDescriptionId());
        }
        s.total=s.queue.size();
        p.displayClientMessage(Component.translatable("message.recursivecraft.scanner.begin",s.total),true);
        send(p,s);
    }
    @SubscribeEvent public static void tick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer p)) return;
        if (!holding(p) || !p.isAlive()) { SESSIONS.remove(p); return; }
        Session s=SESSIONS.computeIfAbsent(p,Session::new);
        if (!s.dimension.equals(p.level().dimension().location())) { SESSIONS.remove(p); return; }
        long now=p.level().getGameTime();
        if (s.bindingChecked == Long.MIN_VALUE || now-s.bindingChecked >= 10) {
            s.bindingChecked=now;
            s.authorized=LinkedToolAccess.resolve(p,p.getMainHandItem().is(ModContent.ENTITY_SCANNER.get())
                    ? p.getMainHandItem() : p.getOffhandItem()).isPresent();
            if (!s.authorized) { s.queue.clear(); s.queuedNames.clear(); s.visible=List.of(); s.known.clear(); send(p,s); }
        }
        if (!s.authorized) return;
        if (p.tickCount%10==0) refresh(p,s);
        // Variant NBT checks are amortized, rather than serializing hundreds of entities at once.
        var library=EntityScanSavedData.get(p.getServer());
        for (int i=0;i<Math.min(8,s.visible.size());i++) {
            var target=s.visible.get(s.cursor%s.visible.size());
            s.cursor=(s.cursor+1)%s.visible.size();
            try { s.known.put(target.getUUID(),library.hasCaptured(target)); }
            catch (RuntimeException ignored) { s.known.remove(target.getUUID()); }
        }
        // At most one loot-sampling operation per player per tick; repeated variants are free.
        if (!s.queue.isEmpty()) {
            UUID target=s.queue.removeFirst();
            var e=p.serverLevel().getEntity(target);
            int failuresBefore=s.failed;
            String resultName=s.queuedNames.getOrDefault(target,"未知对象");
            s.queuedNames.remove(target);
            try {
                if (e instanceof LivingEntity living && eligible(p,living)) {
                    if (!library.hasCaptured(living)) library.capture(p,living);
                    s.known.put(living.getUUID(),true);
                } else s.failed++;
            } catch (RuntimeException ex) { s.failed++; }
            s.done++;
            PacketDistributor.sendToPlayer(p,new dev.recursivecraft.network.ScannerResultPayload(
                    p.level().dimension().location(),resultName.substring(0,Math.min(256,resultName.length())),s.failed==failuresBefore));
            if (s.queue.isEmpty()) p.displayClientMessage(Component.translatable(
                    "message.recursivecraft.scanner.complete",s.done-s.failed,s.failed),true);
        }
        if (p.tickCount%10==0) send(p,s);
    }
    private static void refresh(ServerPlayer p,Session s) {
        s.visible=nearby(p);
        s.visible.sort(Comparator.comparingDouble(p::distanceToSqr));
        Set<UUID> current=new HashSet<>();
        for (var e:s.visible) current.add(e.getUUID());
        s.known.keySet().retainAll(current);
    }
    private static void send(ServerPlayer p,Session s) {
        var targets=new ArrayList<ScannerViewPayload.Target>();
        for (var e:s.visible) {
            if (targets.size()==256) break;
            Boolean known=s.known.get(e.getUUID());
            if (known!=null) targets.add(new ScannerViewPayload.Target(e.getId(),e.getUUID(),known));
        }
        PacketDistributor.sendToPlayer(p,new ScannerViewPayload(p.level().dimension().location(),
                targets,s.done,s.total,s.failed,!s.queue.isEmpty()));
    }
}
