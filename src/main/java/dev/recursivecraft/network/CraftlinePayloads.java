package dev.recursivecraft.network;

import dev.recursivecraft.runtime.BindingService;
import dev.recursivecraft.runtime.CraftResource;
import dev.recursivecraft.runtime.ExternalRecipeSnapshot;
import dev.recursivecraft.runtime.OrderService;
import dev.recursivecraft.runtime.OrderAccelerationService;
import dev.recursivecraft.runtime.MachineInferenceService;
import dev.recursivecraft.runtime.MerchantRestockService;
import dev.recursivecraft.runtime.ContainerTransferService;
import dev.recursivecraft.runtime.TerminalService;
import dev.recursivecraft.runtime.VanillaStationService;
import dev.recursivecraft.planner.RecipeSpec;
import appeng.helpers.InventoryAction;
import appeng.menu.me.common.MEStorageMenu;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.handling.IPayloadContext;

public final class CraftlinePayloads {
    // Resources carry complete data components, not just a registry ID. Keep a shared
    // bounded codec through binding, planning, and execution so no stage truncates identity.
    private static final StreamCodec<io.netty.buffer.ByteBuf, String> RESOURCE_WIRE =
            ByteBufCodecs.stringUtf8(32_767);
    private CraftlinePayloads() {
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("recursivecraft", path);
    }

    public record ExternalIngredientView(List<String> alternatives, long amount, long usesPerUnit,
            List<Long> alternativeUses) {
        public ExternalIngredientView(List<String> alternatives, long amount, long usesPerUnit) {
            this(alternatives, amount, usesPerUnit, List.of());
        }
        public static final StreamCodec<RegistryFriendlyByteBuf, ExternalIngredientView> CODEC = StreamCodec.composite(
                ByteBufCodecs.collection(ArrayList::new, RESOURCE_WIRE, 4_096),
                ExternalIngredientView::alternatives,
                ByteBufCodecs.VAR_LONG, ExternalIngredientView::amount,
                ByteBufCodecs.VAR_LONG, ExternalIngredientView::usesPerUnit,
                ByteBufCodecs.collection(ArrayList::new, ByteBufCodecs.VAR_LONG, 4_096), ExternalIngredientView::alternativeUses,
                ExternalIngredientView::new);

        public ExternalIngredientView {
            alternatives = List.copyOf(alternatives);
            alternativeUses = List.copyOf(alternativeUses);
        }

        public java.util.Map<CraftResource, Long> reuseMap() {
            return reuseMap(CraftResource::parse);
        }

        private java.util.Map<CraftResource, Long> reuseMap(java.util.function.Function<String, CraftResource> parser) {
            java.util.Map<CraftResource, Long> result = new java.util.HashMap<>();
            for(int i=0;i<Math.min(alternatives.size(),alternativeUses.size());i++) {
                CraftResource resource=parser.apply(alternatives.get(i));
                if(resource!=null&&alternativeUses.get(i)>0)result.put(resource,alternativeUses.get(i));
            }
            return result;
        }

        public ExternalRecipeSnapshot.Ingredient toSnapshot() {
            return new ExternalRecipeSnapshot.Ingredient(
                    alternatives.stream().map(CraftResource::parse)
                            .filter(value -> value != null).distinct().toList(),
                    amount, usesPerUnit, reuseMap());
        }
    }

    public record ExternalOutputView(String resource, long amount, int probabilityPpm) {
        public static final StreamCodec<RegistryFriendlyByteBuf, ExternalOutputView> CODEC = StreamCodec.composite(
                RESOURCE_WIRE, ExternalOutputView::resource,
                ByteBufCodecs.VAR_LONG, ExternalOutputView::amount,
                ByteBufCodecs.VAR_INT, ExternalOutputView::probabilityPpm,
                ExternalOutputView::new);

        public ExternalRecipeSnapshot.Output toSnapshot() {
            return new ExternalRecipeSnapshot.Output(
                    CraftResource.parse(resource), amount, probabilityPpm);
        }
    }

    public record ExternalRecipeView(
            String id, String family, String output, long outputCount,
            List<ExternalIngredientView> ingredients,
            List<ExternalOutputView> byproducts) {
        public static final StreamCodec<RegistryFriendlyByteBuf, ExternalRecipeView> CODEC = new StreamCodec<>() {
            @Override
            public ExternalRecipeView decode(RegistryFriendlyByteBuf buffer) {
                return new ExternalRecipeView(
                        ByteBufCodecs.stringUtf8(256).decode(buffer),
                        ByteBufCodecs.stringUtf8(256).decode(buffer),
                        RESOURCE_WIRE.decode(buffer),
                        ByteBufCodecs.VAR_LONG.decode(buffer),
                        ByteBufCodecs.collection(ArrayList::new, ExternalIngredientView.CODEC, 128).decode(buffer),
                        ByteBufCodecs.collection(ArrayList::new, ExternalOutputView.CODEC, 128).decode(buffer));
            }

            @Override
            public void encode(RegistryFriendlyByteBuf buffer, ExternalRecipeView value) {
                ByteBufCodecs.stringUtf8(256).encode(buffer, value.id());
                ByteBufCodecs.stringUtf8(256).encode(buffer, value.family());
                RESOURCE_WIRE.encode(buffer, value.output());
                ByteBufCodecs.VAR_LONG.encode(buffer, value.outputCount());
                ByteBufCodecs.collection(ArrayList::new, ExternalIngredientView.CODEC, 128)
                        .encode(buffer, new ArrayList<>(value.ingredients()));
                ByteBufCodecs.collection(ArrayList::new, ExternalOutputView.CODEC, 128)
                        .encode(buffer, new ArrayList<>(value.byproducts()));
            }
        };

        public ExternalRecipeView {
            ingredients = List.copyOf(ingredients);
            byproducts = List.copyOf(byproducts);
        }

        public ExternalRecipeSnapshot toSnapshot() {
            return new ExternalRecipeSnapshot(
                    ResourceLocation.parse(id), family, CraftResource.parse(output), outputCount,
                    ingredients.stream().map(ExternalIngredientView::toSnapshot).toList(),
                    byproducts.stream().map(ExternalOutputView::toSnapshot).toList());
        }

        /** Planning packets may contain valid source recipes without inputs. */
        public RecipeSpec<CraftResource> toSpec() {
            return toSpec(CraftResource::parse);
        }

        public RecipeSpec<CraftResource> toSpec(java.util.function.Function<String, CraftResource> parser) {
            ResourceLocation recipeId = ResourceLocation.tryParse(id);
            CraftResource outputResource = parser.apply(output);
            if (recipeId == null || outputResource == null || outputCount <= 0) {
                throw new IllegalArgumentException("Invalid planning recipe");
            }
            List<RecipeSpec.IngredientSpec<CraftResource>> parsedIngredients = ingredients.stream()
                    .map(value -> {
                        List<CraftResource> alternatives = value.alternatives().stream()
                                .map(parser).filter(resource -> resource != null)
                                .distinct().toList();
                        if (alternatives.isEmpty()) {
                            throw new IllegalArgumentException("Planning ingredient has no alternatives");
                        }
                        return new RecipeSpec.IngredientSpec<>(
                                alternatives, value.amount(), value.usesPerUnit(), value.reuseMap(parser));
                    }).toList();
            List<RecipeSpec.OutputSpec<CraftResource>> parsedByproducts = byproducts.stream()
                    .map(value -> {
                        CraftResource resource = parser.apply(value.resource());
                        if (resource == null) throw new IllegalArgumentException("Invalid planning byproduct");
                        return new RecipeSpec.OutputSpec<>(
                                resource, value.amount(), value.probabilityPpm());
                    }).toList();
            return new RecipeSpec<>(recipeId.toString(), outputResource, outputCount,
                    parsedIngredients, parsedByproducts);
        }
    }

    public record BindMachine(
            long position, List<String> jeiTypes,
            List<ExternalRecipeView> externalRecipes, boolean remove, boolean chain) implements CustomPacketPayload {
        public BindMachine(long position,List<String> jeiTypes,
                List<ExternalRecipeView> externalRecipes,boolean remove){
            this(position,jeiTypes,externalRecipes,remove,false);
        }
        public static final Type<BindMachine> TYPE = new Type<>(id("bind_machine"));
        public static final StreamCodec<RegistryFriendlyByteBuf, BindMachine> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_LONG, BindMachine::position,
                ByteBufCodecs.collection(ArrayList::new, ByteBufCodecs.stringUtf8(256), 32), BindMachine::jeiTypes,
                ByteBufCodecs.collection(ArrayList::new, ExternalRecipeView.CODEC, 8_192),
                BindMachine::externalRecipes,
                ByteBufCodecs.BOOL, BindMachine::remove,
                ByteBufCodecs.BOOL, BindMachine::chain,
                BindMachine::new);

        public BindMachine {
            jeiTypes = List.copyOf(jeiTypes);
            externalRecipes = List.copyOf(externalRecipes);
        }

