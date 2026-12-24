package dev.recursivecraft.runtime;

import appeng.api.networking.IGrid;
import appeng.api.stacks.AEItemKey;
import dev.recursivecraft.data.CraftlineSavedData;
import dev.recursivecraft.data.MachineBinding;
import dev.recursivecraft.integration.ae2.AeNetworkLink;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import dev.recursivecraft.minecraft.UnifiedRecipeIndex;
import dev.recursivecraft.network.CraftlinePayloads;
import dev.recursivecraft.planner.RecipeSpec;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.fml.ModList;

/** Server-authoritative AE inventory side panel for every opened block container. */
public final class MachineInferenceService {
    private static final Map<AbstractContainerMenu, Map<String,AEItemKey>> EXACT_KEYS = new java.util.WeakHashMap<>();
    private static final Map<UUID, Map<CraftResource, Integer>> RELATED_CACHE = new ConcurrentHashMap<>();
    private static final Map<GlobalPos, History> HISTORY = new ConcurrentHashMap<>();

    private MachineInferenceService() {
    }

    public static void sendState(ServerPlayer player, BlockPos position, int focusSlot) {
        Context context = resolve(player, position);
        if (context == null) {
            send(player, new CraftlinePayloads.MachineInferenceState(
                    position.asLong(), "", false, "error.recursivecraft.inference_unavailable",
                    focusSlot, true, List.of(), List.of()));
            return;
        }

        Map<CraftResource, Long> stock = AeStorageAccess.snapshotResources(context.grid());
        History history = HISTORY.computeIfAbsent(context.anchor(), ignored -> new History());
        history.observe(stock);
        Map<CraftResource, Integer> related = relatedResources(player, context.binding());
        AbstractContainerMenu menu = player.containerMenu;

        Map<CraftResource, Boolean> acceptance = new HashMap<>();
        boolean anyAccepted = false;
        for (CraftResource resource : stock.keySet()) {
            boolean accepted = accepts(context, menu, focusSlot, resource);
            acceptance.put(resource, accepted);
            anyAccepted |= accepted;
        }
        boolean unrestricted = !anyAccepted && related.isEmpty();

        List<CraftResource> ordered = stock.keySet().stream()
                .filter(resource -> stock.getOrDefault(resource, 0L) > 0)
                .sorted(Comparator
                        .comparing((CraftResource value) -> acceptance.getOrDefault(value, false)).reversed()
                        .thenComparing(Comparator.comparingInt(
                                (CraftResource value) -> related.getOrDefault(value, 0)).reversed())
                        .thenComparing(Comparator.comparingLong(
                                (CraftResource value) -> history.acquired(value)).reversed())
                        .thenComparing(Comparator.comparingLong(
                                (CraftResource value) -> history.crafted(value)).reversed())
                        .thenComparing(Comparator.comparingLong(
                                (CraftResource value) -> stock.getOrDefault(value, 0L)).reversed())
                        .thenComparing(CraftResource::wire))
                .limit(4_096).toList();

        List<CraftlinePayloads.InferenceItem> resources = new ArrayList<>();
        Map<String,AEItemKey> exactKeys = new HashMap<>();
        String generation = UUID.randomUUID().toString();
        int rowId=0;
        for (var entry : AeStorageAccess.snapshotItemKeys(context.grid()).entrySet()) {
            ItemStack stack=entry.getKey().toStack();
            CraftResource resource=CraftResource.item(stack);
            String token="item|"+entry.getKey().getId()+"|"+generation+"_"+(rowId++);
            boolean accepted=acceptsStack(player,menu,focusSlot,stack);
            exactKeys.put(token,entry.getKey());
            resources.add(new CraftlinePayloads.InferenceItem(token,stack,stack.getHoverName().getString(),
                    0xFFFFFFFF,entry.getValue(),accepted,related.getOrDefault(resource,0)));
        }
        resources.sort(Comparator.comparing(CraftlinePayloads.InferenceItem::accepted).reversed()
                .thenComparing(Comparator.comparingInt(CraftlinePayloads.InferenceItem::relevance).reversed())
                .thenComparing(Comparator.comparingLong((CraftlinePayloads.InferenceItem value) ->
                        history.acquired(CraftResource.item(value.stack()))).reversed())
                .thenComparing(Comparator.comparingLong((CraftlinePayloads.InferenceItem value) ->
                        history.crafted(CraftResource.item(value.stack()))).reversed())
                .thenComparing(Comparator.comparingLong(CraftlinePayloads.InferenceItem::amount).reversed()));
        unrestricted = resources.stream().noneMatch(CraftlinePayloads.InferenceItem::accepted) && related.isEmpty();
        for (CraftResource resource : ordered) {
            if(resource.kind()==CraftResource.Kind.ITEM)continue;
            var value=view(resource,stock.getOrDefault(resource,0L),false,related.getOrDefault(resource,0));
            if(value!=null)resources.add(value);
        }
        resources=new ArrayList<>(resources.stream().limit(4096).toList());
        java.util.Set<String> published=resources.stream().map(CraftlinePayloads.InferenceItem::resource)
                .collect(java.util.stream.Collectors.toSet());
        exactKeys.keySet().retainAll(published);
        EXACT_KEYS.put(menu,Map.copyOf(exactKeys));

        Map<CraftResource, Long> machineSnapshot = ModList.get().isLoaded("mekanism")
                ? MekanismMachineAccess.snapshotResources(context.level(), position) : Map.of();
        List<CraftlinePayloads.InferenceItem> machineResources =
                machineSnapshot.entrySet().stream()
                        .sorted(Map.Entry.comparingByKey())
                        .map(entry -> view(entry.getKey(), entry.getValue(), true, 0))
                        .filter(value -> value != null).toList();

        send(player, new CraftlinePayloads.MachineInferenceState(
                position.asLong(), context.level().getBlockState(position).getBlock().getName().getString(),
                true, "", focusSlot, unrestricted, resources, machineResources));
    }

