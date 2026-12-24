package dev.recursivecraft.client;

import dev.recursivecraft.network.CraftlinePayloads;
import dev.recursivecraft.runtime.CraftResource;
import dev.recursivecraft.client.integration.jei.JeiCatalystIndex;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.client.extensions.common.IClientFluidTypeExtensions;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.network.PacketDistributor;
import mezz.jei.api.gui.builder.IClickableIngredientFactory;
import mezz.jei.api.gui.handlers.IGuiProperties;
import mezz.jei.api.runtime.IClickableIngredient;
import java.util.Optional;

public final class CraftlineTerminalScreen extends Screen {
    private static final float MIN_TREE_ZOOM = .15F;
    private static final float MAX_TREE_ZOOM = 2.0F;
    private static float retainedTreeZoom = 1.0F;
    private static int retainedTreeColumnGap = 24;
    private static int retainedTreeRowGap = 6;
    private static final Map<String, TreeViewport> RETAINED_TREE_VIEWPORTS = new HashMap<>();
    private static final int DEFAULT_VISIBLE_TREE_DEPTH = 3;
    private static final Map<String, Set<String>> RETAINED_TREE_EXPANSIONS =
            new LinkedHashMap<>(64, 0.75F, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, Set<String>> eldest) {
                    return size() > 64;
                }
            };
    private static final int TREE_NODE_WIDTH = 160;
    /** 「自动补充全部凝胶原料」按钮宽度；在树面板头部固定预留，避免出现时挤动搜索框。 */
    private static final int GOO_REFILL_BUTTON_WIDTH = 118;
    private static final int TREE_NODE_HEIGHT = 54;
    private static final int TREE_ICON_X = 9, TREE_ICON_Y = 10, TREE_CONTENT_X = 43;
    private static final int TREE_DEBUG_HEIGHT = 88;
    private static final int TREE_READY_HEIGHT = 44;
    private static final int MAX_DIAGNOSTIC_COLUMNS = 6;
    private static final int DIAGNOSTIC_ROW_HEIGHT = 18;
    private static final int HEADER_HEIGHT = 24;
    private static final int TAB_TOP = 28;
    private static final int CONTROL_TOP = 52;
    private static final int ORDER_BODY_TOP = 80;
    private PlanningControlsLayout controls() { return new PlanningControlsLayout(panelWidth(),preview!=null&&preview.hasCycles(),panelHeight()); }
    private void placePlanningButton(Button button,PlanningControlsLayout.Rect rect) {
        button.setPosition(panelLeft()+rect.x(),panelTop()+rect.y());button.setWidth(rect.width());button.setHeight(rect.height());
    }
    private int treePanelTop() { return controls().treeTop(); }
    private PlanningToolbarLayout toolbar() { return new PlanningToolbarLayout(treeGraphWidth(),preview!=null&&preview.hasCycles()?PlanningSeedToggle.controlWidth(font.width("预留种子")):0); }
    private int treeGraphTop() { return treePanelTop() + toolbar().height; }
    private void placeToolbar(Button button,PlanningToolbarLayout.Rect rect) {
        button.setPosition(treeGraphX()+rect.x(),panelTop()+treePanelTop()+rect.y());
        button.setWidth(rect.width());button.setHeight(rect.height());
    }
    private static final int ORDER_STEP_ROW_HEIGHT = 44;
    private int orderListWidth(){return OrderPageLayout.queueWidth(panelWidth());}
    private static final int ORDER_LIST_ROW_HEIGHT = OrderPageLayout.ROW_HEIGHT;
    private static final int QUEUE_CARD = ORDER_LIST_ROW_HEIGHT - 3;
    private static final int ORDER_RIGHT_PAD = 12;
    private static final int ACCEL_LABEL_WIDTH = 32;
    private static final int ACCEL_TRACK_PAD = AeUi.SLIDER_KNOB_WIDTH / 2;
    private static final int ACCEL_THUMB_WIDTH = AeUi.SLIDER_KNOB_WIDTH;
    /** Low-glare panels with a restrained cyan focus color. */
    private static final int PANEL = 0xFFCCCDD7;
    private static final int PANEL_DARK = 0xFFB8BAC8;
    private static final int PANEL_FACE = 0xFF999DB5;
    private static final int PANEL_LIGHT = 0xFFF1F0F6;
    private static final int EDGE = 0xFF696D88;
    private static final int CYAN = 0xFF9BD7FF;
    private static final int BLUE = 0xFF696D88;
    private static final int TEXT = 0xFF44465C;
    private static final int MUTED = 0xFF51576D;
    private static final int GOOD = 0xFF17683B;
    private static final int BAD = 0xFFAE2719;
    private static final int WARN = 0xFF885000;
    private static final int AMBER_PALE = 0xFFBED6E8;
    private static final int TREE_BACKGROUND = 0xFF0B1823;
    private static final int TREE_CARD = 0xFF152A39;
    private static final int TREE_TEXT = 0xFFD5E6EF;
    private static final int TREE_MUTED = 0xFF8EACBF;
    private static final int[] TREE_BRANCH_COLORS = {0xFF56DCCB, 0xFF82A5EB, 0xFFBE97E4};

    private CraftlinePayloads.TerminalState state;
    private CraftlinePayloads.PlanPreview preview;
    private String pendingPlanTarget;
    private Page page;
    private SortMode sortMode = SortMode.NAME;
    private EditBox searchBox;
    private EditBox countBox;
    private long countEditedAt;
    private String countEditedValue = "";
    private long countLastRequested = -1;
    private boolean settingCountFromServer;
    private EditBox treeNodeSearch;
    private Button previousNodeButton, nextNodeButton;
    private AeStyleButton gooAutoRefillButton;
    private BranchChoice focusedBranch;
    private String pendingRecipeFocusItem;
    private boolean gooAutoRefillAll;
    /**
     * 点击后的本地「先行值」。服务端状态只随规划预览下发，而预览可能还是点击前的那一份；
     * 若直接采纳就会把刚切好的值回滚（按钮提示看着像「点了没反应」）。
     * 所以在预览带回同一个值（或 3 秒超时）之前，按钮一律显示本地值。
     */
    private boolean gooAutoRefillPending;
    private boolean gooAutoRefillPendingValue;
    private long gooAutoRefillPendingUntil;
    private String nodeQuery = "";
    private List<CraftlinePayloads.TreeNodeView> nodeMatches = List.of();
    private int nodeMatchIndex = -1;
    private final List<JeiIconHit> orderIconHits = new ArrayList<>();
    private record JeiIconHit(Object ingredient, int x, int y) { }

    private Button inventoryTab;
    private AeStyleButton treeTab;
    private AeStyleButton ordersTab;
    private Button refreshButton;
    private Button sortButton;
    private Button planButton;
    private Button planningModeButton;
    private AeStyleButton ignoreComponentsButton;
    private PlanningSeedToggle seedReservationToggle;
    private Button savePlanDefaultsButton;
    private Button submitButton;
    private final List<Button> quantityButtons = new ArrayList<>();
    private Button checklistButton;
    private Button materialsButton;
    private Button cancelButton;
    private Button pauseButton;
    private Button restartButton;
    private Button applyTreeSettingsButton;
    private Button resetTreeSettingsButton;
    private EditBox treeColumnGapBox;
    private EditBox treeRowGapBox;
    private EditBox treeZoomBox;
    private Button treeRootButton,treeFitButton,treeProblemButton,orderFailureDetailsButton;
    private int inventoryScroll;
    private int treePanX;
    private int treePanY;
    private float treeZoom = retainedTreeZoom;
    private int treeColumnGap = retainedTreeColumnGap;
    private int treeRowGap = retainedTreeRowGap;
    private boolean treePanInitialized;
    private boolean treeSettingsOpen;
    private int orderScroll;
    private int orderStepScroll;
    private int diagnosticFocusIndex;
    private int diagnosticScroll;
    private CraftlinePayloads.PlanPreview diagnosticPreview;
    private BranchChoice diagnosticBranch;
    private List<PlanningDiagnosticRows.Row> diagnosticRows = List.of();
    private Set<Integer> autoExpandedTreeNodes = Set.of();
    private final PlanningTreeMotion treeGrowth = new PlanningTreeMotion();
    private final TreeGrowthCamera treeCamera = new TreeGrowthCamera();
    private final TreeBranchFollow treeFollow = new TreeBranchFollow();
    private boolean treeAutoFrame = true;
    private final Set<String> collapsedTreeResources = new HashSet<>();
    private List<CraftlinePayloads.TreeNodeView> cachedVisibleTreeNodes;
    private TreeLayout cachedTreeLayout;
    private Set<Integer> treeParents = Set.of();
    private Map<Integer, String> treeOccurrenceKeys = Map.of();
    private final TreeOccurrenceIndex treeIdentities = new TreeOccurrenceIndex();
    private final TreeLayoutMotion treeMotion = new TreeLayoutMotion();
    private final TreeSceneCache<ResourceVisual> treeVisuals = new TreeSceneCache<>();
    private final TreeSearchIndex treeSearch = new TreeSearchIndex();
    private TreeViewportIndex cardIndex, edgeIndex;
    private TreeViewportIndex movingCards, movingEdges;
    private Map<Integer,CraftlinePayloads.TreeNodeView> visibleById=Map.of();
    private boolean searchQueued, searchFocus;
    private long searchAfter;
    private int searchOldId=-1;
    private CraftlinePayloads.PlanPreview pathSource;
    private TreePathIndex pathIndex;
    private Map<Integer, Integer> treeBranchColors = Map.of();
    private Component cachedCycleAnalysis;
    private int refreshTicks;
    private UUID selectedOrder;
    private int selectedOrderStep = -1;
    /** 玩家手动点选过步骤卡片后置真：后续 currentStep 变化不再抢走选择，交给「追踪选中机器」。 */
    private boolean pinnedOrderStep;
    /** 「合成执行」页加速倍率条：tier 是 {@link #accelTiers()} 的下标，拖动只改本地值，松手才发服务端。 */
    private int accelTier;
    private boolean accelDragging;
    private boolean accelHover;
    private EditBox accelFactorBox;
    private int accelExactFactor = -1;
    private int detailedCurrentStep = -2;
    private CraftlinePayloads.OrderDetail orderDetail;
    private final OrderCellMotion orderCellMotion = new OrderCellMotion();
    private record OrderCellHit(int x,int y,int width,int height) {
        boolean contains(double mx,double my) { return mx>=x && mx<x+width && my>=y && my<y+height; }
    }
    private final Map<Integer,OrderCellHit> orderCellHits = new HashMap<>();
    private boolean pendingSubmit;
    private SelectionPopup popup;
    private final Set<String> initialOverviewResources=new HashSet<>();
    private EditBox popupSearch;
    private TreeUpdateAnchor pendingTreeAnchor;
    private ItemStack hoveredStack = ItemStack.EMPTY;
    private Component hoveredResource;
    private List<Component> hoveredTreeDetails = List.of();

    public CraftlineTerminalScreen(CraftlinePayloads.TerminalState state) {
        super(Component.translatable("gui.recursivecraft.terminal.title"));
        this.state = state;
        this.page = Page.fromWire(state.page());
    }

    @Override
    protected void init() {
        int left = panelLeft();
        int top = panelTop();
        accelFactorBox = new TerminalTextBox(font, accelTrackX() + accelTrackWidth() + 6,
                accelTop() + 2, 30, 16, Component.literal("加速倍率"));
        accelFactorBox.setMaxLength(4);
        accelFactorBox.setFilter(value -> value.matches("[0-9]*"));
        styleTextField(accelFactorBox);
        addRenderableWidget(accelFactorBox);
        treeTab = addRenderableWidget(AeStyleButton.createTerminal(left + 12, top + TAB_TOP, 110, 20,
                Component.translatable("gui.recursivecraft.tab.tree"), button -> setPage(Page.TREE)));
        ordersTab = addRenderableWidget(AeStyleButton.createTerminal(left + 126, top + TAB_TOP, 110, 20,
                Component.translatable("gui.recursivecraft.tab.orders"), button -> setPage(Page.ORDERS)));
        refreshButton = addRenderableWidget(AeStyleButton.createTerminal(left + panelWidth() - 72, top + TAB_TOP, 60, 20,
                Component.translatable("gui.recursivecraft.refresh"), button -> refresh()));

        searchBox = new EditBox(font, left + 12, top + CONTROL_TOP, Math.max(120, panelWidth() - 126), 20,
                Component.translatable("gui.recursivecraft.search"));
        searchBox.setHint(Component.translatable("gui.recursivecraft.search_hint"));
        styleTextField(searchBox);
        addRenderableWidget(searchBox);
        int nodeSearchX = treeGraphX()+6, nodeSearchY = top+treePanelTop()+4;
        int nodeCountWidth = Math.clamp(treeGraphWidth()/6,20,50);
        int nodeSearchWidth = toolbar().search.width();
        treeNodeSearch = new TerminalTextBox(font,nodeSearchX,nodeSearchY,nodeSearchWidth,16,Component.literal("搜索配方节点"));
        treeNodeSearch.setHint(Component.literal("搜索"));
        treeNodeSearch.setTooltip(Tooltip.create(Component.literal("搜索产物、材料或配方；支持拼音、首字母和资源 ID")));
        treeNodeSearch.setMaxLength(128);
        styleTextField(treeNodeSearch);
        treeNodeSearch.setValue(nodeQuery);
        treeNodeSearch.setResponder(value -> { nodeQuery=value;if(!value.isBlank()){endFollowIfInspecting();treeGrowth.finish(animationMillis());}queueNodeSearch(true); });
        addRenderableWidget(treeNodeSearch);
        treeRootButton=addRenderableWidget(AeStyleButton.createTerminal(0,0,28,16,Component.literal("根"),button->focusRoot()));
        treeRootButton.setTooltip(Tooltip.create(Component.literal("回到目标节点并恢复可读缩放")));
        treeFitButton=addRenderableWidget(AeStyleButton.createTerminal(0,0,28,16,Component.literal("全图"),button->fitVisibleTree()));
        treeProblemButton=addRenderableWidget(AeStyleButton.createTerminal(0,0,28,16,Component.literal("缺料"),button->focusProblem()));
        previousNodeButton = addRenderableWidget(AeStyleButton.createTerminal(nodeSearchX+nodeSearchWidth+nodeCountWidth+6,nodeSearchY-1,18,18,
                Component.literal("‹"),button -> selectNodeMatch(-1)));
        nextNodeButton = addRenderableWidget(AeStyleButton.createTerminal(nodeSearchX+nodeSearchWidth+nodeCountWidth+27,nodeSearchY-1,18,18,
                Component.literal("›"),button -> selectNodeMatch(1)));
        ignoreComponentsButton = addRenderableWidget(AeStyleButton.createTerminal(
                nodeSearchX+nodeSearchWidth+nodeCountWidth+48+3,
                nodeSearchY-1,76,18,Component.literal("NBT：精确"),button -> {
                    if (preview != null) send(new CraftlinePayloads.UpdateTreeSelection(
                            "ignore_components", "", Boolean.toString(!preview.ignoreItemComponents())));
                }));
        ignoreComponentsButton.setTooltip(Tooltip.create(Component.literal(
                "开启后按物品种类规划材料；实际合成仍由原配方验证输入，物品数据不会被删除。")));
        gooAutoRefillButton = addRenderableWidget(AeStyleButton.createTerminal(
                nodeSearchX+nodeSearchWidth+nodeCountWidth+48+82,nodeSearchY-1,GOO_REFILL_BUTTON_WIDTH,18,
                Component.empty(),button -> {
                    gooAutoRefillAll=!gooAutoRefillAll;
                    gooAutoRefillPending=true;
                    gooAutoRefillPendingValue=gooAutoRefillAll;
                    gooAutoRefillPendingUntil=net.minecraft.Util.getMillis()+3000L;
                    send(new CraftlinePayloads.SetGooAutoRefill(gooAutoRefillAll));
                    updateGooAutoRefillButton();
                }));
        gooAutoRefillButton.visible=false;gooAutoRefillButton.active=false;
        updateGooAutoRefillButton();
        sortButton = addRenderableWidget(AeStyleButton.createTerminal(left + panelWidth() - 108, top + CONTROL_TOP, 96, 20,
                Component.empty(), button -> cycleSort()));

        var layout = controls();
        seedReservationToggle=addRenderableWidget(new PlanningSeedToggle(treeGraphX()+toolbar().seed.x(),
                top+treePanelTop()+toolbar().seed.y(),()->preview==null||preview.reserveSeeds(),button->{
                    if(preview!=null)send(new CraftlinePayloads.UpdateTreeSelection("reserve_seeds","",Boolean.toString(!preview.reserveSeeds())));
                }));
        var count = layout.count();
        countBox = new TerminalTextBox(font, left + count.x(), top + count.y(), count.width(), count.height(),
                Component.translatable("gui.recursivecraft.amount"));
        countBox.setMaxLength(7);
        countBox.setFilter(value -> value.isEmpty() || value.chars().allMatch(c -> c >= '0' && c <= '9'));
        countBox.setValue(preview == null ? "1" : Long.toString(preview.count()));
        countBox.setResponder(value -> {
            if (settingCountFromServer) return;
            countEditedValue = value;
            countEditedAt = net.minecraft.Util.getMillis();
        });
        styleTextField(countBox);
        addRenderableWidget(countBox);
        quantityButtons.clear();
        for (int index = 0; index < PlanningControlsLayout.DELTAS.length; index++) {
            int delta = PlanningControlsLayout.DELTAS[index];
            var rect = layout.quantity(index);
            quantityButtons.add(addRenderableWidget(AeStyleButton.createTerminal(left + rect.x(), top + rect.y(),
                    rect.width(), rect.height(), Component.literal(delta > 0 ? "+" + delta : Integer.toString(delta)),
                    button -> {
                        countBox.setValue(Long.toString(PlanningControlsLayout.adjusted(Math.max(1, parsedCount()), delta)));
                        requestPreview();
                    })));
        }
        var mode = layout.mode();
        planningModeButton = addRenderableWidget(AeStyleButton.createTerminal(left + mode.x(), top + mode.y(), mode.width() - 34, mode.height(),
                Component.translatable("gui.recursivecraft.mode_auto"), button -> {
                    if (preview != null) send(new CraftlinePayloads.UpdateTreeSelection("mode", "", Boolean.toString(!preview.manualMode())));
                }));
        planningModeButton.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.translatable("gui.recursivecraft.mode_tip")));
        savePlanDefaultsButton = addRenderableWidget(AeStyleButton.createTerminal(
                left + mode.x() + mode.width() - 30, top + mode.y(), 30, mode.height(),
                Component.literal("存"), button -> send(new CraftlinePayloads.UpdateTreeSelection(
                        "save_defaults", focusedBranch == null ? "" : focusedBranch.item(),
                        focusedBranch == null ? "" : Integer.toString(focusedBranch.occurrence())))));
        savePlanDefaultsButton.setTooltip(Tooltip.create(Component.translatable("gui.recursivecraft.save_defaults_tip")));
        var plan = layout.plan();
        planButton = addRenderableWidget(AeStyleButton.createTerminal(left + plan.x(), top + plan.y(), plan.width(), plan.height(),
                Component.translatable("gui.recursivecraft.preview"), button -> requestPreview()));
        var submit = layout.submit();
        submitButton = addRenderableWidget(AeStyleButton.createTerminal(left + submit.x(), top + submit.y(), submit.width(), submit.height(),
                Component.translatable("gui.recursivecraft.submit"), button -> submit()));
        var bookmark = layout.bookmark();
        checklistButton = addRenderableWidget(AeStyleButton.createTerminal(left + bookmark.x(), top + bookmark.y(), bookmark.width(), bookmark.height(),
                Component.translatable("gui.recursivecraft.checklist_to_jei"), button -> addCurrentPlanChecklist()));
        var materials = layout.materials();
        materialsButton = addRenderableWidget(AeStyleButton.createTerminal(left + materials.x(), top + materials.y(),
                materials.width(), materials.height(), Component.translatable("gui.recursivecraft.material_list"),
                button -> minecraft.setScreen(new PlanningMaterialsScreen(this, preview))));

        cancelButton = addRenderableWidget(AeStyleButton.createTerminal(left, top + CONTROL_TOP, 42, 20,
                Component.translatable("gui.recursivecraft.cancel"), button -> cancelSelected()));
        pauseButton = addRenderableWidget(AeStyleButton.createTerminal(
                left, top + CONTROL_TOP, 42, 20,
                Component.translatable("gui.recursivecraft.pause_order_short"), button -> togglePauseSelected()));
        pauseButton.setTooltip(Tooltip.create(Component.translatable("gui.recursivecraft.pause_order")));
        restartButton = addRenderableWidget(AeStyleButton.createTerminal(
                left, top + CONTROL_TOP, 42, 20,
                Component.translatable("gui.recursivecraft.restart_order_short"), button -> restartSelected()));
        restartButton.setTooltip(Tooltip.create(Component.translatable("gui.recursivecraft.restart_order")));
        orderFailureDetailsButton=addRenderableWidget(AeStyleButton.createTerminal(0,0,50,18,
                Component.literal("错误详情"),button->{
                    if(orderDetail!=null)minecraft.setScreen(new OrderFailureScreen(this,orderDetail,orderFailureContext()));
                }));

        int settingsX = left + (panelWidth() - 270) / 2;
        int settingsY = top + (panelHeight() - 154) / 2;
        treeColumnGapBox = new EditBox(font, settingsX + 154, settingsY + 34, 92, 20,
                Component.translatable("gui.recursivecraft.settings.horizontal_gap"));
        treeColumnGapBox.setMaxLength(4);
        treeColumnGapBox.setValue(Integer.toString(treeColumnGap));
        styleTextField(treeColumnGapBox);
        addRenderableWidget(treeColumnGapBox);
        treeRowGapBox = new EditBox(font, settingsX + 154, settingsY + 60, 92, 20,
                Component.translatable("gui.recursivecraft.settings.vertical_gap"));
        treeRowGapBox.setMaxLength(4);
        treeRowGapBox.setValue(Integer.toString(treeRowGap));
        styleTextField(treeRowGapBox);
        addRenderableWidget(treeRowGapBox);
        treeZoomBox = new EditBox(font, settingsX + 154, settingsY + 86, 92, 20,
                Component.translatable("gui.recursivecraft.settings.zoom"));
        treeZoomBox.setMaxLength(4);
        treeZoomBox.setValue(Integer.toString(Math.round(treeZoom * 100)));
        styleTextField(treeZoomBox);
        addRenderableWidget(treeZoomBox);
        applyTreeSettingsButton = addRenderableWidget(AeStyleButton.createTerminal(
                settingsX + 22, settingsY + 118, 108, 20,
                Component.translatable("gui.recursivecraft.settings.apply"), button -> applyTreeSettings()));
        resetTreeSettingsButton = addRenderableWidget(AeStyleButton.createTerminal(
                settingsX + 140, settingsY + 118, 108, 20,
                Component.translatable("gui.recursivecraft.settings.reset"), button -> resetTreeSettings()));
        for(var child:children())if(child instanceof AeStyleButton button)button.setTone(AeStyleButton.Tone.QUIET);
        treeTab.setTone(AeStyleButton.Tone.TAB);ordersTab.setTone(AeStyleButton.Tone.TAB);
        planButton.setMessage(Component.literal("重算"));planButton.setTooltip(Tooltip.create(Component.literal("重新规划")));
        checklistButton.setMessage(Component.literal("JEI"));checklistButton.setTooltip(Tooltip.create(Component.literal("保存到 JEI")));
        materialsButton.setMessage(Component.literal("材料"));materialsButton.setTooltip(Tooltip.create(Component.literal("材料清单")));
        selectDefaultOrder();
        updateWidgets();
    }

    public void updateState(CraftlinePayloads.TerminalState next) {
        if (!acceptsPlanningRequest(next.clientRequestId())) return;
        this.state = next;
        terminalPending = false;
        if (!next.page().isEmpty()) {
            Page requested=Page.fromWire(next.page());
            if(requested==Page.ORDERS && page!=Page.ORDERS)selectedOrder=null;
            page=requested;
        }
        selectDefaultOrder();
        // G4：订单完成后服务端会把倍率写回 0，这里不拖动时跟着服务端值走，加速条自动归零。
        if (!accelDragging) syncAccelTier();
        if (page == Page.ORDERS && selectedOrder != null) {
            send(new CraftlinePayloads.RequestOrderDetail(selectedOrder));
        }
        updateWidgets();
    }

    public void updateOrderDetail(CraftlinePayloads.OrderDetail next) {
        if (selectedOrder == null || !selectedOrder.equals(next.id())) return;
        OrderVisualsClient.observe(next);
        boolean firstDetail = orderDetail == null;
        boolean activeStepChanged = orderDetail == null || detailedCurrentStep != next.currentStep();
        orderDetail = next;
        detailedCurrentStep = next.currentStep();
        boolean stepMissing = next.steps().stream().noneMatch(step -> step.index() == selectedOrderStep);
        if (stepMissing) pinnedOrderStep = false;
        // 玩家没手动选过就跟着当前步骤走；选过就保留（「追踪选中机器」要听玩家的选择）。
        if (activeStepChanged && !pinnedOrderStep || selectedOrderStep < 0 || stepMissing) {
            selectedOrderStep = next.steps().isEmpty() ? -1
                    : Math.min(next.currentStep(), next.steps().size() - 1);
            if (firstDetail) orderStepScroll = 0;
        }
        // G4：订单一旦完成，加速条立刻归零（服务端也会把加速撤掉并停止扣费）。
        if (next.status().equals("COMPLETE")) accelTier = 0;
        updateWidgets();
    }

    private final PlanningRequestIdentity previewIdentity = new PlanningRequestIdentity();
    private boolean immediateTree;
    private boolean terminalPending;

    void awaitTerminalState() { terminalPending = true; }
    boolean acceptsPlanningRequest(long id) { return previewIdentity.accepts(id); }

    boolean acceptsPreview(CraftlinePayloads.PlanPreview next) {
        return previewIdentity.accepts(next.clientRequestId());
    }

    public void updatePreview(CraftlinePayloads.PlanPreview next) {
        if (!acceptsPreview(next)) return;
        if (!previewIdentity.acceptsTarget(next.clientRequestId(), pendingPlanTarget, next.target())) return;
        if (immediateTree && ImmediatePlanningTree.keepLocalTree(next)) return;
        immediateTree = false;
        boolean newRound = treeGrowth.pending();
        treeGrowth.acceptPlan(!next.nodes().isEmpty(), animationMillis());
        if (pendingPlanTarget != null && (!next.searching() || !next.nodes().isEmpty()
                || !next.error().isEmpty())) pendingPlanTarget = null;
        long applyStart = System.nanoTime();
        String previousTarget = preview == null ? "" : preview.target();
        int previousPanX = treePanX;
        int previousPanY = treePanY;
        boolean previousPanInitialized = treePanInitialized;
        saveTreeViewport();
        boolean sameStructure = preview != null && preview.target().equals(next.target())
                && TreeOccurrenceIndex.sameStructure(preview.nodes(),next.nodes());
        boolean sameSearch = preview != null && TreeSearchIndex.sameSource(preview.nodes(),next.nodes());
        boolean modeChanged = preview != null && preview.manualMode() != next.manualMode();
        preview = next;

        if (modeChanged) { collapsedTreeResources.clear(); popup = null; }
        updateGooAutoRefillButton();
        Set<String> retainedExpansions = RETAINED_TREE_EXPANSIONS.computeIfAbsent(
                next.target(), ignored -> new HashSet<>());
        retainedExpansions.addAll(next.expanded());
        autoExpandedTreeNodes = problemPathParents(next);
        boolean sameTarget = previousTarget.equals(next.target());
        if (!sameTarget) {
            // A server-side target change without a local request must not inherit the round.
            if (!newRound) treeGrowth.clear();
            treeIdentities.clear();treeMotion.clear();treeFollow.reset("");
            treeCamera.reset();
            treeAutoFrame = true;
            collapsedTreeResources.clear();
            initialOverviewResources.clear();
            focusedBranch = null;
            branchScroll = 0;
            pendingRecipeFocusItem = null;
        }
        TreeInitialOverview.apply(next.nodes(),initialOverviewResources,retainedExpansions,collapsedTreeResources);
        if (focusedBranch != null && next.complete() && branchNode(next, focusedBranch) == null) {
            focusedBranch = null;
            sameStructure=false;
        }
        if(sameStructure && !modeChanged && cachedVisibleTreeNodes!=null) {
            var latest=new HashMap<Integer,CraftlinePayloads.TreeNodeView>();next.nodes().forEach(n->latest.put(n.id(),n));
            cachedVisibleTreeNodes=cachedVisibleTreeNodes.stream().map(n->latest.get(n.id())).toList();
            visibleById=latest;
            // Explicit replans may have reset the timeline even when geometry is identical.
            if (newRound) {
                treeFollow.reset("");
                syncTreeAnimation();
            } else {
                treeGrowth.markProblem(problemOccurrence());
                if (next.complete()) treeGrowth.acceptComplete(animationMillis());
            }
        } else invalidateTreeLayout();
        if(!sameSearch) {
            var resources=new HashSet<String>();next.nodes().forEach(n->resources.add(n.item()));
            treeVisuals.retain(resources);
        }
        cachedCycleAnalysis = null;
        if (sameTarget) {
            treePanX = previousPanX;
            treePanY = previousPanY;
            treePanInitialized = previousPanInitialized;
        } else {
            // An explicit round starts at a readable scale; a retained inspection zoom is
            // restored only for passive or same-round updates.
            TreeViewport retained = newRound ? null : RETAINED_TREE_VIEWPORTS.get(next.target());
            treePanX = retained == null ? 0 : retained.panX();
            treePanY = retained == null ? 0 : retained.panY();
            treePanInitialized = retained != null;
            if(retained!=null){treeAutoFrame=false;treeZoom=Math.max(MIN_TREE_ZOOM,retained.zoom());}
        }
        if (sameTarget && pendingRecipeFocusItem != null) {
            CraftlinePayloads.TreeNodeView chosen = pendingTreeAnchor == null ? null
                    : findNodeByMaterialPath(next, pendingTreeAnchor.path());
            Set<Integer> scopedIds = focusedBranch == null ? null : branchNodeIds(next, focusedBranch);
            if (chosen != null && scopedIds != null && !scopedIds.contains(chosen.id())) chosen = null;
            if (chosen == null) chosen = next.nodes().stream()
                    .filter(node -> node.item().equals(pendingRecipeFocusItem))
                    .filter(node -> scopedIds == null || scopedIds.contains(node.id()))
                    .findFirst().orElse(null);
            if (chosen != null) {
                expandAncestors(chosen);
                focusTreeNode(chosen);
                if (next.complete()) { pendingRecipeFocusItem = null; pendingTreeAnchor = null; }
            } else if (next.complete()) { pendingRecipeFocusItem = null; pendingTreeAnchor = null; }
        } else if (sameTarget && pendingTreeAnchor != null && !treeAutoFrame) {
            CraftlinePayloads.TreeNodeView anchored = findNodeByPath(next, pendingTreeAnchor.path());
            if (anchored != null) {
                TreeLayout anchoredLayout = treeLayout();
                TreePosition position = anchoredLayout.positions().get(anchored.id());
                if (position != null) {
                    treePanX = Math.round((10 + position.x() + TREE_NODE_WIDTH / 2.0F) * treeZoom
                            - pendingTreeAnchor.screenX());
                    treePanY = Math.round((position.y() + TREE_NODE_HEIGHT / 2.0F) * treeZoom
                            - pendingTreeAnchor.screenY());
                    treePanInitialized = true;
                    clampTreePan(anchoredLayout, treeGraphWidth(), treeGraphHeight());
                    saveTreeViewport();
                }
            }
            if (next.complete()) pendingTreeAnchor = null;
        } else if (!sameTarget) {
            pendingTreeAnchor = null;
        }
        // Partial previews must not dismiss or reorder a choice the player is
        // currently making. Keep its search, focus and scroll until they close it.
        if (!sameTarget) popup = null;
        if (!sameTarget) diagnosticScroll = 0;
        if (countBox != null) {
            String nextCount = Long.toString(next.count());
            if ((!sameTarget || !countBox.isFocused() && parsedCount() == next.count())
                    && !nextCount.equals(countBox.getValue())) {
                settingCountFromServer = true;
                countBox.setValue(nextCount);
                settingCountFromServer = false;
            }
            if (next.count() == countLastRequested) countLastRequested = -1;
        }
        updateWidgets();
        if(!sameSearch) queueNodeSearch(false);
        else if(!nodeMatches.isEmpty()) {
            var latest=new HashMap<Integer,CraftlinePayloads.TreeNodeView>();next.nodes().forEach(n->latest.put(n.id(),n));
            nodeMatches=nodeMatches.stream().map(n->latest.get(n.id())).filter(java.util.Objects::nonNull).toList();
        }
        if (pendingSubmit) {
            pendingSubmit = false;
            if (canAttemptSubmit(next)) send(new CraftlinePayloads.SubmitOrder(next.target(), next.count()));
        }
        dev.recursivecraft.RecursiveCraftMod.LOGGER.info("Planning client apply target={} applyMs={} nodes={}",
                next.target(), (System.nanoTime() - applyStart) / 1_000_000.0, next.nodes().size());
    }

    /** Replace the old plan on the click frame, before the server builds the new preview. */
    public void beginPlanSwitch(String target, long count, CraftlinePayloads.ExternalRecipeView recipe, long requestId) {
        boolean manual = preview != null && preview.manualMode();
        boolean refill = preview != null && preview.gooAutoRefill();
        boolean ignore = preview != null && preview.ignoreItemComponents();
        pendingPlanTarget = null;
        pendingSubmit = false;
        countEditedValue = "";
        countLastRequested = -1;
        page = Page.TREE;
        popup = null;
        treeSettingsOpen = false;
        focusedBranch = null;
        pendingTreeAnchor = null;
        pendingRecipeFocusItem = null;
        treeGrowth.requestPlan();
        treeFollow.reset("");
        treeAutoFrame = true;
        treeCamera.reset();
        previewIdentity.begin(requestId);
        updatePreview(ImmediatePlanningTree.build(target, count, recipe, refill, manual, ignore)
                .withClientRequestId(requestId));
        immediateTree = true;
        pendingPlanTarget = target;
        invalidateTreeLayout();
        visibleTreeNodes();
        updateGooAutoRefillButton();
        updateWidgets();
    }

    @Override
    public void tick() {
        super.tick();
        if (page == Page.TREE && preview != null && countBox != null
                && !countEditedValue.isEmpty() && countEditedValue.equals(countBox.getValue())
                && net.minecraft.Util.getMillis() - countEditedAt >= 300) {
            long count = parsedCount();
            countEditedValue = "";
            if (count > 0 && count != preview.count() && count != countLastRequested) requestPreview();
        }
        if (++refreshTicks >= 20) {
            refreshTicks = 0;
            refresh();
        }
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        ensureVisualContext();
        pumpNodeSearch();
        supplyHover = "";
        hoveredStack = ItemStack.EMPTY;
        hoveredResource = null;
        hoveredTreeDetails = List.of();
        accelHover = false;
        // Do not call Screen.renderBackground here: it invokes the game's blur pass
        // in-world and made the full terminal look like a low-resolution mosaic.
        graphics.fill(0, 0, width, height, 0x88000000);
        int left = panelLeft();
        int top = panelTop();
        int panelWidth = panelWidth();
        int panelHeight = panelHeight();
        AeUi.panel(graphics, left, top, panelWidth, panelHeight);
        graphics.fill(left + 3, top + 3, left + panelWidth - 3, top + HEADER_HEIGHT, AeUi.PANEL);
        graphics.fill(left + 3, top + HEADER_HEIGHT - 1, left + panelWidth - 3,
                top + HEADER_HEIGHT, EDGE);
        graphics.renderItem(new ItemStack(dev.recursivecraft.content.ModContent.NETWORK_LINKER.get()),left+10,top+4);
        graphics.drawString(font, Component.literal("苔晶无线终端"), left + 30, top + 8, TEXT, false);
        Component networkLabel=Component.translatable(terminalPending ? "gui.recursivecraft.network_pending" : state.online()
                ? "gui.recursivecraft.network_online" : "gui.recursivecraft.network_offline");
        graphics.drawString(font,networkLabel,left+panelWidth-12-font.width(networkLabel),top+8,
                terminalPending ? TREE_MUTED : state.online() ? 0xFF287D89 : BAD,false);

        switch (page) {
            case INVENTORY -> drawInventory(graphics, mouseX, mouseY);
            case TREE -> {
                drawTree(graphics, mouseX, mouseY);
                graphics.drawString(font, Component.translatable("gui.recursivecraft.amount_short"),
                        panelLeft()+controls().count().x()-29,panelTop()+controls().count().y()+6, MUTED, false);
            }
            case ORDERS -> {
                drawOrders(graphics, mouseX, mouseY);
                drawAccelSlider(graphics, mouseX, mouseY);
            }
        }
        if (treeSettingsOpen) drawTreeSettingsPanel(graphics);
        super.render(graphics, mouseX, mouseY, partialTick);
        if (popup != null) {
            // Item rendering uses a comparatively high depth. Put the complete
            // modal on a later, higher layer so tree/bookmark icons cannot bleed
            // through the recipe selection window.
            graphics.pose().pushPose();
            graphics.pose().translate(0, 0, 500);
            drawPopup(graphics, mouseX, mouseY);
            graphics.pose().popPose();
        }
        if (!hoveredStack.isEmpty()) {
            GuiLayering.tooltip(graphics, font, hoveredStack, mouseX, mouseY);
        } else if (hoveredResource != null && supplyHover.isEmpty()) {
            GuiLayering.tooltip(graphics, font, hoveredResource, mouseX, mouseY);
        } else if (!hoveredTreeDetails.isEmpty() && popup == null && !treeSettingsOpen) {
            GuiLayering.tooltip(graphics, font, hoveredTreeDetails, mouseX, mouseY);
        } else if (!supplyHover.isEmpty() && popup == null && !treeSettingsOpen) {
            var lines = new ArrayList<net.minecraft.util.FormattedCharSequence>();
            for (String line : supplyHover.split("\n")) lines.addAll(font.split(Component.literal(line), Math.min(440, width - 24)));
            int maxLines = Math.max(2, (height - 24) / font.lineHeight);
            if (lines.size() > maxLines) {
                lines.subList(maxLines - 1, lines.size()).clear();
                lines.add(Component.literal("…").getVisualOrderText());
            }
            GuiLayering.beginTooltip(graphics);
            graphics.renderTooltip(font, lines, mouseX, mouseY);
            GuiLayering.endTooltip(graphics);
        }
    }

    /** Screen.render calls this again from super.render; keep terminal content on a crisp foreground layer. */
    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        // The terminal draws its own background before content. Calling the vanilla
        // implementation here would blur everything that was already drawn.
    }

    private void drawInventory(GuiGraphics graphics, int mouseX, int mouseY) {
        int left = panelLeft();
        int top = panelTop();
        int width = panelWidth();
        int playerY = top + panelHeight() - 92;
        int gridY = top + 94;
        int columns = Math.max(9, Math.min(18, (width - 24) / 20));
        int rows = Math.max(1, (playerY - gridY - 8) / 20);
        int gridX = left + 12;
        List<CraftlinePayloads.InventoryItem> items = filteredInventory();
        graphics.drawString(font, Component.translatable("gui.recursivecraft.me_items", items.size()),
                gridX, gridY - 11, CYAN, false);
        int start = inventoryScroll * columns;
        int limit = Math.min(items.size(), start + rows * columns);
        for (int index = start; index < limit; index++) {
            int visible = index - start;
            int x = gridX + (visible % columns) * 20;
            int y = gridY + (visible / columns) * 20;
            drawSlot(graphics, x, y, items.get(index).stack(), items.get(index).amount(), mouseX, mouseY);
        }
        int totalRows = Math.max(1, (items.size() + columns - 1) / columns);
        graphics.drawString(font, (inventoryScroll + 1) + "/" + totalRows,
                left + width - 42, gridY - 11, MUTED, false);

        graphics.drawString(font, Component.translatable("gui.recursivecraft.player_inventory"),
                gridX, playerY - 11, CYAN, false);
        int playerX = left + (width - 9 * 20) / 2;
        for (int display = 0; display < 36; display++) {
            int slot = displayedPlayerSlot(display);
            int row = display < 27 ? display / 9 : 3;
            int column = display % 9;
            int y = playerY + row * 20 + (row == 3 ? 4 : 0);
            ItemStack stack = minecraft.player == null ? ItemStack.EMPTY : minecraft.player.getInventory().getItem(slot);
            drawSlot(graphics, playerX + column * 20, y, stack, stack.getCount(), mouseX, mouseY);
        }
        graphics.drawWordWrap(font, Component.translatable("gui.recursivecraft.inventory_hint"),
                left + 12, playerY + 15, Math.max(80, (width - 9 * 20) / 2 - 18), MUTED);
    }

    private void drawTree(GuiGraphics graphics, int mouseX, int mouseY) {
        int left = panelLeft();
        int top = panelTop();
        int width = controls().sidebarX()-2;
        var sidebar=controls();
        TerminalUiPaint.surface(graphics,left+sidebar.sidebarX()-3,top+26,sidebar.actionWidth()+6,panelHeight()-34);
        drawTreeTargetControl(graphics, mouseX, mouseY);
        int y = top + treePanelTop();
        int bottom = top + panelHeight() - 12;
        TerminalUiPaint.surface(graphics, left + 10, y, width - 10, bottom - y);
        if (preview == null) {
            graphics.drawWordWrap(font, Component.translatable("gui.recursivecraft.jei_plan_hint"),
                    left + 22, y + toolbar().height + 12, controls().graphWidth() - 22, MUTED);
            return;
        }
        String searchCount = searchQueued || treeSearch.running ? "…" : nodeQuery.isBlank() ? Integer.toString(preview.nodes().size())
                : (nodeMatches.isEmpty() ? "0" : Integer.toString(nodeMatchIndex+1))+"/"+nodeMatches.size();
        drawFittedString(graphics,Component.literal(searchCount),treeGraphX()+toolbar().count.x(),
                y+8,toolbar().count.width(),nodeQuery.isBlank() || !nodeMatches.isEmpty()?TEXT:BAD);
        int graphX = treeGraphX();
        int graphY = top + treeGraphTop();
        int graphWidth = treeGraphWidth();
        int debugHeight = treeDebugHeight();
        int debugTop = top + controls().debugTop();
        int graphHeight = treeGraphHeight();
        graphics.fill(graphX, graphY, graphX + graphWidth, graphY + graphHeight, TREE_BACKGROUND);
        outline(graphics, graphX, graphY, graphWidth, graphHeight, 0xFF7B8199);
        for (int gridX = graphX + 12; gridX < graphX + graphWidth; gridX += 24) {
            for (int gridY = graphY + 12; gridY < graphY + graphHeight; gridY += 24) {
                graphics.fill(gridX, gridY, gridX + 1, gridY + 1, 0xFF203849);
            }
        }
        TreeLayout layout = treeLayout();
        long animationNow = animationMillis();
        if(treeAutoFrame && popup==null && !treeSettingsOpen && !visibleTreeNodes().isEmpty()) {
            int focusId = treeFollow.focus(treeGrowth, animationNow);
            var pos = treePosition(layout, focusId);
            float wipe = treeGrowth.cardWipe(treeOccurrenceKeys.get(focusId), animationNow);
            int revealed = PlanningTreePaint.revealWidth(TREE_NODE_WIDTH, wipe);
            var card = new TreeGrowthCamera.Bounds(10 + pos.x(), pos.y(),
                    10 + pos.x() + revealed, pos.y() + TREE_NODE_HEIGHT);
            var full = treeFollow.scene(animationNow, card);
            var frame = treeCamera.update(full, card, graphWidth, graphHeight, animationNow);
            showTreeFrame(frame);
        }
        if (!treeAutoFrame) {
            if (treeCamera.moving()) {
                showTreeFrame(treeCamera.advance(animationNow));
                if (!treeCamera.moving()) saveTreeViewport();
            }
            if (!treeCamera.moving()) clampTreePan(layout, graphWidth, graphHeight);
        }

        graphics.enableScissor(graphX, graphY, graphX + graphWidth, graphY + graphHeight);
        int localMouseX = isMouseOverTreeGraph(mouseX,mouseY) ? Math.round((mouseX - graphX + treePanX) / treeZoom) : -100000;
        int localMouseY = Math.round((mouseY - graphY + treePanY) / treeZoom);
        var visibleNodes = visibleTreeNodes();
        TreePosition rootPosition = visibleNodes.isEmpty() ? null : treePosition(layout, visibleNodes.getFirst().id());
        // Lock-on: four brackets close on the root before its card is allowed to wipe in.
        float lockFade = treeGrowth.lockFade(animationNow);
        if (lockFade > 0 && rootPosition != null && treeZoom >= .5F) {
            PlanningTreePaint.drawLockBrackets(graphics,
                    Math.round(graphX - treePanX + (10 + rootPosition.x) * treeZoom),
                    Math.round(graphY - treePanY + rootPosition.y * treeZoom),
                    Math.round(TREE_NODE_WIDTH * treeZoom), Math.round(TREE_NODE_HEIGHT * treeZoom),
                    treeGrowth.lockProgress(animationNow),
                    withAlpha(0xFFBDF4FF, Math.round(235 * lockFade)), treeZoom);
        }
        if(rootPosition!=null) PlanningTreePaint.drawResonance(graphics,
                Math.round(graphX-treePanX+(10+rootPosition.x+TREE_NODE_WIDTH/2)*treeZoom),
                Math.round(graphY-treePanY+(rootPosition.y+TREE_NODE_HEIGHT/2)*treeZoom),
                treeGrowth.resonance(animationNow),treeZoom);
        // The inspection path is visual only. Clicks still expand, prune or open a recipe.
        // The hover, card and wipe passes share one query and one snapshot.
        var cardsInView=viewportNodes(layout,false);
        Set<Integer> inspecting=new HashSet<>();
        if(popup==null && !treeSettingsOpen && isMouseOverTreeGraph(mouseX,mouseY)){
            for(var n:cardsInView){
                var at=treePosition(layout,n.id());
                if(at==null || localMouseX<10+at.x || localMouseX>=10+at.x+TREE_NODE_WIDTH
                        || localMouseY<at.y || localMouseY>=at.y+TREE_NODE_HEIGHT
                        || !treeGrowth.visible(treeOccurrenceKeys.get(n.id()),animationNow))continue;
                for(var parent=n;parent!=null && inspecting.add(parent.id());parent=visibleById.get(parent.parent())){}
                break;
            }
        }
        for (CraftlinePayloads.TreeNodeView node : viewportNodes(layout, true)) {
            if (node.parent() < 0) continue;
            TreePosition child = treePosition(layout, node.id());
            TreePosition parent = treePosition(layout, node.parent());
            if (child == null || parent == null) continue;
            int startX = 10 + parent.x + TREE_NODE_WIDTH;
            int startY = parent.y + TREE_NODE_HEIGHT / 2;
            int endX = 10 + child.x;
            int endY = child.y + TREE_NODE_HEIGHT / 2;
            if ((graphX - treePanX + endX * treeZoom < graphX)
                    || (graphX - treePanX + startX * treeZoom > graphX + graphWidth)
                    || (graphY - treePanY + Math.max(startY, endY) * treeZoom < graphY)
                    || (graphY - treePanY + Math.min(startY, endY) * treeZoom > graphY + graphHeight)) continue;
            // Draw in GUI pixels: a one-unit model line disappears below one pixel at small zoom.
            int screenStartX = Math.round(graphX - treePanX + startX * treeZoom);
            int screenStartY = Math.round(graphY - treePanY + startY * treeZoom);
            int screenEndX = Math.round(graphX - treePanX + endX * treeZoom);
            int screenEndY = Math.round(graphY - treePanY + endY * treeZoom);
            String key = treeOccurrenceKeys.get(node.id());
            // The edge carries the parent's branch color: one trunk, then colored branches.
            int edgeColor = treeBranchColors.getOrDefault(node.id(), TREE_BRANCH_COLORS[0]);
            if(!inspecting.isEmpty()&&!inspecting.contains(node.id()))edgeColor=PlanningTreePaint.dim(edgeColor,.53F);
            float focus = treeGrowth.diagnosisFade(animationNow);
            if (focus > 0 && !treeGrowth.onCriticalPath(key)) {
                edgeColor = PlanningTreePaint.dim(edgeColor, .65F * focus);
            }
            PlanningTreePaint.drawBeam(graphics, screenStartX, screenStartY, screenEndX, screenEndY,
                    treeGrowth.edgeProgress(key, animationNow), edgeColor, treeZoom);
            // Closure reflow runs leaves-to-root along the same path; one authored pass per round.
            float reflow = treeGrowth.reflow(key, animationNow);
            if (reflow > 0) {
                PlanningTreePaint.drawReflow(graphics, screenStartX, screenStartY, screenEndX, screenEndY,
                        reflow, 0xFFE9FFF8, treeZoom);
            }
            float diagnosis = treeGrowth.diagnosisRoute(key, animationNow);
            if(inspecting.contains(node.id()) && diagnosis==0)
                PlanningTreePaint.drawRoute(graphics,screenStartX,screenStartY,screenEndX,screenEndY,
                        treeGrowth.edgeProgress(key,animationNow),edgeColor,treeZoom);
            if (diagnosis > 0) {
                PlanningTreePaint.drawRoute(graphics, screenStartX, screenStartY, screenEndX, screenEndY,
                        diagnosis, 0xFFFF9AA4, treeZoom);
            }
        }
        graphics.pose().pushPose();
        graphics.pose().translate(graphX - treePanX, graphY - treePanY, 0);
        graphics.pose().scale(treeZoom, treeZoom, 1.0F);
        for (CraftlinePayloads.TreeNodeView node : cardsInView) {
            String key = treeOccurrenceKeys.get(node.id());
            float wipe = treeGrowth.cardWipe(key, animationNow);
            if (wipe <= 0) continue;
            TreePosition position = treePosition(layout, node.id());
            if (position == null) continue;
            int nodeX = 10 + position.x;
            int nodeY = position.y;
            float screenX = graphX - treePanX + nodeX * treeZoom;
            float screenY = graphY - treePanY + nodeY * treeZoom;
            if (screenX + TREE_NODE_WIDTH * treeZoom < graphX || screenX > graphX + graphWidth
                    || screenY + TREE_NODE_HEIGHT * treeZoom < graphY || screenY > graphY + graphHeight) continue;
            if (wipe >= 1) {
                drawTreeNode(graphics, node, nodeX, nodeY, localMouseX, localMouseY, animationNow);
                continue;
            }
            // Hard-edged reveal: the card is masked, never alpha-faded or scaled.
            int clipX = Math.round(screenX);
            int clipY = Math.round(screenY);
            int clipWidth = PlanningTreePaint.revealWidth(TREE_NODE_WIDTH, treeZoom, wipe);
            int clipHeight = Math.max(1, Math.round(TREE_NODE_HEIGHT * treeZoom));
            graphics.enableScissor(clipX, clipY, clipX + clipWidth, clipY + clipHeight);
            drawTreeNode(graphics, node, nodeX, nodeY, localMouseX, localMouseY, animationNow);
            graphics.disableScissor();
        }
        graphics.pose().popPose();
        for (CraftlinePayloads.TreeNodeView node : cardsInView) {
            float wipe = treeGrowth.cardWipe(treeOccurrenceKeys.get(node.id()), animationNow);
            if (wipe <= 0 || wipe >= 1) continue;
            TreePosition position = treePosition(layout, node.id());
            if (position == null) continue;
            float screenX = graphX - treePanX + (10 + position.x) * treeZoom;
            float screenY = graphY - treePanY + position.y * treeZoom;
            int clipWidth = PlanningTreePaint.revealWidth(TREE_NODE_WIDTH, treeZoom, wipe);
            PlanningTreePaint.drawWipeFront(graphics, Math.round(screenX) + clipWidth - 1,
                    Math.round(screenY), Math.max(1, Math.round(TREE_NODE_HEIGHT * treeZoom)), wipe);
        }
        float rootFlash = treeGrowth.rootFlash(animationNow);
        if (rootFlash > 0 && rootPosition != null) {
            int ringX = Math.round(graphX - treePanX + (10 + rootPosition.x) * treeZoom) - 2;
            int ringY = Math.round(graphY - treePanY + rootPosition.y * treeZoom) - 2;
            outline(graphics, ringX, ringY,
                    Math.round(TREE_NODE_WIDTH * treeZoom) + 4, Math.round(TREE_NODE_HEIGHT * treeZoom) + 4,
                    withAlpha(0xFFEFFFFB, Math.round(220 * rootFlash)));
        }
        graphics.disableScissor();
        Component zoomHint = Component.literal(Math.round(treeZoom*100)+"%");
        graphics.enableScissor(graphX+2,graphY+graphHeight-20,treeRootButton.getX()-3,graphY+graphHeight-2);
        graphics.fill(graphX + 2, graphY + graphHeight - 13,
                graphX + Math.min(graphWidth - 2, font.width(zoomHint) + 12),
                graphY + graphHeight - 2, 0xE60B1823);
        graphics.drawString(font, zoomHint, graphX + 7, graphY + graphHeight - 11, TREE_MUTED, false);
        graphics.disableScissor();
        drawGlobalBranches(graphics,mouseX,mouseY,animationNow);
        drawPlanDebug(graphics, left + sidebar.sidebarX(), debugTop, sidebar.actionWidth(), debugHeight - 2,
                mouseX, mouseY);
    }

    private void drawTreeTargetControl(GuiGraphics graphics, int mouseX, int mouseY) {
        int x = panelLeft() + controls().target().x();
        int y = panelTop() + controls().target().y();
        int width = controls().target().width();
        TerminalUiPaint.recess(graphics,x,y,width,22);
        if (preview == null) {
            drawFittedString(graphics, Component.translatable("gui.recursivecraft.jei_plan_hint"),
                    x + 7, y + 6, width - 14, MUTED);
            return;
        }
        ResourceVisual visual = resourceVisual(preview.target());
        int iconX=x+5;
        drawResourceIcon(graphics, visual, iconX, y + 2, mouseX, mouseY);
        var branch = branchNode(preview, focusedBranch);
        if (branch != null) {
            graphics.drawString(font, "/", iconX + 20, y + 6, MUTED, false);
            drawResourceIcon(graphics, resourceVisual(branch.item()), iconX + 30, y + 2, mouseX, mouseY);
            drawFittedString(graphics, resourceVisual(branch.item()).name(), iconX + 50, y + 6,
                    width - (iconX - x) - 56, TEXT);
        } else {
            var resource=dev.recursivecraft.runtime.CraftResource.parse(preview.target());
            boolean batch=resource!=null&&dev.recursivecraft.runtime.JeiSelectionPlanning.isTarget(resource);
            Component name=batch?Component.literal("统一合成 · "+globalBranches().size()+" 项目标"):visual.name();
            String count=batch?"":quantity(preview.target(),preview.count());
            int reserve=Math.min(width/2,font.width(count)+6);
            drawFittedString(graphics,name,iconX+20,y+6,width-reserve-30,TEXT);
            rightText(graphics,count,x+width-6,y+6,reserve,0xFF246178);
            if(batch&&mouseX>=x&&mouseX<x+width&&mouseY>=y&&mouseY<y+20)
                hoveredResource=Component.literal(firstLevelNodes(preview).stream().map(n->resourceVisual(n.item()).name().getString()+" ×"+n.required())
                        .collect(java.util.stream.Collectors.joining("\n")));
        }
    }

    private void rightText(GuiGraphics g,String value,int right,int y,int max,int color) {
        int w=Math.min(max,font.width(value));
        if(w>0) drawFittedString(g,Component.literal(value),right-w,y,w,color);
    }

    private Map<String,Long> planDemand=Map.of();
    private Map<Integer,Long> branchDemand=Map.of();
    private int shortageKinds;
    private String demand(PlanningDiagnosticRows.Row row) {
        Long amount=focusedBranch==null?planDemand.get(row.item()):branchDemand.get(row.nodeId());
        return amount==null?"—":amountValue(row.item(),amount);
    }

    private void drawRequirement(GuiGraphics g,PlanningDiagnosticRows.Row row,int x,int y,int width,
                                 int mouseX,int mouseY) {
        var visual=resourceVisual(row.item());
        int col=Math.min(46,(width-28)/4);
        int right=x+width-9;
        int nameWidth=width-2*col-37;
        int color=row.pending()?WARN:BAD;
        drawResourceIcon(g,visual,x+7,y,mouseX,mouseY);
        drawFittedString(g,visual.name(),x+26,y+4,nameWidth,TEXT);
        String required=row.pending()?amountValue(row.item(),row.amount()):demand(row);
        String gap=row.pending()?"待展开":amountValue(row.item(),row.amount());
        rightText(g,required,right-col,y+4,col-2,TEXT);
        rightText(g,gap,right,y+4,col-2,color);
        if(mouseX>=x+23&&mouseX<right&&mouseY>=y&&mouseY<y+DIAGNOSTIC_ROW_HEIGHT)
            hoveredResource=Component.literal(visual.name().getString()+" · 需求 "+required+
                    (row.pending()?" · 点击定位待展开节点":" · 缺少 "+gap+" · 点击定位缺料节点"));
    }

    private void drawPlanDebug(
            GuiGraphics graphics, int x, int y, int width, int height, int mouseX, int mouseY) {
        List<PlanningDiagnosticRows.Row> rows = diagnosticRows();
        int statusColor = focusedBranch == null
                ? !preview.complete() ? WARN : preview.craftable() ? GOOD : BAD
                : rows.stream().anyMatch(row -> row.pending()) ? WARN
                : rows.isEmpty() ? GOOD : BAD;
        if(height<18)return;
        int listOffset=diagnosticListOffset();
        int visibleRows=diagnosticCapacity();
        int n=Math.min(visibleRows,rows.size());
        int top=y+listOffset;
        String reason = diagnosticReason().getString();
        String advice = diagnosticSuggestion().getString().replace("【建议】", "").strip();
        if (advice.equals(reason)) advice = "";
        boolean summary = shortageKinds > 0 && preview.complete() && !preview.searching()
                && preview.searchStopReason().isEmpty()
                && !dev.recursivecraft.runtime.CraftingStorageNotice.isStorageError(preview.error());
        String status = summary ? "缺料 " + shortageKinds + " 种" : reason;
        boolean longStatus = font.width(status) > width - 56;
        if (longStatus) {
            status = dev.recursivecraft.runtime.CraftingStorageNotice.isStorageError(preview.error()) ? "容量不足"
                    : preview.searching() ? "计算中" : preview.craftable() ? "可合成" : "待处理";
        }
        boolean header = rows.isEmpty() || listOffset > 0;
        if (header) {
            drawFittedString(graphics,Component.literal(focusedBranch==null?"规划结果":"分支结果"),x+1,y+3,54,TEXT);
            rightText(graphics,status,x+width-1,y+3,width-56,statusColor);
        }
        String details = reason + (advice.isEmpty() ? "" : "\n" + advice);
        if (rows.isEmpty()) {
            diagnosticScroll = 0;
            int lineY = y + 19;
            if (longStatus || !advice.isEmpty()) {
                graphics.fill(x+1,y+15,x+width-1,y+16,0xFF969BAF);
                graphics.enableScissor(x,y+16,x+width,y+height);
                if (longStatus) lineY = drawDiagnosticLines(graphics,reason,x+2,lineY,width-4,y+height,TEXT);
                if (!advice.isEmpty()) lineY = drawDiagnosticLines(graphics,advice,x+2,lineY,width-4,y+height,MUTED);
                graphics.disableScissor();
                if (lineY-3 > y+height && mouseX>=x && mouseX<x+width && mouseY>=y && mouseY<y+height)
                    hoveredResource = Component.literal(details);
            }
            return;
        }
        if (header && !status.equals(details) && mouseX>=x && mouseX<x+width && mouseY>=y && mouseY<top)
            hoveredResource = Component.literal(details);
        if(listOffset>20){
            TerminalUiPaint.recess(graphics,x,y+17,width,top-y-17+n*DIAGNOSTIC_ROW_HEIGHT+2);
            graphics.drawString(font,"材料",x+7,y+22,MUTED,false);
            int col=Math.min(46,(width-28)/4);
            rightText(graphics,"需求",x+width-9-col,y+22,col,MUTED);
            rightText(graphics,"缺少",x+width-9,y+22,col,MUTED);
            graphics.fill(x+6,y+34,x+width-7,y+35,0xFF969BAF);
        }
        diagnosticScroll=Math.clamp(diagnosticScroll,0,Math.max(0,rows.size()-visibleRows));
        for(int row=0;row<n;row++)
            drawRequirement(graphics,rows.get(diagnosticScroll+row),x,top+row*DIAGNOSTIC_ROW_HEIGHT,width,mouseX,mouseY);
        if(rows.size()>visibleRows){
            int track=visibleRows*DIAGNOSTIC_ROW_HEIGHT;
            int knob=Math.max(6,track*visibleRows/rows.size());
            int offset=(track-knob)*diagnosticScroll/(rows.size()-visibleRows);
            graphics.fill(x+width-5,top,x+width-2,top+track,PANEL_FACE);
            graphics.fill(x+width-5,top+offset,x+width-2,top+offset+knob,CYAN);
        }
    }

    private Component debugDetail() {
        if (preview == null || preview.craftable() || !preview.complete()) return Component.empty();
        if (!preview.missing().isEmpty()) {
            String values = preview.missing().stream().limit(4)
                    .map(value -> resourceName(value.item()).getString() + " "
                            + quantity(value.item(), value.amount()))
                    .reduce((left, right) -> left + "，" + right).orElse("");
            boolean hasCycleSeed = preview.nodes().stream()
                    .anyMatch(node -> node.cycle() && node.missing() > 0);
            return Component.translatable(hasCycleSeed
                    ? "gui.recursivecraft.debug.cycle_seed_missing"
                    : "gui.recursivecraft.debug.missing", values);
        }
        String cycles = preview.nodes().stream().filter(CraftlinePayloads.TreeNodeView::cycle).limit(4)
                .map(node -> resourceName(node.item()).getString())
                .distinct().reduce((left, right) -> left + " → " + right).orElse("");
        if (!cycles.isEmpty()) return Component.translatable("gui.recursivecraft.debug.cycle", cycles);
        return Component.translatable("gui.recursivecraft.debug.no_route");
    }

    private Component cycleAnalysis() {
        if (cachedCycleAnalysis == null) cachedCycleAnalysis = computeCycleAnalysis();
        return cachedCycleAnalysis;
    }

    private Component computeCycleAnalysis() {
        if (preview == null) return Component.empty();
        CraftlinePayloads.TreeNodeView cycle = preview.nodes().stream()
                .filter(node -> node.cycle() && node.missing() > 0)
                .findFirst()
                .orElseGet(() -> preview.nodes().stream()
                        .filter(CraftlinePayloads.TreeNodeView::cycle).findFirst().orElse(null));
        if (cycle == null) return Component.empty();

        Map<Integer, CraftlinePayloads.TreeNodeView> byId = new HashMap<>();
        preview.nodes().forEach(node -> byId.put(node.id(), node));
        List<CraftlinePayloads.TreeNodeView> chain = new ArrayList<>();
        CraftlinePayloads.TreeNodeView cursor = cycle;
        while (cursor != null) {
            chain.add(cursor);
            cursor = byId.get(cursor.parent());
        }
        java.util.Collections.reverse(chain);
        int start = Math.max(0, chain.size() - 5);
        for (int index = chain.size() - 2; index >= 0; index--) {
            if (chain.get(index).item().equals(cycle.item())) {
                start = index;
                break;
            }
        }
        List<String> route = new ArrayList<>();
        for (int index = start; index < chain.size(); index++) {
            CraftlinePayloads.TreeNodeView node = chain.get(index);
            String segment = resourceName(node.item()).getString();
            if (index + 1 < chain.size() && !node.family().isBlank()) {
                segment += " [" + familyName(node.family()).getString() + "]";
            }
            route.add(segment);
        }
        int candidates = Math.max(1, cycle.alternatives().size());
        return Component.translatable("gui.recursivecraft.debug.cycle_reason",
                String.join(" → ", route), resourceName(cycle.item()), candidates);
    }

    private List<PlanningDiagnosticRows.Row> diagnosticRows() {
        if (diagnosticPreview != preview || !java.util.Objects.equals(diagnosticBranch, focusedBranch)) {
            diagnosticPreview = preview;
            diagnosticBranch = focusedBranch;
            diagnosticRows = preview == null ? List.of() : focusedBranch == null
                    ? PlanningDiagnosticRows.build(preview.nodes(), preview.missing())
                    : PlanningDiagnosticRows.buildBranch(branchNodes(preview, focusedBranch));
            planDemand=new HashMap<>();
            branchDemand=new HashMap<>();
            if(preview!=null){
                // The server total accounts for tool reuse. Never sum the visual leaf nodes.
                if(focusedBranch==null)for(var material:preview.requiredMaterials())
                    planDemand.put(material.item(),material.amount());
                else for(var node:preview.nodes())branchDemand.put(node.id(),node.required());
            }
            shortageKinds=(int)diagnosticRows.stream().filter(r->!r.pending()).map(PlanningDiagnosticRows.Row::item).distinct().count();
        }
        return diagnosticRows;
    }

    private int diagnosticListOffset() {
        return treeDebugHeight()>=61?39:treeDebugHeight()>=38?16:0;
    }

    private int diagnosticCapacity() {
        return Math.max(1,(treeDebugHeight()-diagnosticListOffset()-4)/DIAGNOSTIC_ROW_HEIGHT);
    }

    private int drawDiagnosticLines(GuiGraphics g, String text, int x, int y, int width, int bottom, int color) {
        for (var line : font.split(Component.literal(text), width)) {
            if (y + font.lineHeight <= bottom) g.drawString(font, line, x, y, color, false);
            y += font.lineHeight + 3;
        }
        return y;
    }

    private Component diagnosticReason() {
        if(preview==null)return Component.empty();
        if (focusedBranch != null) {
            List<PlanningDiagnosticRows.Row> rows = diagnosticRows();
            if (rows.stream().anyMatch(row -> row.pending())) return Component.literal("待展开");
            if (rows.stream().anyMatch(row -> !row.pending())) return Component.literal("缺少材料");
            return Component.literal(preview.complete() ? "已展开" : "计算中");
        }
        if(preview.complete() && preview.craftable())return Component.literal("可提交合成");
        if(dev.recursivecraft.runtime.CraftingStorageNotice.isStorageError(preview.error()))
            return translated(preview.error());
        if(TerminalFailureAdvice.stoppedPlanning(preview.searching(),preview.craftable(),preview.searchStopReason()))
            return Component.translatable("gui.recursivecraft.plan_no_solution_yet");
        if(preview.complete() && !preview.missing().isEmpty())return Component.translatable("gui.recursivecraft.tree_complete_missing");
        if ("error.recursivecraft.plan_machine_unavailable".equals(preview.error()))
            return Component.literal("无可用机器");
        if(!preview.error().isEmpty() && !preview.error().equals("error.recursivecraft.plan_incomplete"))return translated(preview.error());
        if(!preview.complete())return Component.translatable(preview.searching()?"gui.recursivecraft.debug.partial":"gui.recursivecraft.tree_stopped",preview.pendingNodes());
        if(preview.craftable())return Component.translatable("gui.recursivecraft.debug.ready",preview.steps().size());
        return preview.error().isEmpty() ? Component.literal("无可用路线") : translated(preview.error());
    }

    private Component diagnosticSuggestion() {
        if (focusedBranch != null) return Component.empty();
        if(preview!=null && dev.recursivecraft.runtime.CraftingStorageNotice.isStorageError(preview.error()))
            return dev.recursivecraft.runtime.CraftingStorageNotice.suggestion(preview.error());
        if(preview!=null && preview.searching())return Component.translatable(preview.complete()
                ? "gui.recursivecraft.search_better_routes" : "gui.recursivecraft.auto_suggestion");
        if(preview!=null && !preview.searchStopReason().isEmpty())return Component.translatable("gui.recursivecraft.search_stopped_reason",translated(preview.searchStopReason()));
        if (preview != null && !preview.craftable()) {
            if ("error.recursivecraft.plan_machine_unavailable".equals(preview.error()) && preview.missing().isEmpty())
                return Component.literal("绑定兼容机器\n或右键节点更换配方");
            if (preview.error().equals("error.recursivecraft.plan_manual_recipe_required"))
                return Component.translatable("gui.recursivecraft.manual_suggestion");
            if (!preview.complete()) return Component.translatable(preview.error().equals("error.recursivecraft.plan_incomplete")
                    ? "gui.recursivecraft.auto_suggestion" : "gui.recursivecraft.stopped_suggestion");
            boolean cycle = preview.nodes().stream().anyMatch(node -> node.cycle() && node.missing() > 0);
            if (cycle) return Component.literal("补充循环种子，或更换配方");
            return !preview.missing().isEmpty()
                    ? Component.literal("补齐材料后重新规划")
                    : Component.literal("检查机器绑定或更换配方");
        }
        return Component.empty();
    }

    private static int diagnosticColumns(int width) {
        return 1;
    }

    private static long animationMillis() {
        return System.nanoTime() / 1_000_000L;
    }

    private static int withAlpha(int color, int alpha) {
        return (Math.clamp(alpha, 0, 255) << 24) | (color & 0xFFFFFF);
    }

    private int treeIconLeft(CraftlinePayloads.TreeNodeView node){
        return node.alternatives().size()>1||dev.recursivecraft.runtime.JustDireGooCompat.families().contains(node.family())?17:TREE_ICON_X;
    }

    private int treeIconSize(CraftlinePayloads.TreeNodeView node){return treeIconLeft(node)==17?21:27;}

    private void drawTreeNode(
            GuiGraphics graphics, CraftlinePayloads.TreeNodeView node, int x, int y,
            int mouseX, int mouseY, long animationNow) {
        int accent = treeBranchColors.getOrDefault(node.id(), TREE_BRANCH_COLORS[0]);
        int color = node.deferred() || node.pruned() ? 0xFFFFC56B
                : node.cycle() || node.missing() > 0 ? 0xFFFF818B
                : node.stockUsed() >= node.required() ? 0xFF79EDAA : accent;
        boolean hovered = mouseX >= x && mouseX < x + TREE_NODE_WIDTH
                && mouseY >= y && mouseY < y + TREE_NODE_HEIGHT;
        String key = treeOccurrenceKeys.get(node.id());
        PlanningTreePaint.drawCardFrame(graphics, x, y, TREE_NODE_WIDTH, TREE_NODE_HEIGHT,
                accent, color, hovered, treeGrowth.settle(key, animationNow));
        if (nodeMatchIndex>=0 && nodeMatchIndex<nodeMatches.size() && nodeMatches.get(nodeMatchIndex).id()==node.id()) {
            outline(graphics,x-1,y-1,TREE_NODE_WIDTH+2,TREE_NODE_HEIGHT+2,0xFFFFD475);
            outline(graphics,x,y,TREE_NODE_WIDTH,TREE_NODE_HEIGHT,0xFFFFD475);
        }
        // Arrival: one hard inner highlight instead of a full flashing frame.
        float flash = treeGrowth.flash(key, animationNow);
        if (flash > 0) {
            outline(graphics, x, y, TREE_NODE_WIDTH, TREE_NODE_HEIGHT,
                    withAlpha(accent, Math.round(210 * flash)));
            graphics.fill(x + 1, y + 1, x + TREE_NODE_WIDTH - 1, y + 2,
                    withAlpha(0xFFFFFFFF, Math.round(190 * flash)));
        }
        // The closure reflow reads through the cards: a short glint as the wave passes.
        float glint = treeGrowth.reflowGlow(key, animationNow);
        PlanningTreePaint.glint(graphics,x,y,TREE_NODE_WIDTH,TREE_NODE_HEIGHT,glint,0xFFE9FFF8);
        if (glint > 0) {
            // A pale wash under the text makes the closing wave readable at 100% zoom.
            graphics.fill(x, y, x + TREE_NODE_WIDTH, y + TREE_NODE_HEIGHT,
                    withAlpha(0xFF7FE8D0, Math.round(34 * glint)));
            graphics.fill(x + 1, y + 1, x + TREE_NODE_WIDTH - 1, y + 2,
                    withAlpha(0xFFFFFFFF, Math.round(190 * glint)));
            outline(graphics, x, y, TREE_NODE_WIDTH, TREE_NODE_HEIGHT,
                    withAlpha(0xFFE9FFF8, Math.round(120 * glint)));
        }
        // Diagnosis ends on the gap: the status rail is the only thing allowed to pulse.
        float pulse = treeGrowth.diagnosisPulse(key, animationNow);
        if (pulse > 0) {
            graphics.fill(x, y + 8, x + 3, y + TREE_NODE_HEIGHT - 8,
                    withAlpha(0xFFFF9AA4, Math.round(235 * pulse)));
            outline(graphics, x - 1, y - 1, TREE_NODE_WIDTH + 2, TREE_NODE_HEIGHT + 2,
                    withAlpha(0xFFFF9AA4, Math.round(160 * pulse)));
        }
        boolean faded = treeGrowth.diagnosisFade(animationNow) > 0
                && !treeGrowth.onCriticalPath(key);
        int veil = Math.round(77 * treeGrowth.diagnosisFade(animationNow));
        if (node.alternatives().size() > 1) {
            boolean replaceHovered=hovered && mouseX<x+15 && mouseY<y+15;
            PlanningTreePaint.drawExchange(graphics,x+2,y+2,accent,replaceHovered);
        }
        // 凝胶转化配方的特别提醒：凝胶会力竭，需要复活物维持。
        if (dev.recursivecraft.runtime.JustDireGooCompat.families().contains(node.family())) {
            boolean badgeHovered = mouseX >= x + 2 && mouseX < x + 14
                    && mouseY >= y + 16 && mouseY < y + 28;
            graphics.fill(x + 2, y + 16, x + 14, y + 28,
                    badgeHovered ? 0xFF2E6B52 : 0xFF1F4A38);
            drawCenteredNoShadow(graphics, "胶", x + 7, y + 19, badgeHovered ? TEXT : 0xFF9FCDB4);
            if (badgeHovered) hoveredResource = Component.translatable("gui.recursivecraft.tree_goo_exhausts");
        }
        if (!node.recipes().isEmpty() || node.pruned()) {
            int buttonX = x + TREE_NODE_WIDTH - 15;
            boolean pruneHovered = mouseX >= buttonX && mouseX < x + TREE_NODE_WIDTH
                    && mouseY >= y && mouseY < y + 15;
            graphics.fill(buttonX, y + 2, x + TREE_NODE_WIDTH - 2, y + 14,
                    pruneHovered ? 0xFF42657B : 0xFF284254);
            drawCenteredNoShadow(graphics, node.pruned() ? "+" : "×", buttonX + 7, y + 3, TREE_TEXT);
            if (pruneHovered) hoveredResource = Component.translatable(node.pruned()
                    ? "gui.recursivecraft.tree_expand" : "gui.recursivecraft.tree_prune");
        }
        ResourceVisual visual=resourceVisual(node.item());
        int itemX=x+treeIconLeft(node),itemY=y+TREE_ICON_Y,size=treeIconSize(node);
        PlanningTreePaint.socket(graphics,itemX,itemY,size,accent,Math.max(glint,flash));
        graphics.pose().pushPose();
        graphics.pose().translate(itemX,itemY,0);
        graphics.pose().scale(size/16F,size/16F,1);
        renderResourceIcon(graphics,visual,0,0);
        graphics.pose().popPose();
        if(mouseX>=itemX&&mouseX<itemX+size&&mouseY>=itemY&&mouseY<itemY+size){
            if(!visual.stack().isEmpty())hoveredStack=visual.stack();else hoveredResource=visual.name();
        }
        int right=x+TREE_NODE_WIDTH-((!node.recipes().isEmpty()||node.pruned())?18:7);
        String needed=quantity(node.item(),node.required());
        int nw=Math.min(47,font.width(needed));
        drawFittedString(graphics,visual.name(),x+TREE_CONTENT_X,y+6,right-x-TREE_CONTENT_X-nw-3,0xFFF3FBFF);
        rightText(graphics,needed,right,y+6,nw,node.missing()>0?0xFFFF818B:accent);
        String available=immediateTree?"":amountValue(node.item(),node.available());
        String allocated=immediateTree?"":amountValue(node.item(),node.stockUsed());
        if(immediateTree)drawFittedString(graphics,Component.translatable("gui.recursivecraft.tree_stock_pending"),
                x+TREE_CONTENT_X,y+21,112,TREE_MUTED);
        else {
            graphics.drawString(font,"库存",x+43,y+21,0xFFB2CADA,false);
            rightText(graphics,available,x+88,y+21,26,TREE_TEXT);
            graphics.drawString(font,"本处分配",x+91,y+21,0xFFB2CADA,false);
            rightText(graphics,allocated,x+155,y+21,27,TREE_TEXT);
        }
        Component detail = immediateTree ? Component.translatable("gui.recursivecraft.tree_missing_pending")
                : Component.translatable(
                node.parent() >= 0 && node.available() > 0 && node.stockUsed() == 0 && node.missing() > 0
                        ? "gui.recursivecraft.tree_stock_allocated" : "gui.recursivecraft.tree_missing_line",
                amountValue(node.item(), node.missing()));
        drawFittedString(graphics,detail,x+TREE_CONTENT_X,y+32,immediateTree?110:69,
                node.missing()>0?0xFFFF818B:0xFFB2CADA);
        if(!immediateTree){
            String state=node.pruned()?"已剪枝":node.deferred()?"待展开":node.missing()>0?"缺料":
                    node.parent()<0?"目标":node.stockUsed()>=node.required()?"已满足":"合成";
            rightText(graphics,state,x+153,y+32,38,color);
        }
        if (node.deferred()) {
            drawFittedString(graphics, Component.translatable(!immediateTree && preview.manualMode() ? "gui.recursivecraft.tree_choose_recipe" : preview.searching() ? "gui.recursivecraft.tree_waiting" : "gui.recursivecraft.tree_unresolved"),
                    x + 6, y + 43, TREE_NODE_WIDTH - 46, 0xFFFFC56B);
        } else if (node.pruned()) {
            drawFittedString(graphics, Component.translatable("gui.recursivecraft.tree_pruned"),
                    x + 6, y + 43, TREE_NODE_WIDTH - 46, 0xFFFFC56B);
        } else if (node.cycle() && node.missing() > 0) {
            drawFittedString(graphics, Component.translatable("gui.recursivecraft.tree_cycle_seed"),
                    x + 6, y + 43, TREE_NODE_WIDTH - 46, 0xFFFF818B);
        } else if (!node.family().isEmpty()) {
            drawFittedString(graphics, familyName(node.family()),
                    x + 6, y + 43, TREE_NODE_WIDTH - 46, TREE_MUTED);
        }
        if (node.recipes().size() > 1) {
            rightText(graphics,"R:"+node.recipes().size(),x+145,y+43,24,0xFFFFC56B);
        }
        if (node.deferred() || hasTreeChildren(node)) {
            boolean expanded = (immediateTree && hasTreeChildren(node) || !node.deferred())
                    && !collapsedTreeResources.contains(nodeKey(node));
            graphics.drawString(font, expanded ? "▼" : "▶",
                    x + TREE_NODE_WIDTH - 12, y + 43, accent, false);
        }
        // Scaled labels still follow the canvas. A body hover repeats these exact values
        // at normal GUI text size; native item and action tooltips retain precedence.
        if (hovered && popup == null && !treeSettingsOpen && hoveredResource == null && hoveredStack.isEmpty()) {
            boolean clipped=font.width(visual.name())>right-x-TREE_CONTENT_X-nw-3 || font.width(needed)>nw
                    || font.width(available)>26 || font.width(allocated)>27 || font.width(detail)>69;
            if (treeZoom <= .35F || clipped) {
                Component name=Component.literal(visual.name().getString()+" "+needed);
                Component stock=immediateTree ? Component.translatable("gui.recursivecraft.tree_stock_pending")
                        : Component.translatable("gui.recursivecraft.tree_stock_line",available,allocated);
                hoveredTreeDetails=List.of(name,stock,detail);
            }
        }
        if (faded) graphics.fill(x, y, x + TREE_NODE_WIDTH, y + TREE_NODE_HEIGHT, withAlpha(0x00060E14, veil));
    }

    private String supplyHover = "";

    private boolean wideOrderHeader(){
        return controls().sidebarX()-orderListWidth()-22>=215;
    }
    private ExecutionGrid executionGrid(){
        return ExecutionGrid.of(panelLeft()+16+orderListWidth(),panelTop()+ORDER_BODY_TOP,
                panelTop()+panelHeight()-12,panelWidth()-28-orderListWidth(),wideOrderHeader(),orderErrorNoticeHeight());
    }

    private int queueMaxScroll(){
        int capacity=Math.max(1,(panelHeight()-ORDER_BODY_TOP-29-12-4+3)/ORDER_LIST_ROW_HEIGHT);
        return Math.max(0,state.orders().size()-capacity);
    }

    private void drawOrders(GuiGraphics graphics, int mouseX, int mouseY) {
        orderIconHits.clear();
        orderCellHits.clear();
        int left = panelLeft();
        int top = panelTop();
        int width = panelWidth();
        int bottom=top+panelHeight()-12;
        int bodyY=top+ORDER_BODY_TOP;
        int listX=left+10,listWidth=orderListWidth();
        int detailX=listX+listWidth+6,detailWidth=left+width-ORDER_RIGHT_PAD-detailX;
        TerminalUiPaint.recess(graphics,listX,bodyY,listWidth,bottom-bodyY);
        graphics.drawString(font,Component.translatable("gui.recursivecraft.orders"),listX+8,bodyY+8,TEXT,false);
        rightText(graphics,Integer.toString(state.orders().size()),listX+listWidth-8,bodyY+8,32,MUTED);
        graphics.fill(listX+6,bodyY+23,listX+listWidth-6,bodyY+24,EDGE);
        int rowY=bodyY+29;
        orderScroll=Math.clamp(orderScroll,0,queueMaxScroll());
        for(int index=orderScroll;index<state.orders().size()&&rowY+QUEUE_CARD<=bottom-4;index++){
            var order=state.orders().get(index);
            boolean selected=order.id().equals(selectedOrder);
            boolean hovered=mouseX>=listX+5&&mouseX<listX+listWidth-5&&mouseY>=rowY&&mouseY<rowY+QUEUE_CARD;
            TerminalUiPaint.insetRow(graphics,listX+5,rowY,listWidth-10,QUEUE_CARD,selected,hovered);
            if(selected)graphics.fill(listX+5,rowY,listX+7,rowY+QUEUE_CARD,0xFF246C7B);
            var visual=resourceVisual(order.target());
            String quantity=quantity(order.target(),order.requested());
            int right=listX+listWidth-12,room=right-listX-30,q=Math.min(room/2,font.width(quantity));
            drawFittedString(graphics,visual.name(),listX+30,rowY+6,room-q-3,TEXT);
            rightText(graphics,quantity,right,rowY+6,q,TEXT);
            boolean done=order.status().equals("COMPLETE");
            String status=Component.translatable("status.recursivecraft."+order.status().toLowerCase(java.util.Locale.ROOT)).getString();
            if(!done&&order.acceleration()>=2)status+=" ×"+order.acceleration();
            int steps=order.totalSteps();
            String progress=done?steps+" 步":"步骤 "+Math.min(steps,order.currentStep()+1)+"/"+steps;
            int pw=done?0:Math.min(font.width(progress),room/2);
            drawFittedString(graphics,Component.literal(status),listX+30,rowY+20,room-pw-2,ExecutionGrid.tone(order.status()));
            if(!done)rightText(graphics,progress,right,rowY+20,pw,MUTED);
            if(!done){
                double ratio=selected&&orderDetail!=null&&order.id().equals(orderDetail.id())
                        ?orderProgressPercent(orderDetail)/100.0
                        :Math.clamp((order.currentStep()+(double)order.completedOperations()/Math.max(1,order.stepOperations()))/Math.max(1,steps),0,1);
                graphics.fill(listX+30,rowY+32,right,rowY+34,0xFF868FA6);
                graphics.fill(listX+30,rowY+32,listX+30+(int)(room*ratio),rowY+34,ExecutionGrid.progress(order.status()));
            }
            if (hovered && done) hoveredResource=Component.literal(visual.name().getString()+" "+quantity+" · "+status);
            else if(hovered)hoveredResource=Component.literal(visual.name().getString()+" "+quantity+" · #"+order.id()+"\n"+status+" · "+progress+
                    (order.stepOperations()>0?" · 次数 "+order.completedOperations()+" / "+order.stepOperations():"")+
                    (order.message().isEmpty()?"":"\n"+translated(order.message()).getString()));
            drawResourceIcon(graphics,visual,listX+10,rowY+5,mouseX,mouseY);
            rowY+=ORDER_LIST_ROW_HEIGHT;
        }

        var selectedView=selectedOrder();
        boolean settled=selectedView!=null && selectedView.status().equals("COMPLETE")
                || orderDetail!=null && orderDetail.id().equals(selectedOrder) && orderDetail.status().equals("COMPLETE");
        TerminalUiPaint.recess(graphics,detailX,bodyY,detailWidth,bottom-bodyY);
        if (settled) {
            drawCenteredNoShadow(graphics,Component.translatable("status.recursivecraft.complete"),
                    detailX+detailWidth/2,bodyY+(bottom-bodyY-9)/2,0xFF247144);
            return;
        }
        if (orderDetail == null || selectedOrder == null || !orderDetail.id().equals(selectedOrder)) {
            drawCenteredNoShadow(graphics, Component.translatable("gui.recursivecraft.order_detail.loading"),
                    detailX + detailWidth / 2, bodyY + 48, MUTED);
            return;
        }
        boolean wide=wideOrderHeader();
        int headerX=detailX,headerY=wide?top+28:bodyY;
        int headerWidth=wide?controls().sidebarX()-orderListWidth()-22:detailWidth;
        if(wide)TerminalUiPaint.recess(graphics,headerX,headerY,headerWidth,44);
        var target=resourceVisual(orderDetail.target());
        String title=target.name().getString()+" "+quantity(orderDetail.target(),orderDetail.requested());
        int percent=orderProgressPercent(orderDetail);
        String progress=Component.translatable("gui.recursivecraft.total_progress",percent).getString();
        String eta="预计剩余 "+OrderTimingReport.time(OrderTimingReport.estimatedRemainingTicks(orderDetail));
        int ew=Math.min(font.width(eta),headerWidth/3),pw=Math.min(font.width(progress),headerWidth/3);
        int py=headerY+(wide?10:19);
        int px=wide?headerX+headerWidth-ew-pw-18:headerX+8;
        drawFittedString(graphics,Component.literal(title),headerX+29,headerY+(wide?10:4),
                wide?px-headerX-33:headerWidth-36,TEXT);
        drawFittedString(graphics,Component.literal(progress),px,py,pw,0xFF246178);
        rightText(graphics,eta,headerX+headerWidth-8,py,wide?ew:headerWidth-pw-20,MUTED);
        if(mouseX>=headerX&&mouseX<headerX+headerWidth&&mouseY>=headerY&&mouseY<headerY+38)
            hoveredResource=Component.literal(title+" · "+progress+" · "+eta);
        drawResourceIcon(graphics,target,headerX+8,headerY+(wide?6:2),mouseX,mouseY);
        int progressX=headerX+8,barY=headerY+(wide?28:33),barWidth=headerWidth-16;
        int tip=progressX+Math.round(barWidth*percent/100F);
        graphics.fill(progressX,barY,progressX+barWidth,barY+5,0xFF8E94AB);
        if(tip>progressX){
            graphics.fill(progressX,barY,tip,barY+5,ExecutionGrid.progress(orderDetail.status()));
            graphics.fill(progressX,barY,tip,barY+1,0x65FFFFFF);
        }
        if(wide)drawOrderStatistics(graphics,detailX,bodyY,detailWidth,mouseX,mouseY);
        else if(mouseX>=headerX&&mouseX<headerX+headerWidth&&mouseY>=headerY&&mouseY<headerY+38)
            supplyHover=title+" · "+progress+" · "+eta+"\n"+String.join(" · ",orderStatistics().labels());
        int noticeHeight=orderErrorNoticeHeight();
        if(noticeHeight>0) {
            String context=orderFailureContext();
            String message=orderDetail.message().isEmpty()?Component.translatable("gui.recursivecraft.failure.unknown").getString():translated(orderDetail.message()).getString();
            String advice=Component.translatable(TerminalFailureAdvice.key(orderDetail.message())).getString();
            TerminalOutcomePanel.draw(graphics,font,detailX+8,bodyY+(wide?28:43),detailWidth-16,noticeHeight,
                    Component.translatable("gui.recursivecraft.failure.title").getString(),message,context,advice,BAD);
            if(mouseX>=detailX+8&&mouseX<detailX+detailWidth-8&&mouseY>=bodyY+(wide?28:43)&&mouseY<bodyY+(wide?28:43)+noticeHeight)
                hoveredResource=Component.literal(message+"\n"+context+"\n"+advice+"\n#"+orderDetail.id());
        }
        var grid=executionGrid();
        int stepY=grid.top(),rowHeight=ORDER_STEP_ROW_HEIGHT,cardWidth=grid.width();
        List<CraftlinePayloads.OrderStepDetail> displayedSteps=displayedOrderSteps();
        orderStepScroll=Math.clamp(orderStepScroll,0,grid.maxScroll(displayedSteps.size()));
        int start=orderStepScroll*grid.columns();
        int end=Math.min(displayedSteps.size(),start+grid.rows()*grid.columns());
        int trails=0;
        long frame=animationMillis();
        graphics.enableScissor(detailX+2,stepY,detailX+detailWidth-2,grid.bottom());
        for(int index=start;index<end;index++){
            var step=displayedSteps.get(index);
            int targetX=grid.left(index-start),targetY=grid.y(index-start);
            var point = orderCellMotion.move(step.index(),targetX,targetY,frame);
            int cardX = Math.round(point.x()), currentY = Math.round(point.y());
            var hit = new OrderCellHit(cardX,currentY,cardWidth,rowHeight-1);
            orderCellHits.put(step.index(),hit);
            boolean hovered = hit.contains(mouseX,mouseY);
            long returned=OrderVisualsClient.returned(selectedOrder,step);
            boolean complete=step.status().equals("COMPLETE")||step.outputAmount()>0&&returned>=step.outputAmount();
            String state=ExecutionGrid.state(orderDetail.status(),step.status(),complete,
                    step.inFlightOperations()>0||step.status().equals("RUNNING"));
            boolean working=state.equals("RUNNING");
            int fill=ExecutionGrid.surface(state),statusStripe=ExecutionGrid.tone(state);
            graphics.fill(cardX,currentY,cardX+cardWidth,currentY+rowHeight-1,fill);
            graphics.fill(cardX+2,currentY+2,cardX+4,currentY+rowHeight-3,statusStripe);
            graphics.enableScissor(cardX,currentY,cardX+cardWidth,currentY+rowHeight-1);
            float receipt=ExecutionGrid.frozen(orderDetail.status())?0:OrderVisualsClient.receiptPulse(selectedOrder,step.index());
            String style=OrderCrystalEffects.style(step.family())==0?step.machineBlock():step.family();
            OrderCrystalEffects.step(graphics,cardX,currentY,cardWidth,rowHeight-1,step.index(),style,
                    working,complete,receipt,frame);
            if(state.startsWith("WAITING")&&!working){
                int a=(int)(80+65*Math.sin((frame%2400)*Math.PI/1200));
                graphics.fill(cardX+2,currentY+4,cardX+4,currentY+38,withAlpha(0xFFFFEDBC,a));
            }
            if(hovered || step.index()==selectedOrderStep || point.reveal()<1)
                outline(graphics,cardX,currentY,cardWidth,rowHeight-1,0xFF9BD7FF);
            ResourceVisual visual = resourceVisual(step.output());
            drawResourceIcon(graphics,visual,cardX+cardWidth-22,currentY+3,mouseX,mouseY);
            graphics.drawString(font,trim(visual.name().getString(),cardWidth-29),cardX+5,currentY+5,0xFF44465C,false);
            drawFittedString(graphics,Component.literal(returned + " / " + step.outputAmount()),
                    cardX+5,currentY+17,cardWidth-(receipt>0?59:31),0xFF283A46);
            long remaining = Math.max(0,step.outputAmount()-returned);
            Component stateText = complete ? Component.translatable("gui.recursivecraft.execution.done")
                    : Component.translatable(working ? "gui.recursivecraft.execution.remaining" : "gui.recursivecraft.execution.planned",remaining);
            // The compact grid keeps machine and progress in two readable lines.
            if(hovered&&!(mouseX>=cardX+cardWidth-22&&mouseX<cardX+cardWidth-6&&mouseY>=currentY+3&&mouseY<currentY+19)){
                supplyHover=visual.name().getString()+" · "+returned+" / "+step.outputAmount()+" · "+stateText.getString()
                        +"\n"+stepMachineText(step).getString()+(step.supplySummary().isEmpty()?"":"\n"+step.supplySummary());
            }
            ResourceLocation machineId = ResourceLocation.tryParse(step.machineBlock());
            ItemStack machineStack = step.family().equals("crafting") ? Items.CRAFTING_TABLE.getDefaultInstance()
                    : step.family().equals("smithing") ? Items.SMITHING_TABLE.getDefaultInstance()
                    : step.family().equals("stonecutting") ? Items.STONECUTTER.getDefaultInstance()
                    : step.family().equals("recursivecraft:pentacle_package") ? item("occultism:pentacle_craft")
                    : step.family().equals("recursivecraft:trade") ? BuiltInRegistries.ITEM.get(
                            ResourceLocation.fromNamespaceAndPath("recursivecraft","villager_trade_station")).getDefaultInstance()
                    : machineId == null ? ItemStack.EMPTY : BuiltInRegistries.BLOCK.get(machineId).asItem().getDefaultInstance();
            int machineTextX=cardX+5;
            int art=OrderCrystalEffects.style(style);
            if (!machineStack.isEmpty()) {
                var machineIcon=new ResourceVisual(machineStack,machineStack.getHoverName(),0,"",null);
                if(working&&art!=0)trackResourceIcon(machineIcon,cardX+5,currentY+26,mouseX,mouseY);
                else drawResourceIcon(graphics,machineIcon,cardX+5,currentY+26,mouseX,mouseY);
                if(mouseX>=cardX+5&&mouseX<cardX+21&&mouseY>=currentY+26&&mouseY<currentY+42)supplyHover="";
                machineTextX+=19;
            }
            if(working&&art!=0){
                graphics.enableScissor(cardX+5,currentY+26,cardX+21,currentY+42);
                graphics.fill(cardX+5,currentY+26,cardX+21,currentY+42,fill);
                OrderCrystalEffects.machine(graphics,cardX+5,currentY+26,art,frame+step.index()*157L);
                graphics.disableScissor();
                machineTextX=cardX+24;
            }
            String stateName=switch(state){
                case "RUNNING" -> "加工中";
                case "PENDING","QUEUED" -> "待投料";
                case "WAITING_INPUTS" -> "等材料";
                case "WAITING_MACHINE" -> "等机器";
                default -> Component.translatable("status.recursivecraft."+state.toLowerCase(java.util.Locale.ROOT)).getString();
            };
            int labelWidth=Math.min(font.width(stateName),Math.max(22,cardWidth/3));
            Component machine=machineStack.isEmpty()?stepMachineText(step):machineStack.getHoverName();
            drawFittedString(graphics,machine,machineTextX,currentY+29,cardX+cardWidth-machineTextX-labelWidth-8,0xFF343E54);
            rightText(graphics,stateName,cardX+cardWidth-6,currentY+29,labelWidth,statusStripe);
            if(receipt>0 && OrderVisualsClient.delta(selectedOrder,step.index())>0){
                rightText(graphics,"+"+compact(OrderVisualsClient.delta(selectedOrder,step.index())),
                        cardX+cardWidth-25,currentY+17,27,0xFF145C58);
            }
            int filled = step.outputAmount()<=0 ? 0 : (int)Math.min(cardWidth-2,
                    (cardWidth-2)*(returned/(double)step.outputAmount()));
            graphics.fill(cardX+1,currentY+rowHeight-3,cardX+1+filled,currentY+rowHeight-1,0xFF287D89);
            if(point.reveal()<1){
                int front=cardX+1+Math.round((cardWidth-2)*point.reveal());
                graphics.fill(front,currentY+1,cardX+cardWidth-1,currentY+rowHeight-2,withAlpha(fill,166));
                graphics.fill(front,currentY+1,front+1,currentY+rowHeight-2,0xDDFFFFFF);
            }
            graphics.disableScissor();
        }
        if(displayedSteps.isEmpty()&&!orderDetail.status().equals("ERROR"))drawCenteredNoShadow(graphics,
                Component.literal("暂无可显示的执行步骤"),detailX+detailWidth/2,
                stepY+Math.max(12,(grid.bottom()-stepY)/2),0xFF676B82);
        graphics.disableScissor();
        if(noticeHeight==0&&!ExecutionGrid.frozen(orderDetail.status())){
            // Use the gutter above the cells. Only the last few live receipts get a moving head.
            int rail=stepY-3;
            for(int index=start;index<end&&trails<4;index++){
                int id=displayedSteps.get(index).index();
                float remaining=OrderVisualsClient.receiptPulse(selectedOrder,id);
                if(remaining<=0)continue;
                trails++;
                OrderCrystalEffects.receiptTrail(graphics,grid.left(index-start)+cardWidth,
                        grid.y(index-start)+10,rail,detailX+3,tip,barY+3,remaining);
                if(remaining<.22F)graphics.fill(tip-1,barY-1,tip+1,barY+6,0xFFB9FFF1);
            }
        }
        String message=orderDetail.message().isEmpty()?"":translated(orderDetail.message()).getString();
        if(!orderDetail.status().equals("ERROR")){
            if(message.isEmpty())message=waitingSummary(displayedSteps);
            graphics.fill(detailX+6,bottom-20,detailX+detailWidth-6,bottom-19,0xFF8E93A7);
            drawFittedString(graphics,Component.literal(message),detailX+8,bottom-14,detailWidth-16,MUTED);
            if(mouseX>=detailX&&mouseX<detailX+detailWidth&&mouseY>=bottom-20&&mouseY<bottom&&!message.isEmpty())
                hoveredResource=Component.literal(message);
        }
    }

    private String waitingSummary(List<CraftlinePayloads.OrderStepDetail> steps){
        StringBuilder names=new StringBuilder();
        int count=0;
        for(var step:steps)if(step.status().equals("WAITING_INPUTS")){
            if(count++<3){
                if(!names.isEmpty())names.append("、");
                names.append(resourceVisual(step.output()).name().getString());
            }
        }
        return count==0?"":"等待材料 · "+names+(count>3?" 等 "+count+" 个步骤":"");
    }

    private List<Integer> accelTiers() {
        List<Integer> tiers = new ArrayList<>();
        tiers.add(0);
        int maximum = AccelerationUpgradeClient.maximum();
        for (int factor = 2; factor <= maximum && tiers.size() < 17; factor <<= 1) tiers.add(factor);
        if (tiers.size() == 1) tiers.add(Math.max(2, maximum));
        return tiers;
    }

    private int accelFactor() {
        if (accelExactFactor >= 0) return accelExactFactor;
        List<Integer> tiers = accelTiers();
        return tiers.get(Math.clamp(accelTier, 0, tiers.size() - 1));
    }

    private int accelWidth() { return OrderPageLayout.accelerationWidth(panelWidth()); }
    private int accelTrackWidth() { return OrderPageLayout.trackWidth(panelWidth()); }
    private int accelLeft() { return panelLeft() + 18; }
    private int accelTop() { return panelTop() + CONTROL_TOP; }
    private int accelTrackX() { return accelLeft() + ACCEL_LABEL_WIDTH; }

    private int accelThumbCenter() {
        List<Integer> tiers = accelTiers();
        int span = accelTrackWidth() - 2 * ACCEL_TRACK_PAD;
        if (tiers.size() <= 1) return accelTrackX() + ACCEL_TRACK_PAD + span / 2;
        double ratio = Math.clamp(accelTier, 0, tiers.size() - 1) / (double) (tiers.size() - 1);
        return accelTrackX() + ACCEL_TRACK_PAD + (int) Math.round(ratio * span);
    }

    private boolean accelHit(double mouseX, double mouseY) {
        return mouseX >= accelLeft() && mouseX < accelTrackX() + accelTrackWidth()
                && mouseY >= accelTop() && mouseY < accelTop() + 20;
    }

    private void accelDrag(double mouseX) {
        List<Integer> tiers = accelTiers();
        if (tiers.size() <= 1) { accelTier = 0; return; }
        int span = accelTrackWidth() - 2 * ACCEL_TRACK_PAD;
        double ratio = span <= 0 ? 0 : (mouseX - accelTrackX() - ACCEL_TRACK_PAD) / span;
        int next = (int) Math.round(Math.clamp(ratio, 0, 1) * (tiers.size() - 1));
        if (next == accelTier && accelExactFactor < 0) return;
        accelTier = next;
        accelExactFactor = -1;
        if (accelFactorBox != null) accelFactorBox.setValue(Integer.toString(accelFactor()));

        // 松手（applyAcceleration 发包）不再补一声。最左那档 = 关闭，用收尾那记轻鸣。
        if (next == 0) AccelerationSound.release();
        else AccelerationSound.engage(tiers.get(next), null);
    }

    /**
     * 松手那一刻才把选中的倍率发给服务端，拖动过程不刷包。
     *
     * <p>倍率属于当前选中的订单，覆盖该订单全部工作机器；订单/步骤由服务端校验。
     */
    private void applyAcceleration() {
        if (selectedOrder == null) return;
        send(new CraftlinePayloads.AccelerateOrder(selectedOrder, selectedOrderStep, accelFactor()));
    }

    private void commitAccelFactorBox() {
        if (accelFactorBox == null || !accelFactorBox.isFocused()) return;
        try {
            int entered = Integer.parseInt(accelFactorBox.getValue());
            accelExactFactor = entered <= 0 ? 0 : Math.clamp(entered, 2, 1024);
            accelFactorBox.setValue(Integer.toString(accelExactFactor));
            applyAcceleration();
        } catch (NumberFormatException ignored) {
            accelFactorBox.setValue(Integer.toString(accelFactor()));
        }
        accelFactorBox.setFocused(false);
    }

    private void drawAccelSlider(GuiGraphics graphics, int mouseX, int mouseY) {
        TerminalUiPaint.recess(graphics,panelLeft()+10,panelTop()+28,orderListWidth(),44);
        accelHover = accelHit(mouseX, mouseY);
        boolean ready = selectedOrder != null;
        List<Integer> tiers = accelTiers();
        int tier = accelFactor();
        int top = accelTop();
        int trackX = accelTrackX();
        int trackY = top + 7;
        int span = accelTrackWidth() - 2 * ACCEL_TRACK_PAD;
        int thumb = Math.clamp(accelThumbCenter(), trackX + ACCEL_TRACK_PAD, trackX + ACCEL_TRACK_PAD + span);
        // The adjacent editable field already displays the exact multiplier.
        Component label = Component.literal(tier <= 0 ? "关闭" : "加速");
        drawFittedString(graphics, label, accelLeft(), top + 6, ACCEL_LABEL_WIDTH-4,
                !ready || tier <= 0 ? MUTED : AccelerationUpgradeClient.known() ? BLUE : WARN);
        // 加速条**上方**实时显示剩余储存时间 / 时间流体，随 acceleration_live 每 10 tick 刷新。
        if (ready && AccelerationUpgradeClient.known()) {
            String balance = AccelerationUpgradeClient.remainingText();
            graphics.drawString(font, trim(balance, accelWidth()), accelLeft(),
                    top - 16, AccelerationUpgradeClient.unlimited() ? GOOD : MUTED, false);
        }
        AeUpgradeStyle.inset(graphics, trackX, trackY, accelTrackWidth(), 5, accelDragging);
        graphics.fill(trackX + 1, trackY + 1, thumb + ACCEL_THUMB_WIDTH / 2, trackY + 4,
                ready && tier > 0 ? CYAN : PANEL_LIGHT);
        AeScaleSlider.ticks(graphics, trackX, trackY, accelTrackWidth(), tiers.size() - 1);
        AeUi.sliderKnob(graphics, thumb - ACCEL_THUMB_WIDTH / 2, AeScaleSlider.knobY(trackY, 5),
                accelDragging || accelHover, true);
    }

    private int orderProgressPercent(CraftlinePayloads.OrderDetail detail) {
        if (detail.status().equals("COMPLETE")) return 100;
        double total = 0;
        double completed = 0;
        for (CraftlinePayloads.OrderStepDetail step : detail.steps()) {
            total += Math.max(1, step.operations());
            double returnedOperations = step.outputAmount() <= 0 ? step.completedOperations()
                    : OrderVisualsClient.returned(detail.id(),step) / (double) step.outputAmount() * step.operations();
            completed += Math.min(step.operations(), returnedOperations);
        }
        return total <= 0 ? 0 : Mth.clamp((int) Math.round(completed * 100.0 / total), 0, 100);
    }

    private record OrderStats(String[] labels,int tone) { }

    private OrderStats orderStatistics(){
        int complete=0,machines=0,waiting=0;
        long returning=0;
        for(var step:orderDetail.steps()){
            if(step.status().equals("COMPLETE"))complete++;
            if(step.status().equals("WAITING_INPUTS"))waiting++;
            machines+=step.machineCount();
            returning+=step.inFlightOperations();
        }
        String last=waiting>0?"等待材料 "+waiting:
                Component.translatable("status.recursivecraft."+orderDetail.status().toLowerCase(java.util.Locale.ROOT)).getString();
        return new OrderStats(new String[]{"已完成 "+complete+"/"+orderDetail.steps().size(),"并行机器 "+machines,"等待回网 "+returning,last},
                waiting>0?WARN:statusColor(orderDetail.status()));
    }

    private void drawOrderStatistics(GuiGraphics g,int x,int y,int w,int mx,int my){
        int cell=(w-80)/4;
        g.drawString(font,"执行步骤",x+8,y+8,TEXT,false);
        var stats=orderStatistics();
        String[] labels=stats.labels();
        for(int i=0;i<4;i++)drawFittedString(g,Component.literal(labels[i]),x+71+cell*i,y+8,cell-3,
                i==3?stats.tone():MUTED);
        if(mx>=x&&mx<x+w&&my>=y&&my<y+23)hoveredResource=Component.literal(String.join(" · ",labels));
        g.fill(x+6,y+23,x+w-6,y+24,0xFF8E93A7);
    }

    private int orderErrorNoticeHeight() {
        return orderDetail!=null&&orderDetail.status().equals("ERROR")
                ?ExecutionGrid.noticeHeight(panelHeight(),wideOrderHeader()):0;
    }

    private String orderFailureContext() {
        if(orderDetail==null)return "";
        var observed=dev.recursivecraft.runtime.OrderFailureNotice.decode(orderDetail.message());
        int failedIndex=observed==null?orderDetail.currentStep():observed.step();
        var step=orderDetail.steps().stream().filter(s->s.status().equals("ERROR")).findFirst()
                .orElseGet(()->orderDetail.steps().stream().filter(s->s.index()==failedIndex).findFirst().orElse(null));
        if(step==null)return "订单 #"+orderDetail.id().toString().substring(0,8)+" · 服务端未返回具体步骤";
        String context="步骤 "+(step.index()+1)+" / "+orderDetail.steps().size()+" · "+resourceVisual(step.output()).name().getString();
        if(!step.machineBlock().isEmpty())context+="\n"+stepMachineText(step).getString()+" · "+step.machineDimension();
        else context+="\n"+stepMachineText(step).getString();
        return context+"\n配方："+step.recipe();
    }

    private Component stepMachineText(CraftlinePayloads.OrderStepDetail step) {
        if (step.family().equals("recursivecraft:pentacle_package")) return Component.literal("终端内法阵封装");
        if (step.family().equals("smithing")) return Component.literal("终端内锻造");
        if (step.family().equals("stonecutting")) return Component.literal("终端内切石");
        if (step.family().equals("crafting")) {
            return Component.translatable("gui.recursivecraft.machine.internal");
        }
        if (step.machineBlock().isEmpty()) {
            if (step.family().equals("recursivecraft:trade")) return Component.literal("AE 库存自动交易");
            return Component.translatable("gui.recursivecraft.machine.unassigned");
        }
        ResourceLocation blockId = ResourceLocation.tryParse(step.machineBlock());
        Component blockName = blockId == null ? Component.literal(step.machineBlock())
                : BuiltInRegistries.BLOCK.get(blockId).getName();
        BlockPos pos = BlockPos.of(step.machinePosition());
        if (step.machineCount() > 1) {
            return Component.translatable("gui.recursivecraft.machine.parallel", blockName,
                    step.machineCount(), pos.getX(), pos.getY(), pos.getZ());
        }
        return Component.translatable("gui.recursivecraft.machine.location", blockName,
                pos.getX(), pos.getY(), pos.getZ());
    }

    private List<CraftlinePayloads.OrderStepDetail> displayedOrderSteps() {
        if (orderDetail == null) return List.of();
        var visible=orderDetail.steps().stream().filter(step -> {
            boolean done = step.status().equals("COMPLETE") || step.outputAmount()>0
                    && OrderVisualsClient.returned(orderDetail.id(),step)>=step.outputAmount();
            return !done || step.inFlightOperations()>0 || OrderVisualsClient.recent(orderDetail.id(),step.index());
        }).toList();
        return OrderDisplayPriority.arrange(visible,
                step->step.inFlightOperations()>0,
                step->step.status().equals("RUNNING")||OrderVisualsClient.recent(orderDetail.id(),step.index()));
    }

    private void drawTreeSettingsPanel(GuiGraphics graphics) {
        int x = panelLeft() + (panelWidth() - 270) / 2;
        int y = panelTop() + (panelHeight() - 154) / 2;
        aePanel(graphics, x, y, 270, 154, CYAN);
        graphics.drawString(font, Component.translatable("gui.recursivecraft.settings.title"),
                x + 12, y + 12, CYAN, false);
        graphics.drawString(font, Component.translatable("gui.recursivecraft.settings.horizontal_gap"),
                x + 18, y + 40, TEXT, false);
        graphics.drawString(font, Component.translatable("gui.recursivecraft.settings.vertical_gap"),
                x + 18, y + 66, TEXT, false);
        graphics.drawString(font, Component.translatable("gui.recursivecraft.settings.zoom"),
                x + 18, y + 92, TEXT, false);
    }

    private void drawPopup(GuiGraphics graphics, int mouseX, int mouseY) {
        int width = popupWidth();
        int bodyHeight=popupBodyHeight();
        int height=84+bodyHeight;
        int x = (this.width - width) / 2;
        int y = (this.height - height) / 2;
        AeUi.panel(graphics, x, y, width, height);
        graphics.drawString(font,trim(popup.title.getString(),width-20),x+10,y+10,TEXT,false);
        ((TerminalTextBox)popupSearch).place(x+10,y+28,width-20,20);
        popupSearch.render(graphics, mouseX, mouseY, 0);
        if (popup.options.isEmpty()) graphics.drawString(font, "没有匹配的方块或配方", x + 10, y + 58, MUTED, false);
        graphics.enableScissor(x+5,y+56,x+width-5,y+56+bodyHeight);
        for(var slot:popupSlots()) {
            var row=slot.row();int rowY=y+56+slot.y();
            if(row.header()) {
                ItemStack machine=processorIcon(row.family());
                if(machine.isEmpty())machine=Items.PAPER.getDefaultInstance();
                AeUi.slotFrame(graphics,x+12,rowY+2,AeUi.PANEL);
                if(!machine.isEmpty())graphics.renderItem(machine,x+13,rowY+3);
                graphics.drawString(font,trim(familyName(row.family()).getString(),width-50),x+36,rowY+7,TEXT,false);
                if(!machine.isEmpty()&&mouseX>=x+12&&mouseX<x+30&&mouseY>=rowY&&mouseY<rowY+22)hoveredStack=machine;
                continue;
            }
            SelectionOption option=popup.options.get(row.optionIndex());
            int rowX=x+(popup.isRecipe()?38:6),rowWidth=width-(popup.isRecipe()?44:12);
            boolean hovered=mouseX>=rowX&&mouseX<rowX+rowWidth&&mouseY>=rowY&&mouseY<Math.min(rowY+row.height()-2,y+56+bodyHeight);
            if(popup.isRecipe()) {
                graphics.fill(x+21,rowY-2,x+22,rowY+row.height(),AeUi.MUTED);
                graphics.fill(x+22,rowY+row.height()/2,rowX,rowY+row.height()/2+1,AeUi.MUTED);
            }
            TerminalUiPaint.recess(graphics,rowX,rowY,rowWidth,row.height()-2);
            if(hovered)outline(graphics,rowX,rowY,rowWidth,row.height()-2,CYAN);
            if(popup.isRecipe())drawRecipeFlow(graphics,option,rowX,rowY,rowWidth,mouseX,mouseY);
            else drawSimpleOption(graphics,option,x,rowY,width,hovered);
        }
        graphics.disableScissor();
        int totalPixels=popupRows().stream().mapToInt(SelectionRowsLayout.Row::height).sum();
        int offsetPixels=popupRows().stream().limit(popup.scroll).mapToInt(SelectionRowsLayout.Row::height).sum();
        AeUi.wellScrollbar(graphics,x+5,y+56,width-10,bodyHeight,bodyHeight,offsetPixels,totalPixels);
        int actionY = y + 58 + bodyHeight;
        boolean active = preview != null && preview.complete() && !immediateTree && state != null && state.online();
        boolean hover = mouseX >= x + 6 && mouseX < x + 116 && mouseY >= actionY && mouseY < actionY + 18;
        AeUi.button(graphics,x + 6,actionY,110,18,hover,active);
        graphics.drawCenteredString(font,"尝试库存替代",x + 61,actionY + 4,AeUi.buttonText(hover,active));
        if (hover) hoveredResource = Component.literal(active
                ? "仅重新求解此节点及其子分支；其他分支和已保存默认不变"
                : "等待配方树完整后再尝试");
    }

    private void drawSimpleOption(
            GuiGraphics graphics, SelectionOption option, int x, int y, int width, boolean hovered) {
        ResourceVisual visual = resourceVisual(option.resource);
        AeUi.slotFrame(graphics,x+9,y+4,AeUi.CARD);
        drawResourceIcon(graphics,visual,x+10,y+5,-1,-1);
        String stock=option.subtitle.split(" · ",2)[0];
        String shown=trim(stock,Math.min(110,width/3));
        graphics.drawString(font,trim(option.title,width-48-font.width(shown)),x+31,y+9,TEXT,false);
        graphics.drawString(font,shown,x+width-12-font.width(shown),y+9,MUTED,false);
        if(hovered)hoveredResource=Component.literal(option.title+"\n"+option.subtitle);
    }

    private void clearSearchFocusOutside(EditBox box, double mouseX, double mouseY) {
        if (box != null && box.isFocused() && !box.isMouseOver(mouseX, mouseY)) {
            box.setFocused(false);
            if (getFocused() == box) setFocused(null);
        }
    }

    /** Native-sized quantity text at the lower-right corner, above the item depth. */
    private void drawRecipeAmount(GuiGraphics graphics, String amount, int iconX, int iconY) {
        graphics.pose().pushPose();
        graphics.pose().translate(iconX + 17, iconY + 9, 300);
        graphics.drawString(font, amount, -font.width(amount), 0, 0xFFFFFFFF, true);
        graphics.pose().popPose();
    }

    private void drawRecipeFlow(
            GuiGraphics graphics, SelectionOption option,
            int x, int y, int width, int mouseX, int mouseY) {
        int iconY = y + 5;
        int cursor = x + 10;
        int shown = Math.min(Math.max(1,Math.min(10,(width-94)/18)),option.inputs.size());
        for (int index = 0; index < shown; index++) {
            ResourceVisual input = resourceVisual(option.inputs.get(index));
            drawResourceIcon(graphics, input, cursor, iconY, mouseX, mouseY);
            long inputAmount = index < option.inputAmounts.size() ? option.inputAmounts.get(index) : 1;
            CraftResource inputResource = CraftResource.parse(option.inputs.get(index));
            if (inputAmount > 1 || inputResource != null
                    && inputResource.kind() != CraftResource.Kind.ITEM) {
                String amount = amountValue(option.inputs.get(index), inputAmount);
                drawRecipeAmount(graphics, amount, cursor, iconY);
            }
            cursor += 18;
        }
        if (option.inputs.size() > shown) {
            String more = "+" + (option.inputs.size() - shown);
            graphics.drawString(font, more, cursor, iconY + 5, WARN, false);
            cursor += font.width(more) + 5;
        }
        graphics.drawString(font, "→", cursor + 2, iconY + 4, CYAN, false);
        cursor += 18;
        ResourceVisual output = resourceVisual(option.resource);
        if (!output.empty()) {
            drawResourceIcon(graphics, output, cursor, iconY, mouseX, mouseY);
            drawRecipeAmount(graphics, amountValue(option.resource, option.outputCount), cursor, iconY);
        }
        cursor += 20;
        for (int index = 0; index < option.byproducts.size() && index < 4; index++) {
            CraftlinePayloads.ExternalOutputView byproduct = option.byproducts.get(index);
            if (cursor + 34 > x + width) break;
            graphics.drawString(font, "+", cursor, iconY + 4, WARN, false);
            cursor += 9;
            drawResourceIcon(graphics, resourceVisual(byproduct.resource()), cursor, iconY, mouseX, mouseY);
            cursor += 17;
            if (byproduct.probabilityPpm() < 1_000_000) {
                String chance = compactChance(byproduct.probabilityPpm());
                graphics.drawString(font, chance, cursor, iconY + 4, WARN, false);
                cursor += font.width(chance) + 3;
            }
        }
        int sourceWidth = x + width - 8 - (cursor + 12);
        if (sourceWidth >= 40) {
            String source = trim(option.subtitle, Math.min(130, sourceWidth));
            graphics.drawString(font, source, x + width - 8 - font.width(source), y + 9, MUTED, false);
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        clearSearchFocusOutside(searchBox, mouseX, mouseY);
        clearSearchFocusOutside(treeNodeSearch, mouseX, mouseY);
        clearSearchFocusOutside(popupSearch, mouseX, mouseY);
        if (popup != null) return clickPopup(mouseX, mouseY, button);
        if (accelFactorBox != null && accelFactorBox.isFocused()
                && !accelFactorBox.isMouseOver(mouseX, mouseY)) commitAccelFactorBox();
        if (super.mouseClicked(mouseX, mouseY, button)) return true;
        if (treeSettingsOpen) return true;
        return switch (page) {
            case INVENTORY -> clickInventory(mouseX, mouseY, button);
            case TREE -> clickTree(mouseX, mouseY, button);
            case ORDERS -> clickOrders(mouseX, mouseY, button);
        };
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (accelFactorBox != null && accelFactorBox.isFocused()
                && (keyCode == 257 || keyCode == 335)) {
            commitAccelFactorBox(); return true;
        }
        if (popup != null) {
            if (keyCode == 256) { popup = null; pendingTreeAnchor = null; pendingRecipeFocusItem = null; }
            else popupSearch.keyPressed(keyCode, scanCode, modifiers);
            return true;
        }
        if (treeSettingsOpen && keyCode == 256) {
            setTreeSettingsOpen(false);
            return true;
        }
        if (page==Page.TREE && keyCode==256 && focusedBranch!=null && !treeNodeSearch.isFocused()) {
            selectTreeBranch(null);
            updateWidgets();
            return true;
        }
        if (page==Page.TREE && treeNodeSearch.isFocused() && (keyCode==257 || keyCode==335)) {
            selectNodeMatch(hasShiftDown()?-1:1); return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean charTyped(char codePoint, int modifiers) {
        if (popup != null) { popupSearch.charTyped(codePoint, modifiers); return true; }
        return super.charTyped(codePoint, modifiers);
    }

    private boolean clickInventory(double mouseX, double mouseY, int button) {
        if (button != 0 && button != 1) return false;
        int left = panelLeft();
        int top = panelTop();
        int playerY = top + panelHeight() - 92;
        int gridY = top + 94;
        int columns = Math.max(9, Math.min(18, (panelWidth() - 24) / 20));
        int rows = Math.max(1, (playerY - gridY - 8) / 20);
        int gridX = left + 12;
        int column = ((int) mouseX - gridX) / 20;
        int row = ((int) mouseY - gridY) / 20;
        if (mouseX >= gridX && column >= 0 && column < columns && row >= 0 && row < rows) {
            int index = inventoryScroll * columns + row * columns + column;
            List<CraftlinePayloads.InventoryItem> items = filteredInventory();
            if (index >= 0 && index < items.size()) {
                CraftlinePayloads.InventoryItem item = items.get(index);
                int amount = button == 1 ? 1 : item.stack().getMaxStackSize();
                send(new CraftlinePayloads.MoveTerminalItem(false, -1, item.stack(), amount));
                return true;
            }
        }
        int playerX = left + (panelWidth() - 9 * 20) / 2;
        int relativeX = (int) mouseX - playerX;
        if (relativeX >= 0 && relativeX < 9 * 20) {
            int display = -1;
            for (int candidate = 0; candidate < 36; candidate++) {
                int displayRow = candidate < 27 ? candidate / 9 : 3;
                int y = playerY + displayRow * 20 + (displayRow == 3 ? 4 : 0);
                int x = playerX + (candidate % 9) * 20;
                if (mouseX >= x && mouseX < x + 18 && mouseY >= y && mouseY < y + 18) {
                    display = candidate;
                    break;
                }
            }
            if (display >= 0 && minecraft.player != null) {
                int slot = displayedPlayerSlot(display);
                ItemStack stack = minecraft.player.getInventory().getItem(slot);
                if (!stack.isEmpty()) {
                    send(new CraftlinePayloads.MoveTerminalItem(true, slot, ItemStack.EMPTY,
                            button == 1 ? 1 : stack.getCount()));
                }
                return true;
            }
        }
        return false;
    }

    private boolean clickTree(double mouseX, double mouseY, int button) {
        if (preview == null) return false;
        if (clickGlobalBranch(mouseX,mouseY,button)) return true;
        if (button == 0 && isMouseOverTreeDebug(mouseX, mouseY)) {
            focusClickedDiagnostic(mouseX, mouseY);
            return true;
        }
        int graphX = treeGraphX();
        int graphY = panelTop() + treeGraphTop();
        int graphWidth = treeGraphWidth();
        int graphHeight = treeGraphHeight();
        if (mouseX < graphX || mouseX >= graphX + graphWidth || mouseY < graphY || mouseY >= graphY + graphHeight) {
            return false;
        }
        double localMouseX = (mouseX - graphX + treePanX) / treeZoom;
        double localMouseY = (mouseY - graphY + treePanY) / treeZoom;
        TreeLayout layout = treeLayout();
        long animationNow = animationMillis();
        for (CraftlinePayloads.TreeNodeView node : viewportNodes(layout, false)) {
            if (!treeGrowth.visible(treeOccurrenceKeys.get(node.id()), animationNow)) continue;
            TreePosition position = treePosition(layout, node.id());
            if (position == null) continue;
            int nodeX = 10 + position.x;
            int nodeY = position.y;
            if (localMouseX < nodeX || localMouseX >= nodeX + TREE_NODE_WIDTH
                    || localMouseY < nodeY || localMouseY >= nodeY + TREE_NODE_HEIGHT) continue;
            // Any real interaction settles the reveal; motion never gates a click.
            treeGrowth.finish(animationNow);
            if (immediateTree) return true;
            if (button == 0 && (!node.recipes().isEmpty() || node.pruned())
                    && localMouseX >= nodeX + TREE_NODE_WIDTH - 15 && localMouseY < nodeY + 15) {
                rememberTreeUpdateAnchor(node);
                send(new CraftlinePayloads.UpdateTreeSelection(
                        "prune", node.item(), Boolean.toString(!node.pruned())));
                return true;
            }
            if (button == 0 && node.alternatives().size() > 1
                    && localMouseX < nodeX + 15 && localMouseY < nodeY + 15) {
                openAlternatives(node);
                return true;
            }
            if (button == 1) {
                openRecipes(node);
                return true;
            }
            if (button == 0 && preview.manualMode() && node.deferred() && !node.recipes().isEmpty()) {
                openRecipes(node);
                return true;
            }
            if (button == 0 && (node.deferred() || hasTreeChildren(node))) {
                rememberTreeUpdateAnchor(node);
                Set<String> expanded = expandedTreeNodes();
                String key = nodeKey(node);
                boolean expanding = node.deferred() || collapsedTreeResources.remove(key);
                if (expanding) {
                    // Only an explicit expansion resumes tracking. Use the clicked occurrence,
                    // not the first branch which happens to contain the same item.
                    treeFollow.reset(treeOccurrenceKeys.get(node.id()));
                    resumeTreeTracking();
                    pendingTreeAnchor=null;
                    expanded.add(key);
                } else {
                    expanded.remove(key);
                    collapsedTreeResources.add(key);
                }
                invalidateTreeLayout();
                send(new CraftlinePayloads.UpdateTreeSelection(
                        "expand", node.item(), Boolean.toString(expanding)));
                return true;
            }
            return true;
        }
        return button == 2;
    }

    private boolean clickOrders(double mouseX, double mouseY, int button) {
        if (button != 0) return false;
        if (accelHit(mouseX, mouseY)) {
            accelDragging = true;
            accelDrag(mouseX);
            return true;
        }
        int listX = panelLeft() + 10;
        int listWidth = orderListWidth();
        int bodyY = panelTop() + ORDER_BODY_TOP;
        int rowY = bodyY + 29;
        if (mouseX >= listX + 5 && mouseX < listX + listWidth - 5 && mouseY >= rowY
                && mouseY<panelTop()+panelHeight()-16) {
            int index = orderScroll + ((int) mouseY - rowY) / ORDER_LIST_ROW_HEIGHT;
            if (((int)mouseY-rowY)%ORDER_LIST_ROW_HEIGHT>=QUEUE_CARD ||
                    rowY+(index-orderScroll)*ORDER_LIST_ROW_HEIGHT+QUEUE_CARD>panelTop()+panelHeight()-16)return false;
            if (index >= orderScroll && index < state.orders().size()) {
                selectOrder(state.orders().get(index).id());
                return true;
            }
        }
        if (orderDetail != null && executionGrid().contains(mouseX,mouseY)) {
            CraftlinePayloads.OrderStepDetail step = orderDetail.steps().stream()
                    .filter(value -> orderCellHits.containsKey(value.index())
                            && orderCellHits.get(value.index()).contains(mouseX,mouseY))
                    .findFirst().orElse(null);
            if (step != null) {
                selectedOrderStep = step.index();
                pinnedOrderStep = true;
                updateWidgets();
                return true;
            }
        }
        return false;
    }

    private void selectOrder(UUID orderId) {
        if (!orderId.equals(selectedOrder)) {
            orderCellMotion.clear();
            orderCellHits.clear();
            selectedOrder = orderId;
            selectedOrderStep = -1;
            pinnedOrderStep = false;
            detailedCurrentStep = -2;
            orderStepScroll = 0;
            orderDetail = null;
            syncAccelTier();
        }
        send(new CraftlinePayloads.RequestOrderDetail(orderId));
        updateWidgets();
    }

    /** Show the selected order's own acceleration setting. */
    private void syncAccelTier() {
        int factor = selectedOrder == null || state == null ? 0
                : state.orders().stream().filter(order -> order.id().equals(selectedOrder))
                        .mapToInt(CraftlinePayloads.OrderView::acceleration).findFirst().orElse(0);
        List<Integer> tiers = accelTiers();
        int best = 0;
        for (int index = 0; index < tiers.size(); index++) {
            if (tiers.get(index) <= factor) best = index; else break;
        }
        accelTier = best;
        accelExactFactor = factor;
        if (accelFactorBox != null && !accelFactorBox.isFocused())
            accelFactorBox.setValue(Integer.toString(factor));
    }

    private void selectDefaultOrder() {
        if (selectedOrder != null && state.orders().stream().anyMatch(order -> order.id().equals(selectedOrder))) {
            return;
        }
        selectedOrder = state.orders().isEmpty() ? null : state.orders().getFirst().id();
        orderScroll = 0;
        selectedOrderStep = -1;
        pinnedOrderStep = false;
        detailedCurrentStep = -2;
        orderStepScroll = 0;
        orderDetail = null;
        syncAccelTier();
    }

    private boolean isMouseOverOrderDetails(double mouseX, double mouseY) {
        int detailX = panelLeft() + 10 + orderListWidth() + 6;
        int detailRight = panelLeft() + panelWidth() - ORDER_RIGHT_PAD;
        int bodyY = panelTop() + ORDER_BODY_TOP;
        return mouseX >= detailX && mouseX < detailRight
                && mouseY >= bodyY && mouseY < panelTop() + panelHeight() - 12;
    }

    private boolean clickPopup(double mouseX, double mouseY, int button) {
        if (button == 1) {
            popup = null;
            pendingTreeAnchor = null;
            pendingRecipeFocusItem = null;
            return true;
        }
        if (button != 0) return true;
        int width = popupWidth();
        int bodyHeight=popupBodyHeight();
        int height=84+bodyHeight;
        int x = (this.width - width) / 2;
        int y = (this.height - height) / 2;
        int actionY = y + 58 + bodyHeight;
        if (mouseX >= x + 6 && mouseX < x + 116 && mouseY >= actionY && mouseY < actionY + 18) {
            if (preview != null && preview.complete() && !immediateTree && state != null && state.online()) {
                var node = popup.node;
                UpgradeClickSound.play();
                ClientPlanningCoordinator.supersede();
                send(new CraftlinePayloads.UpdateTreeSelection("node_stock_replan",Integer.toString(node.id()),
                        dev.recursivecraft.runtime.NodeStockReplanner.token(preview.target(),preview.count(),
                                node.item(),node.recipe(),node.ingredientKey(),node.required())));
                popup = null;
            }
            return true;
        }
        if (popupSearch.mouseClicked(mouseX, mouseY, button)) return true;
        int index=SelectionRowsLayout.optionAt(popupSlots(),(int)mouseY-y-56,bodyHeight);
        int rowX=x+(popup.isRecipe()?38:6);
        if(index>=0&&mouseX>=rowX&&mouseX<x+width-6) {
            SelectionOption option=popup.options.get(index);
            if(popup.isRecipe())pendingRecipeFocusItem=popup.key;
            send(new CraftlinePayloads.UpdateTreeSelection(popup.kind,popup.key,option.id));
            popup=null;return true;
        }
        if (mouseX < x || mouseX >= x + width || mouseY < y || mouseY >= y + height) {
            popup = null;
            pendingTreeAnchor = null;
            pendingRecipeFocusItem = null;
        }
        return true;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        int change = (int) -Math.signum(scrollY);
        if (treeSettingsOpen) return true;
        if (popup != null) {
            popup.scroll = Math.max(0, Math.min(
                    popupMaxScroll(), popup.scroll + change));
            return true;
        }
        if (page == Page.TREE && preview != null) {
            var bar=branchBar();
            if (bar.contains(mouseX,mouseY)) {
                branchScroll=Math.clamp(bar.first()+change,0,bar.count()-bar.rows());
                return true;
            }
        }
        if (page == Page.TREE && preview != null && !diagnosticRows().isEmpty()
                && isMouseOverTreeDebug(mouseX, mouseY)) {
            int visibleRows = diagnosticCapacity();
            int columns = diagnosticColumns(controls().actionWidth());
            int totalRows = (diagnosticRows().size() + columns - 1) / columns;
            diagnosticScroll = Math.max(0,
                    Math.min(Math.max(0, totalRows - visibleRows), diagnosticScroll + change));
            return true;
        }
        switch (page) {
            case INVENTORY -> {
                int columns = Math.max(9, Math.min(18, (panelWidth() - 24) / 20));
                int rows = Math.max(1, (filteredInventory().size() + columns - 1) / columns);
                inventoryScroll = Math.max(0, Math.min(Math.max(0, rows - 1), inventoryScroll + change));
            }
            case TREE -> {
                if (!isMouseOverTreeGraph(mouseX, mouseY)) break;
                treeGrowth.finish(animationMillis());
                if (Screen.hasShiftDown()) {
                    treePanY += change * 42;
                    endFollowIfInspecting();
                } else if (Screen.hasControlDown()) {
                    treePanX += change * 64;
                    endFollowIfInspecting();
                } else {
                    // Wheel zooms; panning is on Shift/Ctrl so a stray scroll cannot strand
                    // the camera at the overview scale.
                    zoomTree(mouseX, mouseY, scrollY > 0 ? 0.1F : -0.1F);
                }
                TreeLayout layout = treeLayout();
                clampTreePan(layout, treeGraphWidth(), treeGraphHeight());
                saveTreeViewport();
            }
            case ORDERS -> {
                if (isMouseOverOrderDetails(mouseX, mouseY) && orderDetail != null) {
                    if (orderDetail.status().equals("COMPLETE")) return true;
                    orderStepScroll=Math.clamp(orderStepScroll+change,0,executionGrid().maxScroll(displayedOrderSteps().size()));
                } else {
                    orderScroll = Math.max(0, Math.min(
                            queueMaxScroll(), orderScroll + change));
                }
            }
        }
        return true;
    }

    @Override
    public void removed() {
        saveTreeViewport();
        treeVisuals.clearValues();pathSource=null;pathIndex=null;
        accelDragging = false;
        super.removed();
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (accelDragging) {
            accelDragging = false;
            applyAcceleration();
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(
            double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (accelDragging && button == 0) {
            accelDrag(mouseX);
            return true;
        }
        if (page == Page.TREE && popup == null && button == 2 && preview != null) {
            treeGrowth.finish(animationMillis());
            endFollowIfInspecting();
            treePanX -= (int) Math.round(dragX);
            treePanY -= (int) Math.round(dragY);
            clampTreePan(treeLayout(), treeGraphWidth(), treeGraphHeight());
            saveTreeViewport();
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    private TreeLayout treeLayout() {
        if (cachedTreeLayout != null) return cachedTreeLayout;
        if (preview == null || preview.nodes().isEmpty()) return new TreeLayout(Map.of(), 0, 0);
        long layoutStart = System.nanoTime();
        Map<Integer, List<CraftlinePayloads.TreeNodeView>> children = new HashMap<>();
        List<CraftlinePayloads.TreeNodeView> visible = visibleTreeNodes();
        for (CraftlinePayloads.TreeNodeView node : visible) {
            children.computeIfAbsent(node.parent(), ignored -> new ArrayList<>()).add(node);
        }
        Map<Integer, TreePosition> positions = new HashMap<>();
        int nextLeaf = 0;
        // Payloads are in preorder. Place leaves in that order, then parents in reverse;
        // this avoids recursion and preserves the existing branch placement.
        for (CraftlinePayloads.TreeNodeView node : visible) {
            if (!children.containsKey(node.id())) {
                positions.put(node.id(), new TreePosition((node.depth() - (focusedBranch == null ? 0 : 1)) * (TREE_NODE_WIDTH + treeColumnGap),
                        nextLeaf++ * (TREE_NODE_HEIGHT + treeRowGap)));
            }
        }
        for (int index = visible.size() - 1; index >= 0; index--) {
            CraftlinePayloads.TreeNodeView node = visible.get(index);
            List<CraftlinePayloads.TreeNodeView> descendants = children.get(node.id());
            if (descendants == null) continue;
            int y = (positions.get(descendants.getFirst().id()).y
                    + positions.get(descendants.getLast().id()).y) / 2;
            positions.put(node.id(), new TreePosition((node.depth() - (focusedBranch == null ? 0 : 1)) * (TREE_NODE_WIDTH + treeColumnGap), y));
        }
        int maxX = positions.values().stream().mapToInt(position -> position.x).max().orElse(0) + TREE_NODE_WIDTH;
        int maxY = positions.values().stream().mapToInt(position -> position.y).max().orElse(0) + TREE_NODE_HEIGHT;
        cachedTreeLayout = new TreeLayout(Map.copyOf(positions), maxX + 20, maxY + 20);
        var targets=new HashMap<String,TreeLayoutMotion.Point>();
        positions.forEach((id,pos)->targets.put(treeOccurrenceKeys.get(id),new TreeLayoutMotion.Point(pos.x(),pos.y())));
        long now=animationMillis();
        treeMotion.retarget(targets,now);
        treeFollow.beginLayout();
        var cards=new ArrayList<TreeViewportIndex.Rect>(visible.size());
        var edges=new ArrayList<TreeViewportIndex.Rect>(visible.size());
        var sweptCards=treeMotion.moving(now)?new ArrayList<TreeViewportIndex.Rect>(visible.size()):null;
        var sweptEdges=sweptCards==null?null:new ArrayList<TreeViewportIndex.Rect>(visible.size());
        for(var node:visible) {
            int id=node.id();
            String key=treeOccurrenceKeys.get(id);
            var pos=targets.get(key);
            treeFollow.include(treeGrowth.arrival(key), new TreeGrowthCamera.Bounds(10 + pos.x(), pos.y(),
                    10 + pos.x() + TREE_NODE_WIDTH, pos.y() + TREE_NODE_HEIGHT), now);
            var start=treeMotion.start(key,pos);
            cards.add(TreeLayoutMotion.card(id,pos,pos,TREE_NODE_WIDTH,TREE_NODE_HEIGHT));
            if (sweptCards!=null) sweptCards.add(TreeLayoutMotion.card(id,start,pos,TREE_NODE_WIDTH,TREE_NODE_HEIGHT));
            var parentKey=treeOccurrenceKeys.get(node.parent());
            if (parentKey==null) continue;
            var parent=targets.get(parentKey);
            // Large fans share a trunk. Its extreme children span the whole trunk; inner
            // siblings only need their own elbow when their horizontal arm is in view.
            var siblings=children.get(node.parent());
            boolean trunk=siblings.size()<=16 || siblings.getFirst()==node || siblings.getLast()==node
                    || treeGrowth.onCriticalPath(key);
            edges.add(TreeLayoutMotion.edge(id,parent,pos,parent,pos,TREE_NODE_WIDTH,TREE_NODE_HEIGHT,trunk));
            if (sweptEdges!=null) sweptEdges.add(TreeLayoutMotion.edge(id,treeMotion.start(parentKey,parent),start,
                    parent,pos,TREE_NODE_WIDTH,TREE_NODE_HEIGHT,trunk));
        }
        cardIndex=new TreeViewportIndex(cards);edgeIndex=new TreeViewportIndex(edges);
        movingCards=sweptCards==null?null:new TreeViewportIndex(sweptCards);
        movingEdges=sweptEdges==null?null:new TreeViewportIndex(sweptEdges);
        dev.recursivecraft.RecursiveCraftMod.LOGGER.info("Planning client layout target={} layoutMs={} visibleNodes={}",
                preview.target(), (System.nanoTime() - layoutStart) / 1_000_000.0, visible.size());
        return cachedTreeLayout;
    }

    private List<CraftlinePayloads.TreeNodeView> visibleTreeNodes() {
        if (cachedVisibleTreeNodes != null) return cachedVisibleTreeNodes;
        if (preview == null || preview.nodes().isEmpty()) {
            cachedVisibleTreeNodes = List.of();
            treeParents = Set.of();
            treeOccurrenceKeys = Map.of();
            visibleById=Map.of();
            treeBranchColors = Map.of();
            treeGrowth.clear();
            return cachedVisibleTreeNodes;
        }
        Map<Integer, CraftlinePayloads.TreeNodeView> byId = new HashMap<>();
        Set<Integer> parents = new HashSet<>();
        preview.nodes().forEach(node -> {
            byId.put(node.id(), node);
            if (node.parent() >= 0) parents.add(node.parent());
        });
        treeParents = Set.copyOf(parents);
        Set<Integer> visible = new HashSet<>();
        Set<String> expanded = expandedTreeNodes();
        for (CraftlinePayloads.TreeNodeView node : preview.nodes()) {
            if (node.parent() < 0) {
                visible.add(node.id());
                continue;
            }
            CraftlinePayloads.TreeNodeView parent = byId.get(node.parent());
            if (parent != null && visible.contains(parent.id())
                    && !collapsedTreeResources.contains(nodeKey(parent))) {
                visible.add(node.id());
            }
        }
        Set<Integer> scoped = focusedBranch == null ? null : branchNodeIds(preview, focusedBranch);
        cachedVisibleTreeNodes = preview.nodes().stream()
                .filter(node -> visible.contains(node.id()) && (scoped == null || scoped.contains(node.id()))).toList();
        Map<Integer,String> keys=treeIdentities.update(cachedVisibleTreeNodes);
        visibleById=new HashMap<>();cachedVisibleTreeNodes.forEach(n->visibleById.put(n.id(),n));
        Map<Integer, Integer> colors = new HashMap<>();
        Map<Integer, Integer> firstLevelColors = new HashMap<>();
        List<CraftlinePayloads.TreeNodeView> firstLevel = firstLevelNodes(preview);
        for (int index = 0; index < firstLevel.size(); index++)
            firstLevelColors.put(firstLevel.get(index).id(), TREE_BRANCH_COLORS[index % TREE_BRANCH_COLORS.length]);
        List<PlanningTreeMotion.Entry> animationEntries = new ArrayList<>();
        for (CraftlinePayloads.TreeNodeView node : cachedVisibleTreeNodes) {
            String parentKey = keys.getOrDefault(node.parent(), "");
            String key = keys.get(node.id());
            int color = firstLevelColors.containsKey(node.id())
                    ? firstLevelColors.get(node.id())
                    : colors.getOrDefault(node.parent(), TREE_BRANCH_COLORS[0]);
            colors.put(node.id(), color);
            animationEntries.add(new PlanningTreeMotion.Entry(key, parentKey));
        }
        treeOccurrenceKeys = keys;
        treeBranchColors = colors;
        treeGrowth.sync(animationEntries, animationMillis());
        treeFollow.rebuild(cachedVisibleTreeNodes,keys,visibleById,animationMillis());
        if(immediateTree)treeGrowth.revealSeed(animationMillis());
        treeGrowth.markProblem(problemOccurrence());
        if(!immediateTree && preview.complete())treeGrowth.acceptComplete(animationMillis());
        return cachedVisibleTreeNodes;
    }

    /** Deepest real gap; the diagnosis pass ends here instead of on an arbitrary node. */
    private String problemOccurrence() {
        CraftlinePayloads.TreeNodeView worst = null;
        for (var node : cachedVisibleTreeNodes) {
            if (node.missing() <= 0 && !node.cycle()) continue;
            if (worst == null || node.depth() > worst.depth()) worst = node;
        }
        return worst == null ? "" : treeOccurrenceKeys.getOrDefault(worst.id(), "");
    }

    private void invalidateTreeLayout() {
        cachedVisibleTreeNodes = null;
        cachedTreeLayout = null;
        cardIndex=edgeIndex=movingCards=movingEdges=null;
    }

    private void syncTreeAnimation() {
        if(cachedVisibleTreeNodes==null)return;
        cachedTreeLayout = null; // Rebuild the wave bounds even when a replay has identical topology.
        var entries=new ArrayList<PlanningTreeMotion.Entry>();
        for(var node:cachedVisibleTreeNodes)entries.add(new PlanningTreeMotion.Entry(treeOccurrenceKeys.get(node.id()),treeOccurrenceKeys.getOrDefault(node.parent(),"")));
        treeGrowth.sync(entries,animationMillis());
        treeFollow.rebuild(cachedVisibleTreeNodes,treeOccurrenceKeys,visibleById,animationMillis());
        treeGrowth.markProblem(problemOccurrence());
        if(!immediateTree && preview.complete())treeGrowth.acceptComplete(animationMillis());
    }
    private TreePosition treePosition(TreeLayout layout,int id) {
        var target=layout.positions().get(id);if(target==null)return null;
        if(!treeMotion.moving(animationMillis()))return target;
        var point=treeMotion.point(treeOccurrenceKeys.get(id),new TreeLayoutMotion.Point(target.x(),target.y()),animationMillis());
        return new TreePosition(point.x(),point.y());
    }
    private List<CraftlinePayloads.TreeNodeView> viewportNodes(TreeLayout layout,boolean edges) {
        boolean moving=treeMotion.moving(animationMillis());
        if(!moving) movingCards=movingEdges=null;
        var index=moving ? (edges?movingEdges:movingCards) : (edges?edgeIndex:cardIndex);
        if(index==null)return visibleTreeNodes();
        // Padding includes the card shadow and animated highlight.
        var ids=index.query(treePanX/treeZoom-4,treePanY/treeZoom-4,
                (treePanX+treeGraphWidth())/treeZoom+4,(treePanY+treeGraphHeight())/treeZoom+4);
        var result=new ArrayList<CraftlinePayloads.TreeNodeView>(ids.size());
        for (int id:ids) {
            var node=visibleById.get(id);
            if (node!=null) result.add(node);
        }
        return result;
    }

    private record BranchChoice(String item, int occurrence) { }

    private static List<CraftlinePayloads.TreeNodeView> firstLevelNodes(CraftlinePayloads.PlanPreview source) {
        return source.nodes().stream().filter(node -> node.depth() == 1).toList();
    }

    private static CraftlinePayloads.TreeNodeView branchNode(
            CraftlinePayloads.PlanPreview source, BranchChoice choice) {
        if (source == null || choice == null) return null;
        int occurrence = 0;
        for (var node : firstLevelNodes(source)) {
            if (node.item().equals(choice.item()) && occurrence++ == choice.occurrence()) return node;
        }
        return null;
    }

    private static Set<Integer> branchNodeIds(CraftlinePayloads.PlanPreview source, BranchChoice choice) {
        var root = branchNode(source, choice);
        if (root == null) return Set.of();
        Set<Integer> ids = new HashSet<>();
        ids.add(root.id());
        for (var node : source.nodes()) if (ids.contains(node.parent())) ids.add(node.id());
        return ids;
    }

    private static List<CraftlinePayloads.TreeNodeView> branchNodes(
            CraftlinePayloads.PlanPreview source, BranchChoice choice) {
        Set<Integer> ids = branchNodeIds(source, choice);
        return source.nodes().stream().filter(node -> ids.contains(node.id())).toList();
    }

    private void selectTreeBranch(BranchChoice choice) {
        focusedBranch = choice;
        pendingTreeAnchor = null;
        pendingRecipeFocusItem = null;
        diagnosticPreview = null;
        diagnosticScroll = 0;
        invalidateTreeLayout();
        treeGrowth.clear();
        treeFollow.reset("");
        resumeTreeTracking();
        refreshNodeMatches(false);
    }

    private record BranchRow(CraftlinePayloads.TreeNodeView node, BranchChoice choice,
                             int count, boolean pending, boolean missing) { }
    private CraftlinePayloads.PlanPreview branchSource;
    private List<BranchRow> branchRows = List.of();
    private int branchScroll;

    // Group the full preview once per snapshot, not the currently focused or folded tree.
    private List<BranchRow> globalBranches() {
        if (branchSource == preview) return branchRows;
        branchSource = preview;
        if (preview == null) return branchRows = List.of();
        List<BranchRow> rows = new ArrayList<>();
        Map<String,Integer> occurrences = new HashMap<>();
        Map<Integer,Integer> owners = new HashMap<>();
        for (var node : preview.nodes()) {
            Integer index = owners.get(node.parent());
            if (node.depth() == 1) {
                index = rows.size();
                int ordinal = occurrences.merge(node.item(), 1, Integer::sum) - 1;
                rows.add(new BranchRow(node, new BranchChoice(node.item(), ordinal), 0, false, false));
            }
            if (index == null) continue;
            owners.put(node.id(), index);
            var row = rows.get(index);
            rows.set(index, new BranchRow(row.node(), row.choice(), row.count()+1,
                    row.pending() || node.deferred(), row.missing() || node.missing()>0));
        }
        return branchRows = List.copyOf(rows);
    }

    private PlanningBranchBar branchBar() {
        return PlanningBranchBar.layout(treeGraphX(), panelTop()+treeGraphTop(), treeGraphWidth(),
                panelTop()+panelHeight()-12, globalBranches().size(), branchScroll);
    }

    private void drawGlobalBranches(GuiGraphics g, int mx, int my, long now) {
        var bar = branchBar();
        if (bar.rows() == 0) return;
        branchScroll = bar.first();
        int hit = bar.hit(mx,my);
        g.fill(bar.x(),bar.y(),bar.x()+bar.width(),bar.y()+bar.height(),0xFF0E2130);
        g.fill(bar.x(),bar.y(),bar.x()+bar.width(),bar.y()+1,0xFF416077);
        g.drawString(font,"全局分支",bar.x()+6,bar.y()+5,TREE_TEXT,false);
        if (bar.count()>bar.rows()) {
            rightText(g,(bar.first()+1)+"–"+(bar.first()+bar.rows())+" / "+bar.count(),
                    bar.right(),bar.y()+5,bar.width()-58,TREE_MUTED);
            int range=bar.rows()*PlanningBranchBar.PITCH;
            int size=Math.max(6,range*bar.rows()/bar.count());
            int thumb=bar.rowY(0)+(range-size)*bar.first()/(bar.count()-bar.rows());
            g.fill(bar.right()+3,thumb,bar.right()+5,thumb+size,CYAN);
        }
        int x=bar.rootX(), y=bar.rootY(), end=x+bar.rootWidth(), hub=end+10;
        var target=resourceVisual(preview.target());
        g.fill(x,y,end,y+24,hit==PlanningBranchBar.ROOT?0xFF28495C:0xFF163544);
        outline(g,x,y,bar.rootWidth(),24,focusedBranch==null?0xFF74F3D5:0xFF568095);
        drawResourceIcon(g,target,x+4,y+4,mx,my);
        if (bar.rootWidth()>30) drawFittedString(g,target.name(),x+23,y+8,bar.rootWidth()-26,TREE_TEXT);
        if (hit==PlanningBranchBar.ROOT && mx>=x+20)
            hoveredResource=Component.literal(target.name().getString()+" · 返回整树");
        g.fill(end,y+12,hub+1,y+13,0xFF74F3D5);
        g.fill(hub,bar.rowY(0)+10,hub+1,bar.rowY(bar.rows()-1)+11,0xFF70BEB8);
        for (int r=0;r<bar.rows();r++) {
            int index=bar.first()+r, left=bar.rowX(), top=bar.rowY(r), width=bar.right()-left;
            var row=branchRows.get(index);
            var node=row.node();
            var item=resourceVisual(node.item());
            boolean selected=row.choice().equals(focusedBranch);
            int color=TREE_BRANCH_COLORS[index%TREE_BRANCH_COLORS.length];
            g.fill(hub,top+10,left,top+11,color);
            g.fill(hub-1,top+9,hub+2,top+12,color);
            if (preview.searching() || selected) {
                int pulse=hub+(int)Math.floorMod(now/90+index, left-hub);
                g.fill(pulse,top+9,pulse+2,top+12,0xFFDFFFF9);
            }
            g.fill(left,top,bar.right(),top+20,hit==index?0xFF28495C:selected?0xFF204354:0xFF132D3D);
            if (selected) outline(g,left,top,width,20,color);
            drawResourceIcon(g,item,left+3,top+2,mx,my);
            boolean missing=!immediateTree && row.missing();
            String state=immediateTree?"待核实":missing?"缺料":row.pending()?"待展开":
                    preview.searching()?"求解中":preview.complete()?"已展开":"待核实";
            String title=item.name().getString()+" "+quantity(node.item(),node.required());
            int room=width>=200?width-131:width>=120?width-65:width-26;
            drawFittedString(g,Component.literal(title),left+22,top+6,room,color);
            if (width>=200) rightText(g,row.count()+" 节点",bar.right()-54,top+6,57,TREE_MUTED);
            if (width>=120) rightText(g,state,bar.right()-5,top+6,41,missing?0xFFFF818B:TREE_TEXT);
            if (hit==index && mx>=left+20)
                hoveredResource=Component.literal(title+" · "+row.count()+" 节点 · "+state);
        }
    }

    private boolean clickGlobalBranch(double mx,double my,int button) {
        var bar=branchBar();
        if (!bar.contains(mx,my)) return false;
        int hit=bar.hit(mx,my);
        if (button==0 && hit!=PlanningBranchBar.NONE) {
            selectTreeBranch(hit==PlanningBranchBar.ROOT?null:branchRows.get(hit).choice());
            updateWidgets();
        }
        return true;
    }

    private Set<String> expandedTreeNodes() {
        if (preview == null || preview.target().isBlank()) return new HashSet<>();
        return RETAINED_TREE_EXPANSIONS.computeIfAbsent(preview.target(), ignored -> new HashSet<>());
    }

    private static Set<Integer> problemPathParents(CraftlinePayloads.PlanPreview preview) {
        if (preview == null || preview.nodes().isEmpty()) return Set.of();
        return PlanningTreeAnalysis.problemParents(preview.nodes());
    }

    private static String nodeKey(CraftlinePayloads.TreeNodeView node) {
        // The underlying planning graph is resource-oriented. Expanding all shared
        // occurrences of one resource prevents duplicate branches from requiring
        // the same click repeatedly and remains stable after quantities change.
        return node.item();
    }

    private void rememberTreeUpdateAnchor(CraftlinePayloads.TreeNodeView node) {
        if (preview == null) return;
        endFollowIfInspecting();
        TreePosition position = treePosition(treeLayout(),node.id());
        if (position == null) return;
        pendingTreeAnchor = new TreeUpdateAnchor(
                nodePath(preview, node.id()),
                (10 + position.x() + TREE_NODE_WIDTH / 2.0F) * treeZoom - treePanX,
                (position.y() + TREE_NODE_HEIGHT / 2.0F) * treeZoom - treePanY);
    }

    private CraftlinePayloads.TreeNodeView findNodeByPath(CraftlinePayloads.PlanPreview source,List<String> path) {
        return paths(source).find(path,false);
    }

    private CraftlinePayloads.TreeNodeView findNodeByMaterialPath(CraftlinePayloads.PlanPreview source,List<String> path) {
        return paths(source).find(path,true);
    }

    private static String materialPathSegment(String segment) {
        int first = segment.indexOf('\u0000');
        int second = first < 0 ? -1 : segment.indexOf('\u0000', first + 1);
        int last = segment.lastIndexOf('\u0000');
        return second < 0 || last <= second ? segment : segment.substring(0, second) + segment.substring(last);
    }

    private TreePathIndex paths(CraftlinePayloads.PlanPreview source) {
        if(pathSource!=source){pathIndex=new TreePathIndex(source.nodes());pathSource=source;}
        return pathIndex;
    }
    private List<String> nodePath(CraftlinePayloads.PlanPreview source,int nodeId) {return paths(source).path(nodeId);}

    private boolean hasTreeChildren(CraftlinePayloads.TreeNodeView node) {
        visibleTreeNodes();
        return treeParents.contains(node.id());
    }

    private void clampTreePan(TreeLayout layout, int viewportWidth, int viewportHeight) {
        int scaledWidth = Math.round(layout.width * treeZoom);
        int scaledHeight = Math.round(layout.height * treeZoom);
        treePanX = TreeGrowthCamera.clampPan(scaledWidth,viewportWidth,treePanX);
        treePanY = TreeGrowthCamera.clampPan(scaledHeight,viewportHeight,treePanY);
    }

    private int treeGraphHeight() {
        return Math.max(1, panelHeight() - treeGraphTop() - 12 - branchBar().height());
    }

    private int treeDebugHeight() {
        return Math.max(1,panelHeight()-9-controls().debugTop());
    }

    private boolean isMouseOverTreeDebug(double mouseX, double mouseY) {
        int x = panelLeft() + controls().sidebarX();
        int debugHeight = treeDebugHeight();
        int y = panelTop() + controls().debugTop();
        return mouseX >= x && mouseX < x + controls().actionWidth()
                && mouseY >= y && mouseY < y + debugHeight - 2;
    }

    private boolean focusClickedDiagnostic(double mouseX, double mouseY) {
        if (preview == null || diagnosticRows().isEmpty()) return false;
        int x = panelLeft() + controls().sidebarX();
        int debugHeight = treeDebugHeight();
        int y = panelTop() + controls().debugTop();
        int width = controls().actionWidth();
        int listTop = y + diagnosticListOffset();
        if (mouseY < listTop || mouseY >= listTop+diagnosticCapacity()*DIAGNOSTIC_ROW_HEIGHT) return false;
        int columns = diagnosticColumns(width);
        int columnWidth = Math.max(1, (width - 20) / columns);
        int column = Math.max(0, Math.min(columns - 1,
                ((int) mouseX - (x + 7)) / columnWidth));
        int row = ((int) mouseY - listTop) / DIAGNOSTIC_ROW_HEIGHT;
        int index = (diagnosticScroll + row) * columns + column;
        if (index < 0 || index >= diagnosticRows().size()) return false;
        PlanningDiagnosticRows.Row diagnostic = diagnosticRows().get(index);
        CraftlinePayloads.TreeNodeView node = preview.nodes().stream()
                .filter(value -> value.id() == diagnostic.nodeId()).findFirst().orElse(null);
        if (node != null) {
            expandAncestors(node);
            focusTreeNode(node);
        }
        return node != null;
    }

    private void refreshNodeMatches(boolean focus) { queueNodeSearch(focus); }

    private void queueNodeSearch(boolean focus) {
        searchOldId=nodeMatchIndex>=0&&nodeMatchIndex<nodeMatches.size()?nodeMatches.get(nodeMatchIndex).id():-1;
        searchFocus=focus || (searchQueued && searchFocus);searchQueued=true;searchAfter=animationMillis()+(focus?120:0);
        nodeMatches=List.of();nodeMatchIndex=-1;
        if(nodeQuery.isBlank()){nodeMatches=List.of();nodeMatchIndex=-1;treeSearch.query("");searchQueued=false;}
        if(previousNodeButton!=null)previousNodeButton.active=nextNodeButton.active=false;
    }
    private void pumpNodeSearch() {
        if(page!=Page.TREE || preview==null)return;
        if(searchQueued) {
            if(animationMillis()<searchAfter)return;
            treeSearch.source(focusedBranch==null?preview.nodes():branchNodes(preview,focusedBranch));
            treeSearch.query(nodeQuery);searchQueued=false;
        }
        if(!treeSearch.running)return;
        treeSearch.step(256,field->{
            String name=switch(field.kind()) {
                case 'r' -> resourceName(field.value()).getString();
                case 'f' -> familyName(field.value()).getString()+((field.value().contains("world")||field.value().equals("ae2:transform"))?" 世界合成":"");
                default -> field.value();
            };
            return PinyinSearch.prepare(name,field.value());
        });
        if(!treeSearch.running) {
            nodeMatches=treeSearch.results();nodeMatchIndex=nodeMatches.isEmpty()?-1:0;
            if(!searchFocus)for(int i=0;i<nodeMatches.size();i++)if(nodeMatches.get(i).id()==searchOldId){nodeMatchIndex=i;break;}
            if(searchFocus&&nodeMatchIndex>=0)focusNodeMatch();
            previousNodeButton.active=nextNodeButton.active=!nodeMatches.isEmpty();
        }
    }

    /** 规划里出现凝胶转化配方时才显示开关；文案反映下一次点击会写入的值。 */
    private void updateGooAutoRefillButton() {
        if (gooAutoRefillButton == null) return;
        // 真实状态由服务端随规划下发（存档持久化，重启后仍然记得）。
        // 只有「服务端确认了这个值」或「等待超时」才用它覆盖本地值，否则刚点的开关会被旧预览弹回去。
        if (preview != null) {
            boolean server = preview.gooAutoRefill();
            if (!gooAutoRefillPending
                    || server == gooAutoRefillPendingValue
                    || net.minecraft.Util.getMillis() >= gooAutoRefillPendingUntil) {
                gooAutoRefillPending = false;
                gooAutoRefillAll = server;
            }
        }
        // 只有当前规划里真的出现「凝胶转化配方」时才把开关摆出来；无关配方的界面上不显示。
        // 凝胶族配方只有在绑定了凝胶机器后才会进配方索引，所以该判据天然蕴含「JDT 已安装」。
        boolean needed = page == Page.TREE && popup == null && !treeSettingsOpen
                && preview != null && preview.nodes().stream().anyMatch(node ->
                dev.recursivecraft.runtime.JustDireGooCompat.families().contains(node.family()));
        gooAutoRefillButton.visible = needed;
        gooAutoRefillButton.active = needed && !immediateTree;
        if (needed) gooAutoRefillButton.setMessage(Component.translatable(
                gooAutoRefillAll ? "gui.recursivecraft.goo_refill_all_on" : "gui.recursivecraft.goo_refill_all_off"));
    }

    private void selectNodeMatch(int direction) {
        if(nodeMatches.isEmpty()) return;
        nodeMatchIndex=Math.floorMod(nodeMatchIndex+direction,nodeMatches.size());
        focusNodeMatch();
    }

    private void focusNodeMatch() {
        var node=nodeMatches.get(nodeMatchIndex);
        expandAncestors(node);
        focusTreeNode(node);
    }

    private void focusNextProblemNode() {
        if (preview == null) return;
        List<CraftlinePayloads.TreeNodeView> problems =
                (focusedBranch == null ? preview.nodes() : branchNodes(preview, focusedBranch)).stream()
                .filter(node -> node.deferred() || node.pruned() || node.cycle() || node.missing() > 0)
                .sorted(Comparator
                        .comparingInt((CraftlinePayloads.TreeNodeView node) ->
                                node.pruned() || node.cycle() ? 0 : 1)
                        .thenComparingInt(CraftlinePayloads.TreeNodeView::depth)
                        .thenComparingInt(CraftlinePayloads.TreeNodeView::id))
                .toList();
        if (problems.isEmpty()) return;
        CraftlinePayloads.TreeNodeView node =
                problems.get(Math.floorMod(diagnosticFocusIndex++, problems.size()));
        expandAncestors(node);
        focusTreeNode(node);
    }

    private void expandAncestors(CraftlinePayloads.TreeNodeView node) {
        if (preview == null) return;
        Map<Integer, CraftlinePayloads.TreeNodeView> byId = new HashMap<>();
        preview.nodes().forEach(value -> byId.put(value.id(), value));
        Set<Integer> automaticallyExpanded = new HashSet<>(autoExpandedTreeNodes);
        Set<String> retainedExpansions = expandedTreeNodes();
        CraftlinePayloads.TreeNodeView cursor = node;
        while (cursor.parent() >= 0) {
            CraftlinePayloads.TreeNodeView parent = byId.get(cursor.parent());
            if (parent == null) break;
            automaticallyExpanded.add(parent.id());
            retainedExpansions.add(nodeKey(parent));
            collapsedTreeResources.remove(nodeKey(parent));
            cursor = parent;
        }
        autoExpandedTreeNodes = Set.copyOf(automaticallyExpanded);
        invalidateTreeLayout();
    }

    private TreeGrowthCamera.Frame visibleTreeFrame() {
        return new TreeGrowthCamera.Frame(treeZoom, treePanX, treePanY);
    }

    private void showTreeFrame(TreeGrowthCamera.Frame frame) {
        treeZoom = frame.zoom();
        treePanX = Math.round(frame.panX());
        treePanY = Math.round(frame.panY());
        treePanInitialized = true;
    }

    private void resumeTreeTracking() {
        treeAutoFrame = true;
        treeCamera.startAt(visibleTreeFrame(), treeGraphWidth(), treeGraphHeight());
    }

    private void focusTreeNode(CraftlinePayloads.TreeNodeView node) {
        focusTreeNode(node, Math.max(treeZoom, Math.max(.6F, Math.min(1F, (treeGraphWidth()-24F)/TREE_NODE_WIDTH))));
    }

    private void focusTreeNode(CraftlinePayloads.TreeNodeView node, float zoom) {
        TreeLayout layout = treeLayout();
        TreePosition position = layout.positions().get(node.id());
        if (position == null) return;
        long now = animationMillis();
        treeGrowth.finish(now);
        var start = visibleTreeFrame();
        retainedTreeZoom = zoom;
        treeAutoFrame = false;
        int width = treeGraphWidth(), height = treeGraphHeight();
        int x = Math.round((10 + position.x() + TREE_NODE_WIDTH / 2.0F) * zoom - width / 2.0F);
        int y = Math.round((position.y() + TREE_NODE_HEIGHT / 2.0F) * zoom - height / 2.0F);
        var end = new TreeGrowthCamera.Frame(zoom,
                TreeGrowthCamera.clampPan(Math.round(layout.width() * zoom), width, x),
                TreeGrowthCamera.clampPan(Math.round(layout.height() * zoom), height, y));
        // Duplicate partial previews must not keep restarting the same flight.
        if (treeCamera.travellingTo(end)) return;
        treeCamera.startAt(start, width, height);
        treeCamera.moveTo(end, now);
        if (!treeCamera.moving()) saveTreeViewport();
    }

    private int treeGraphX() {
        return panelLeft() + 12;
    }

    private void focusRoot() {
        var nodes=visibleTreeNodes();
        if(!nodes.isEmpty()) {
            focusTreeNode(nodes.getFirst(), Math.max(.6F, Math.min(1F, (treeGraphWidth()-24F)/TREE_NODE_WIDTH)));
        }
    }

    private void focusProblem() {
        if(preview==null)return;
        var nodes=focusedBranch==null?preview.nodes():branchNodes(preview,focusedBranch);
        var node=nodes.stream().filter(n->n.missing()>0 || n.deferred()).findFirst().orElse(null);
        if(node!=null) {expandAncestors(node);focusTreeNode(node);}
    }

    private void fitVisibleTree() {
        var layout=treeLayout();
        if (visibleTreeNodes().isEmpty()) return;
        // The explicit full-view control is independent of automatic branch tracking.
        var full=new TreeGrowthCamera.Bounds(10,0,layout.width(),layout.height());
        var fit=TreeGrowthCamera.overview(full,treeGraphWidth(),treeGraphHeight());
        treeZoom=Math.max(MIN_TREE_ZOOM,fit.zoom());
        treeCamera.reset();
        treeAutoFrame=false;
        pendingTreeAnchor=null;
        treePanInitialized=true;
        treePanX=Math.round((layout.width()*treeZoom-treeGraphWidth())/2);
        treePanY=Math.round((layout.height()*treeZoom-treeGraphHeight())/2);
        clampTreePan(layout,treeGraphWidth(),treeGraphHeight());
        saveTreeViewport();
    }

    private int treeGraphWidth() {
        return Math.max(1, controls().graphWidth());
    }

    private boolean isMouseOverTreeGraph(double mouseX, double mouseY) {
        int x = treeGraphX();
        int y = panelTop() + treeGraphTop();
        return preview != null && mouseX >= x && mouseX < x + treeGraphWidth()
                && mouseY >= y && mouseY < y + treeGraphHeight();
    }

    private void zoomTree(double mouseX, double mouseY, float delta) {
        treeGrowth.finish(animationMillis());
        int graphX = treeGraphX();
        int graphY = panelTop() + treeGraphTop();
        float oldZoom = treeZoom;
        float nextZoom = Math.max(MIN_TREE_ZOOM, Math.min(MAX_TREE_ZOOM, oldZoom + delta));
        if (nextZoom == oldZoom) return;
        endFollowIfInspecting();
        double contentX = (mouseX - graphX + treePanX) / oldZoom;
        double contentY = (mouseY - graphY + treePanY) / oldZoom;
        treeZoom = nextZoom;
        retainedTreeZoom = nextZoom;
        treePanX = (int) Math.round(contentX * nextZoom - (mouseX - graphX));
        treePanY = (int) Math.round(contentY * nextZoom - (mouseY - graphY));
        saveTreeViewport();
    }

    /** Dragging and modifier-wheel panning always take ownership from the automatic camera. */
    private void endFollowIfInspecting() { treeAutoFrame = false; treeCamera.reset(); }

    private void setTreeSettingsOpen(boolean open) {
        treeSettingsOpen = open && page == Page.TREE;
        popup = null;
        if (treeSettingsOpen) {
            treeColumnGapBox.setValue(Integer.toString(treeColumnGap));
            treeRowGapBox.setValue(Integer.toString(treeRowGap));
            treeZoomBox.setValue(Integer.toString(Math.round(treeZoom * 100)));
        }
        updateWidgets();
    }

    private void applyTreeSettings() {
        endFollowIfInspecting();
        treeColumnGap = parseSetting(treeColumnGapBox, treeColumnGap, 8, 240);
        treeRowGap = parseSetting(treeRowGapBox, treeRowGap, 0, 160);
        int percent = parseSetting(treeZoomBox, Math.round(treeZoom * 100),
                Math.round(MIN_TREE_ZOOM * 100), Math.round(MAX_TREE_ZOOM * 100));
        treeZoom = percent / 100.0F;
        retainedTreeColumnGap = treeColumnGap;
        retainedTreeRowGap = treeRowGap;
        retainedTreeZoom = treeZoom;
        cachedTreeLayout = null;
        clampTreePan(treeLayout(), treeGraphWidth(), treeGraphHeight());
        saveTreeViewport();
        setTreeSettingsOpen(false);
    }

    private void resetTreeSettings() {
        treeColumnGapBox.setValue("24");
        treeRowGapBox.setValue("6");
        treeZoomBox.setValue("100");
        applyTreeSettings();
        treeAutoFrame = true;
        treeCamera.reset();
        collapsedTreeResources.clear();
        invalidateTreeLayout();
    }

    private static int parseSetting(EditBox box, int fallback, int minimum, int maximum) {
        try {
            return Math.max(minimum, Math.min(maximum, Integer.parseInt(box.getValue().trim())));
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    private void saveTreeViewport() {
        if (preview == null || preview.target().isEmpty()) return;
        if (RETAINED_TREE_VIEWPORTS.size() >= 64
                && !RETAINED_TREE_VIEWPORTS.containsKey(preview.target())) {
            var iterator = RETAINED_TREE_VIEWPORTS.keySet().iterator();
            if (iterator.hasNext()) RETAINED_TREE_VIEWPORTS.remove(iterator.next());
        }
        RETAINED_TREE_VIEWPORTS.put(preview.target(), new TreeViewport(treePanX, treePanY,treeZoom));
    }

    private void openAlternatives(CraftlinePayloads.TreeNodeView node) {
        rememberTreeUpdateAnchor(node);
        List<SelectionOption> options = node.alternatives().stream().map(id -> {
            ResourceVisual visual = resourceVisual(id);
            return new SelectionOption(id, id,
                    visual.name().getString(), "库存待核实 · " + id, List.of(), List.of(), "", 1, List.of());
        }).toList();
        popup = new SelectionPopup("ingredient", node.ingredientKey(),
                Component.translatable("gui.recursivecraft.choose_alternative"), options,node);
        initPopupSearch();
        send(new dev.recursivecraft.network.PlanningAlternativeInventory.Request(node.id(),nodeStockToken(node)));
    }

    private String nodeStockToken(CraftlinePayloads.TreeNodeView node) {
        return dev.recursivecraft.runtime.NodeStockReplanner.token(preview.target(),preview.count(),
                node.item(),node.recipe(),node.ingredientKey(),node.required());
    }

    public void receiveAlternativeStock(dev.recursivecraft.network.PlanningAlternativeInventory.Response response) {
        if (preview == null || popup == null || !popup.kind.equals("ingredient") || popup.node.id() != response.node()
                || !nodeStockToken(popup.node).equals(response.token())) return;
        var amounts = new java.util.HashMap<String,Long>();
        response.amounts().forEach(a -> amounts.put(a.resource(),a.amount()));
        popup.allOptions = popup.allOptions.stream()
                .sorted(Comparator.comparingLong((SelectionOption option) -> amounts.getOrDefault(option.id,0L)).reversed())
                .map(option -> new SelectionOption(option.id,option.resource,option.title,
                        "库存 " + amounts.getOrDefault(option.id,0L) + " · " + option.id,
                        option.inputs,option.inputAmounts,option.family,option.outputCount,option.byproducts)).toList();
        String query = popupSearch.getValue();
        popup.options = popup.allOptions.stream().filter(option ->
                PinyinSearch.matches(option.title,option.resource + " " + option.id,query)).toList();
        popup.scroll = 0;
    }

    private void openRecipes(CraftlinePayloads.TreeNodeView node) {
        rememberTreeUpdateAnchor(node);
        List<SelectionOption> options = node.recipes().stream()
                .map(choice -> {
                    ResourceLocation recipeId = ResourceLocation.tryParse(choice.recipe());
                    String namespace = recipeId == null ? "?" : recipeId.getNamespace();
                    String family = familyName(choice.family()).getString();
                    String title = Component.translatable(
                            "gui.recursivecraft.recipe_flow_title", family, choice.outputCount()).getString();
                    String source = Component.translatable(
                            "gui.recursivecraft.recipe_source", namespace).getString();
                    return new SelectionOption(
                            choice.recipe(), node.item(), title, source,
                            choice.inputs(),
                            choice.inputAmounts(),
                            choice.family(), choice.outputCount(), choice.byproducts());
                }).toList();
        popup = new SelectionPopup("recipe", node.item(),
                Component.translatable("gui.recursivecraft.choose_recipe"), options,node);
        initPopupSearch();
    }

    private void initPopupSearch() {
        popupSearch = new TerminalTextBox(font, 0, 0, popupWidth() - 20, 20, Component.literal("搜索替代方块"));
        popupSearch.setMaxLength(128);
        popupSearch.setHint(Component.literal("搜索"));
        popupSearch.setTooltip(Tooltip.create(Component.literal("名称、拼音、首字母或资源 ID")));
        popupSearch.setResponder(query -> {
            if (popup == null) return;
            popup.options = popup.allOptions.stream().filter(option ->
                    PinyinSearch.matches(option.title, option.resource + " " + option.id, query)).toList();
            popup.scroll = 0;
        });
        popupSearch.setFocused(true);
    }

    private int popupWidth() {
        return Math.min(popup != null && popup.isRecipe() ? 520 : 360, panelWidth() - 40);
    }

    private List<SelectionRowsLayout.Row> popupRows(){
        if(popup.rowSource!=popup.options){popup.rowSource=popup.options;popup.rows=SelectionRowsLayout.rows(popup.options.stream().map(SelectionOption::family).toList(),popup.isRecipe());}
        return popup.rows;
    }
    private int popupBodyHeight(){return SelectionRowsLayout.bodyHeight(popupRows(),panelHeight()-92);}
    private List<SelectionRowsLayout.Slot> popupSlots(){return SelectionRowsLayout.slots(popupRows(),popup.scroll,popupBodyHeight());}
    private int popupMaxScroll(){return SelectionRowsLayout.maxScroll(popupRows(),popupBodyHeight());}

    private Component familyName(String family) {
        if (family.startsWith(dev.recursivecraft.content.ManualPatternItem.PREFIX)) return Component.literal("苔晶样板");
        String normalized = family.replace(':', '.');
        String key = "gui.recursivecraft.recipe_family." + normalized;
        if (I18n.exists(key)) return Component.translatable(key);
        ResourceLocation type = ResourceLocation.tryParse(family);
        Component jeiTitle = type == null ? null : JeiCatalystIndex.localizedTitleFor(type);
        return jeiTitle != null ? jeiTitle
                : Component.translatable("gui.recursivecraft.recipe_family.machine", family);
    }

    private ItemStack processorIcon(String family) {
        for (CraftlinePayloads.BindingView binding : state.bindings()) {
            boolean matches = java.util.Arrays.stream(binding.families().split(","))
                    .map(String::trim).anyMatch(family::equals);
            if (!matches) continue;
            ResourceLocation blockId = ResourceLocation.tryParse(binding.block());
            if (blockId == null) continue;
            net.minecraft.world.level.block.Block block = BuiltInRegistries.BLOCK.get(blockId);
            if (block != null && block.asItem() != Items.AIR) return block.asItem().getDefaultInstance();
        }
        return switch (family) {
            case "crafting" -> item("minecraft:crafting_table");
            case "smelting" -> item("minecraft:furnace");
            case "blasting" -> item("minecraft:blast_furnace");
            case "smoking" -> item("minecraft:smoker");
            case "campfire_cooking" -> item("minecraft:campfire");
            case "stonecutting" -> item("minecraft:stonecutter");
            case "smithing" -> item("minecraft:smithing_table");
            case "ars_nouveau:enchanting_apparatus" ->
                    item("ars_nouveau:enchanting_apparatus");
            case "ars_nouveau:imbuement" -> item("ars_nouveau:imbuement_chamber");
            case "ars_nouveau:glyph" -> item("ars_nouveau:scribes_table");
            case "occultism:ritual" -> item("occultism:golden_sacrificial_bowl");
            case "recursivecraft:pentacle_package" -> item("occultism:pentacle_craft");
            case "occultism:spirit_fire" -> item("occultism:spirit_fire");
            case "mekanism:chemical_conversion", "mekanism:metallurgic_infusing" ->
                    item("mekanism:metallurgic_infuser");
            case "mekanism:oxidizing" -> item("mekanism:chemical_oxidizer");
            case "mekanism:rotary" -> item("mekanism:rotary_condensentrator");
            case "mekanism:chemical_infusing" -> item("mekanism:chemical_infuser");
            case "mekanism:activating" -> item("mekanism:solar_neutron_activator");
            case "mekanism:centrifuging" -> item("mekanism:isotopic_centrifuge");
            case "mekanism:washing" -> item("mekanism:chemical_washer");
            case "mekanism:crystallizing" -> item("mekanism:chemical_crystallizer");
            case "mekanism:dissolution" -> item("mekanism:chemical_dissolution_chamber");
            default -> item("minecraft:hopper");
        };
    }

    private void setPage(Page next) {
        page = next;
        popup = null;
        accelDragging = false;
        if (next == Page.ORDERS) {
            selectedOrder = null;
            selectDefaultOrder();
            if (selectedOrder != null) send(new CraftlinePayloads.RequestOrderDetail(selectedOrder));
        }
        if (next != Page.TREE) treeSettingsOpen = false;
        updateWidgets();
    }

    private void openAeTerminal() {
        send(new CraftlinePayloads.OpenAeTerminal());
    }

    @Override
    public void onClose() {
        if(ChecklistReturnNavigation.hasOrigin()) ChecklistReturnNavigation.returnToOrigin();
        else super.onClose();
    }

    private void cycleSort() {
        sortMode = sortMode.next();
        inventoryScroll = 0;
        updateWidgets();
    }

    private void requestPreview() {
        if (immediateTree) return;
        long count = parsedCount();
        if (count > 0 && preview != null) {
            treeGrowth.requestPlan();
            countLastRequested = count;
            countEditedValue = "";
            send(new CraftlinePayloads.RequestPlan(preview.target(), count));
        }
    }

    private static boolean canAttemptSubmit(CraftlinePayloads.PlanPreview candidate) {
        return candidate != null && (candidate.craftable()
                || candidate.complete() && !candidate.steps().isEmpty()
                && candidate.error().equals("error.recursivecraft.missing_materials"));
    }

    private void submit() {
        if (immediateTree) return;
        var branch = branchNode(preview, focusedBranch);
        if (branch != null) {
            if (!canSubmitBranch(preview, focusedBranch)) return;
            send(new CraftlinePayloads.SubmitBranchOrder(branch.item(), focusedBranch.occurrence()));
            return;
        }
        long count = parsedCount();
        String target = preview == null ? "" : preview.target();
        if (count < 1 || target.isEmpty()) return;
        if (preview == null || preview.count() != count || !preview.target().equals(target)) {
            pendingSubmit = true;
            send(new CraftlinePayloads.RequestPlan(target, count));
            return;
        }
        if (canAttemptSubmit(preview)) send(new CraftlinePayloads.SubmitOrder(target, count));
    }

    private static boolean canSubmitBranch(CraftlinePayloads.PlanPreview preview, BranchChoice choice) {
        var branch = branchNode(preview, choice);
        if (branch == null || branch.operations() <= 0 || branch.recipe().isBlank()) return false;
        return branchNodes(preview, choice).stream().noneMatch(node -> node.deferred() || node.missing() > 0);
    }

    private void addCurrentPlanChecklist() {
        if (preview == null) return;
        boolean added = PlanningMaterialChecklistTracker.bookmark(preview);
        OperationFeedback.show(Component.translatable(added
                ? "message.recursivecraft.planning_checklist_added"
                : "message.recursivecraft.checklist_jei_unavailable"), !added);
        if (minecraft.player != null) {
            minecraft.player.displayClientMessage(Component.translatable(added
                    ? "message.recursivecraft.planning_checklist_added"
                    : "message.recursivecraft.checklist_jei_unavailable"), false);
        }
    }

    private void refresh() {
        send(new CraftlinePayloads.RequestTerminal());
    }

    private void cancelSelected() {
        if (selectedOrder != null) send(new CraftlinePayloads.CancelOrder(selectedOrder));
    }

    private void togglePauseSelected() {
        CraftlinePayloads.OrderView selected = selectedOrder();
        if (selected != null && selected.cancellable()) {
            send(new CraftlinePayloads.ToggleOrderPause(selected.id()));
        }
    }

    /** G1：「重新开始任务」——服务端会先清空卡住的机器，再让原任务继续。 */
    private void restartSelected() {
        CraftlinePayloads.OrderView selected = selectedOrder();
        if (selected != null && selected.cancellable()) {
            send(new CraftlinePayloads.RestartOrder(selected.id()));
        }
    }

    private void updateWidgets() {
        if (treeTab == null) return;
        boolean modal = treeSettingsOpen;
        treeTab.setSelected(page == Page.TREE);
        ordersTab.setSelected(page == Page.ORDERS);
        treeTab.active = !modal;
        ordersTab.active = !modal;
        refreshButton.visible = false;
        refreshButton.active = false;
        searchBox.setVisible(page == Page.INVENTORY && !modal);
        sortButton.visible = page == Page.INVENTORY;
        sortButton.active = page == Page.INVENTORY && !modal;
        sortButton.setMessage(Component.translatable("gui.recursivecraft.sort." + sortMode.wire));
        boolean tree = page == Page.TREE;
        ignoreComponentsButton.visible = tree && !modal;
        seedReservationToggle.visible = tree && !modal && preview!=null && preview.hasCycles();
        seedReservationToggle.active = seedReservationToggle.visible && state.online() && !immediateTree;
        var planningLayout=controls();
        for(int i=0;i<quantityButtons.size();i++)placePlanningButton(quantityButtons.get(i),planningLayout.quantity(i));
        var modeRect=planningLayout.mode();
        placePlanningButton(planningModeButton,new PlanningControlsLayout.Rect(modeRect.x(),modeRect.y(),modeRect.width()-34,modeRect.height()));
        placePlanningButton(savePlanDefaultsButton,new PlanningControlsLayout.Rect(modeRect.x()+modeRect.width()-30,modeRect.y(),30,modeRect.height()));
        placePlanningButton(planButton,planningLayout.plan());placePlanningButton(submitButton,planningLayout.submit());
        placePlanningButton(checklistButton,planningLayout.bookmark());placePlanningButton(materialsButton,planningLayout.materials());
        var tools=toolbar();
        ((TerminalTextBox)treeNodeSearch).place(treeGraphX()+tools.search.x(),panelTop()+treePanelTop()+tools.search.y(),tools.search.width(),tools.search.height());
        placeToolbar(previousNodeButton,tools.previous);placeToolbar(nextNodeButton,tools.next);
        placeToolbar(ignoreComponentsButton,tools.nbt);
        placeToolbar(seedReservationToggle,tools.seed);
        // Keep this optional control above the outline, clear of all sidebar actions.
        gooAutoRefillButton.setPosition(panelLeft()+(panelWidth()-GOO_REFILL_BUTTON_WIDTH)/2,panelTop()+4);
        gooAutoRefillButton.setWidth(GOO_REFILL_BUTTON_WIDTH);
        updateGooAutoRefillButton();
        treeProblemButton.visible=false;treeProblemButton.active=false;
        for(int i=0;i<2;i++) {
            Button camera=new Button[]{treeRootButton,treeFitButton}[i];
            camera.setPosition(treeGraphX()+treeGraphWidth()-100+i*50,panelTop()+treeGraphTop()+treeGraphHeight()-19);
            camera.setWidth(46);
            camera.visible=tree&&!modal;camera.active=camera.visible&&preview!=null&&!preview.nodes().isEmpty();
        }
        ignoreComponentsButton.active = tree && !modal && preview != null && state.online() && !immediateTree;
        orderFailureDetailsButton.visible=page==Page.ORDERS&&!modal&&orderDetail!=null
                &&orderDetail.id().equals(selectedOrder)&&orderDetail.status().equals("ERROR");
        orderFailureDetailsButton.active=orderFailureDetailsButton.visible;
        orderFailureDetailsButton.setPosition(panelLeft()+panelWidth()-74,panelTop()+ORDER_BODY_TOP+(wideOrderHeader()?27:42));
        ignoreComponentsButton.setMessage(Component.literal(tools.nbt.width()<58?"NBT":preview != null && preview.ignoreItemComponents()
                ? "NBT：忽略" : "NBT：精确"));
        ignoreComponentsButton.setTooltip(Tooltip.create(Component.literal(preview!=null&&preview.ignoreItemComponents()
                ?"NBT：忽略物品组件；实际合成仍验证原配方输入。":"NBT：精确匹配物品组件。")));
        ignoreComponentsButton.setSelected(preview != null && preview.ignoreItemComponents());
        treeNodeSearch.setVisible(tree && !modal);
        previousNodeButton.visible = nextNodeButton.visible = tree && !modal;
        previousNodeButton.active = nextNodeButton.active = !searchQueued && !treeSearch.running && !nodeMatches.isEmpty();
        int tabWidth=controls().actionColumnWidth();
        int tabX=controls().sidebarX();
        treeTab.setPosition(panelLeft()+tabX,panelTop()+TAB_TOP);
        treeTab.setWidth(tabWidth);
        ordersTab.setPosition(panelLeft()+tabX+tabWidth+4,panelTop()+TAB_TOP);
        ordersTab.setWidth(tabWidth);
        int actionGap=4;
        boolean completedOrder=selectedOrder()!=null && selectedOrder().status().equals("COMPLETE");
        Button[] orderActions=completedOrder?new Button[]{pauseButton,cancelButton}:new Button[]{restartButton,pauseButton,cancelButton};
        int actionWidth=(tabWidth*2+4-actionGap*(orderActions.length-1))/orderActions.length;
        int actionX=treeTab.getX();
        for(int index=0;index<orderActions.length;index++) {
            int buttonWidth=index==orderActions.length-1?ordersTab.getX()+tabWidth-actionX:actionWidth;
            orderActions[index].setPosition(actionX,panelTop()+CONTROL_TOP);
            orderActions[index].setWidth(buttonWidth);
            actionX+=buttonWidth+actionGap;
        }
        countBox.setVisible(tree && !modal);
        countBox.setEditable(!immediateTree);
        planningModeButton.visible = tree && !modal;
        planningModeButton.active = tree && !modal && preview != null && state.online() && !immediateTree;
        planningModeButton.setMessage(Component.translatable(preview != null && preview.manualMode()
                ? "gui.recursivecraft.mode_manual" : "gui.recursivecraft.mode_auto"));
        savePlanDefaultsButton.visible = tree && !modal;
        List<CraftlinePayloads.TreeNodeView> saveBranch = preview == null ? List.of()
                : focusedBranch == null ? preview.nodes() : branchNodes(preview, focusedBranch);
        boolean branchSaveReady = saveBranch.stream().anyMatch(node -> !node.deferred() && !node.recipe().isBlank());
        savePlanDefaultsButton.active = tree && !modal && preview != null && state.online()
                && branchSaveReady && (focusedBranch != null || preview.manualMode() || preview.complete());
        savePlanDefaultsButton.setTooltip(Tooltip.create(Component.translatable(
                !branchSaveReady ? "gui.recursivecraft.save_defaults_select_first"
                        : focusedBranch == null && !preview.manualMode() && !preview.complete()
                        ? "gui.recursivecraft.save_defaults_wait_complete"
                        : "gui.recursivecraft.save_defaults_tip")));
        planButton.visible = tree && !modal;
        planButton.active = tree && !modal && preview != null && state.online() && !immediateTree;
        submitButton.visible = tree && !modal;
        submitButton.active = tree && state.online() && !immediateTree && (focusedBranch == null
                ? canAttemptSubmit(preview) : canSubmitBranch(preview, focusedBranch));
        submitButton.setTooltip(Tooltip.create(Component.translatable(
                preview != null && !preview.craftable() && canAttemptSubmit(preview)
                        ? "gui.recursivecraft.submit_check_live_stock"
                        : "gui.recursivecraft.submit")));
        for (Button button : quantityButtons) { button.visible = tree && !modal; button.active = tree && !modal && !immediateTree; }
        checklistButton.visible = tree && !modal;
        checklistButton.active = tree && !modal && preview != null && !immediateTree
                && (!preview.nodes().isEmpty() || !preview.missing().isEmpty());
        materialsButton.visible = tree && !modal;
        materialsButton.active = tree && !modal && preview != null && !immediateTree
                && (!preview.nodes().isEmpty() || !preview.missing().isEmpty());
        cancelButton.visible = page == Page.ORDERS && !modal;
        CraftlinePayloads.OrderView selected = selectedOrder();
        cancelButton.active = page == Page.ORDERS && selected != null && selected.cancellable();
        pauseButton.visible = page == Page.ORDERS && !modal;
        pauseButton.active = page == Page.ORDERS && selected != null && selected.cancellable();
        pauseButton.setMessage(Component.translatable(
                selected != null && selected.status().equals("PAUSED")
                        ? "gui.recursivecraft.resume_order_short" : "gui.recursivecraft.pause_order_short"));
        pauseButton.setTooltip(Tooltip.create(Component.translatable(
                selected != null && selected.status().equals("PAUSED")
                        ? "gui.recursivecraft.resume_order" : "gui.recursivecraft.pause_order")));
        restartButton.visible = page == Page.ORDERS && !modal
                && (selected == null || !selected.status().equals("COMPLETE"));
        restartButton.active = page == Page.ORDERS && selected != null && selected.cancellable();
        treeColumnGapBox.setVisible(modal);
        treeRowGapBox.setVisible(modal);
        treeZoomBox.setVisible(modal);
        accelFactorBox.setVisible(page == Page.ORDERS && !modal);
        applyTreeSettingsButton.visible = modal;
        applyTreeSettingsButton.active = modal;
        resetTreeSettingsButton.visible = modal;
        resetTreeSettingsButton.active = modal;
    }

    private List<CraftlinePayloads.InventoryItem> filteredInventory() {
        String query = searchBox == null ? "" : searchBox.getValue().trim().toLowerCase();
        List<CraftlinePayloads.InventoryItem> values = new ArrayList<>();
        for (CraftlinePayloads.InventoryItem value : state.inventory()) {
            ItemStack stack = value.stack();
            ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
            String name = stack.getHoverName().getString().toLowerCase();
            if (query.isEmpty() || name.contains(query) || id.toString().contains(query)) values.add(value);
        }
        Comparator<CraftlinePayloads.InventoryItem> comparator = switch (sortMode) {
            case NAME -> Comparator.comparing(value -> value.stack().getHoverName().getString());
            case AMOUNT -> Comparator.comparingLong(CraftlinePayloads.InventoryItem::amount).reversed()
                    .thenComparing(value -> value.stack().getHoverName().getString());
            case MOD -> Comparator.comparing((CraftlinePayloads.InventoryItem value) ->
                            BuiltInRegistries.ITEM.getKey(value.stack().getItem()).getNamespace())
                    .thenComparing(value -> value.stack().getHoverName().getString());
        };
        values.sort(comparator);
        return values;
    }

    private void drawSlot(
            GuiGraphics graphics, int x, int y, ItemStack stack, long amount, int mouseX, int mouseY) {
        boolean hovered = mouseX >= x && mouseX < x + 18 && mouseY >= y && mouseY < y + 18;
        graphics.fill(x, y, x + 18, y + 18, TEXT);
        graphics.fill(x + 1, y + 1, x + 17, y + 17, hovered ? AMBER_PALE : PANEL_FACE);
        graphics.fill(x + 1, y + 1, x + 17, y + 2, MUTED);
        graphics.fill(x + 1, y + 1, x + 2, y + 17, MUTED);
        graphics.fill(x + 2, y + 16, x + 17, y + 17, PANEL_LIGHT);
        graphics.fill(x + 16, y + 2, x + 17, y + 17, PANEL_LIGHT);
        if (hovered) outline(graphics, x, y, 18, 18, CYAN);
        if (!stack.isEmpty()) {
            graphics.renderItem(stack, x + 1, y + 1);
            if (amount > 1) graphics.drawString(font, compact(amount), x + 17 - font.width(compact(amount)), y + 10,
                    0xFFFFFFFF, true);
            if (hovered) hoveredStack = stack;
        }
    }

    private CraftlinePayloads.OrderView selectedOrder() {
        if (selectedOrder == null) return null;
        return state.orders().stream().filter(order -> order.id().equals(selectedOrder)).findFirst().orElse(null);
    }

    private long parsedCount() {
        try {
            return Math.min(1_000_000L, Math.max(1, Long.parseLong(countBox.getValue())));
        } catch (NumberFormatException ignored) {
            return -1;
        }
    }

    private static int displayedPlayerSlot(int display) {
        return display < 27 ? display + 9 : display - 27;
    }

    private ItemStack item(String rawId) {
        return resourceVisual(rawId).stack();
    }

    public static Component resourceName(String raw) {
        return resourceVisual(raw).name();
    }

    /** Shared JEI-compatible icon and unit formatting for planning/checklist pages. */
    static void renderMaterialIcon(GuiGraphics graphics, String raw, int x, int y) {
        renderResourceIcon(graphics, resourceVisual(raw), x, y);
    }

    static ItemStack materialItemStack(String raw) {
        return resourceVisual(raw).stack();
    }

    static String materialAmount(String raw, long amount) {
        return amountValue(raw, amount);
    }

    private static Object visualLevel;
    private static String visualLanguage="";
    private static final Map<String,ResourceVisual> VISUALS=new java.util.LinkedHashMap<>(128,.75f,true){
        @Override protected boolean removeEldestEntry(Map.Entry<String,ResourceVisual> e){return size()>2048;}
    };
    static void invalidateTreeVisuals() {
        VISUALS.clear();visualLevel=null;visualLanguage="";
    }
    private static void ensureVisualContext() {
        var mc=Minecraft.getInstance();String language=mc.getLanguageManager().getSelected();
        if(visualLevel!=mc.level||!visualLanguage.equals(language)){
            VISUALS.clear();visualLevel=mc.level;visualLanguage=language;
            if(mc.screen instanceof CraftlineTerminalScreen screen){screen.treeVisuals.clearValues();screen.treeSearch.source(List.of());screen.queueNodeSearch(false);}
        }
    }
    private static ResourceVisual resourceVisual(String raw) {
        ensureVisualContext();var mc=Minecraft.getInstance();
        if(mc.screen instanceof CraftlineTerminalScreen screen && screen.treeVisuals.contains(raw))
            return screen.treeVisuals.get(raw,CraftlineTerminalScreen::createResourceVisual);
        return VISUALS.computeIfAbsent(raw,CraftlineTerminalScreen::createResourceVisual);
    }
    private static ResourceVisual createResourceVisual(String raw) {
        CraftResource resource = CraftResource.parse(raw);
        if (resource == null) return new ResourceVisual(
                ItemStack.EMPTY, Component.literal(raw), 0xFF778899, "?", null);
        return switch (resource.kind()) {
            case ITEM -> {
                Minecraft client = Minecraft.getInstance();
                ItemStack stack = client.level == null ? ItemStack.EMPTY
                        : resource.itemStack(client.level.registryAccess());
                if (stack.is(Items.AIR)) stack = ItemStack.EMPTY;
                yield new ResourceVisual(stack,
                        stack.isEmpty() ? Component.literal(resource.id().toString()) : stack.getHoverName(),
                        0xFF8AA6B0, "I", null);
            }
            case FLUID -> {
                Fluid value = BuiltInRegistries.FLUID.get(resource.id());
                FluidStack fluid = value == null ? FluidStack.EMPTY : new FluidStack(value, 1_000);
                Component name = fluid.isEmpty() ? Component.literal(resource.id().toString()) : fluid.getHoverName();
                IClientFluidTypeExtensions visual = fluid.isEmpty()
                        ? null : IClientFluidTypeExtensions.of(value);
                ResourceLocation texture = visual == null ? null : visual.getStillTexture(fluid);
                int color = visual == null ? 0xFF3F76E4 : visual.getTintColor(fluid);
                ItemStack bucket = texture != null || value == null
                        ? ItemStack.EMPTY : value.getBucket().getDefaultInstance();
                yield new ResourceVisual(bucket, name, color, "F", texture, fluid.isEmpty()?null:fluid);
            }
            case CHEMICAL -> {
                MekanismClientVisual.Data data = ModList.get().isLoaded("mekanism")
                        ? MekanismClientVisual.resolve(resource) : null;
                yield data == null
                        ? new ResourceVisual(ItemStack.EMPTY, Component.literal(resource.id().toString()),
                                0xFF9B59B6, "C", null)
                        : new ResourceVisual(ItemStack.EMPTY, data.name(), data.color(), "C", data.texture(), data.ingredient());
            }
            case EXPERIENCE -> new ResourceVisual(Items.EXPERIENCE_BOTTLE.getDefaultInstance(),Component.literal("经验值（XP）"),0xFF90CC40,"XP",null);
            case LIGHTNING -> {
                var key=dev.recursivecraft.integration.ae2.AeLightningBridge.key(resource);
                yield new ResourceVisual(ItemStack.EMPTY,key==null?Component.literal(resource.id().toString()):key.getDisplayName(),0xFFFFFFFF,"L",ResourceLocation.fromNamespaceAndPath("ae2lt","item/"+resource.id().getPath()),key);
            }
        };
    }

    private void drawResourceIcon(
            GuiGraphics graphics, ResourceVisual visual, int x, int y, int mouseX, int mouseY) {
        trackResourceIcon(visual,x,y,mouseX,mouseY);
        renderResourceIcon(graphics, visual, x, y);
    }

    private void trackResourceIcon(ResourceVisual visual,int x,int y,int mouseX,int mouseY){
        if (page == Page.ORDERS && popup == null && visual.ingredient()!=null)
            orderIconHits.add(new JeiIconHit(visual.ingredient(),x,y));
        if (mouseX >= x && mouseX < x + 16 && mouseY >= y && mouseY < y + 16) {
            if (!visual.stack().isEmpty()) hoveredStack = visual.stack();
            else hoveredResource = visual.name();
        }
    }

    private static void renderResourceIcon(GuiGraphics graphics, ResourceVisual visual, int x, int y) {
        // The same local rectangle defines the icon, clipping and hover area at every tree zoom.
        // Modded item renderers can otherwise draw beyond their nominal 16px slot.
        var clip = IconClipBounds.transform(graphics.pose().last().pose(), x, y, 16);
        graphics.enableScissor(clip.left(), clip.top(), clip.right(), clip.bottom());
        graphics.pose().pushPose();
        try {
        if (dev.recursivecraft.client.integration.jei.JeiBookmarkBridge.render(graphics,visual.ingredient(),x,y)) {
            // JEI owns the rendering for the exact ingredient exposed to its hotkeys.
        } else if (visual.texture() != null) {
            var sprite = Minecraft.getInstance().getTextureAtlas(TextureAtlas.LOCATION_BLOCKS)
                    .apply(visual.texture());
            float alpha = (visual.color() >>> 24 & 0xFF) / 255.0F;
            float red = (visual.color() >>> 16 & 0xFF) / 255.0F;
            float green = (visual.color() >>> 8 & 0xFF) / 255.0F;
            float blue = (visual.color() & 0xFF) / 255.0F;
            graphics.setColor(red, green, blue, alpha);
            graphics.blit(x, y, 0, 16, 16, sprite);
            graphics.setColor(1.0F, 1.0F, 1.0F, 1.0F);
        } else if (!visual.stack().isEmpty()) graphics.renderItem(visual.stack(), x, y);
        else {
            graphics.fill(x, y, x + 16, y + 16, visual.color());
            outline(graphics, x, y, 16, 16, 0xFFE7F8FA);
            var font = Minecraft.getInstance().font;
            graphics.drawString(font, visual.badge(), x + 8 - font.width(visual.badge()) / 2,
                    y + 4, 0xFFFFFFFF, false);
        }
        } finally {
            graphics.pose().popPose();
            graphics.disableScissor();
        }
    }

    private static String compact(long amount) {
        if (amount >= 1_000_000_000L) return trimNumber(amount / 1_000_000_000.0) + "G";
        if (amount >= 1_000_000L) return trimNumber(amount / 1_000_000.0) + "M";
        if (amount >= 1_000L) return trimNumber(amount / 1_000.0) + "K";
        return Long.toString(amount);
    }

    private static String amountValue(String raw, long amount) {
        CraftResource resource = CraftResource.parse(raw);
        return compact(amount) + (resource != null && resource.kind() == CraftResource.Kind.EXPERIENCE ? " XP" : resource != null && resource.kind() == CraftResource.Kind.LIGHTNING ? " 次" : resource != null && resource.kind() != CraftResource.Kind.ITEM ? " mB" : "");
    }

    private static String quantity(String raw, long amount) {
        CraftResource resource = CraftResource.parse(raw);
        return resource != null && resource.kind() != CraftResource.Kind.ITEM
                ? amountValue(raw, amount) : "×" + compact(amount);
    }

    private static String trimNumber(double value) {
        return value >= 100 ? Integer.toString((int) value) : String.format(java.util.Locale.ROOT, "%.1f", value);
    }

    private Component translated(String key) {
        return dev.recursivecraft.runtime.CraftingStorageNotice.component(key);
    }

    private String trim(String value, int pixels) {
        return font.width(value) <= pixels ? value
                : font.plainSubstrByWidth(value, Math.max(0, pixels - 8)) + "…";
    }

    private void drawFittedString(
            GuiGraphics graphics, Component text, int x, int y, int maximumWidth, int color) {
        // Scaling Minecraft's bitmap font to arbitrary fractions creates the doubled,
        // uneven strokes seen at GUI scale 2. Keep glyphs at their native size and
        // truncate only the low-priority tail when a label cannot fit.
        String value = text.getString();
        String displayed = font.width(value) <= maximumWidth ? value
                : font.plainSubstrByWidth(value, Math.max(0, maximumWidth - font.width("…"))) + "…";
        graphics.drawString(font, displayed, x, y, color, false);
    }

    private void drawCenteredNoShadow(
            GuiGraphics graphics, Component text, int centerX, int y, int color) {
        graphics.drawString(font, text, centerX - font.width(text) / 2, y, color, false);
    }

    private void drawCenteredNoShadow(
            GuiGraphics graphics, String text, int centerX, int y, int color) {
        graphics.drawString(font, text, centerX - font.width(text) / 2, y, color, false);
    }

    private int panelWidth() { return Math.min(696, width - 20); }
    private int panelHeight() { return Math.min(410,height-20); }
    private int panelLeft() { return (width - panelWidth()) / 2; }
    private int panelTop() { return (height - Math.min(410,height-20)) / 2; }

    public IGuiProperties jeiGuiProperties() {
        // JEI can query a newly-created screen before Minecraft calls init(), at
        // which point Screen.width/height are still zero. Never expose negative
        // panel dimensions to JEI's GUI cache.
        int safeScreenWidth = Math.max(2, width);
        int safeScreenHeight = Math.max(2, height);
        int guiWidth = Math.max(2, Math.min(720, safeScreenWidth - 20));
        int guiHeight = Math.max(2, Math.min(410, safeScreenHeight - 20));
        int guiLeft = Math.max(0, (safeScreenWidth - guiWidth) / 2);
        int guiTop = Math.max(0, (safeScreenHeight - guiHeight) / 2);
        return new IGuiProperties() {
            @Override public Class<? extends Screen> screenClass() { return CraftlineTerminalScreen.class; }
            @Override public int guiLeft() { return guiLeft; }
            @Override public int guiTop() { return guiTop; }
            @Override public int guiXSize() { return guiWidth; }
            @Override public int guiYSize() { return guiHeight; }
            @Override public int screenWidth() { return safeScreenWidth; }
            @Override public int screenHeight() { return safeScreenHeight; }
        };
    }

    public Optional<? extends IClickableIngredient<?>> jeiClickableIngredient(
            IClickableIngredientFactory factory, double mouseX, double mouseY) {
        if (popup != null || treeSettingsOpen) return Optional.empty();
        if (page == Page.ORDERS) {
            for (var hit : orderIconHits) if (mouseX>=hit.x() && mouseX<hit.x()+16 && mouseY>=hit.y() && mouseY<hit.y()+16)
                return dev.recursivecraft.client.integration.jei.JeiBookmarkBridge.typed(hit.ingredient())
                        .flatMap(value -> factory.createBuilder(value).buildWithArea(hit.x(),hit.y(),16,16));
            return Optional.empty();
        }
        if (page != Page.TREE) return Optional.empty();
        if (preview == null) return Optional.empty();
        var bar=branchBar();
        if (bar.contains(mouseX,mouseY)) {
            int hit=bar.hit(mouseX,mouseY);
            if (hit==PlanningBranchBar.NONE) return Optional.empty();
            boolean root=hit==PlanningBranchBar.ROOT;
            int ix=root?bar.rootX()+4:bar.rowX()+3;
            int iy=root?bar.rootY()+4:bar.rowY(hit-bar.first())+2;
            if (mouseX<ix || mouseX>=ix+16 || mouseY<iy || mouseY>=iy+16) return Optional.empty();
            String item=root?preview.target():branchRows.get(hit).node().item();
            return dev.recursivecraft.client.integration.jei.JeiBookmarkBridge.typed(resourceVisual(item).ingredient())
                    .flatMap(value -> factory.createBuilder(value).buildWithArea(ix,iy,16,16));
        }
        if (isMouseOverTreeDebug(mouseX, mouseY)) {
            int x = panelLeft() + controls().sidebarX();
            int y = panelTop() + controls().debugTop();
            int width = controls().actionWidth();
            int listTop = y + diagnosticListOffset();
            for(int row=0;row<diagnosticCapacity();row++){
                int index=diagnosticScroll+row;
                if(index>=diagnosticRows().size())break;
                var material=diagnosticRows().get(index);
                int iconX=x+7;
                int iconY = listTop + row * DIAGNOSTIC_ROW_HEIGHT;
                if (mouseX >= iconX && mouseX < iconX + 16 && mouseY >= iconY && mouseY < iconY + 16)
                    return dev.recursivecraft.client.integration.jei.JeiBookmarkBridge.typed(
                            resourceVisual(material.item()).ingredient())
                            .flatMap(value -> factory.createBuilder(value).buildWithArea(iconX, iconY, 16, 16));
            }
        }
        int graphX = treeGraphX();
        int graphY = panelTop() + treeGraphTop();
        int graphWidth = treeGraphWidth();
        int graphHeight = treeGraphHeight();
        if (mouseX < graphX || mouseX >= graphX + graphWidth
                || mouseY < graphY || mouseY >= graphY + graphHeight) return Optional.empty();
        TreeLayout layout = treeLayout();
        long animationNow = animationMillis();
        for (CraftlinePayloads.TreeNodeView node : viewportNodes(layout, false)) {
            if (!treeGrowth.visible(treeOccurrenceKeys.get(node.id()), animationNow)) continue;
            TreePosition position = treePosition(layout, node.id());
            if (position == null) continue;
            int iconX = Math.round(graphX - treePanX + (10 + position.x + treeIconLeft(node)) * treeZoom);
            int iconY = Math.round(graphY - treePanY + (position.y + TREE_ICON_Y) * treeZoom);
            int iconSize = Math.max(1, Math.round(treeIconSize(node) * treeZoom));
            if (mouseX < iconX || mouseX >= iconX + iconSize
                    || mouseY < iconY || mouseY >= iconY + iconSize) continue;
            return dev.recursivecraft.client.integration.jei.JeiBookmarkBridge.typed(resourceVisual(node.item()).ingredient())
                    .flatMap(value -> factory.createBuilder(value).buildWithArea(iconX,iconY,iconSize,iconSize));
        }
        return Optional.empty();
    }

    private static void send(CustomPacketPayload payload) {
        PacketDistributor.sendToServer(payload, new CustomPacketPayload[0]);
    }

    private static void outline(GuiGraphics graphics, int x, int y, int width, int height, int color) {
        graphics.fill(x, y, x + width, y + 1, color);
        graphics.fill(x, y + height - 1, x + width, y + height, color);
        graphics.fill(x, y, x + 1, y + height, color);
        graphics.fill(x + width - 1, y, x + width, y + height, color);
    }

    private static void aePanel(
            GuiGraphics graphics, int x, int y, int width, int height, int accent) {
        graphics.fill(x, y, x + width, y + height, TEXT);
        graphics.fill(x + 1, y + 1, x + width - 1, y + height - 1, PANEL);
        graphics.fill(x + 1, y + 1, x + width - 1, y + 2, PANEL_LIGHT);
        graphics.fill(x + 1, y + 1, x + 2, y + height - 1, PANEL_LIGHT);
        graphics.fill(x + 1, y + height - 2, x + width - 1, y + height - 1, MUTED);
        graphics.fill(x + width - 2, y + 1, x + width - 1, y + height - 1, MUTED);
        if (accent != EDGE) graphics.fill(x + 3, y + 3, x + width - 3, y + 5, accent);
    }

    /** Recessed AE2 machine panel: dark upper/left bevel, bright lower/right bevel. */
    private static void aeInset(GuiGraphics graphics, int x, int y, int width, int height) {
        graphics.fill(x, y, x + width, y + height, TEXT);
        graphics.fill(x + 1, y + 1, x + width - 1, y + height - 1, PANEL_DARK);
        graphics.fill(x + 1, y + 1, x + width - 1, y + 2, MUTED);
        graphics.fill(x + 1, y + 1, x + 2, y + height - 1, MUTED);
        graphics.fill(x + 2, y + height - 2, x + width - 1, y + height - 1, PANEL_LIGHT);
        graphics.fill(x + width - 2, y + 2, x + width - 1, y + height - 1, PANEL_LIGHT);
    }

    /** Raised information card used by tree nodes, order rows and execution steps. */
    private static void aeCard(
            GuiGraphics graphics, int x, int y, int width, int height, int face, int accent) {
        graphics.fill(x, y, x + width, y + height, EDGE);
        graphics.fill(x + 1, y + 1, x + width - 1, y + height - 1, face);
        graphics.fill(x + 1, y + 1, x + width - 1, y + 2, PANEL_LIGHT);
        graphics.fill(x + 1, y + 1, x + 2, y + height - 1, PANEL_LIGHT);
        graphics.fill(x + 1, y + height - 2, x + width - 1, y + height - 1, MUTED);
        graphics.fill(x + width - 2, y + 1, x + width - 1, y + height - 1, MUTED);
        graphics.fill(x + 2, y + 2, x + 4, y + height - 2, accent);
    }

    private static void styleTextField(EditBox box) {
        box.setTextColor(0xFFF2F2F2);
        box.setTextColorUneditable(MUTED);
    }

    private static int statusColor(String status) {
        return switch (status) {
            case "COMPLETE" -> GOOD;
            case "ERROR", "CANCELLED" -> BAD;
            case "RUNNING" -> 0xFF245780;
            default -> WARN;
        };
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private enum Page {
        INVENTORY,
        TREE,
        ORDERS;

        static Page fromWire(String wire) {
            return switch (wire) {
                case "tree" -> TREE;
                case "orders" -> ORDERS;
                default -> TREE;
            };
        }
    }

    private enum SortMode {
        NAME("name"),
        AMOUNT("amount"),
        MOD("mod");

        private final String wire;

        SortMode(String wire) {
            this.wire = wire;
        }

        SortMode next() {
            return values()[(ordinal() + 1) % values().length];
        }
    }

    private static final class SelectionPopup {
        private final String kind;
        private final String key;
        private final Component title;
        private List<SelectionOption> allOptions;
        private final CraftlinePayloads.TreeNodeView node;
        private List<SelectionOption> options;
        private List<SelectionOption> rowSource;
        private List<SelectionRowsLayout.Row> rows=List.of();
        private int scroll;

        private SelectionPopup(String kind, String key, Component title, List<SelectionOption> options, CraftlinePayloads.TreeNodeView node) {
            this.node = node;
            this.kind = kind;
            this.key = key;
            this.title = title;
            this.allOptions = List.copyOf(options);
            this.options = allOptions;
        }

        private boolean isRecipe() {
            return kind.equals("recipe");
        }
    }

    private record SelectionOption(
            String id,
            String resource,
            String title,
            String subtitle,
            List<String> inputs,
            List<Long> inputAmounts,
            String family,
            int outputCount,
            List<CraftlinePayloads.ExternalOutputView> byproducts) {
        private SelectionOption {
            inputs = List.copyOf(inputs);
            inputAmounts = List.copyOf(inputAmounts);
            byproducts = List.copyOf(byproducts);
        }
    }

    private static String compactChance(int probabilityPpm) {
        double percent = probabilityPpm / 10_000.0;
        return (percent == Math.rint(percent)
                ? Integer.toString((int) percent)
                : String.format(java.util.Locale.ROOT, "%.1f", percent)) + "%";
    }

    private record ResourceVisual(
            ItemStack stack, Component name, int color, String badge, ResourceLocation texture, Object ingredient) {
        private ResourceVisual(ItemStack stack, Component name, int color, String badge, ResourceLocation texture) {
            this(stack,name,color,badge,texture,stack.isEmpty()?null:stack.copy());
        }
        private ResourceVisual {
            stack = stack.copy();
        }

        private boolean empty() {
            return stack.isEmpty() && name.getString().isEmpty();
        }
    }

    private record TreePosition(int x, int y) {
    }

    private record TreeLayout(Map<Integer, TreePosition> positions, int width, int height) {
    }

    private record TreeViewport(int panX, int panY,float zoom) {
    }

    private record TreeUpdateAnchor(List<String> path, float screenX, float screenY) {
        private TreeUpdateAnchor {
            path = List.copyOf(path);
        }
    }
}