        public static void handle(BindMachine payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (context.player() instanceof ServerPlayer player) {
                    var parsed = payload.jeiTypes().stream()
                            .limit(32)
                            .map(ResourceLocation::tryParse)
                            .filter(value -> value != null)
                            .collect(java.util.stream.Collectors.toSet());
                    List<ExternalRecipeSnapshot> snapshots = new ArrayList<>();
                    for (ExternalRecipeView view : payload.externalRecipes().stream().limit(8_192).toList()) {
                        try {
                            snapshots.add(view.toSnapshot());
                        } catch (RuntimeException ignored) {
                        }
                    }
                    if(payload.chain()) BindingService.handleChain(
                            player, BlockPos.of(payload.position()), parsed, snapshots, payload.remove());
                    else BindingService.handle(
                            player, BlockPos.of(payload.position()), parsed, snapshots, payload.remove());
                }
            });
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /**
     * 规划树上的「自动补充全部凝胶原料」开关：一次把玩家名下所有已绑凝胶的自动补充设成同一值。
     * 力竭时开=自动喂复活物并保留配方；关=解绑并提醒。见 {@code JdtGooReviveService}。
     */
    public record SetGooAutoRefill(boolean enabled) implements CustomPacketPayload {
        public static final Type<SetGooAutoRefill> TYPE = new Type<>(id("set_goo_auto_refill"));
        public static final StreamCodec<RegistryFriendlyByteBuf, SetGooAutoRefill> CODEC =
                StreamCodec.composite(ByteBufCodecs.BOOL, SetGooAutoRefill::enabled, SetGooAutoRefill::new);

        public static void handle(SetGooAutoRefill payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (context.player() instanceof ServerPlayer player) {
                    int changed = dev.recursivecraft.runtime.JdtGooReviveService
                            .setGlobalAutoRefill(player, payload.enabled());
                    player.displayClientMessage(net.minecraft.network.chat.Component.translatable(
                            "message.recursivecraft.goo_auto_refill_all", changed,
                            net.minecraft.network.chat.Component.translatable(payload.enabled()
                                    ? "gui.recursivecraft.toggle_on" : "gui.recursivecraft.toggle_off")), false);
                }
            });
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record RequestTerminal() implements CustomPacketPayload {
        public static final Type<RequestTerminal> TYPE = new Type<>(id("request_terminal"));
        public static final StreamCodec<RegistryFriendlyByteBuf, RequestTerminal> CODEC = StreamCodec.unit(new RequestTerminal());

        public static void handle(RequestTerminal payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (context.player() instanceof ServerPlayer player) {
                    TerminalService.refresh(player);
                }
            });
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record OpenModTerminal(String page) implements CustomPacketPayload {
        public static final Type<OpenModTerminal> TYPE = new Type<>(id("open_mod_terminal"));
        public static final StreamCodec<RegistryFriendlyByteBuf, OpenModTerminal> CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(32), OpenModTerminal::page,
                OpenModTerminal::new);

        public static void handle(OpenModTerminal payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (context.player() instanceof ServerPlayer player) {
                    TerminalService.openModTerminal(player, payload.page());
                }
            });
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record OpenAeTerminal() implements CustomPacketPayload {
        public static final Type<OpenAeTerminal> TYPE = new Type<>(id("open_ae_terminal"));
        public static final StreamCodec<RegistryFriendlyByteBuf, OpenAeTerminal> CODEC =
                StreamCodec.unit(new OpenAeTerminal());

        public static void handle(OpenAeTerminal payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (context.player() instanceof ServerPlayer player) {
                    TerminalService.openAeTerminal(player);
                }
            });
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record RequestPlan(String target, long count) implements CustomPacketPayload {
        public static final Type<RequestPlan> TYPE = new Type<>(id("request_plan"));
        public static final StreamCodec<RegistryFriendlyByteBuf, RequestPlan> CODEC = StreamCodec.composite(
                RESOURCE_WIRE, RequestPlan::target,
                ByteBufCodecs.VAR_LONG, RequestPlan::count,
                RequestPlan::new);

        public static void handle(RequestPlan payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (context.player() instanceof ServerPlayer player) {
                    TerminalService.preview(player, payload.target(), payload.count());
                }
            });
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** Ctrl-click gesture: securely extract exactly one AE item into player inventory. */
    public record CtrlTransferAeItem(int containerId, long serial)
            implements CustomPacketPayload {
        public static final Type<CtrlTransferAeItem> TYPE =
                new Type<>(id("ctrl_transfer_ae_item"));
        public static final StreamCodec<RegistryFriendlyByteBuf, CtrlTransferAeItem> CODEC =
                StreamCodec.composite(
                        ByteBufCodecs.VAR_INT, CtrlTransferAeItem::containerId,
                        ByteBufCodecs.VAR_LONG, CtrlTransferAeItem::serial,
                        CtrlTransferAeItem::new);

        public static void handle(CtrlTransferAeItem payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (!(context.player() instanceof ServerPlayer player)
                        || player.containerMenu.containerId != payload.containerId()
                        || !(player.containerMenu instanceof MEStorageMenu menu)
                        || !menu.getCarried().isEmpty()) return;
                // AE2 performs its normal link, permission, serial and powered-extraction checks.
                menu.handleInteraction(payload.serial(), InventoryAction.PICKUP_SINGLE);
                ItemStack extracted = menu.getCarried();
                if (extracted.isEmpty()) return;
                ItemStack remainder = extracted.copy();
                player.getInventory().add(remainder);
                menu.setCarried(remainder);
                menu.broadcastChanges();
            });
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record RequestPlanChecklist(
            String key, String target, long count, List<MaterialView> goals)
            implements CustomPacketPayload {
        public static final Type<RequestPlanChecklist> TYPE =
                new Type<>(id("request_plan_checklist"));
        public static final StreamCodec<RegistryFriendlyByteBuf, RequestPlanChecklist> CODEC =
                new StreamCodec<>() {
                    @Override
                    public RequestPlanChecklist decode(RegistryFriendlyByteBuf buffer) {
                        return new RequestPlanChecklist(
                                ByteBufCodecs.stringUtf8(64).decode(buffer),
                                RESOURCE_WIRE.decode(buffer),
                                ByteBufCodecs.VAR_LONG.decode(buffer),
                                ByteBufCodecs.collection(ArrayList::new, MaterialView.CODEC, 4_096)
                                        .decode(buffer));
                    }

                    @Override
                    public void encode(
                            RegistryFriendlyByteBuf buffer, RequestPlanChecklist payload) {
                        ByteBufCodecs.stringUtf8(64).encode(buffer, payload.key());
                        RESOURCE_WIRE.encode(buffer, payload.target());
                        ByteBufCodecs.VAR_LONG.encode(buffer, payload.count());
                        ByteBufCodecs.collection(ArrayList::new, MaterialView.CODEC, 4_096)
                                .encode(buffer, new ArrayList<>(payload.goals()));
                    }
                };

        public RequestPlanChecklist {
            goals = List.copyOf(goals);
        }

        public static void handle(RequestPlanChecklist payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (context.player() instanceof ServerPlayer player) {
                    TerminalService.sendPlanChecklist(
                            player, payload.key(), payload.target(), payload.count(), payload.goals());
                }
            });
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record PlanFromJei(
            String target, String recipe, String fallbackRecipe, long count, long clientRequestId) implements CustomPacketPayload {
        public PlanFromJei(String target, String recipe, String fallbackRecipe, long count) {
            this(target, recipe, fallbackRecipe, count, 0);
        }
        public static final Type<PlanFromJei> TYPE = new Type<>(id("plan_from_jei"));
        public static final StreamCodec<RegistryFriendlyByteBuf, PlanFromJei> CODEC = StreamCodec.composite(
                RESOURCE_WIRE, PlanFromJei::target,
                ByteBufCodecs.stringUtf8(256), PlanFromJei::recipe,
                ByteBufCodecs.stringUtf8(256), PlanFromJei::fallbackRecipe,
                ByteBufCodecs.VAR_LONG, PlanFromJei::count,
                ByteBufCodecs.VAR_LONG, PlanFromJei::clientRequestId,
                PlanFromJei::new);

        public static void handle(PlanFromJei payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (context.player() instanceof ServerPlayer player) {
                    TerminalService.previewFromJei(player, payload.target(), payload.recipe(),
                            payload.fallbackRecipe(), payload.count(), payload.clientRequestId());
                }
            });
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record PlanJeiSelection(List<ResourceAmount> items, long clientRequestId) implements CustomPacketPayload {
        public PlanJeiSelection(List<ResourceAmount> items) { this(items,0); }
        public static final Type<PlanJeiSelection> TYPE = new Type<>(id("plan_jei_selection"));
        public static final StreamCodec<RegistryFriendlyByteBuf, PlanJeiSelection> CODEC =
                StreamCodec.composite(ByteBufCodecs.collection(ArrayList::new,
                        ResourceAmount.CODEC, 128), PlanJeiSelection::items,
                        ByteBufCodecs.VAR_LONG, PlanJeiSelection::clientRequestId, PlanJeiSelection::new);
        public PlanJeiSelection { items = List.copyOf(items); }
        public static void handle(PlanJeiSelection payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (context.player() instanceof ServerPlayer player)
                    TerminalService.previewJeiSelection(player, payload.items(), payload.clientRequestId());
            });
        }
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record ResourceAmount(String resource, long amount) {
        public static final StreamCodec<RegistryFriendlyByteBuf, ResourceAmount> CODEC = StreamCodec.composite(
                RESOURCE_WIRE, ResourceAmount::resource,
                ByteBufCodecs.VAR_LONG, ResourceAmount::amount,
                ResourceAmount::new);
    }

    public record PlanningChoice(String key, String value) {
        public static final StreamCodec<RegistryFriendlyByteBuf, PlanningChoice> CODEC = StreamCodec.composite(
                RESOURCE_WIRE, PlanningChoice::key,
                RESOURCE_WIRE, PlanningChoice::value,
                PlanningChoice::new);
    }

    /** Target-limited immutable input for the client planning worker. */
    public record PlanningSnapshot(
            UUID requestId, String target, long count, long catalogEpoch, long stockRevision,
            int visibleDepth,
            List<ExternalRecipeView> recipes, List<ResourceAmount> stock,
            List<PlanningChoice> recipeChoices, List<PlanningChoice> ingredientChoices,
            List<String> pruned, List<String> cyclic, List<String> expanded, boolean manualMode,
            boolean ignoreItemComponents, long clientRequestId,
            UUID graphId, UUID graphBase, List<String> removedRecipes, List<String> recipeOrder,
            UUID stockId, UUID stockBase, List<String> removedStock, List<String> stockOrder,
            boolean reserveSeeds) implements CustomPacketPayload {
        public PlanningSnapshot(UUID requestId,String target,long count,long catalogEpoch,long stockRevision,int visibleDepth,
                List<ExternalRecipeView> recipes,List<ResourceAmount> stock,List<PlanningChoice> recipeChoices,
                List<PlanningChoice> ingredientChoices,List<String> pruned,List<String> cyclic,List<String> expanded,
                boolean manualMode,boolean ignoreItemComponents,long clientRequestId,
                UUID graphId,UUID graphBase,List<String> removedRecipes,List<String> recipeOrder,
                UUID stockId,UUID stockBase,List<String> removedStock,List<String> stockOrder) {
            this(requestId,target,count,catalogEpoch,stockRevision,visibleDepth,recipes,stock,recipeChoices,
                    ingredientChoices,pruned,cyclic,expanded,manualMode,ignoreItemComponents,clientRequestId,
                    graphId,graphBase,removedRecipes,recipeOrder,stockId,stockBase,removedStock,stockOrder,true);
        }
        public PlanningSnapshot withSeedReservation(boolean reserve) {
            return new PlanningSnapshot(requestId,target,count,catalogEpoch,stockRevision,visibleDepth,recipes,stock,
                    recipeChoices,ingredientChoices,pruned,cyclic,expanded,manualMode,ignoreItemComponents,clientRequestId,
                    graphId,graphBase,removedRecipes,recipeOrder,stockId,stockBase,removedStock,stockOrder,reserve);
        }
        public PlanningSnapshot(UUID requestId,String target,long count,long catalogEpoch,long stockRevision,int visibleDepth,
                List<ExternalRecipeView> recipes,List<ResourceAmount> stock,List<PlanningChoice> recipeChoices,
                List<PlanningChoice> ingredientChoices,List<String> pruned,List<String> cyclic,List<String> expanded,
                boolean manualMode,boolean ignoreItemComponents,long clientRequestId) {
            this(requestId,target,count,catalogEpoch,stockRevision,visibleDepth,recipes,stock,recipeChoices,
                    ingredientChoices,pruned,cyclic,expanded,manualMode,ignoreItemComponents,clientRequestId,
                    dev.recursivecraft.planner.ResidentRecipeGraphs.NONE, dev.recursivecraft.planner.ResidentRecipeGraphs.NONE,
                    List.of(), List.of(), dev.recursivecraft.planner.ResidentRecipeGraphs.NONE,
                    dev.recursivecraft.planner.ResidentRecipeGraphs.NONE, List.of(), List.of());
        }
        public PlanningSnapshot withResidentUpdates(
                dev.recursivecraft.planner.ResidentRecipeGraphs.Update<ExternalRecipeView> graph,
                dev.recursivecraft.planner.ResidentRecipeGraphs.Update<ResourceAmount> stockUpdate) {
            return new PlanningSnapshot(requestId,target,count,catalogEpoch,stockRevision,visibleDepth,graph.upserts(),stockUpdate.upserts(),
                    recipeChoices,ingredientChoices,pruned,cyclic,expanded,manualMode,ignoreItemComponents,clientRequestId,
                    graph.id(),graph.base(),graph.removed(),graph.order(),stockUpdate.id(),stockUpdate.base(),stockUpdate.removed(),stockUpdate.order(),reserveSeeds);
        }
        public PlanningSnapshot materialized(List<ExternalRecipeView> allRecipes,List<ResourceAmount> allStock) {
            return new PlanningSnapshot(requestId,target,count,catalogEpoch,stockRevision,visibleDepth,allRecipes,allStock,
                    recipeChoices,ingredientChoices,pruned,cyclic,expanded,manualMode,ignoreItemComponents,clientRequestId).withSeedReservation(reserveSeeds);
        }
        public PlanningSnapshot(UUID requestId,String target,long count,long catalogEpoch,long stockRevision,int visibleDepth,
                List<ExternalRecipeView> recipes,List<ResourceAmount> stock,List<PlanningChoice> recipeChoices,
                List<PlanningChoice> ingredientChoices,List<String> pruned,List<String> cyclic,List<String> expanded,
                boolean manualMode,boolean ignoreItemComponents) {
            this(requestId,target,count,catalogEpoch,stockRevision,visibleDepth,recipes,stock,recipeChoices,
                    ingredientChoices,pruned,cyclic,expanded,manualMode,ignoreItemComponents,0);
        }
        public PlanningSnapshot(UUID requestId,String target,long count,long catalogEpoch,long stockRevision,int visibleDepth,
                List<ExternalRecipeView> recipes,List<ResourceAmount> stock,List<PlanningChoice> recipeChoices,
                List<PlanningChoice> ingredientChoices,List<String> pruned,List<String> cyclic,List<String> expanded,
                boolean manualMode) {
            this(requestId,target,count,catalogEpoch,stockRevision,visibleDepth,recipes,stock,recipeChoices,
                    ingredientChoices,pruned,cyclic,expanded,manualMode,false);
        }
        public PlanningSnapshot(UUID requestId,String target,long count,long catalogEpoch,long stockRevision,int visibleDepth,
                List<ExternalRecipeView> recipes,List<ResourceAmount> stock,List<PlanningChoice> recipeChoices,List<PlanningChoice> ingredientChoices,
                List<String> pruned,List<String> cyclic,List<String> expanded) {
            this(requestId,target,count,catalogEpoch,stockRevision,visibleDepth,recipes,stock,recipeChoices,ingredientChoices,pruned,cyclic,expanded,false,false);
        }
        public static final Type<PlanningSnapshot> TYPE = new Type<>(id("planning_snapshot"));
        public static final StreamCodec<RegistryFriendlyByteBuf, PlanningSnapshot> CODEC = new StreamCodec<>() {
            @Override
            public PlanningSnapshot decode(RegistryFriendlyByteBuf buffer) {
                return new PlanningSnapshot(
                        UUIDUtil.STREAM_CODEC.decode(buffer),
                        RESOURCE_WIRE.decode(buffer),
                        ByteBufCodecs.VAR_LONG.decode(buffer),
                        ByteBufCodecs.VAR_LONG.decode(buffer),
                        ByteBufCodecs.VAR_LONG.decode(buffer),
                        ByteBufCodecs.VAR_INT.decode(buffer),
                        ByteBufCodecs.collection(ArrayList::new, ExternalRecipeView.CODEC, dev.recursivecraft.planner.PlanningGraphLimits.MAX_RECIPES).decode(buffer),
                        ByteBufCodecs.collection(ArrayList::new, ResourceAmount.CODEC, 65_536).decode(buffer),
                        ByteBufCodecs.collection(ArrayList::new, PlanningChoice.CODEC, dev.recursivecraft.planner.PlanningGraphLimits.MAX_RECIPES).decode(buffer),
                        ByteBufCodecs.collection(ArrayList::new, PlanningChoice.CODEC, dev.recursivecraft.planner.PlanningGraphLimits.MAX_RECIPES).decode(buffer),
                        ByteBufCodecs.collection(ArrayList::new, RESOURCE_WIRE, dev.recursivecraft.planner.PlanningGraphLimits.MAX_RECIPES).decode(buffer),
                        ByteBufCodecs.collection(ArrayList::new, RESOURCE_WIRE, dev.recursivecraft.planner.PlanningGraphLimits.MAX_RECIPES).decode(buffer),
                        ByteBufCodecs.collection(ArrayList::new, RESOURCE_WIRE, dev.recursivecraft.planner.PlanningGraphLimits.MAX_RECIPES).decode(buffer),
                        ByteBufCodecs.BOOL.decode(buffer), ByteBufCodecs.BOOL.decode(buffer), buffer.readVarLong(),
                        UUIDUtil.STREAM_CODEC.decode(buffer), UUIDUtil.STREAM_CODEC.decode(buffer),
                        ByteBufCodecs.collection(ArrayList::new, ByteBufCodecs.stringUtf8(256), dev.recursivecraft.planner.PlanningGraphLimits.MAX_RECIPES).decode(buffer),
                        ByteBufCodecs.collection(ArrayList::new, ByteBufCodecs.stringUtf8(256), dev.recursivecraft.planner.PlanningGraphLimits.MAX_RECIPES).decode(buffer),
                        UUIDUtil.STREAM_CODEC.decode(buffer), UUIDUtil.STREAM_CODEC.decode(buffer),
                        ByteBufCodecs.collection(ArrayList::new, RESOURCE_WIRE, 65_536).decode(buffer),
                        ByteBufCodecs.collection(ArrayList::new, RESOURCE_WIRE, 65_536).decode(buffer),buffer.readBoolean());
            }

            @Override
            public void encode(RegistryFriendlyByteBuf buffer, PlanningSnapshot value) {
                UUIDUtil.STREAM_CODEC.encode(buffer, value.requestId());
                RESOURCE_WIRE.encode(buffer, value.target());
                ByteBufCodecs.VAR_LONG.encode(buffer, value.count());
                ByteBufCodecs.VAR_LONG.encode(buffer, value.catalogEpoch());
                ByteBufCodecs.VAR_LONG.encode(buffer, value.stockRevision());
                ByteBufCodecs.VAR_INT.encode(buffer, value.visibleDepth());
                ByteBufCodecs.collection(ArrayList::new, ExternalRecipeView.CODEC, dev.recursivecraft.planner.PlanningGraphLimits.MAX_RECIPES)
                        .encode(buffer, new ArrayList<>(value.recipes()));
                ByteBufCodecs.collection(ArrayList::new, ResourceAmount.CODEC, 65_536)
                        .encode(buffer, new ArrayList<>(value.stock()));
                ByteBufCodecs.collection(ArrayList::new, PlanningChoice.CODEC, dev.recursivecraft.planner.PlanningGraphLimits.MAX_RECIPES)
                        .encode(buffer, new ArrayList<>(value.recipeChoices()));
                ByteBufCodecs.collection(ArrayList::new, PlanningChoice.CODEC, dev.recursivecraft.planner.PlanningGraphLimits.MAX_RECIPES)
                        .encode(buffer, new ArrayList<>(value.ingredientChoices()));
                ByteBufCodecs.collection(ArrayList::new, RESOURCE_WIRE, dev.recursivecraft.planner.PlanningGraphLimits.MAX_RECIPES)
                        .encode(buffer, new ArrayList<>(value.pruned()));
                ByteBufCodecs.collection(ArrayList::new, RESOURCE_WIRE, dev.recursivecraft.planner.PlanningGraphLimits.MAX_RECIPES)
                        .encode(buffer, new ArrayList<>(value.cyclic()));
                ByteBufCodecs.collection(ArrayList::new, RESOURCE_WIRE, dev.recursivecraft.planner.PlanningGraphLimits.MAX_RECIPES)
                        .encode(buffer, new ArrayList<>(value.expanded()));
                ByteBufCodecs.BOOL.encode(buffer,value.manualMode());
                ByteBufCodecs.BOOL.encode(buffer,value.ignoreItemComponents());
                buffer.writeVarLong(value.clientRequestId());
                UUIDUtil.STREAM_CODEC.encode(buffer,value.graphId()); UUIDUtil.STREAM_CODEC.encode(buffer,value.graphBase());
                ByteBufCodecs.collection(ArrayList::new, ByteBufCodecs.stringUtf8(256), dev.recursivecraft.planner.PlanningGraphLimits.MAX_RECIPES).encode(buffer,new ArrayList<>(value.removedRecipes()));
                ByteBufCodecs.collection(ArrayList::new, ByteBufCodecs.stringUtf8(256), dev.recursivecraft.planner.PlanningGraphLimits.MAX_RECIPES).encode(buffer,new ArrayList<>(value.recipeOrder()));
                UUIDUtil.STREAM_CODEC.encode(buffer,value.stockId()); UUIDUtil.STREAM_CODEC.encode(buffer,value.stockBase());
                ByteBufCodecs.collection(ArrayList::new, RESOURCE_WIRE, 65_536).encode(buffer,new ArrayList<>(value.removedStock()));
                ByteBufCodecs.collection(ArrayList::new, RESOURCE_WIRE, 65_536).encode(buffer,new ArrayList<>(value.stockOrder()));
                buffer.writeBoolean(value.reserveSeeds());
            }
        };
        public static volatile Consumer<PlanningSnapshot> CLIENT_HANDLER = ignored -> { };

        public PlanningSnapshot {
            recipes = List.copyOf(recipes);
            removedRecipes=List.copyOf(removedRecipes); recipeOrder=List.copyOf(recipeOrder);
            removedStock=List.copyOf(removedStock); stockOrder=List.copyOf(stockOrder);
            stock = List.copyOf(stock);
            recipeChoices = List.copyOf(recipeChoices);
            ingredientChoices = List.copyOf(ingredientChoices);
            pruned = List.copyOf(pruned);
            cyclic = List.copyOf(cyclic);
            expanded = List.copyOf(expanded);
        }

        public static void handle(PlanningSnapshot payload, IPayloadContext context) {
            context.enqueueWork(() -> CLIENT_HANDLER.accept(payload));
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record PlanningGraphAck(UUID graphId, UUID stockId) implements CustomPacketPayload {
        public static final Type<PlanningGraphAck> TYPE = new Type<>(id("planning_graph_ack"));
        public static final StreamCodec<RegistryFriendlyByteBuf, PlanningGraphAck> CODEC = StreamCodec.composite(
                UUIDUtil.STREAM_CODEC, PlanningGraphAck::graphId, UUIDUtil.STREAM_CODEC, PlanningGraphAck::stockId, PlanningGraphAck::new);
        public static void handle(PlanningGraphAck payload, IPayloadContext context) {
            context.enqueueWork(() -> { if (context.player() instanceof ServerPlayer player)
                TerminalService.acknowledgePlanningGraphs(player,payload.graphId(),payload.stockId()); });
        }
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record RequestPlanningGraph(UUID requestId) implements CustomPacketPayload {
        public static final Type<RequestPlanningGraph> TYPE = new Type<>(id("request_planning_graph"));
        public static final StreamCodec<RegistryFriendlyByteBuf, RequestPlanningGraph> CODEC = StreamCodec.composite(
                UUIDUtil.STREAM_CODEC, RequestPlanningGraph::requestId, RequestPlanningGraph::new);
        public static void handle(RequestPlanningGraph payload, IPayloadContext context) {
            context.enqueueWork(() -> { if (context.player() instanceof ServerPlayer player)
                TerminalService.resendPlanningGraphs(player,payload.requestId()); });
        }
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** The client returns choices only; the server reconstructs and validates the chain. */
    public record PlanningProposal(
            UUID requestId, String target, long count, long catalogEpoch, long stockRevision,
            boolean complete, boolean finished,
            List<PlanningChoice> recipeChoices, List<PlanningChoice> ingredientChoices, String stopReason)
            implements CustomPacketPayload {
        public PlanningProposal(UUID requestId,String target,long count,long catalogEpoch,long stockRevision,boolean complete,boolean finished,List<PlanningChoice> recipes,List<PlanningChoice> ingredients) {
            this(requestId,target,count,catalogEpoch,stockRevision,complete,finished,recipes,ingredients,"");
        }
        public static final Type<PlanningProposal> TYPE = new Type<>(id("planning_proposal"));
        public static final StreamCodec<RegistryFriendlyByteBuf, PlanningProposal> CODEC = new StreamCodec<>() {
            @Override
            public PlanningProposal decode(RegistryFriendlyByteBuf buffer) {
                return new PlanningProposal(
                        UUIDUtil.STREAM_CODEC.decode(buffer),
                        RESOURCE_WIRE.decode(buffer),
                        ByteBufCodecs.VAR_LONG.decode(buffer),
                        ByteBufCodecs.VAR_LONG.decode(buffer),
                        ByteBufCodecs.VAR_LONG.decode(buffer),
                        ByteBufCodecs.BOOL.decode(buffer),
                        ByteBufCodecs.BOOL.decode(buffer),
                        ByteBufCodecs.collection(ArrayList::new, PlanningChoice.CODEC, dev.recursivecraft.planner.PlanningGraphLimits.MAX_RECIPES).decode(buffer),
                        ByteBufCodecs.collection(ArrayList::new, PlanningChoice.CODEC, dev.recursivecraft.planner.PlanningGraphLimits.MAX_RECIPES).decode(buffer), buffer.readUtf(64));
            }

            @Override
            public void encode(RegistryFriendlyByteBuf buffer, PlanningProposal value) {
                UUIDUtil.STREAM_CODEC.encode(buffer, value.requestId());
                RESOURCE_WIRE.encode(buffer, value.target());
                ByteBufCodecs.VAR_LONG.encode(buffer, value.count());
                ByteBufCodecs.VAR_LONG.encode(buffer, value.catalogEpoch());
                ByteBufCodecs.VAR_LONG.encode(buffer, value.stockRevision());
                ByteBufCodecs.BOOL.encode(buffer, value.complete());
                ByteBufCodecs.BOOL.encode(buffer, value.finished());
                ByteBufCodecs.collection(ArrayList::new, PlanningChoice.CODEC, dev.recursivecraft.planner.PlanningGraphLimits.MAX_RECIPES)
                        .encode(buffer, new ArrayList<>(value.recipeChoices()));
                ByteBufCodecs.collection(ArrayList::new, PlanningChoice.CODEC, dev.recursivecraft.planner.PlanningGraphLimits.MAX_RECIPES)
                        .encode(buffer, new ArrayList<>(value.ingredientChoices()));
                buffer.writeUtf(value.stopReason(),64);
            }
        };

        public PlanningProposal {
            recipeChoices = List.copyOf(recipeChoices);
            ingredientChoices = List.copyOf(ingredientChoices);
        }

        public static void handle(PlanningProposal payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (context.player() instanceof ServerPlayer player) {
                    TerminalService.acceptPlanningProposal(player, payload);
                }
            });
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record UpdateTreeSelection(String kind, String key, String value) implements CustomPacketPayload {
        public static final Type<UpdateTreeSelection> TYPE = new Type<>(id("update_tree_selection"));
        public static final StreamCodec<RegistryFriendlyByteBuf, UpdateTreeSelection> CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(32), UpdateTreeSelection::kind,
                RESOURCE_WIRE, UpdateTreeSelection::key,
                RESOURCE_WIRE, UpdateTreeSelection::value,
                UpdateTreeSelection::new);

        public static void handle(UpdateTreeSelection payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (context.player() instanceof ServerPlayer player) {
                    TerminalService.updateTreeSelection(player, payload.kind(), payload.key(), payload.value());
                }
            });
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record UpdateRecipeAmount(
            String recipe, String resource, boolean output, long amount) implements CustomPacketPayload {
        public static final Type<UpdateRecipeAmount> TYPE = new Type<>(id("update_recipe_amount"));
        public static final StreamCodec<RegistryFriendlyByteBuf, UpdateRecipeAmount> CODEC =
                StreamCodec.composite(
                        ByteBufCodecs.stringUtf8(256), UpdateRecipeAmount::recipe,
                        RESOURCE_WIRE, UpdateRecipeAmount::resource,
                        ByteBufCodecs.BOOL, UpdateRecipeAmount::output,
                        ByteBufCodecs.VAR_LONG, UpdateRecipeAmount::amount,
                        UpdateRecipeAmount::new);

        public static void handle(UpdateRecipeAmount payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (context.player() instanceof ServerPlayer player) {
                    TerminalService.updateRecipeAmount(player, payload.recipe(), payload.resource(),
                            payload.output(), payload.amount());
                }
            });
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record MoveTerminalItem(boolean toNetwork, int playerSlot, ItemStack stack, int amount)
            implements CustomPacketPayload {
        public static final Type<MoveTerminalItem> TYPE = new Type<>(id("move_terminal_item"));
        public static final StreamCodec<RegistryFriendlyByteBuf, MoveTerminalItem> CODEC = new StreamCodec<>() {
            @Override
            public MoveTerminalItem decode(RegistryFriendlyByteBuf buffer) {
                return new MoveTerminalItem(
                        ByteBufCodecs.BOOL.decode(buffer),
                        ByteBufCodecs.VAR_INT.decode(buffer),
                        ItemStack.OPTIONAL_STREAM_CODEC.decode(buffer),
                        ByteBufCodecs.VAR_INT.decode(buffer));
            }

            @Override
            public void encode(RegistryFriendlyByteBuf buffer, MoveTerminalItem value) {
                ByteBufCodecs.BOOL.encode(buffer, value.toNetwork());
                ByteBufCodecs.VAR_INT.encode(buffer, value.playerSlot());
                ItemStack.OPTIONAL_STREAM_CODEC.encode(buffer, value.stack());
                ByteBufCodecs.VAR_INT.encode(buffer, value.amount());
            }
        };

        public static void handle(MoveTerminalItem payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (context.player() instanceof ServerPlayer player) {
                    TerminalService.moveItem(
                            player, payload.toNetwork(), payload.playerSlot(), payload.stack(), payload.amount());
                }
            });
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record SubmitOrder(String target, long count) implements CustomPacketPayload {
        public static final Type<SubmitOrder> TYPE = new Type<>(id("submit_order"));
        public static final StreamCodec<RegistryFriendlyByteBuf, SubmitOrder> CODEC = StreamCodec.composite(
                RESOURCE_WIRE, SubmitOrder::target,
                ByteBufCodecs.VAR_LONG, SubmitOrder::count,
                SubmitOrder::new);

        public static void handle(SubmitOrder payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (context.player() instanceof ServerPlayer player) {
                    TerminalService.submit(player, payload.target(), payload.count());
                }
            });
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record DeleteSavedPlan(UUID planId) implements CustomPacketPayload {
        public static final Type<DeleteSavedPlan> TYPE = new Type<>(id("delete_saved_plan"));
        public static final StreamCodec<RegistryFriendlyByteBuf, DeleteSavedPlan> CODEC = StreamCodec.composite(
                UUIDUtil.STREAM_CODEC, DeleteSavedPlan::planId, DeleteSavedPlan::new);

        public static void handle(DeleteSavedPlan payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (context.player() instanceof ServerPlayer player) {
                    TerminalService.deleteSavedPlan(player, payload.planId());
                }
            });
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record CancelOrder(UUID orderId) implements CustomPacketPayload {
        public static final Type<CancelOrder> TYPE = new Type<>(id("cancel_order"));
        public static final StreamCodec<RegistryFriendlyByteBuf, CancelOrder> CODEC = StreamCodec.composite(
                UUIDUtil.STREAM_CODEC, CancelOrder::orderId, CancelOrder::new);

        public static void handle(CancelOrder payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (context.player() instanceof ServerPlayer player) {
                    String notice = OrderService.cancel(player, payload.orderId())
                            ? "message.recursivecraft.order_cancelled"
                            : "error.recursivecraft.order_not_cancelled";
                    TerminalService.open(player, TerminalService.terminalLinker(player), notice, "orders");
                }
            });
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record ToggleOrderPause(UUID orderId) implements CustomPacketPayload {
        public static final Type<ToggleOrderPause> TYPE = new Type<>(id("toggle_order_pause"));
        public static final StreamCodec<RegistryFriendlyByteBuf, ToggleOrderPause> CODEC =
                StreamCodec.composite(
                        UUIDUtil.STREAM_CODEC, ToggleOrderPause::orderId,
                        ToggleOrderPause::new);

        public static void handle(ToggleOrderPause payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (context.player() instanceof ServerPlayer player) {
                    OrderService.togglePause(player, payload.orderId());
                    TerminalService.open(
                            player, TerminalService.terminalLinker(player), "", "orders");
                }
            });
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** G1：重新开始任务——清理卡住的机器后继续原任务，不新建订单。 */
    public record RestartOrder(UUID orderId) implements CustomPacketPayload {
        public static final Type<RestartOrder> TYPE = new Type<>(id("restart_order"));
        public static final StreamCodec<RegistryFriendlyByteBuf, RestartOrder> CODEC =
                StreamCodec.composite(
                        UUIDUtil.STREAM_CODEC, RestartOrder::orderId,
                        RestartOrder::new);

        public static void handle(RestartOrder payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (context.player() instanceof ServerPlayer player) {
                    String notice = OrderService.restart(player, payload.orderId());
                    TerminalService.open(
                            player, TerminalService.terminalLinker(player), notice, "orders");
                }
            });
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /**
     * 「合成执行」页的加速倍率条：把这一档倍率套到该订单某一步正在工作的机器上。
     *
     * <p>{@code step} 传界面当前选中的步骤；机器位置由服务端按绑定解析，客户端不报坐标。
     * 倍率传 0 表示沿用「自动升一档」的旧行为。
     */
    public record AccelerateOrder(UUID orderId, int step, int factor) implements CustomPacketPayload {
        public static final Type<AccelerateOrder> TYPE = new Type<>(id("accelerate_order"));
        public static final StreamCodec<RegistryFriendlyByteBuf, AccelerateOrder> CODEC = StreamCodec.composite(
                UUIDUtil.STREAM_CODEC, AccelerateOrder::orderId,
                ByteBufCodecs.VAR_INT, AccelerateOrder::step,
                ByteBufCodecs.VAR_INT, AccelerateOrder::factor,
                AccelerateOrder::new);

        public static void handle(AccelerateOrder payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (context.player() instanceof ServerPlayer player) {
                    OrderAccelerationService.accelerate(
                            player, payload.orderId(), payload.step(), payload.factor());
                }
            });
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record RequestOrderDetail(UUID orderId) implements CustomPacketPayload {        public static final Type<RequestOrderDetail> TYPE = new Type<>(id("request_order_detail"));
        public static final StreamCodec<RegistryFriendlyByteBuf, RequestOrderDetail> CODEC = StreamCodec.composite(
                UUIDUtil.STREAM_CODEC, RequestOrderDetail::orderId, RequestOrderDetail::new);

        public static void handle(RequestOrderDetail payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (context.player() instanceof ServerPlayer player) {
                    TerminalService.sendOrderDetail(player, payload.orderId());
                }
            });
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record OpenOrderMachine(UUID orderId, int step) implements CustomPacketPayload {
        public static final Type<OpenOrderMachine> TYPE = new Type<>(id("open_order_machine"));
        public static final StreamCodec<RegistryFriendlyByteBuf, OpenOrderMachine> CODEC = StreamCodec.composite(
                UUIDUtil.STREAM_CODEC, OpenOrderMachine::orderId,
                ByteBufCodecs.VAR_INT, OpenOrderMachine::step,
                OpenOrderMachine::new);

        public static void handle(OpenOrderMachine payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (context.player() instanceof ServerPlayer player) {
                    TerminalService.openOrderMachine(player, payload.orderId(), payload.step());
                }
            });
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record RequestMachineInference(long position, int focusSlot) implements CustomPacketPayload {
        public static final Type<RequestMachineInference> TYPE = new Type<>(id("request_machine_inference"));
        public static final StreamCodec<RegistryFriendlyByteBuf, RequestMachineInference> CODEC =
                StreamCodec.composite(ByteBufCodecs.VAR_LONG, RequestMachineInference::position,
                        ByteBufCodecs.VAR_INT, RequestMachineInference::focusSlot, RequestMachineInference::new);
        public static void handle(RequestMachineInference payload, IPayloadContext context) {
            context.enqueueWork(() -> { if (context.player() instanceof ServerPlayer player)
                MachineInferenceService.sendState(player,BlockPos.of(payload.position()),payload.focusSlot()); });
        }
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record AutoRestockTrade(int containerId, int offerIndex) implements CustomPacketPayload {
        public static final Type<AutoRestockTrade> TYPE = new Type<>(id("auto_restock_trade"));
        public static final StreamCodec<RegistryFriendlyByteBuf, AutoRestockTrade> CODEC =
                StreamCodec.composite(
                        ByteBufCodecs.VAR_INT, AutoRestockTrade::containerId,
                        ByteBufCodecs.VAR_INT, AutoRestockTrade::offerIndex,
                        AutoRestockTrade::new);

        public static void handle(AutoRestockTrade payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (context.player() instanceof ServerPlayer player) {
                    MerchantRestockService.restock(player, payload.containerId(), payload.offerIndex());
                }
            });
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record BulkContainerTransfer(int containerId) implements CustomPacketPayload {
        public static final Type<BulkContainerTransfer> TYPE = new Type<>(id("bulk_container_transfer"));
        public static final StreamCodec<RegistryFriendlyByteBuf, BulkContainerTransfer> CODEC =
                StreamCodec.composite(ByteBufCodecs.VAR_INT,
                        BulkContainerTransfer::containerId, BulkContainerTransfer::new);

        public static void handle(BulkContainerTransfer payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (context.player() instanceof ServerPlayer player) {
                    ContainerTransferService.transfer(player, payload.containerId());
                }
            });
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record RefillVanillaStation(int containerId, String kind) implements CustomPacketPayload {
        public static final Type<RefillVanillaStation> TYPE =
                new Type<>(id("refill_vanilla_station"));
        public static final StreamCodec<RegistryFriendlyByteBuf, RefillVanillaStation> CODEC =
                StreamCodec.composite(
                        ByteBufCodecs.VAR_INT, RefillVanillaStation::containerId,
                        ByteBufCodecs.stringUtf8(32), RefillVanillaStation::kind,
                        RefillVanillaStation::new);

        public static void handle(RefillVanillaStation payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (context.player() instanceof ServerPlayer player) {
                    VanillaStationService.refill(player, payload.containerId(), payload.kind());
                }
            });
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record ContainerAssistFeedback(
            String kind, String status, int first, int second,
            int remaining, int trades) implements CustomPacketPayload {
        public static final Type<ContainerAssistFeedback> TYPE =
                new Type<>(id("container_assist_feedback"));
        public static final StreamCodec<RegistryFriendlyByteBuf, ContainerAssistFeedback> CODEC =
                new StreamCodec<>() {
                    @Override
                    public ContainerAssistFeedback decode(RegistryFriendlyByteBuf buffer) {
                        return new ContainerAssistFeedback(
                                ByteBufCodecs.stringUtf8(32).decode(buffer),
                                ByteBufCodecs.stringUtf8(64).decode(buffer),
                                ByteBufCodecs.VAR_INT.decode(buffer),
                                ByteBufCodecs.VAR_INT.decode(buffer),
                                ByteBufCodecs.VAR_INT.decode(buffer),
                                ByteBufCodecs.VAR_INT.decode(buffer));
                    }

                    @Override
                    public void encode(RegistryFriendlyByteBuf buffer, ContainerAssistFeedback value) {
                        ByteBufCodecs.stringUtf8(32).encode(buffer, value.kind());
                        ByteBufCodecs.stringUtf8(64).encode(buffer, value.status());
                        ByteBufCodecs.VAR_INT.encode(buffer, value.first());
                        ByteBufCodecs.VAR_INT.encode(buffer, value.second());
                        ByteBufCodecs.VAR_INT.encode(buffer, value.remaining());
                        ByteBufCodecs.VAR_INT.encode(buffer, value.trades());
                    }
                };
        public static volatile Consumer<ContainerAssistFeedback> CLIENT_HANDLER = ignored -> { };

        public static void handle(ContainerAssistFeedback payload, IPayloadContext context) {
            context.enqueueWork(() -> CLIENT_HANDLER.accept(payload));
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** Server recipe-cache warmup progress displayed by the client HUD. */
    public record RecipeIndexProgress(int processed, int total) implements CustomPacketPayload {
        public static final Type<RecipeIndexProgress> TYPE = new Type<>(id("recipe_index_progress"));
        public static final StreamCodec<RegistryFriendlyByteBuf, RecipeIndexProgress> CODEC =
                StreamCodec.composite(
                        ByteBufCodecs.VAR_INT, RecipeIndexProgress::processed,
                        ByteBufCodecs.VAR_INT, RecipeIndexProgress::total,
                        RecipeIndexProgress::new);
        public static volatile Consumer<RecipeIndexProgress> CLIENT_HANDLER = ignored -> { };

        public RecipeIndexProgress {
            processed = Math.max(0, processed);
            total = Math.max(0, total);
        }

        public static void handle(RecipeIndexProgress payload, IPayloadContext context) {
            context.enqueueWork(() -> CLIENT_HANDLER.accept(payload));
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record TransferMachineInference(
            String action, long position, String resource,
            int containerId, int menuSlot, int focusSlot, long amount, ItemStack expectedStack) implements CustomPacketPayload {
        public static final Type<TransferMachineInference> TYPE = new Type<>(id("transfer_machine_inference"));
        public static final StreamCodec<RegistryFriendlyByteBuf, TransferMachineInference> CODEC =
                new StreamCodec<>() {
                    @Override
                    public TransferMachineInference decode(RegistryFriendlyByteBuf buffer) {
                        return new TransferMachineInference(
                                ByteBufCodecs.stringUtf8(32).decode(buffer),
                                ByteBufCodecs.VAR_LONG.decode(buffer),
                                RESOURCE_WIRE.decode(buffer),
                                ByteBufCodecs.VAR_INT.decode(buffer),
                                ByteBufCodecs.VAR_INT.decode(buffer),
                                ByteBufCodecs.VAR_INT.decode(buffer),
                                ByteBufCodecs.VAR_LONG.decode(buffer), ItemStack.OPTIONAL_STREAM_CODEC.decode(buffer));
                    }

                    @Override
                    public void encode(RegistryFriendlyByteBuf buffer, TransferMachineInference value) {
                        ByteBufCodecs.stringUtf8(32).encode(buffer, value.action());
                        ByteBufCodecs.VAR_LONG.encode(buffer, value.position());
                        RESOURCE_WIRE.encode(buffer, value.resource());
                        ByteBufCodecs.VAR_INT.encode(buffer, value.containerId());
                        ByteBufCodecs.VAR_INT.encode(buffer, value.menuSlot());
                        ByteBufCodecs.VAR_INT.encode(buffer, value.focusSlot());
                        ByteBufCodecs.VAR_LONG.encode(buffer, value.amount());
                        ItemStack.OPTIONAL_STREAM_CODEC.encode(buffer, value.expectedStack());
                    }
                };

        public static void handle(TransferMachineInference payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (context.player() instanceof ServerPlayer player) {
                    MachineInferenceService.transfer(player, BlockPos.of(payload.position()),
                            payload.action(), payload.resource(),
                            payload.containerId(), payload.menuSlot(), payload.focusSlot(), payload.amount(), payload.expectedStack());
                }
            });
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record InferenceItem(
            String resource, ItemStack stack, String name, int color,
            long amount, boolean accepted, int relevance) {
        public InferenceItem { stack = stack.copyWithCount(1); }
        public static final StreamCodec<RegistryFriendlyByteBuf, InferenceItem> CODEC =
                new StreamCodec<>() {
                    @Override
                    public InferenceItem decode(RegistryFriendlyByteBuf buffer) {
                        return new InferenceItem(
                                RESOURCE_WIRE.decode(buffer),
                                ItemStack.OPTIONAL_STREAM_CODEC.decode(buffer),
                                ByteBufCodecs.stringUtf8(256).decode(buffer),
                                ByteBufCodecs.INT.decode(buffer),
                                ByteBufCodecs.VAR_LONG.decode(buffer),
                                ByteBufCodecs.BOOL.decode(buffer),
                                ByteBufCodecs.VAR_INT.decode(buffer));
                    }

                    @Override
                    public void encode(RegistryFriendlyByteBuf buffer, InferenceItem value) {
                        RESOURCE_WIRE.encode(buffer, value.resource());
                        ItemStack.OPTIONAL_STREAM_CODEC.encode(buffer, value.stack());
                        ByteBufCodecs.stringUtf8(256).encode(buffer, value.name());
                        ByteBufCodecs.INT.encode(buffer, value.color());
                        ByteBufCodecs.VAR_LONG.encode(buffer, value.amount());
                        ByteBufCodecs.BOOL.encode(buffer, value.accepted());
                        ByteBufCodecs.VAR_INT.encode(buffer, value.relevance());
                    }
                };
    }

    public record MachineInferenceState(
            long position, String machine, boolean online, String error, int focusSlot,
            boolean unrestricted, List<InferenceItem> items,
            List<InferenceItem> machineResources) implements CustomPacketPayload {
        public static final Type<MachineInferenceState> TYPE = new Type<>(id("machine_inference_state"));
        public static final StreamCodec<RegistryFriendlyByteBuf, MachineInferenceState> CODEC =
                new StreamCodec<>() {
                    @Override
                    public MachineInferenceState decode(RegistryFriendlyByteBuf buffer) {
                        return new MachineInferenceState(
                                ByteBufCodecs.VAR_LONG.decode(buffer),
                                ByteBufCodecs.stringUtf8(256).decode(buffer),
                                ByteBufCodecs.BOOL.decode(buffer),
                                ByteBufCodecs.stringUtf8(512).decode(buffer),
                                ByteBufCodecs.VAR_INT.decode(buffer),
                                ByteBufCodecs.BOOL.decode(buffer),
                                ByteBufCodecs.collection(ArrayList::new, InferenceItem.CODEC, 4096).decode(buffer),
                                ByteBufCodecs.collection(ArrayList::new, InferenceItem.CODEC, 256).decode(buffer));
                    }

                    @Override
                    public void encode(RegistryFriendlyByteBuf buffer, MachineInferenceState value) {
                        ByteBufCodecs.VAR_LONG.encode(buffer, value.position());
                        ByteBufCodecs.stringUtf8(256).encode(buffer, value.machine());
                        ByteBufCodecs.BOOL.encode(buffer, value.online());
                        ByteBufCodecs.stringUtf8(512).encode(buffer, value.error());
                        ByteBufCodecs.VAR_INT.encode(buffer, value.focusSlot());
                        ByteBufCodecs.BOOL.encode(buffer, value.unrestricted());
                        ByteBufCodecs.collection(ArrayList::new, InferenceItem.CODEC, 4096)
                                .encode(buffer, new ArrayList<>(value.items()));
                        ByteBufCodecs.collection(ArrayList::new, InferenceItem.CODEC, 256)
                                .encode(buffer, new ArrayList<>(value.machineResources()));

                    }
                };
        public static volatile Consumer<MachineInferenceState> CLIENT_HANDLER = ignored -> { };

        public MachineInferenceState {
            items = List.copyOf(items);
            machineResources = List.copyOf(machineResources);
        }

        public static void handle(MachineInferenceState payload, IPayloadContext context) {
            context.enqueueWork(() -> CLIENT_HANDLER.accept(payload));
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record MaterialView(String item, long amount) {
        public static final StreamCodec<RegistryFriendlyByteBuf, MaterialView> CODEC = StreamCodec.composite(
                RESOURCE_WIRE, MaterialView::item,
                ByteBufCodecs.VAR_LONG, MaterialView::amount,
                MaterialView::new);
    }

    public record SavedPlanView(
            UUID id, String target, long count, boolean ready, List<MaterialView> missing) {
        public static final StreamCodec<RegistryFriendlyByteBuf, SavedPlanView> CODEC = new StreamCodec<>() {
            @Override
            public SavedPlanView decode(RegistryFriendlyByteBuf buffer) {
                return new SavedPlanView(
                        UUIDUtil.STREAM_CODEC.decode(buffer),
                        RESOURCE_WIRE.decode(buffer),
                        ByteBufCodecs.VAR_LONG.decode(buffer),
                        ByteBufCodecs.BOOL.decode(buffer),
                        ByteBufCodecs.collection(ArrayList::new, MaterialView.CODEC, 1024).decode(buffer));
            }

            @Override
            public void encode(RegistryFriendlyByteBuf buffer, SavedPlanView value) {
                UUIDUtil.STREAM_CODEC.encode(buffer, value.id());
                RESOURCE_WIRE.encode(buffer, value.target());
                ByteBufCodecs.VAR_LONG.encode(buffer, value.count());
                ByteBufCodecs.BOOL.encode(buffer, value.ready());
                ByteBufCodecs.collection(ArrayList::new, MaterialView.CODEC, 1024)
                        .encode(buffer, new ArrayList<>(value.missing()));
            }
        };

        public SavedPlanView { missing = List.copyOf(missing); }
    }

    public record StepView(String recipe, String family, String output, long operations, long outputPerCraft) {
        public static final StreamCodec<RegistryFriendlyByteBuf, StepView> CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(256), StepView::recipe,
                ByteBufCodecs.stringUtf8(256), StepView::family,
                RESOURCE_WIRE, StepView::output,
                ByteBufCodecs.VAR_LONG, StepView::operations,
                ByteBufCodecs.VAR_LONG, StepView::outputPerCraft,
                StepView::new);
    }

    public record RecipeChoiceView(
            String recipe, String family, List<String> inputs, List<Long> inputAmounts,
            int outputCount, List<ExternalOutputView> byproducts) {
        // These are planner recipe lists, not the 18 slots in the terminal's smelting panel.
        // Complex recipes can contain many more inputs; encode and decode must share the limit.
        private static final int MAX_RECIPE_ENTRIES = 4096;
        public static final StreamCodec<RegistryFriendlyByteBuf, RecipeChoiceView> CODEC = new StreamCodec<>() {
            @Override
            public RecipeChoiceView decode(RegistryFriendlyByteBuf buffer) {
                return new RecipeChoiceView(
                        ByteBufCodecs.stringUtf8(256).decode(buffer),
                        ByteBufCodecs.stringUtf8(256).decode(buffer),
                        ByteBufCodecs.collection(ArrayList::new, RESOURCE_WIRE, MAX_RECIPE_ENTRIES).decode(buffer),
                        ByteBufCodecs.collection(ArrayList::new, ByteBufCodecs.VAR_LONG, MAX_RECIPE_ENTRIES).decode(buffer),
                        ByteBufCodecs.VAR_INT.decode(buffer),
                        ByteBufCodecs.collection(ArrayList::new, ExternalOutputView.CODEC, MAX_RECIPE_ENTRIES).decode(buffer));
            }

            @Override
            public void encode(RegistryFriendlyByteBuf buffer, RecipeChoiceView value) {
                ByteBufCodecs.stringUtf8(256).encode(buffer, value.recipe());
                ByteBufCodecs.stringUtf8(256).encode(buffer, value.family());
                ByteBufCodecs.collection(ArrayList::new, RESOURCE_WIRE, MAX_RECIPE_ENTRIES)
                        .encode(buffer, new ArrayList<>(value.inputs()));
                ByteBufCodecs.collection(ArrayList::new, ByteBufCodecs.VAR_LONG, MAX_RECIPE_ENTRIES)
                        .encode(buffer, new ArrayList<>(value.inputAmounts()));
                ByteBufCodecs.VAR_INT.encode(buffer, value.outputCount());
                ByteBufCodecs.collection(ArrayList::new, ExternalOutputView.CODEC, MAX_RECIPE_ENTRIES)
                        .encode(buffer, new ArrayList<>(value.byproducts()));
            }
        };

        public RecipeChoiceView {
            inputs = List.copyOf(inputs);
            inputAmounts = List.copyOf(inputAmounts);
            byproducts = List.copyOf(byproducts);
        }
    }

    public record TreeNodeView(
            int id,
            int parent,
            int depth,
            String item,
            long required,
            long available,
            long stockUsed,
            long missing,
            long operations,
            long outputPerCraft,
            String recipe,
            String family,
            String ingredientKey,
            List<String> alternatives,
            List<RecipeChoiceView> recipes,
            boolean cycle,
            boolean pruned,
            boolean deferred) {
        public static final StreamCodec<RegistryFriendlyByteBuf, TreeNodeView> CODEC = new StreamCodec<>() {
            @Override
            public TreeNodeView decode(RegistryFriendlyByteBuf buffer) {
                return new TreeNodeView(
                        ByteBufCodecs.VAR_INT.decode(buffer),
                        ByteBufCodecs.VAR_INT.decode(buffer),
                        ByteBufCodecs.VAR_INT.decode(buffer),
                        RESOURCE_WIRE.decode(buffer),
                        ByteBufCodecs.VAR_LONG.decode(buffer),
                        ByteBufCodecs.VAR_LONG.decode(buffer),
                        ByteBufCodecs.VAR_LONG.decode(buffer),
                        ByteBufCodecs.VAR_LONG.decode(buffer),
                        ByteBufCodecs.VAR_LONG.decode(buffer),
                        ByteBufCodecs.VAR_LONG.decode(buffer),
                        ByteBufCodecs.stringUtf8(256).decode(buffer),
                        ByteBufCodecs.stringUtf8(256).decode(buffer),
                        RESOURCE_WIRE.decode(buffer),
                        ByteBufCodecs.collection(ArrayList::new, RESOURCE_WIRE, 128).decode(buffer),
                        ByteBufCodecs.collection(ArrayList::new, RecipeChoiceView.CODEC, 64).decode(buffer),
                        ByteBufCodecs.BOOL.decode(buffer),
                        ByteBufCodecs.BOOL.decode(buffer),
                        ByteBufCodecs.BOOL.decode(buffer));
            }

            @Override
            public void encode(RegistryFriendlyByteBuf buffer, TreeNodeView value) {
                ByteBufCodecs.VAR_INT.encode(buffer, value.id());
                ByteBufCodecs.VAR_INT.encode(buffer, value.parent());
                ByteBufCodecs.VAR_INT.encode(buffer, value.depth());
                RESOURCE_WIRE.encode(buffer, value.item());
                ByteBufCodecs.VAR_LONG.encode(buffer, value.required());
                ByteBufCodecs.VAR_LONG.encode(buffer, value.available());
                ByteBufCodecs.VAR_LONG.encode(buffer, value.stockUsed());
                ByteBufCodecs.VAR_LONG.encode(buffer, value.missing());
                ByteBufCodecs.VAR_LONG.encode(buffer, value.operations());
                ByteBufCodecs.VAR_LONG.encode(buffer, value.outputPerCraft());
                ByteBufCodecs.stringUtf8(256).encode(buffer, value.recipe());
                ByteBufCodecs.stringUtf8(256).encode(buffer, value.family());
                RESOURCE_WIRE.encode(buffer, value.ingredientKey());
                ByteBufCodecs.collection(ArrayList::new, RESOURCE_WIRE, 128)
                        .encode(buffer, new ArrayList<>(value.alternatives()));
                ByteBufCodecs.collection(ArrayList::new, RecipeChoiceView.CODEC, 64)
                        .encode(buffer, new ArrayList<>(value.recipes()));
                ByteBufCodecs.BOOL.encode(buffer, value.cycle());
                ByteBufCodecs.BOOL.encode(buffer, value.pruned());
                ByteBufCodecs.BOOL.encode(buffer, value.deferred());
            }
        };
    }

    public record PlanPreview(
            String target,
            long count,
            boolean craftable,
            boolean complete,
            int pendingNodes,
            String error,
            List<MaterialView> missing,
            List<StepView> steps,
            List<TreeNodeView> nodes,
            List<String> expanded,
            boolean gooAutoRefill, boolean manualMode, boolean searching, String searchStopReason,
            boolean ignoreItemComponents, long clientRequestId, boolean reserveSeeds, boolean hasCycles,
            List<MaterialView> requiredMaterials) implements CustomPacketPayload {
        public PlanPreview(String target,long count,boolean craftable,boolean complete,int pendingNodes,String error,
                List<MaterialView> missing,List<StepView> steps,List<TreeNodeView> nodes,List<String> expanded,
                boolean gooAutoRefill,boolean manualMode,boolean searching,String searchStopReason,
                boolean ignoreItemComponents,long clientRequestId,boolean reserveSeeds,boolean hasCycles) {
            this(target,count,craftable,complete,pendingNodes,error,missing,steps,nodes,expanded,
                    gooAutoRefill,manualMode,searching,searchStopReason,ignoreItemComponents,clientRequestId,reserveSeeds,hasCycles,List.of());
        }
        public PlanPreview withRequiredMaterials(List<MaterialView> required) {
            return new PlanPreview(target,count,craftable,complete,pendingNodes,error,missing,steps,nodes,expanded,
                    gooAutoRefill,manualMode,searching,searchStopReason,ignoreItemComponents,clientRequestId,reserveSeeds,hasCycles,required);
        }
        public PlanPreview(String target,long count,boolean craftable,boolean complete,int pendingNodes,String error,
                List<MaterialView> missing,List<StepView> steps,List<TreeNodeView> nodes,List<String> expanded,
                boolean gooAutoRefill,boolean manualMode,boolean searching,String searchStopReason,
                boolean ignoreItemComponents,long clientRequestId) {
            this(target,count,craftable,complete,pendingNodes,error,missing,steps,nodes,expanded,
                    gooAutoRefill,manualMode,searching,searchStopReason,ignoreItemComponents,clientRequestId,true,false);
        }
        public PlanPreview withSeedPolicy(boolean reserve,boolean cycles) {
            return new PlanPreview(target,count,craftable,complete,pendingNodes,error,missing,steps,nodes,expanded,
                    gooAutoRefill,manualMode,searching,searchStopReason,ignoreItemComponents,clientRequestId,reserve,cycles,requiredMaterials);
        }
        public PlanPreview(String target,long count,boolean craftable,boolean complete,int pendingNodes,String error,
                List<MaterialView> missing,List<StepView> steps,List<TreeNodeView> nodes,List<String> expanded,
                boolean gooAutoRefill,boolean manualMode,boolean searching,String searchStopReason,boolean ignoreItemComponents) {
            this(target,count,craftable,complete,pendingNodes,error,missing,steps,nodes,expanded,
                    gooAutoRefill,manualMode,searching,searchStopReason,ignoreItemComponents,0);
        }
        public PlanPreview withClientRequestId(long id) {
            return new PlanPreview(target,count,craftable,complete,pendingNodes,error,missing,steps,nodes,expanded,
                    gooAutoRefill,manualMode,searching,searchStopReason,ignoreItemComponents,id,reserveSeeds,hasCycles,requiredMaterials);
        }
        public PlanPreview(String target,long count,boolean craftable,boolean complete,int pendingNodes,String error,
                List<MaterialView> missing,List<StepView> steps,List<TreeNodeView> nodes,List<String> expanded,
                boolean gooAutoRefill,boolean manualMode,boolean searching,String searchStopReason) {
            this(target,count,craftable,complete,pendingNodes,error,missing,steps,nodes,expanded,
                    gooAutoRefill,manualMode,searching,searchStopReason,false);
        }
        public PlanPreview(String target,long count,boolean craftable,boolean complete,int pendingNodes,String error,
                List<MaterialView> missing,List<StepView> steps,List<TreeNodeView> nodes,List<String> expanded,boolean gooAutoRefill,boolean manualMode) {
            this(target,count,craftable,complete,pendingNodes,error,missing,steps,nodes,expanded,gooAutoRefill,manualMode,false,"",false);
        }
        public PlanPreview(String target,long count,boolean craftable,boolean complete,int pendingNodes,String error,
                List<MaterialView> missing,List<StepView> steps,List<TreeNodeView> nodes,List<String> expanded,boolean gooAutoRefill) {
            this(target,count,craftable,complete,pendingNodes,error,missing,steps,nodes,expanded,gooAutoRefill,false);
        }
        public static final Type<PlanPreview> TYPE = new Type<>(id("plan_preview"));
        public static final StreamCodec<RegistryFriendlyByteBuf, PlanPreview> CODEC = new StreamCodec<>() {
            @Override
            public PlanPreview decode(RegistryFriendlyByteBuf buffer) {
                return new PlanPreview(
                        RESOURCE_WIRE.decode(buffer),
                        ByteBufCodecs.VAR_LONG.decode(buffer),
                        ByteBufCodecs.BOOL.decode(buffer),
                        ByteBufCodecs.BOOL.decode(buffer),
                        ByteBufCodecs.VAR_INT.decode(buffer),
                        ByteBufCodecs.stringUtf8(512).decode(buffer),
                        ByteBufCodecs.collection(ArrayList::new, MaterialView.CODEC, 8_192).decode(buffer),
                        ByteBufCodecs.collection(ArrayList::new, StepView.CODEC, 16_384).decode(buffer),
                        ByteBufCodecs.collection(ArrayList::new, TreeNodeView.CODEC, Integer.MAX_VALUE).decode(buffer),
                        ByteBufCodecs.collection(ArrayList::new, RESOURCE_WIRE, 512)
                                .decode(buffer),
                        ByteBufCodecs.BOOL.decode(buffer), ByteBufCodecs.BOOL.decode(buffer), ByteBufCodecs.BOOL.decode(buffer),
                        buffer.readUtf(128), ByteBufCodecs.BOOL.decode(buffer), buffer.readVarLong(),buffer.readBoolean(),buffer.readBoolean(),
                        ByteBufCodecs.collection(ArrayList::new, MaterialView.CODEC,65_536).decode(buffer));
            }

            @Override
            public void encode(RegistryFriendlyByteBuf buffer, PlanPreview value) {
                RESOURCE_WIRE.encode(buffer, value.target());
                ByteBufCodecs.VAR_LONG.encode(buffer, value.count());
                ByteBufCodecs.BOOL.encode(buffer, value.craftable());
                ByteBufCodecs.BOOL.encode(buffer, value.complete());
                ByteBufCodecs.VAR_INT.encode(buffer, value.pendingNodes());
                ByteBufCodecs.stringUtf8(512).encode(buffer, value.error());
                ByteBufCodecs.collection(ArrayList::new, MaterialView.CODEC, 8_192)
                        .encode(buffer, new ArrayList<>(value.missing()));
                ByteBufCodecs.collection(ArrayList::new, StepView.CODEC, 16_384)
                        .encode(buffer, new ArrayList<>(value.steps()));
                ByteBufCodecs.collection(ArrayList::new, TreeNodeView.CODEC, Integer.MAX_VALUE)
                        .encode(buffer, new ArrayList<>(value.nodes()));
                ByteBufCodecs.collection(ArrayList::new, RESOURCE_WIRE, 512)
                        .encode(buffer, new ArrayList<>(value.expanded()));
                ByteBufCodecs.BOOL.encode(buffer, value.gooAutoRefill());
                ByteBufCodecs.BOOL.encode(buffer,value.manualMode());
                ByteBufCodecs.BOOL.encode(buffer,value.searching());buffer.writeUtf(value.searchStopReason(),128);
                ByteBufCodecs.BOOL.encode(buffer,value.ignoreItemComponents());
                buffer.writeVarLong(value.clientRequestId());
                buffer.writeBoolean(value.reserveSeeds());buffer.writeBoolean(value.hasCycles());
                ByteBufCodecs.collection(ArrayList::new, MaterialView.CODEC,65_536).encode(buffer,new ArrayList<>(value.requiredMaterials()));
            }
        };
        public static volatile Consumer<PlanPreview> CLIENT_HANDLER = ignored -> {
        };

        public static void handle(PlanPreview payload, IPayloadContext context) {
            context.enqueueWork(() -> CLIENT_HANDLER.accept(payload));
        }

        public PlanPreview {
            requiredMaterials=List.copyOf(requiredMaterials);
            missing = List.copyOf(missing);
            steps = List.copyOf(steps);
            nodes = List.copyOf(nodes);
            expanded = List.copyOf(expanded);
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record SubmitBranchOrder(String resource, int occurrence) implements CustomPacketPayload {
        public static final Type<SubmitBranchOrder> TYPE = new Type<>(id("submit_branch_order"));
        public static final StreamCodec<RegistryFriendlyByteBuf, SubmitBranchOrder> CODEC = StreamCodec.composite(
                RESOURCE_WIRE, SubmitBranchOrder::resource,
                ByteBufCodecs.VAR_INT, SubmitBranchOrder::occurrence,
                SubmitBranchOrder::new);
        public static void handle(SubmitBranchOrder payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (context.player() instanceof ServerPlayer player)
                    TerminalService.submitBranch(player, payload.resource(), payload.occurrence());
            });
        }
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** Large manual trees are sent in bounded pieces and committed only after every piece arrives. */
    public record PlanPreviewSegment(long batchId, int index, int total, PlanPreview part)
            implements CustomPacketPayload {
        public static final Type<PlanPreviewSegment> TYPE = new Type<>(id("plan_preview_segment"));
        public static final StreamCodec<RegistryFriendlyByteBuf, PlanPreviewSegment> CODEC = new StreamCodec<>() {
            @Override public PlanPreviewSegment decode(RegistryFriendlyByteBuf buffer) {
                return new PlanPreviewSegment(ByteBufCodecs.VAR_LONG.decode(buffer),
                        ByteBufCodecs.VAR_INT.decode(buffer), ByteBufCodecs.VAR_INT.decode(buffer),
                        PlanPreview.CODEC.decode(buffer));
            }
            @Override public void encode(RegistryFriendlyByteBuf buffer, PlanPreviewSegment value) {
                ByteBufCodecs.VAR_LONG.encode(buffer, value.batchId());
                ByteBufCodecs.VAR_INT.encode(buffer, value.index());
                ByteBufCodecs.VAR_INT.encode(buffer, value.total());
                PlanPreview.CODEC.encode(buffer, value.part());
            }
        };
        public static volatile Consumer<PlanPreviewSegment> CLIENT_HANDLER = ignored -> { };
        public static void handle(PlanPreviewSegment payload, IPayloadContext context) {
            context.enqueueWork(() -> CLIENT_HANDLER.accept(payload));
        }
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record PlanChecklist(
            String key, String target, long count, boolean ready,
            String error, List<MaterialView> missing) implements CustomPacketPayload {
        public static final Type<PlanChecklist> TYPE = new Type<>(id("plan_checklist"));
        public static final StreamCodec<RegistryFriendlyByteBuf, PlanChecklist> CODEC =
                new StreamCodec<>() {
                    @Override
                    public PlanChecklist decode(RegistryFriendlyByteBuf buffer) {
                        return new PlanChecklist(
                                ByteBufCodecs.stringUtf8(64).decode(buffer),
                                RESOURCE_WIRE.decode(buffer),
                                ByteBufCodecs.VAR_LONG.decode(buffer),
                                ByteBufCodecs.BOOL.decode(buffer),
                                ByteBufCodecs.stringUtf8(512).decode(buffer),
                                ByteBufCodecs.collection(
                                        ArrayList::new, MaterialView.CODEC, 4096).decode(buffer));
                    }

                    @Override
                    public void encode(RegistryFriendlyByteBuf buffer, PlanChecklist value) {
                        ByteBufCodecs.stringUtf8(64).encode(buffer, value.key());
                        RESOURCE_WIRE.encode(buffer, value.target());
                        ByteBufCodecs.VAR_LONG.encode(buffer, value.count());
                        ByteBufCodecs.BOOL.encode(buffer, value.ready());
                        ByteBufCodecs.stringUtf8(512).encode(buffer, value.error());
                        ByteBufCodecs.collection(ArrayList::new, MaterialView.CODEC, 4096)
                                .encode(buffer, new ArrayList<>(value.missing()));
                    }
                };
        public static volatile Consumer<PlanChecklist> CLIENT_HANDLER = ignored -> { };

        public PlanChecklist {
            missing = List.copyOf(missing);
        }

        public static void handle(PlanChecklist payload, IPayloadContext context) {
            context.enqueueWork(() -> CLIENT_HANDLER.accept(payload));
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record OrderCompleted(String target, long count) implements CustomPacketPayload {
        public static final Type<OrderCompleted> TYPE = new Type<>(id("order_completed"));
        public static final StreamCodec<RegistryFriendlyByteBuf, OrderCompleted> CODEC = StreamCodec.composite(
                RESOURCE_WIRE, OrderCompleted::target,
                ByteBufCodecs.VAR_LONG, OrderCompleted::count,
                OrderCompleted::new);
        public static volatile Consumer<OrderCompleted> CLIENT_HANDLER = ignored -> {
        };

        public static void handle(OrderCompleted payload, IPayloadContext context) {
            context.enqueueWork(() -> CLIENT_HANDLER.accept(payload));
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record SavedPlanReady(UUID id, String target, long count) implements CustomPacketPayload {
        public static final Type<SavedPlanReady> TYPE = new Type<>(CraftlinePayloads.id("saved_plan_ready"));
        public static final StreamCodec<RegistryFriendlyByteBuf, SavedPlanReady> CODEC = StreamCodec.composite(
                UUIDUtil.STREAM_CODEC, SavedPlanReady::id,
                RESOURCE_WIRE, SavedPlanReady::target,
                ByteBufCodecs.VAR_LONG, SavedPlanReady::count,
                SavedPlanReady::new);
        public static volatile Consumer<SavedPlanReady> CLIENT_HANDLER = ignored -> { };

        public static void handle(SavedPlanReady payload, IPayloadContext context) {
            context.enqueueWork(() -> CLIENT_HANDLER.accept(payload));
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** Missing FTB task choices that should be surfaced through JEI's native bookmarks. */
    public record FtbQuestMissing(List<ItemStack> choices, long missing) implements CustomPacketPayload {
        public static final Type<FtbQuestMissing> TYPE = new Type<>(id("ftb_quest_missing"));
        public static final StreamCodec<RegistryFriendlyByteBuf, FtbQuestMissing> CODEC =
                new StreamCodec<>() {
                    @Override
                    public FtbQuestMissing decode(RegistryFriendlyByteBuf buffer) {
                        List<ItemStack> values = ByteBufCodecs.collection(
                                ArrayList::new, ItemStack.STREAM_CODEC, 16).decode(buffer);
                        return new FtbQuestMissing(values, ByteBufCodecs.VAR_LONG.decode(buffer));
                    }

                    @Override
                    public void encode(RegistryFriendlyByteBuf buffer, FtbQuestMissing value) {
                        ByteBufCodecs.collection(ArrayList::new, ItemStack.STREAM_CODEC, 16)
                                .encode(buffer, new ArrayList<>(value.choices()));
                        ByteBufCodecs.VAR_LONG.encode(buffer, value.missing());
                    }
                };
        public static volatile Consumer<FtbQuestMissing> CLIENT_HANDLER = ignored -> { };

        public FtbQuestMissing {
            choices = choices.stream().filter(stack -> !stack.isEmpty())
                    .limit(16).map(stack -> stack.copyWithCount(1)).toList();
            missing = Math.max(0, missing);
        }

        public static void handle(FtbQuestMissing payload, IPayloadContext context) {
            context.enqueueWork(() -> CLIENT_HANDLER.accept(payload));
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record BindingView(String dimension, long position, String block, String families) {
        public static final StreamCodec<RegistryFriendlyByteBuf, BindingView> CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(256), BindingView::dimension,
                ByteBufCodecs.VAR_LONG, BindingView::position,
                ByteBufCodecs.stringUtf8(256), BindingView::block,
                ByteBufCodecs.stringUtf8(1024), BindingView::families,
                BindingView::new);
    }

    public record OrderView(
            UUID id,
            String target,
            long requested,
            String status,
            String message,
            int currentStep,
            int totalSteps,
            long completedOperations,
            long stepOperations,
            boolean cancellable,
            int acceleration) {
        public static final StreamCodec<RegistryFriendlyByteBuf, OrderView> CODEC = new StreamCodec<>() {
            @Override
            public OrderView decode(RegistryFriendlyByteBuf buffer) {
                return new OrderView(
                        UUIDUtil.STREAM_CODEC.decode(buffer),
                        RESOURCE_WIRE.decode(buffer),
                        ByteBufCodecs.VAR_LONG.decode(buffer),
                        ByteBufCodecs.stringUtf8(64).decode(buffer),
                        ByteBufCodecs.stringUtf8(512).decode(buffer),
                        ByteBufCodecs.VAR_INT.decode(buffer),
                        ByteBufCodecs.VAR_INT.decode(buffer),
                        ByteBufCodecs.VAR_LONG.decode(buffer),
                        ByteBufCodecs.VAR_LONG.decode(buffer),
                        ByteBufCodecs.BOOL.decode(buffer),
                        ByteBufCodecs.VAR_INT.decode(buffer));
            }

            @Override
            public void encode(RegistryFriendlyByteBuf buffer, OrderView value) {
                UUIDUtil.STREAM_CODEC.encode(buffer, value.id());
                RESOURCE_WIRE.encode(buffer, value.target());
                ByteBufCodecs.VAR_LONG.encode(buffer, value.requested());
                ByteBufCodecs.stringUtf8(64).encode(buffer, value.status());
                ByteBufCodecs.stringUtf8(512).encode(buffer, value.message());
                ByteBufCodecs.VAR_INT.encode(buffer, value.currentStep());
                ByteBufCodecs.VAR_INT.encode(buffer, value.totalSteps());
                ByteBufCodecs.VAR_LONG.encode(buffer, value.completedOperations());
                ByteBufCodecs.VAR_LONG.encode(buffer, value.stepOperations());
                ByteBufCodecs.BOOL.encode(buffer, value.cancellable());
                ByteBufCodecs.VAR_INT.encode(buffer, value.acceleration());
            }
        };
    }

    public record OrderStepDetail(
            int index,
            String recipe,
            String family,
            String output,
            long outputAmount,
            long operations,
            long completedOperations,
            long inFlightOperations,
            int machineCount,
            String status,
            String machineDimension,
            long machinePosition,
            String machineBlock,
            boolean monitorable,
            long returnedAmount, String supplySummary) {
        public OrderStepDetail(int index, String recipe, String family, String output, long outputAmount,
                long operations, long completedOperations, long inFlightOperations, int machineCount, String status,
                String machineDimension, long machinePosition, String machineBlock, boolean monitorable, long returnedAmount) {
            this(index, recipe, family, output, outputAmount, operations, completedOperations, inFlightOperations,
                    machineCount, status, machineDimension, machinePosition, machineBlock, monitorable, returnedAmount, "");
        }
        public static final StreamCodec<RegistryFriendlyByteBuf, OrderStepDetail> CODEC = new StreamCodec<>() {
            @Override
            public OrderStepDetail decode(RegistryFriendlyByteBuf buffer) {
                return new OrderStepDetail(
                        ByteBufCodecs.VAR_INT.decode(buffer),
                        ByteBufCodecs.stringUtf8(256).decode(buffer),
                        ByteBufCodecs.stringUtf8(256).decode(buffer),
                        RESOURCE_WIRE.decode(buffer),
                        ByteBufCodecs.VAR_LONG.decode(buffer),
                        ByteBufCodecs.VAR_LONG.decode(buffer),
                        ByteBufCodecs.VAR_LONG.decode(buffer),
                        ByteBufCodecs.VAR_LONG.decode(buffer),
                        ByteBufCodecs.VAR_INT.decode(buffer),
                        ByteBufCodecs.stringUtf8(64).decode(buffer),
                        ByteBufCodecs.stringUtf8(256).decode(buffer),
                        ByteBufCodecs.VAR_LONG.decode(buffer),
                        ByteBufCodecs.stringUtf8(256).decode(buffer),
                        ByteBufCodecs.BOOL.decode(buffer), ByteBufCodecs.VAR_LONG.decode(buffer), ByteBufCodecs.stringUtf8(8192).decode(buffer));
            }

            @Override
            public void encode(RegistryFriendlyByteBuf buffer, OrderStepDetail value) {
                ByteBufCodecs.VAR_INT.encode(buffer, value.index());
                ByteBufCodecs.stringUtf8(256).encode(buffer, value.recipe());
                ByteBufCodecs.stringUtf8(256).encode(buffer, value.family());
                RESOURCE_WIRE.encode(buffer, value.output());
                ByteBufCodecs.VAR_LONG.encode(buffer, value.outputAmount());
                ByteBufCodecs.VAR_LONG.encode(buffer, value.operations());
                ByteBufCodecs.VAR_LONG.encode(buffer, value.completedOperations());
                ByteBufCodecs.VAR_LONG.encode(buffer, value.inFlightOperations());
                ByteBufCodecs.VAR_INT.encode(buffer, value.machineCount());
                ByteBufCodecs.stringUtf8(64).encode(buffer, value.status());
                ByteBufCodecs.stringUtf8(256).encode(buffer, value.machineDimension());
                ByteBufCodecs.VAR_LONG.encode(buffer, value.machinePosition());
                ByteBufCodecs.stringUtf8(256).encode(buffer, value.machineBlock());
                ByteBufCodecs.BOOL.encode(buffer, value.monitorable());
                ByteBufCodecs.VAR_LONG.encode(buffer, value.returnedAmount());
                ByteBufCodecs.stringUtf8(8192).encode(buffer, value.supplySummary());
            }
        };
    }

    public record OrderDetail(
            UUID id,
            String target,
            long requested,
            String status,
            String message,
            int currentStep,
            List<OrderStepDetail> steps,
            long elapsedTicks,
            long inputWaitTicks,
            long machineWaitTicks,
            long networkWaitTicks,
            long runningTicks,
            long powerSamples,
            double averagePower,
            double peakPower) implements CustomPacketPayload {
        public static final Type<OrderDetail> TYPE = new Type<>(CraftlinePayloads.id("order_detail"));
        public static final StreamCodec<RegistryFriendlyByteBuf, OrderDetail> CODEC = new StreamCodec<>() {
            @Override
            public OrderDetail decode(RegistryFriendlyByteBuf buffer) {
                return new OrderDetail(
                        UUIDUtil.STREAM_CODEC.decode(buffer),
                        RESOURCE_WIRE.decode(buffer),
                        ByteBufCodecs.VAR_LONG.decode(buffer),
                        ByteBufCodecs.stringUtf8(64).decode(buffer),
                        ByteBufCodecs.stringUtf8(512).decode(buffer),
                        ByteBufCodecs.VAR_INT.decode(buffer),
                        ByteBufCodecs.collection(ArrayList::new, OrderStepDetail.CODEC, 4096).decode(buffer),
                        ByteBufCodecs.VAR_LONG.decode(buffer), ByteBufCodecs.VAR_LONG.decode(buffer),
                        ByteBufCodecs.VAR_LONG.decode(buffer), ByteBufCodecs.VAR_LONG.decode(buffer),
                        ByteBufCodecs.VAR_LONG.decode(buffer), ByteBufCodecs.VAR_LONG.decode(buffer),
                        ByteBufCodecs.DOUBLE.decode(buffer), ByteBufCodecs.DOUBLE.decode(buffer));
            }

            @Override
            public void encode(RegistryFriendlyByteBuf buffer, OrderDetail value) {
                UUIDUtil.STREAM_CODEC.encode(buffer, value.id());
                RESOURCE_WIRE.encode(buffer, value.target());
                ByteBufCodecs.VAR_LONG.encode(buffer, value.requested());
                ByteBufCodecs.stringUtf8(64).encode(buffer, value.status());
                ByteBufCodecs.stringUtf8(512).encode(buffer, value.message());
                ByteBufCodecs.VAR_INT.encode(buffer, value.currentStep());
                ByteBufCodecs.collection(ArrayList::new, OrderStepDetail.CODEC, 4096)
                        .encode(buffer, new ArrayList<>(value.steps()));
                ByteBufCodecs.VAR_LONG.encode(buffer, value.elapsedTicks());
                ByteBufCodecs.VAR_LONG.encode(buffer, value.inputWaitTicks());
                ByteBufCodecs.VAR_LONG.encode(buffer, value.machineWaitTicks());
                ByteBufCodecs.VAR_LONG.encode(buffer, value.networkWaitTicks());
                ByteBufCodecs.VAR_LONG.encode(buffer, value.runningTicks());
                ByteBufCodecs.VAR_LONG.encode(buffer, value.powerSamples());
                ByteBufCodecs.DOUBLE.encode(buffer, value.averagePower());
                ByteBufCodecs.DOUBLE.encode(buffer, value.peakPower());
            }
        };
        public static volatile Consumer<OrderDetail> CLIENT_HANDLER = ignored -> {
        };

        public OrderDetail {
            steps = List.copyOf(steps);
        }

        public static void handle(OrderDetail payload, IPayloadContext context) {
            context.enqueueWork(() -> CLIENT_HANDLER.accept(payload));
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record TerminalState(
            String anchor,
            boolean online,
            List<BindingView> bindings,
            List<OrderView> orders,
            String notice,
            String page,
            List<InventoryItem> inventory,
            List<SavedPlanView> savedPlans, long clientRequestId) implements CustomPacketPayload {
        public TerminalState(String anchor, boolean online, List<BindingView> bindings, List<OrderView> orders,
                String notice, String page, List<InventoryItem> inventory, List<SavedPlanView> savedPlans) {
            this(anchor, online, bindings, orders, notice, page, inventory, savedPlans, 0);
        }
        public TerminalState withClientRequestId(long id) {
            return new TerminalState(anchor, online, bindings, orders, notice, page, inventory, savedPlans, id);
        }
        public static final Type<TerminalState> TYPE = new Type<>(id("terminal_state"));
        public static final StreamCodec<RegistryFriendlyByteBuf, TerminalState> CODEC = new StreamCodec<>() {
            @Override
            public TerminalState decode(RegistryFriendlyByteBuf buffer) {
                return new TerminalState(
                        ByteBufCodecs.stringUtf8(512).decode(buffer),
                        ByteBufCodecs.BOOL.decode(buffer),
                        ByteBufCodecs.collection(ArrayList::new, BindingView.CODEC, 256).decode(buffer),
                        ByteBufCodecs.collection(ArrayList::new, OrderView.CODEC, 128).decode(buffer),
                        ByteBufCodecs.stringUtf8(512).decode(buffer),
                        ByteBufCodecs.stringUtf8(32).decode(buffer),
                        ByteBufCodecs.collection(ArrayList::new, InventoryItem.CODEC, 4096).decode(buffer),
                        ByteBufCodecs.collection(ArrayList::new, SavedPlanView.CODEC, 128).decode(buffer), buffer.readVarLong());
            }

            @Override
            public void encode(RegistryFriendlyByteBuf buffer, TerminalState value) {
                ByteBufCodecs.stringUtf8(512).encode(buffer, value.anchor());
                ByteBufCodecs.BOOL.encode(buffer, value.online());
                ByteBufCodecs.collection(ArrayList::new, BindingView.CODEC, 256)
                        .encode(buffer, new ArrayList<>(value.bindings()));
                ByteBufCodecs.collection(ArrayList::new, OrderView.CODEC, 128)
                        .encode(buffer, new ArrayList<>(value.orders()));
                ByteBufCodecs.stringUtf8(512).encode(buffer, value.notice());
                ByteBufCodecs.stringUtf8(32).encode(buffer, value.page());
                ByteBufCodecs.collection(ArrayList::new, InventoryItem.CODEC, 4096)
                        .encode(buffer, new ArrayList<>(value.inventory()));
                ByteBufCodecs.collection(ArrayList::new, SavedPlanView.CODEC, 128)
                        .encode(buffer, new ArrayList<>(value.savedPlans()));
                buffer.writeVarLong(value.clientRequestId());
            }
        };
        public static volatile Consumer<TerminalState> CLIENT_HANDLER = ignored -> {
        };

        public TerminalState {
            bindings = List.copyOf(bindings);
            orders = List.copyOf(orders);
            inventory = List.copyOf(inventory);
            savedPlans = List.copyOf(savedPlans);
        }

        public static void handle(TerminalState payload, IPayloadContext context) {
            context.enqueueWork(() -> CLIENT_HANDLER.accept(payload));
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record InventoryItem(ItemStack stack, long amount) {
        public InventoryItem {
            stack = stack.copyWithCount(1);
        }

        public static final StreamCodec<RegistryFriendlyByteBuf, InventoryItem> CODEC = new StreamCodec<>() {
            @Override
            public InventoryItem decode(RegistryFriendlyByteBuf buffer) {
                return new InventoryItem(ItemStack.STREAM_CODEC.decode(buffer), ByteBufCodecs.VAR_LONG.decode(buffer));
            }

            @Override
            public void encode(RegistryFriendlyByteBuf buffer, InventoryItem value) {
                ItemStack.STREAM_CODEC.encode(buffer, value.stack());
                ByteBufCodecs.VAR_LONG.encode(buffer, value.amount());
            }
        };
    }
}