    public static void transfer(
            ServerPlayer player, BlockPos position, String action, String token,
            int containerId, int menuSlot, int focusSlot, long requestedAmount, ItemStack expectedStack) {
        Context context = resolve(player, position);
        AbstractContainerMenu menu = player.containerMenu;
        if (context == null || requestedAmount <= 0 || menu.containerId != containerId) {
            sendState(player, position, focusSlot);
            return;
        }

        AEItemKey key=EXACT_KEYS.getOrDefault(menu,Map.of()).get(token);
        switch (action) {
            case "network_to_carried" -> networkToCarried(player,context,menu,key,Math.min(64,requestedAmount));
            case "carried_to_network" -> carriedToNetwork(player,context,menu,Math.min(64,requestedAmount));
            case "network_to_player" -> networkToPlayer(player,context,key,Math.min(64,requestedAmount));
            case "network_to_focus_or_player" -> networkToFocusOrPlayer(player,context,menu,focusSlot,key,Math.min(64,requestedAmount));
            case "menu_to_network" -> menuToNetwork(player,context,menu,menuSlot,expectedStack,Math.min(64,requestedAmount),false);
            case "player_to_machine_or_network" -> playerToMachineOrNetwork(player,context,menu,menuSlot,focusSlot,expectedStack,Math.min(64,requestedAmount));
            default -> { }
        }
        menu.broadcastChanges();
        menu.sendAllDataToRemote();
        sendState(player, position, focusSlot);
    }

    public static void markCrafted(GlobalPos anchor, CraftResource resource) {
        HISTORY.computeIfAbsent(anchor, ignored -> new History()).markCrafted(resource);
    }

    private static void networkToCarried(
            ServerPlayer player, Context context, AbstractContainerMenu menu,
            AEItemKey key, long amount) {
        if (key == null) return;
        ItemStack template = key.toStack();
        ItemStack carried = menu.getCarried();
        if (!carried.isEmpty() && !ItemStack.isSameItemSameComponents(carried, template)) return;
        int room = carried.isEmpty() ? template.getMaxStackSize()
                : Math.max(0, carried.getMaxStackSize() - carried.getCount());
        if (room <= 0) return;
        long available = AeStorageAccess.extract(context.grid(), key,
                Math.min(amount, room), true, player);
        if (available <= 0) return;
        long extracted = AeStorageAccess.extract(context.grid(), key, available, false, player);
        if (extracted > 0) {
            if (carried.isEmpty()) menu.setCarried(template.copyWithCount((int) extracted));
            else { carried.grow((int) extracted); menu.setCarried(carried); }
        }
    }

