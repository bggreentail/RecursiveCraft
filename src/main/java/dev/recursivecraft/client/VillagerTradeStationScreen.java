package dev.recursivecraft.client;

import appeng.items.tools.GuideItem;
import dev.recursivecraft.client.integration.jei.JeiBookmarkBridge;
import dev.recursivecraft.content.VillagerTradeStationBlockEntity;
import dev.recursivecraft.content.VillagerTradeStationMenu;
import dev.recursivecraft.network.VillagerTradePayloads;
import dev.recursivecraft.network.VillagerTradePayloads.TradeView;
import guideme.GuidesCommon;
import guideme.PageAnchor;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

/**
 * ME 交易器的界面（设计稿 {@code design/ae_trade_ui_v1} 落地）。
 *
 * <p>版式照 HTML 稿，坐标全是源像素：左侧书签（设置 / 帮助）、标题栏（网络状态 + 索引摘要 +
 * 刷新配方）、左栏「所选村民商品」、右栏「村民列表」、底部一张交易卡（配方槽 → 账目 → 数量 / 交易 →
 * 结果行）、页脚索引信息。绘制原语走 {@link AeUi}，与 ME 自动种植站共用同一套 AE2 原生调色板。
 *
 * <p><b>交互</b>：
 * <ul>
 *   <li>搜索框同时匹配<b>产物名</b>与<b>村民名 / 职业</b>（都过拼音与首字母），命中谁就带出谁</li>
 *   <li>点右侧村民 → 左栏切换成<b>该村民出售的全部物品</b></li>
 *   <li>点左侧产物 → 底部显示该村民的对应报价</li>
 *   <li>数量 −/+ 或直接输入，1..256；回车 / 「交易」发 {@code Purchase}，结果落在结果行</li>
 * </ul>
 *
 * <p>数据全部来自 {@link VillagerTradePayloads}：界面不自己算价，也不缓存服务端状态。
 */