    private static void carriedToNetwork(
            ServerPlayer player, Context context, AbstractContainerMenu menu, long amount) {
        ItemStack carried = menu.getCarried();
        if (carried.isEmpty()) return;
        int moving = (int) Math.min(amount, carried.getCount());
        AEItemKey key = AEItemKey.of(carried);
        long accepted = AeStorageAccess.insert(context.grid(), key, moving, true, player);
        if (accepted <= 0) return;
        long inserted = AeStorageAccess.insert(context.grid(), key, accepted, false, player);
        if (inserted > 0) {
            carried.shrink((int) inserted);
            menu.setCarried(carried.isEmpty() ? ItemStack.EMPTY : carried);
            HISTORY.computeIfAbsent(context.anchor(), ignored -> new History())
                    .markAcquired(CraftResource.item(key.getReadOnlyStack()));
        }
    }

    private static void networkToPlayer(
            ServerPlayer player, Context context, AEItemKey key, long amount) {
        if (key == null) return;
        ItemStack template = key.toStack();
        long available = AeStorageAccess.extract(context.grid(), key,
                Math.min(amount, template.getMaxStackSize()), true, player);
        if (available <= 0) return;
        long extractedAmount = AeStorageAccess.extract(context.grid(), key, available, false, player);
        ItemStack remainder = template.copyWithCount((int) extractedAmount);
        player.getInventory().add(remainder);
        if (!remainder.isEmpty()) {
            returnRemainder(player,context,key,remainder);
        }
    }

    private static void networkToFocusOrPlayer(
            ServerPlayer player, Context context, AbstractContainerMenu menu, int focusSlot,
            AEItemKey key, long amount) {
        if (key == null) return;
        if (focusSlot < 0 || focusSlot >= menu.slots.size()) {
            networkToPlayer(player, context, key, amount);
            return;
        }

        ItemStack template=key.toStack();
        var targets=InferenceSlotTransfer.targets(menu,focusSlot,template);
        int capacity=InferenceSlotTransfer.room(targets,template,(int)Math.min(amount,template.getMaxStackSize()));
        if(capacity<=0)return;
        long wanted=capacity;
        long available = AeStorageAccess.extract(context.grid(), key, wanted, true, player);
        if (available <= 0) return;
        long extracted = AeStorageAccess.extract(context.grid(), key, available, false, player);
        if (extracted <= 0) return;

        ItemStack leftover = InferenceSlotTransfer.insert(targets,template.copyWithCount((int) extracted));
        if (!leftover.isEmpty()) {
            returnRemainder(player,context,key,leftover);
        }
    }

    private static void menuToNetwork(
            ServerPlayer player, Context context, AbstractContainerMenu menu,
            int menuSlot, ItemStack expected, long amount, boolean playerOnly) {
        if (menuSlot < 0 || menuSlot >= menu.slots.size()) return;
        Slot slot = menu.slots.get(menuSlot);
        ItemStack visible = slot.getItem();
        if ((playerOnly && slot.container != player.getInventory()) || visible.isEmpty()
                || !slot.mayPickup(player) || expected == null || expected.isEmpty()
                || !ItemStack.isSameItemSameComponents(visible,expected)) return;
        int moving = (int) Math.min(amount, visible.getCount());
        AEItemKey key = AEItemKey.of(visible);
        long accepted = AeStorageAccess.insert(context.grid(), key, moving, true, player);
        if (accepted <= 0) return;
        ItemStack extracted = slot.safeTake((int) accepted, (int) accepted, player);
        if (extracted.isEmpty()) return;
        AEItemKey exactKey = AEItemKey.of(extracted);
        long inserted = AeStorageAccess.insert(context.grid(), exactKey, extracted.getCount(), false, player);
        if (inserted < extracted.getCount()) {
            ItemStack remainder = extracted.copyWithCount((int) (extracted.getCount() - inserted));
            ItemStack leftover = slot.safeInsert(remainder);
            if (!leftover.isEmpty()) player.getInventory().placeItemBackInInventory(leftover);
        }
        if (inserted > 0) HISTORY.computeIfAbsent(context.anchor(), ignored -> new History())
                .markAcquired(CraftResource.item(visible));
    }

    private static void playerToMachineOrNetwork(ServerPlayer player,Context context,AbstractContainerMenu menu,
            int menuSlot,int focusSlot,ItemStack expected,long amount) {
        if(menuSlot<0 || menuSlot>=menu.slots.size() || focusSlot<0 || focusSlot>=menu.slots.size())return;
        Slot source=menu.slots.get(menuSlot);
        if(source.container!=player.getInventory() || !source.mayPickup(player)
                || expected==null || expected.isEmpty() || !ItemStack.isSameItemSameComponents(source.getItem(),expected))return;
        var targets=InferenceSlotTransfer.targets(menu,focusSlot,source.getItem());
        int count=InferenceSlotTransfer.room(targets,source.getItem(),(int)Math.min(amount,source.getItem().getCount()));
        if(count<=0)return;
        ItemStack taken=source.safeTake(count,count,player);
        ItemStack remainder=source.safeInsert(InferenceSlotTransfer.insert(targets,taken));
        if(!remainder.isEmpty())player.getInventory().placeItemBackInInventory(remainder);
    }

    private static void returnRemainder(ServerPlayer player,Context context,AEItemKey key,ItemStack remainder) {
        long returned=AeStorageAccess.insert(context.grid(),key,remainder.getCount(),false,player);
        remainder.shrink((int)returned);
        if(!remainder.isEmpty())player.getInventory().placeItemBackInInventory(remainder);
    }
    private static int slotCapacity(ServerPlayer player,Slot slot,ItemStack stack) {
        return InferenceSlotTransfer.capacity(slot,stack);
    }

    private static boolean acceptsStack(ServerPlayer player,AbstractContainerMenu menu,int focus,ItemStack stack) {
        if(focus>=0 && focus<menu.slots.size())return !InferenceSlotTransfer.targets(menu,focus,stack).isEmpty();
        return menu.slots.stream().anyMatch(slot->slotCapacity(player,slot,stack)>0);
    }

    private static boolean accepts(
            Context context, AbstractContainerMenu menu, int focusSlot, CraftResource resource) {
        if (resource.kind() == CraftResource.Kind.ITEM && focusSlot >= 0 && focusSlot < menu.slots.size()) {
            Slot slot = menu.slots.get(focusSlot);
            if (slot.container instanceof net.minecraft.world.entity.player.Inventory) return false;
            Item item = BuiltInRegistries.ITEM.get(resource.id());
            return item != null && item != Items.AIR && slot.mayPlace(item.getDefaultInstance());
        }
        return ModList.get().isLoaded("mekanism")
                && MekanismMachineAccess.insert(
                        context.level(), context.position(), resource, 1, true) > 0;
    }

    private static Context resolve(ServerPlayer player, BlockPos position) {
        BlockPos actual=InferenceMenuTarget.find(player.containerMenu);
        if(actual==null || !actual.equals(position) || player.containerMenu instanceof InventoryMenu
                || !player.containerMenu.stillValid(player))return null;
        ServerLevel level=player.serverLevel();
        if(!level.hasChunkAt(actual) || level.getBlockEntity(actual)==null || !level.mayInteract(player,actual))return null;

        CraftlineSavedData data = CraftlineSavedData.get(player.server);
        GlobalPos anchor = TerminalService.linkedAnchor(player).orElse(null);
        MachineBinding binding = anchor == null ? data.bindingAt(level.dimension(), position)
                : BindingService.bindingAt(player.server, data, anchor, level.dimension(), position);
        if (binding != null && !BuiltInRegistries.BLOCK.getKey(level.getBlockState(position).getBlock())
                .equals(binding.blockId())) binding = null;
        if (anchor == null && binding != null) anchor = binding.networkAnchor();
        if (anchor == null) return null;
        AeNetworkLink.ResolvedNetwork network = AeNetworkLink.resolve(player.server, anchor).orElse(null);
        if (network == null || !AeNetworkLink.canAccess(player, network.grid())) return null;
        return new Context(level, position.immutable(), binding, anchor, network.grid());
    }