public final class VillagerTradeStationScreen
        extends FittedMachineScreen<VillagerTradeStationMenu> {

    /* ===================== 版式（照 design/ae_trade_ui_v1 的稿子） ===================== */

    private static final int PANEL_WIDTH = 356;
    private static final int PANEL_HEIGHT = 282;
    private static final int TAB_W = 30;
    private static final int TAB_H = 60;
    private static final int TAB_OUT = TAB_W - 2;
    private static final int TITLE_Y = 8;
    private static final int TITLE_H = 32;
    private static final int COLS_Y = 44;
    private static final int COLS_H = 124;
    private static final int PROD_X = 8;
    private static final int PROD_W = 160;
    private static final int OFFER_X = 174;
    private static final int OFFER_W = 174;
    private static final int CARD_PAD_X = 6;
    private static final int CARD_PAD_Y = 5;
    /** 卡片内容左边界：边框 1 + 内边距 6。 */
    private static final int PROD_LEFT = PROD_X + 1 + CARD_PAD_X;
    private static final int OFFER_LEFT = OFFER_X + 1 + CARD_PAD_X;
    private static final int PROD_ROW_W = PROD_W - 2 - 2 * CARD_PAD_X;
    private static final int OFFER_ROW_W = OFFER_W - 2 - 2 * CARD_PAD_X;
    private static final int SEARCH_Y = 50;
    private static final int SEARCH_H = 14;
    private static final int PROD_LIST_Y = 68;
    private static final int OFFER_LIST_Y = 62;
    private static final int ROW_PROD = 18;
    private static final int ROW_OFFER = 20;
    private static final int PROD_ROWS = 5;
    private static final int OFFER_ROWS = 5;
    private static final int TRADE_Y = 174;
    private static final int TRADE_H = 84;
    private static final int CRAFT_X = 15;
    private static final int CRAFT_Y = 183;
    private static final int LEDGER_X = 123;
    private static final int LEDGER_Y = 181;
    private static final int LEDGER_STEP = 12;
    private static final int LEDGER_ROOM = 102;
    private static final int OPS_X = 229;
    private static final int AMT_Y = 181;
    private static final int BUY_Y = 205;
    private static final int BUY_W = 112;
    private static final int BUY_H = 28;
    private static final int RESULT_Y = 236;
    private static final int FOOT_Y = 262;
    private static final int REFRESH_W = 64;
    private static final int REFRESH_H = 28;
    private static final int AMOUNT_BOX_W = 26;
    private static final int STEP_BUTTON = 20;
    private static final int MAX_AMOUNT = 256;
    /** AE2 图标：右箭头（{@code states.png} uv），配方槽之间那个「→」用它，别用字符。 */
    private static final int ARROW_U = 32;
    private static final int ARROW_V = 48;

    private static final int TEXT_COLOR = AeUi.TEXT;
    private static final int MUTED_COLOR = AeUi.MUTED;
    private static final int FAINT_COLOR = AeUi.SG_EDGE;
    private static final int GREEN_COLOR = 0xFF35B875;
    private static final int RED_COLOR = 0xFFD84F58;
    private static final int PRICE_DOWN = 0xFF2C6E93;
    private static final int PRICE_UP = 0xFFD84F58;
    private static final int ROW_ALT = 0xFFC6C8D2;

    /* ===================== 状态 ===================== */

    private EditBox search;
    private EditBox amountBox;
    private Button refreshButton;
    private Button minusButton;
    private Button plusButton;
    private Button buyButton;

    private VillagerTradePayloads.State state = new VillagerTradePayloads.State(
            0L, true, false, false, false, 0, 0, List.of());
    private VillagerTradePayloads.Result lastResult;
    private List<Product> products = List.of();
    private List<TradeView> offers = List.of();
    private final java.util.Map<String, Integer> villagerGoods = new java.util.HashMap<>();
    /** Right-hand villager selection; the left-hand catalog belongs to this villager. */
    private String pivotVillagerId;
    private int selectedProduct;
    private int productScroll;
    private int selectedOffer;
    private int offerScroll;
    private int amount = 1;
    private final List<IconHit> iconHits = new ArrayList<>();
    private HoverInfo hovered;

    @Override protected int leftRail() { return TAB_OUT; }

    public VillagerTradeStationScreen(
            VillagerTradeStationMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = PANEL_WIDTH;
        imageHeight = PANEL_HEIGHT;
        titleLabelX = 0;
        titleLabelY = 0;
    }

    @Override
    protected void init() {
        super.init();
        int x = leftPos;
        int y = topPos;

        search = new EditBox(font, x + PROD_LEFT + 3, y + SEARCH_Y + 3, PROD_ROW_W - 6,
                SEARCH_H - 3,
                Component.translatable("gui.recursivecraft.villager_trade.search_short"));
        search.setBordered(false);
        search.setTextColor(AeUi.HILITE);
        // 提示词要短：MC 的位图字体一个汉字 9px，长提示会顶出输入框（原生 EditBox 不裁提示）
        search.setHint(Component.translatable("gui.recursivecraft.villager_trade.search_short").withStyle(net.minecraft.ChatFormatting.WHITE));
        search.setResponder(ignored -> {
            productScroll = 0;
            offerScroll = 0;
            rebuild();
        });
        addRenderableWidget(search);

        refreshButton = addRenderableWidget(new AeButton(
                x + PANEL_WIDTH - 8 - REFRESH_W, y + TITLE_Y + (TITLE_H - REFRESH_H) / 2,
                REFRESH_W, REFRESH_H,
                Component.translatable("gui.recursivecraft.villager_trade.refresh"),
                button -> PacketDistributor.sendToServer(new VillagerTradePayloads.Refresh(
                        menu.blockPosition().asLong()))));

        // 数量：中间是读数（不是按钮），可以直接改数字；−/+ 才是按钮
        int stepX = x + OPS_X + font.width(Component.translatable(
                "gui.recursivecraft.villager_trade.amount")) + 6;
        amountBox = new CenteredEditBox(stepX + STEP_BUTTON + 4, y + AMT_Y + 6, AMOUNT_BOX_W, 10,
                Component.translatable("gui.recursivecraft.villager_trade.amount"));
        amountBox.setBordered(false);
        amountBox.setTextColor(TEXT_COLOR);
        amountBox.setFilter(value -> value.isEmpty() || value.matches("[0-9]{1,3}"));
        amountBox.setMaxLength(3);
        amountBox.setValue("1");
        amountBox.setResponder(this::parseAmount);
        addRenderableWidget(amountBox);
        minusButton = addRenderableWidget(new AeButton(stepX, y + AMT_Y, STEP_BUTTON, STEP_BUTTON,
                Component.literal("−"), button -> setAmount(amount - 1)));
        plusButton = addRenderableWidget(new AeButton(
                stepX + STEP_BUTTON + 4 + AMOUNT_BOX_W + 4, y + AMT_Y, STEP_BUTTON, STEP_BUTTON,
                Component.literal("+"), button -> setAmount(amount + 1)));
        buyButton = addRenderableWidget(new AeButton(x + OPS_X, y + BUY_Y, BUY_W, BUY_H,
                Component.translatable("gui.recursivecraft.villager_trade.buy"),
                button -> purchase()));

        // 左侧书签：齿轮 = 设置（占位），问号 = AE2 原生指南的机器条目
        int tabButtonX = x - TAB_OUT + (TAB_W - 24) / 2;
        addRenderableWidget(new TabIconButton(tabButtonX, y + 4,
                Component.translatable("gui.recursivecraft.auto_farm.settings"), 32, 64,
                button -> openSettings()));
        addRenderableWidget(new TabIconButton(tabButtonX, y + 30,
                Component.translatable("gui.recursivecraft.auto_farm.help"), 176, 0,
                button -> openGuide()));

        rebuild();
        requestState();
    }

    private void openSettings() {
        if (minecraft != null) {
            minecraft.setScreen(new AePlaceholderScreen(this,
                    Component.translatable("block.recursivecraft.villager_trade_station")));
        }
    }

    private void openGuide() {
        if (minecraft == null || minecraft.player == null) return;
        GuidesCommon.openGuide(minecraft.player, GuideItem.GUIDE_ID,
                PageAnchor.page(ResourceLocation.fromNamespaceAndPath(
                        "recursivecraft", "villager_trade")));
    }

    /* ===================== 状态同步 ===================== */

    public void updateState(VillagerTradePayloads.State next) {
        if (next.position() != menu.blockPosition().asLong()) return;
        ItemStack previous = selectedTrade() == null ? ItemStack.EMPTY : selectedTrade().output();
        state = next;
        rebuild();
        for (int index = 0; index < products.size(); index++) {
            if (ItemStack.isSameItemSameComponents(products.get(index).output(), previous)) {
                selectedProduct = index;
                break;
            }
        }
        clampSelection();
    }

    public void updateResult(VillagerTradePayloads.Result result) {
        if (result.position() == menu.blockPosition().asLong()) lastResult = result;
    }

    private void requestState() {
        PacketDistributor.sendToServer(new VillagerTradePayloads.Request(
                menu.blockPosition().asLong()));
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        if (amountBox != null && !amountBox.isFocused()
                && !amountBox.getValue().equals(Integer.toString(amount))) {
            amountBox.setValue(Integer.toString(amount));
        }
        clampSelection();
        boolean active = state.online() && !state.indexing() && selectedTrade() != null;
        minusButton.active = active && amount > 1;
        plusButton.active = active && amount < MAX_AMOUNT;
        amountBox.setEditable(active);
        buyButton.active = active;
        refreshButton.active = state.online() && !state.indexing();
    }

    private void parseAmount(String value) {
        if (value.isBlank()) return;
        try {
            amount = Mth.clamp(Integer.parseInt(value), 1, MAX_AMOUNT);
        } catch (NumberFormatException ignored) {
            amount = 1;
        }
    }

    private void setAmount(int next) {
        amount = Mth.clamp(next, 1, MAX_AMOUNT);
        if (amountBox != null) amountBox.setValue(Integer.toString(amount));
    }

    private void purchase() {
        TradeView trade = selectedTrade();
        if (trade == null) return;
        setAmount(amount);
        PacketDistributor.sendToServer(new VillagerTradePayloads.Purchase(
                menu.blockPosition().asLong(), state.revision(), trade.villagerId(),
                trade.offerIndex(), amount));
    }

    /* ===================== 列表模型 ===================== */

    /** Build the villager list once per server snapshot and show only its goods on the left. */
    private void rebuild() {
        String query = search == null ? "" : search.getValue();
        java.util.Map<String, TradeView> villagers = new java.util.LinkedHashMap<>();
        java.util.Map<appeng.api.stacks.AEItemKey, Product> grouped = new java.util.LinkedHashMap<>();
        villagerGoods.clear();
        for (TradeView trade : state.trades()) {
            if (!matches(trade, query)) continue;
            villagers.putIfAbsent(trade.villagerId(), trade);
            villagerGoods.merge(trade.villagerId(), 1, Integer::sum);
        }
        List<TradeView> rows = new ArrayList<>(villagers.values());
        rows.sort(Comparator.comparing((TradeView trade) ->
                trade.villagerName().toLowerCase(Locale.ROOT))
                .thenComparing(TradeView::villagerId));
        offers = List.copyOf(rows);
        if (offers.stream().noneMatch(trade -> trade.villagerId().equals(pivotVillagerId))) {
            pivotVillagerId = offers.isEmpty() ? null : offers.getFirst().villagerId();
        }
        for (TradeView trade : state.trades()) {
            if (!trade.villagerId().equals(pivotVillagerId) || !matches(trade, query)) continue;
            var key = appeng.api.stacks.AEItemKey.of(trade.output());
            if (key == null) continue;
            Product found = grouped.get(key);
            if (found == null) {
                found = new Product(trade.output().copyWithCount(1), new ArrayList<>());
                grouped.put(key, found);
            }
            found.quotes().add(trade);
        }
        List<Product> sorted = new ArrayList<>(grouped.values());
        sorted.sort(Comparator.comparing((Product product) ->
                        product.output().getHoverName().getString().toLowerCase(Locale.ROOT))
                .thenComparing(product -> product.output().getDescriptionId()));
        for (Product product : sorted) product.quotes().sort(byPrice());
        products = List.copyOf(sorted);
        for (int index = 0; index < offers.size(); index++) {
            if (offers.get(index).villagerId().equals(pivotVillagerId)) selectedOffer = index;
        }
        clampSelection();
    }

    private static Comparator<TradeView> byPrice() {
        return Comparator.comparingInt((TradeView trade) -> trade.costA().getCount())
                .thenComparingInt(trade -> trade.costB().isEmpty() ? 0 : trade.costB().getCount())
                .thenComparing(trade -> trade.villagerName().toLowerCase(Locale.ROOT));
    }

    /** 搜索同时匹配产物与村民（名字 / 职业），拼音与首字母交给 PinyinSearch。 */
    private boolean matches(TradeView trade, String query) {
        if (query == null || query.isBlank()) return true;
        if (PinyinSearch.matches(trade.output().getHoverName().getString(),
                BuiltInRegistries.ITEM.getKey(trade.output().getItem()).toString(), query)) {
            return true;
        }
        return PinyinSearch.matches(trade.villagerName(), trade.profession(), query);
    }

    private void clampSelection() {
        selectedProduct = Mth.clamp(selectedProduct, 0, Math.max(0, products.size() - 1));
        productScroll = Mth.clamp(productScroll, 0, Math.max(0, products.size() - PROD_ROWS));
        selectedOffer = Mth.clamp(selectedOffer, 0, Math.max(0, offers.size() - 1));
        offerScroll = Mth.clamp(offerScroll, 0, Math.max(0, offers.size() - OFFER_ROWS));
    }

    private TradeView selectedTrade() {
        return products.isEmpty() ? null
                : products.get(Mth.clamp(selectedProduct, 0, products.size() - 1)).quotes().getFirst();
    }

    /* ===================== 绘制 ===================== */

    @Override
    protected void renderContent(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {

        hovered = null;
        iconHits.clear();
        super.renderContent(graphics, mouseX, mouseY, partialTick);
    }
    @Override protected void renderOverlay(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        if (hovered != null) renderItemTooltip(graphics, hovered, mouseX, mouseY);
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBg(graphics, partialTick, mouseX, mouseY);
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        int x = leftPos;
        int y = topPos;
        AeUi.panel(graphics, x, y, PANEL_WIDTH, PANEL_HEIGHT);
        // 书签先画：它压在面板边框上，接缝那一侧用面板色补条盖掉面板自己的边
        AeUi.sideTab(graphics, x - TAB_OUT, y, TAB_W, TAB_H, true);
        renderTitleBar(graphics, x, y);
        AeUi.card(graphics, x + PROD_X, y + COLS_Y, PROD_W, COLS_H);
        AeUi.card(graphics, x + OFFER_X, y + COLS_Y, OFFER_W, COLS_H);
        AeUi.card(graphics, x + 8, y + TRADE_Y, PANEL_WIDTH - 16, TRADE_H);
        renderSearchFrame(graphics, x, y);
        // 「数量」标签：−/+ 之间是读数（不是按钮），标签标在按钮左边
        graphics.drawString(font, Component.translatable("gui.recursivecraft.villager_trade.amount"),
                x + OPS_X, y + AMT_Y + 6, MUTED_COLOR, false);
        renderProducts(graphics, x, y, mouseX, mouseY);
        renderOffers(graphics, x, y, mouseX, mouseY);
        renderTradeCard(graphics, x, y, mouseX, mouseY);
        renderFooter(graphics, x, y);
    }

    private void renderTitleBar(GuiGraphics graphics, int x, int y) {
        int textY = y + TITLE_Y + (TITLE_H - 8) / 2;
        Component title = Component.translatable("block.recursivecraft.villager_trade_station");
        graphics.drawString(font, title, x + 8, textY, TEXT_COLOR, false);

        int statusX = x + 8 + font.width(title) + 8;
        int color = statusColor();
        graphics.fill(statusX, textY + 1, statusX + 5, textY + 6, color);
        Component status = statusText();
        graphics.drawString(font, status, statusX + 8, textY, color, false);

        Component index = Component.translatable("gui.recursivecraft.villager_trade.indexed",
                state.indexedVillagers(), products.size());
        int right = x + PANEL_WIDTH - 8 - REFRESH_W - 10;
        if (right - font.width(index) > statusX + 8 + font.width(status) + 8) {
            graphics.drawString(font, index, right - font.width(index), textY, MUTED_COLOR, false);
        }
    }

    /** 搜索框：AE2 文本框就是「1px 亮线 + 2px 暗内阴影 + #9A9FB4 面」，EditBox 只负责文字。 */
    private void renderSearchFrame(GuiGraphics graphics, int x, int y) {
        int sx = x + PROD_LEFT;
        int sy = y + SEARCH_Y;
        int sw = PROD_ROW_W;
        graphics.fill(sx, sy, sx + sw, sy + SEARCH_H, AeUi.FACE);
        graphics.fill(sx, sy, sx + sw, sy + 1, AeUi.HILITE);
        graphics.fill(sx, sy, sx + 1, sy + SEARCH_H, AeUi.HILITE);
        graphics.fill(sx + 1, sy + 1, sx + sw - 1, sy + 3, AeUi.SHADOW);
        graphics.fill(sx + 1, sy + 1, sx + 3, sy + SEARCH_H - 1, AeUi.SHADOW);
    }

    private void renderProducts(GuiGraphics graphics, int x, int y, int mouseX, int mouseY) {
        for (int row = 0; row < PROD_ROWS; row++) {
            int index = productScroll + row;
            if (index >= products.size()) break;
            Product product = products.get(index);
            int rx = x + PROD_LEFT;
            int ry = y + PROD_LIST_Y + row * ROW_PROD;
            boolean selected = index == selectedProduct;
            rowBackground(graphics, rx, ry, PROD_ROW_W, ROW_PROD, selected, row);
            AeUi.slotFrame(graphics, rx, ry, selected ? AeUi.SUNK : AeUi.CARD);

            TradeView cheapest = product.quotes().getFirst();
            graphics.renderItem(product.output(), rx + 1, ry + 1);
            addIconHit(product.output(), cheapest.outputStock(), 0, IconRole.OUTPUT,
                    cheapest, rx + 1, ry + 1, mouseX, mouseY);

            String priceText = Integer.toString(cheapest.costA().getCount());
            int priceRight = rx + PROD_ROW_W - 3;
            int priceX = priceRight - font.width(priceText);
            graphics.drawString(font, priceText, priceX, ry + 5, TEXT_COLOR, false);
            graphics.renderItem(cheapest.costA(), priceX - 18, ry + 1);
            addIconHit(cheapest.costA(), cheapest.costAStock(), cheapest.costA().getCount(),
                    IconRole.COST_A, cheapest, priceX - 18, ry + 1, mouseX, mouseY);

            int suppliers = product.quotes().stream().mapToInt(TradeView::suppliers).sum();
            String suppliersText = "×" + suppliers;
            graphics.drawString(font, suppliersText,
                    priceX - 26 - font.width(suppliersText), ry + 5, MUTED_COLOR, false);

            int nameRoom = priceX - 28 - (rx + 22);
            graphics.drawString(font, trim(product.output().getHoverName().getString(), nameRoom),
                    rx + 22, ry + 5, TEXT_COLOR, false);
        }
        scrollbar(graphics, x + PROD_X + PROD_W - 5, y + COLS_Y + 4, COLS_H - 8,
                products.size(), PROD_ROWS, productScroll);
    }

    private void renderOffers(GuiGraphics graphics, int x, int y, int mouseX, int mouseY) {
        Component header = Component.translatable("gui.recursivecraft.villager_trade.suppliers");
        graphics.drawString(font, header, x + OFFER_LEFT, y + COLS_Y + CARD_PAD_Y,
                TEXT_COLOR, false);
        graphics.drawString(font, Integer.toString(offers.size()),
                x + OFFER_LEFT + font.width(header) + 5, y + COLS_Y + CARD_PAD_Y,
                FAINT_COLOR, false);

        for (int row = 0; row < OFFER_ROWS; row++) {
            int index = offerScroll + row;
            if (index >= offers.size()) break;
            TradeView offer = offers.get(index);
            int rx = x + OFFER_LEFT;
            int ry = y + OFFER_LIST_Y + row * ROW_OFFER;
            boolean selected = index == selectedOffer;
            rowBackground(graphics, rx, ry, OFFER_ROW_W, ROW_OFFER, selected, row);

            // One row per villager. Goods and prices are shown in the left list/card.
            int nameWidth = Math.min(60, font.width(offer.villagerName()));
            graphics.drawString(font, trim(offer.villagerName(), 60), rx + 2, ry + 6,
                    TEXT_COLOR, false);
            levelChip(graphics, rx + 2 + nameWidth + 4, ry + 5, offer.level(),
                    offer.villagerId().equals(pivotVillagerId));

            String count = "×" + villagerGoods.getOrDefault(offer.villagerId(), 0);
            graphics.drawString(font, count, rx + OFFER_ROW_W - font.width(count) - 3,
                    ry + 6, MUTED_COLOR, false);
        }
        scrollbar(graphics, x + OFFER_X + OFFER_W - 5, y + COLS_Y + 4, COLS_H - 8,
                offers.size(), OFFER_ROWS, offerScroll);
    }

    private void renderTradeCard(GuiGraphics graphics, int x, int y, int mouseX, int mouseY) {
        TradeView trade = selectedTrade();
        int cx = x + CRAFT_X;
        int cy = y + CRAFT_Y;

        AeUi.slotFrame(graphics, cx, cy, AeUi.CARD);
        AeUi.slotFrame(graphics, cx + 30, cy, AeUi.CARD);
        AeUi.slotFrame(graphics, cx + 70, cy, AeUi.CARD);
        AeUi.icon(graphics, cx + 50, cy + 1, ARROW_U, ARROW_V);
        graphics.drawString(font, "+", cx + 21, cy + 6, MUTED_COLOR, false);

        if (trade == null) {
            // 空态只在结果行给一句话，别在账目区再写一遍（会看起来像两个结果框）
            graphics.drawString(font, Component.translatable(
                            "gui.recursivecraft.villager_trade.empty_hint"),
                    x + LEDGER_X, y + LEDGER_Y, FAINT_COLOR, false);
        } else {
            drawSlotItem(graphics, cx, cy, trade.costA(), trade, IconRole.COST_A,
                    trade.costAStock(), mouseX, mouseY);
            if (!trade.costB().isEmpty()) {
                drawSlotItem(graphics, cx + 30, cy, trade.costB(), trade, IconRole.COST_B,
                        trade.costBStock(), mouseX, mouseY);
            }
            drawSlotItem(graphics, cx + 70, cy, trade.output(), trade, IconRole.OUTPUT,
                    trade.outputStock(), mouseX, mouseY);
            renderLedger(graphics, x, y, trade);
        }
        renderResult(graphics, x, y);
    }

    /** 账目三行：实付（原价划线 → 现价）、两种付款物的「需要 / 库存」。 */
    private void renderLedger(GuiGraphics graphics, int x, int y, TradeView trade) {
        int lineY = y + LEDGER_Y;
        Component pay = Component.translatable("gui.recursivecraft.villager_trade.pay");
        graphics.drawString(font, pay, x + LEDGER_X, lineY, TEXT_COLOR, false);
        int cursor = x + LEDGER_X + font.width(pay) + 4;
        if (trade.baseCostA().getCount() != trade.costA().getCount()) {
            Component was = Component.literal(Integer.toString(trade.baseCostA().getCount()))
                    .withStyle(ChatFormatting.STRIKETHROUGH);
            graphics.drawString(font, was, cursor, lineY, FAINT_COLOR, false);
            cursor += font.width(was) + 4;
        }
        graphics.drawString(font, Integer.toString(trade.costA().getCount()), cursor, lineY,
                trade.costA().getCount() < trade.baseCostA().getCount() ? PRICE_DOWN : TEXT_COLOR,
                false);

        ledgerLine(graphics, x, lineY + LEDGER_STEP, LEDGER_X, trade.costA(),
                trade.costAStock(), amount);
        if (!trade.costB().isEmpty()) {
            ledgerLine(graphics, x, lineY + LEDGER_STEP * 2, LEDGER_X, trade.costB(),
                    trade.costBStock(), amount);
        }
    }

    private void ledgerLine(GuiGraphics graphics, int x, int lineY, int left, ItemStack stack,
                            long stock, int times) {
        long needed = saturatedMultiply(stack.getCount(), times);
        Component text = Component.translatable("gui.recursivecraft.villager_trade.need_line",
                stack.getHoverName(), compact(needed), compact(stock));
        graphics.drawString(font, trim(text.getString(), LEDGER_ROOM), x + left, lineY,
                stock >= needed ? GREEN_COLOR : RED_COLOR, false);
    }

    private void renderResult(GuiGraphics graphics, int x, int y) {
        if (lastResult == null) {
            graphics.drawString(font, Component.translatable(
                            "gui.recursivecraft.villager_trade.result_waiting"),
                    x + 15, y + RESULT_Y, FAINT_COLOR, false);
            return;
        }
        boolean partial = lastResult.success() && !lastResult.error().isBlank();
        Component text;
        if (lastResult.success() && lastResult.error().isBlank()) {
            text = Component.translatable("gui.recursivecraft.villager_trade.result_success",
                    lastResult.completed(), lastResult.output().getHoverName(),
                    lastResult.outputCount());
        } else if (partial) {
            text = Component.translatable("gui.recursivecraft.villager_trade.result_partial",
                    lastResult.completed(), lastResult.output().getHoverName(),
                    lastResult.outputCount(),
                    Component.translatable("message.recursivecraft.villager_trade."
                            + lastResult.error()));
        } else {
            text = Component.translatable(
                    "message.recursivecraft.villager_trade." + lastResult.error());
        }
        int color = partial ? 0xFFC58A24 : lastResult.success() ? GREEN_COLOR : RED_COLOR;
        graphics.drawString(font, trim(text.getString(), PANEL_WIDTH - 32),
                x + 15, y + RESULT_Y, color, false);
    }

    private void renderFooter(GuiGraphics graphics, int x, int y) {
        Component revision = Component.translatable(
                "gui.recursivecraft.villager_trade.index_revision", state.revision());
        graphics.drawString(font, revision, x + 8, y + FOOT_Y, FAINT_COLOR, false);
        int cursor = x + 8 + font.width(revision) + 8;
        TradeView pivot = pivotOffer();
        if (pivot != null) {
            // 左栏被某个村民筛住了：这里说清楚在筛谁、怎么退出
            Component filter = Component.translatable(
                    "gui.recursivecraft.villager_trade.filtered_by", pivot.villagerName());
            graphics.drawString(font, filter, cursor, y + FOOT_Y, PRICE_DOWN, false);
            cursor += font.width(filter) + 8;
        }
        if (state.truncated()) {
            Component warn = Component.translatable("gui.recursivecraft.villager_trade.truncated",
                    VillagerTradeStationBlockEntity.MAX_INDEXED_VILLAGERS);
            graphics.drawString(font, warn, cursor, y + FOOT_Y, RED_COLOR, false);
        } else {
            Component total = Component.translatable(
                    "gui.recursivecraft.villager_trade.offer_count", state.trades().size());
            graphics.drawString(font, total, cursor, y + FOOT_Y, FAINT_COLOR, false);
        }
    }

    /** 当前左栏筛选的村民（从右栏选中行取名字；没有筛选就返回 null）。 */
    private TradeView pivotOffer() {
        if (pivotVillagerId == null) return null;
        for (TradeView offer : offers) {
            if (offer.villagerId().equals(pivotVillagerId)) return offer;
        }
        return null;
    }

    private void drawSlotItem(GuiGraphics graphics, int sx, int sy, ItemStack stack,
                              TradeView quote, IconRole role, long stock,
                              int mouseX, int mouseY) {
        if (stack.isEmpty()) return;
        graphics.renderItem(stack, sx + 1, sy + 1);
        graphics.renderItemDecorations(font, stack, sx + 1, sy + 1,
                stack.getCount() > 1 ? Integer.toString(stack.getCount()) : null);
        addIconHit(stack, stock, stack.getCount(), role, quote, sx + 1, sy + 1, mouseX, mouseY);
    }

    /** 选中行：凹面 + 左侧 2px 高亮条 + 上下 1px 面框；未选中行隔行换一点面色。 */
    private void rowBackground(GuiGraphics g, int x, int y, int width, int height,
                               boolean selected, int row) {
        if (selected) {
            g.fill(x - 1, y, x + width + 1, y + height, AeUi.SUNK);
            g.fill(x - 1, y, x + 1, y + height, AeUi.ACCENT);
            g.fill(x - 1, y, x + width + 1, y + 1, AeUi.FACE);
            g.fill(x - 1, y + height - 1, x + width + 1, y + height, AeUi.FACE);
        } else if (row % 2 == 1) {
            g.fill(x - 1, y, x + width + 1, y + height, ROW_ALT);
        }
    }

    /** 等级小牌；被左栏筛选中的那个村民用高亮面，一眼能看出「现在只看他」。 */
    private void levelChip(GuiGraphics g, int x, int y, int level, boolean filtered) {
        Component text = Component.literal("Lv " + level);
        int width = font.width(text) + 6;
        g.fill(x, y, x + width, y + 10, filtered ? AeUi.ACCENT : AeUi.FACE);
        g.fill(x, y, x + width, y + 1, AeUi.HILITE);
        g.fill(x, y, x + 1, y + 10, filtered ? AeUi.HILITE : AeUi.HILITE);
        g.fill(x, y + 9, x + width, y + 10, AeUi.SHADOW);
        g.fill(x + width - 1, y + 1, x + width, y + 10, AeUi.SHADOW);
        g.drawString(font, text, x + 3, y + 1, 0xFFFFFFFF, false);
    }

    private void scrollbar(GuiGraphics g, int x, int y, int height,
                           int size, int visible, int scroll) {
        if (size <= visible) return;
        g.fill(x, y, x + 2, y + height, AeUi.SUNK);
        int thumb = Math.max(8, height * visible / size);
        int offset = (height - thumb) * scroll / Math.max(1, size - visible);
        g.fill(x, y + offset, x + 2, y + offset + thumb, AeUi.FACE);
    }

    private Component statusText() {
        if (!state.dependency()) {
            return Component.translatable("gui.recursivecraft.villager_trade.missing_dependency");
        }
        if (!state.online()) {
            return Component.translatable("gui.recursivecraft.villager_trade.offline");
        }
        if (state.indexing()) {
            return Component.translatable("gui.recursivecraft.villager_trade.indexing");
        }
        return Component.translatable("gui.recursivecraft.villager_trade.online");
    }

    private int statusColor() {
        if (!state.dependency() || !state.online()) return RED_COLOR;
        if (state.indexing()) return AeUi.ACCENT;
        return GREEN_COLOR;
    }

    /* ===================== 悬停提示 ===================== */

    private void addIconHit(ItemStack stack, long stock, int perTrade, IconRole role,
                            TradeView quote, int x, int y, int mouseX, int mouseY) {
        if (stack.isEmpty()) return;
        iconHits.add(new IconHit(x, y, stack.copy(), stock, perTrade, role, quote));
        if (inside(mouseX, mouseY, x, y, 16, 16)) {
            hovered = new HoverInfo(stack.copy(), stock, perTrade, role, quote);
        }
    }

    private void renderItemTooltip(GuiGraphics graphics, HoverInfo info,
                                   int mouseX, int mouseY) {
        List<Component> lines = new ArrayList<>(getTooltipFromItem(minecraft, info.stack()));
        lines.add(Component.empty());
        lines.add(Component.translatable("gui.recursivecraft.villager_trade.stock",
                compact(info.stock())).withStyle(ChatFormatting.AQUA));
        if (info.perTrade() > 0) {
            long needed = saturatedMultiply(info.perTrade(), amount);
            lines.add(Component.translatable("gui.recursivecraft.villager_trade.needed",
                    amount, compact(needed)).withStyle(
                    info.stock() >= needed ? ChatFormatting.GREEN : ChatFormatting.RED));
        }
        TradeView quote = info.quote();
        if (info.role() == IconRole.COST_A && quote != null) {
            lines.add(Component.translatable("gui.recursivecraft.villager_trade.discount_detail",
                    quote.baseCostA().getCount(), quote.costA().getCount(),
                    signed(quote.specialPriceDiff()), signed(quote.demand()))
                    .withStyle(ChatFormatting.GOLD));
            lines.add(Component.translatable("gui.recursivecraft.villager_trade.discount_sources",
                    quote.reputation(), quote.heroLevel()).withStyle(ChatFormatting.GRAY));
        }
        lines.add(Component.translatable("gui.recursivecraft.villager_trade.jei_hint")
                .withStyle(ChatFormatting.DARK_GRAY));
        GuiLayering.tooltip(graphics, font, lines, mouseX, mouseY);
    }

    /* ===================== 输入 ===================== */

    @Override
    protected boolean clickContent(double mouseX, double mouseY, int button) {
        if (button == 0 && (grabTrack(mouseX, mouseY, leftPos + PROD_X + PROD_W - 5, topPos + COLS_Y + 4,
                COLS_H - 8, PROD_ROWS, products.size(), productScroll,
                n -> productScroll = Math.clamp(n, 0, Math.max(0, products.size() - PROD_ROWS)))
                || grabTrack(mouseX, mouseY, leftPos + OFFER_X + OFFER_W - 5, topPos + COLS_Y + 4,
                COLS_H - 8, OFFER_ROWS, offers.size(), offerScroll,
                n -> offerScroll = Math.clamp(n, 0, Math.max(0, offers.size() - OFFER_ROWS))))) {
            clearTextFocus();
            return true;
        }
        boolean overSearch = search != null && search.isMouseOver(mouseX, mouseY);
        boolean overAmount = amountBox != null && amountBox.isMouseOver(mouseX, mouseY);
        if (!overSearch && !overAmount) clearTextFocus();

        for (IconHit hit : iconHits) {
            if (!inside(mouseX, mouseY, hit.x(), hit.y(), 16, 16)) continue;
            boolean handled;
            if (button == 0 && hasShiftDown()) {
                handled = JeiBookmarkBridge.addBookmark(hit.stack());
                if (minecraft.player != null) minecraft.player.displayClientMessage(
                        Component.translatable(handled
                                ? "gui.recursivecraft.villager_trade.jei_bookmarked"
                                : "gui.recursivecraft.villager_trade.jei_unavailable"), true);
            } else if (button == 0) {
                handled = JeiBookmarkBridge.showRecipes(hit.stack());
            } else if (button == 1) {
                handled = JeiBookmarkBridge.showUses(hit.stack());
            } else {
                handled = false;
            }
            if (handled || button == 0 || button == 1) return true;
        }

        if (button == 0) {
            int x = leftPos;
            int y = topPos;
            for (int row = 0; row < PROD_ROWS; row++) {
                int index = productScroll + row;
                if (index >= products.size()) break;
                int rowY = y + PROD_LIST_Y + row * ROW_PROD;
                if (!inside(mouseX, mouseY, x + PROD_LEFT, rowY, PROD_ROW_W, ROW_PROD)) continue;
                // The left list always belongs to the villager selected on the right.
                selectedProduct = index;
                return true;
            }
            for (int row = 0; row < OFFER_ROWS; row++) {
                int index = offerScroll + row;
                if (index >= offers.size()) break;
                int rowY = y + OFFER_LIST_Y + row * ROW_OFFER;
                if (!inside(mouseX, mouseY, x + OFFER_LEFT, rowY, OFFER_ROW_W, ROW_OFFER)) {
                    continue;
                }
                TradeView offer = offers.get(index);
                pivotVillagerId = offer.villagerId();
                productScroll = 0;
                selectedProduct = 0;
                selectedOffer = index;
                rebuild();
                return true;
            }
        }
        return super.clickContent(mouseX, mouseY, button);
    }

    @Override
    protected boolean scrollContent(double mouseX, double mouseY, double scrollX, double scrollY) {
        int delta = (int) Math.signum(scrollY);
        if (inside(mouseX, mouseY, leftPos + PROD_X, topPos + COLS_Y, PROD_W, COLS_H)) {
            productScroll = Mth.clamp(productScroll - delta, 0,
                    Math.max(0, products.size() - PROD_ROWS));
            return true;
        }
        if (inside(mouseX, mouseY, leftPos + OFFER_X, topPos + COLS_Y, OFFER_W, COLS_H)) {
            offerScroll = Mth.clamp(offerScroll - delta, 0,
                    Math.max(0, offers.size() - OFFER_ROWS));
            return true;
        }
        return super.scrollContent(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        EditBox focused = focusedTextBox();
        if (focused != null) {
            if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
                clearTextFocus();
                return true;
            }
            if (focused == amountBox
                    && (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER)) {
                purchase();
                return true;
            }
            // AbstractContainerScreen 会在派发给子控件之前先判背包键，所以只要文本框
            // 拿着焦点就把按键全吃掉 —— 否则带 "e" 的输入法串会直接关掉界面。
            focused.keyPressed(keyCode, scanCode, modifiers);
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean charTyped(char codePoint, int modifiers) {
        EditBox focused = focusedTextBox();
        if (focused != null) {
            focused.charTyped(codePoint, modifiers);
            return true;
        }
        return super.charTyped(codePoint, modifiers);
    }

    private EditBox focusedTextBox() {
        if (search != null && search.isFocused()) return search;
        if (amountBox != null && amountBox.isFocused()) return amountBox;
        return null;
    }

    private void clearTextFocus() {
        if (search != null) search.setFocused(false);
        if (amountBox != null) amountBox.setFocused(false);
        setFocused(null);
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        // 标题与读数都在 renderBg 里按设计稿位置画，不用原版标签层
    }

    /* ===================== 小工具 ===================== */

    private String trim(String value, int width) {
        if (width <= 0) return "";
        return font.width(value) <= width ? value : font.plainSubstrByWidth(value, width - 6) + "…";
    }

    private static String signed(int value) {
        return value > 0 ? "+" + value : Integer.toString(value);
    }

    private static String compact(long value) {
        if (value >= 1_000_000_000L) {
            return String.format(Locale.ROOT, "%.1fG", value / 1_000_000_000D);
        }
        if (value >= 1_000_000L) return String.format(Locale.ROOT, "%.1fM", value / 1_000_000D);
        if (value >= 1_000L) return String.format(Locale.ROOT, "%.1fK", value / 1_000D);
        return Long.toString(value);
    }

    private static long saturatedMultiply(long left, long right) {
        if (left <= 0 || right <= 0) return 0;
        return left > Long.MAX_VALUE / right ? Long.MAX_VALUE : left * right;
    }

    private static boolean inside(double mouseX, double mouseY, int x, int y, int w, int h) {
        return mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
    }

    /** 界面里的按钮：和 ME 自动种植站一样的 AE2 三段式剖面，只判悬停、不判焦点。 */
    private final class AeButton extends Button {
        private AeButton(int x, int y, int width, int height, Component label, OnPress onPress) {
            super(x, y, width, height, label, onPress, DEFAULT_NARRATION);
        }

        @Override
        protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partial) {
            boolean hover = active && isHovered();
            AeUi.button(graphics, getX(), getY(), width, height, hover);
            Component label = getMessage();
            graphics.drawString(font, label,
                    getX() + (width - font.width(label)) / 2,
                    getY() + (height - 8) / 2 - 2, AeUi.buttonText(hover, active), false);
        }
    }

    private final class TabIconButton extends Button {
        private final int iconU;
        private final int iconV;

        private TabIconButton(int x, int y, Component name, int iconU, int iconV, OnPress onPress) {
            super(x, y, 24, 24, name, onPress, DEFAULT_NARRATION);
            this.iconU = iconU;
            this.iconV = iconV;
            setTooltip(Tooltip.create(name));
        }

        @Override
        protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partial) {
            AeUi.button(graphics, getX(), getY(), width, height, active && isHovered());
            // 图标对着「灰面」居中：盒中心比面中心低 1.5px，往上抬 2px（规范 07 的灰面中心真值）
            AeUi.icon(graphics, getX() + 4, getY() + 2, iconU, iconV);
        }
    }

    /**
     * 数量框：MC 的 EditBox 文字是左对齐的，而这个位置在设计稿里是一个居中的读数。
     * 只重写渲染（值居中 + 焦点光标），输入/过滤逻辑全部沿用父类。
     */
    private final class CenteredEditBox extends EditBox {
        private CenteredEditBox(int x, int y, int width, int height, Component message) {
            super(font, x, y, width, height, message);
        }

        @Override
        public void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partial) {
            String text = getValue();
            int color = isFocused() ? 0xFFFFFFFF : TEXT_COLOR;
            int textX = getX() + (width - font.width(text)) / 2;
            int textY = getY() + (height - 8) / 2 - 1;
            graphics.drawString(font, text, textX, textY, color, false);
            if (isFocused() && (net.minecraft.Util.getMillis() / 300L) % 2L == 0L) {
                graphics.fill(textX + font.width(text), textY - 1, textX + font.width(text) + 1,
                        textY + 9, TEXT_COLOR);
            }
        }
    }

    private enum IconRole { COST_A, COST_B, OUTPUT }

    private record Product(ItemStack output, List<TradeView> quotes) { }

    private record HoverInfo(
            ItemStack stack, long stock, int perTrade, IconRole role, TradeView quote) { }

    private record IconHit(
            int x, int y, ItemStack stack, long stock, int perTrade,
            IconRole role, TradeView quote) { }
}