    private static Map<CraftResource, Integer> relatedResources(
            ServerPlayer player, MachineBinding binding) {
        if (binding == null) return Map.of();
        return RELATED_CACHE.computeIfAbsent(binding.id(), ignored -> {
            Map<CraftResource, Integer> result = new LinkedHashMap<>();
            List<RecipeSpec<CraftResource>> nativeRecipes = UnifiedRecipeIndex.readRecipes(
                    player.server.getRecipeManager(), player.registryAccess(), binding.recipeFamilies());
            for (RecipeSpec<CraftResource> recipe : nativeRecipes) addInputs(result, recipe);
            for (var recipe : dev.recursivecraft.minecraft.OptionalNativeRecipeCatalog.specs(player.server,binding.recipeFamilies())) addInputs(result,recipe);
            for (ExternalRecipeSnapshot recipe : binding.externalRecipes()) addInputs(result, recipe.toSpec());
            return Map.copyOf(result);
        });
    }

    private static void addInputs(
            Map<CraftResource, Integer> result, RecipeSpec<CraftResource> recipe) {
        for (RecipeSpec.IngredientSpec<CraftResource> ingredient : recipe.ingredients()) {
            for (CraftResource alternative : new LinkedHashSet<>(ingredient.alternatives())) {
                result.merge(alternative, 1, Integer::sum);
            }
        }
    }

    private static CraftlinePayloads.InferenceItem view(
            CraftResource resource, long amount, boolean accepted, int relevance) {
        return switch (resource.kind()) {
            case ITEM -> {
                Item item = BuiltInRegistries.ITEM.get(resource.id());
                if (item == null || item == Items.AIR) yield null;
                ItemStack stack = item.getDefaultInstance();
                yield new CraftlinePayloads.InferenceItem(resource.wire(), stack,
                        stack.getHoverName().getString(), 0xFFFFFFFF, amount, accepted, relevance);
            }
            case FLUID -> {
                Fluid fluid = BuiltInRegistries.FLUID.get(resource.id());
                if (fluid == null) yield null;
                ItemStack icon = fluid.getBucket() == Items.AIR
                        ? Items.BUCKET.getDefaultInstance() : fluid.getBucket().getDefaultInstance();
                FluidStack stack = new FluidStack(fluid, 1_000);
                int color = resource.id().getPath().contains("lava") ? 0xFFFF6A00 : 0xFF3F86E8;
                yield new CraftlinePayloads.InferenceItem(resource.wire(), icon,
                        stack.getHoverName().getString(), color, amount, accepted, relevance);
            }
            case CHEMICAL -> ModList.get().isLoaded("mekanism")
                    ? MekanismInferenceView.create(resource, amount, accepted, relevance) : null;
            case EXPERIENCE -> new CraftlinePayloads.InferenceItem(resource.wire(),Items.EXPERIENCE_BOTTLE.getDefaultInstance(),"经验值（XP）",0xFF90CC40,amount,accepted,relevance);
            case LIGHTNING -> {
                var key=dev.recursivecraft.integration.ae2.AeLightningBridge.key(resource);
                yield key==null?null:new CraftlinePayloads.InferenceItem(resource.wire(),Items.LIGHTNING_ROD.getDefaultInstance(),key.getDisplayName().getString(),0xFFFFC348,amount,accepted,relevance);
            }
        };
    }

    private static void send(ServerPlayer player, CraftlinePayloads.MachineInferenceState state) {
        PacketDistributor.sendToPlayer(player, state,
                new net.minecraft.network.protocol.common.custom.CustomPacketPayload[0]);
    }

    private record Context(
            ServerLevel level, BlockPos position, MachineBinding binding,
            GlobalPos anchor, IGrid grid) { }

    private static final class History {
        private final Map<CraftResource, Long> lastCounts = new HashMap<>();
        private final Map<CraftResource, Long> acquired = new HashMap<>();
        private final Map<CraftResource, Long> crafted = new HashMap<>();
        private long sequence;
        private boolean initialized;

        synchronized void observe(Map<CraftResource, Long> current) {
            if (initialized) {
                current.forEach((resource, amount) -> {
                    if (amount > lastCounts.getOrDefault(resource, 0L)) markAcquired(resource);
                });
            }
            lastCounts.clear();
            lastCounts.putAll(current);
            initialized = true;
        }

        synchronized void markAcquired(CraftResource resource) {
            if (resource != null) acquired.put(resource, ++sequence);
        }

        synchronized void markCrafted(CraftResource resource) {
            if (resource != null) crafted.put(resource, ++sequence);
        }

        synchronized long acquired(CraftResource resource) { return acquired.getOrDefault(resource, 0L); }
        synchronized long crafted(CraftResource resource) { return crafted.getOrDefault(resource, 0L); }
    }
}
