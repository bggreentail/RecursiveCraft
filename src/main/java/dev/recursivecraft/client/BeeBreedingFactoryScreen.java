package dev.recursivecraft.client;

import dev.recursivecraft.content.BeeBreedingFactoryBlockEntity;
import dev.recursivecraft.content.BeeBreedingFactoryMenu;
import dev.recursivecraft.network.BeeFactoryPayloads;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import javax.annotation.Nullable;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.animal.Bee;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.fluids.FluidStack;

public final class BeeBreedingFactoryScreen
        extends FittedMachineScreen<BeeBreedingFactoryMenu> {
    private static final int PANEL_W = BeeBreedingFactoryMenu.PANEL_WIDTH;
    private static final int PANEL_H = BeeBreedingFactoryMenu.PANEL_HEIGHT;
    private static final int PAD = 14;
    private static final int WELL_W = BeeBreedingFactoryMenu.WELL_WIDTH;
    private static final int WELL_H = BeeBreedingFactoryMenu.WELL_HEIGHT;
    private static final int PITCH = BeeBreedingFactoryMenu.SLOT_PITCH;
    private static final int WELL_COLS = BeeBreedingFactoryMenu.WELL_COLS;
    private static final int WELL_ROWS = BeeBreedingFactoryMenu.WELL_ROWS;
    private static final int OUT_COLS = BeeBreedingFactoryMenu.OUTPUT_COLS;
    private static final int OUT_ROWS = BeeBreedingFactoryMenu.OUTPUT_ROWS;
    private static final int OUT_SLOTS = BeeBreedingFactoryMenu.OUTPUT_SLOTS;
    private static final int COL_A = BeeBreedingFactoryMenu.COL_A;
    private static final int TITLE_H = BeeBreedingFactoryMenu.TITLE_HEIGHT;
    private static final int UP_X = BeeBreedingFactoryMenu.UPGRADE_X;
    private static final int CARD_X = BeeBreedingFactoryMenu.CARD_X;
    private static final int CARD_Y = BeeBreedingFactoryMenu.CARD_Y;
    private static final int CARD_W = BeeBreedingFactoryMenu.CARD_WIDTH;
    private static final int CARD_H = BeeBreedingFactoryMenu.CARD_HEIGHT;
    /** 基因列表：**1 列 × 6 行**（三列等宽后每列只有 236，两列排名字会被截得太短）。 */
    private static final int GENE_COLS = 1;
    private static final int GENE_ROWS = 6;
    private static final int GENE_ROW_H = 22;
    private static final int GENE_LIST_X = CARD_X + 12;
    private static final int GENE_LIST_Y = CARD_Y + 70;
    private static final int GENE_LIST_W = CARD_W - 26;
    private static final int GENE_COL_W = (GENE_LIST_W - 8) / GENE_COLS;
    /**
     * 行右端给「收藏标记」留的列宽。
     *
     * <p>收藏与否都留这一列（只是没收藏时不画）—— 不留的话纯度读数会随收藏状态左右跳，
     * 一列样本看起来就歪了。
     */
    private static final int GENE_MARK_W = 10;
    /** 虚拟数据（溢出）悬停明细最多列几条（再多就用「…还有 N 种」收尾）。 */
    private static final int OVERFLOW_TOOLTIP_LINES = 6;
    private static final int GENE_VISIBLE = GENE_COLS * GENE_ROWS;
    /** 搜索框：与设计稿同矩形。 */
    private static final int FIELD_X = CARD_X + 12;
    private static final int FIELD_Y = CARD_Y + 32;
    private static final int FIELD_W = CARD_W - 24;
    private static final int FIELD_H = 16;

    private final BeeBreedingFactoryBlockEntity machine;

    private final Set<String> geneSelection = new LinkedHashSet<>();
    /**
     * 夹具用：输入口这一帧看到几个「装了蜂的笼子」。
     *
     * <p>输入槽现在是**真槽位**，图标由原版槽位层画，界面这里只统计一下「有几格是蜂笼」，
     * 给烟测夹具一个可断言的读数。
     */
    public static volatile int inputBeeIconCount;
    private int geneScroll;
    private EditBox search;

    public BeeBreedingFactoryScreen(BeeBreedingFactoryMenu menu, Inventory inventory,
                                    Component title) {
        super(menu, inventory, title);
        this.machine = menu.machine();
        imageWidth = PANEL_W;
        imageHeight = BeeBreedingFactoryMenu.IMAGE_HEIGHT;
        titleLabelX = 0;
        titleLabelY = 0;
    }

    @Override
    protected void init() {
        super.init();
        String query = search == null ? "" : search.getValue();
        // ★ 搜索框照抄区块采矿机那份 FilterSearchBox：原版 EditBox 只要 setBordered(false)，
        //   文字就画在控件顶边（原版源码 `k = bordered ? getY() + (height-8)/2 : getY()`），
        //   提示字会顶在框上沿压住亮线 —— 这一段自己画就没这问题（规范 08 §2.A-1）。
        search = new FilterSearchBox(leftPos + FIELD_X, topPos + FIELD_Y, FIELD_W, FIELD_H,
                Component.translatable("gui.recursivecraft.bee_factory.search"));
        search.setMaxLength(32);
        search.setValue(query);
        search.setResponder(ignored -> geneScroll = 0);
        addRenderableWidget(search);
    }

    @Override
    protected void renderOverlay(GuiGraphics graphics, int mx, int my, float partialTick) {
        int x = (int)local(mx), y = (int)local(my);
        GuiLayering.beginTooltip(graphics);
        if (beeCellAt(x, y) < 0) renderTooltip(graphics, mx, my);
        renderDrawnTooltips(graphics, x, y, mx, my);
        GuiLayering.endTooltip(graphics);
    }

    public int panelScreenLeft() { return getGuiLeft(); }
    public int panelScreenTop() { return getGuiTop(); }
    public int panelScreenWidth() { return getXSize(); }
    public int beeCellAtScreen(double x, double y) { return beeCellAt(local(x), local(y)); }
    public int[] cellScreenRect(int block, int cell) {
        int[] rect = cellRect(block, cell);
        var area = screenArea(rect[0], rect[1], rect[2], rect[3]);
        return new int[]{area.getX(), area.getY(), area.getWidth(), area.getHeight()};
    }

    /**
     * 自绘部分的悬停提示。
     *
     * <p>产出槽现在是真槽位，{@code renderTooltip} 自己会认；剩下还手画的只有**离心出液口**
     * 与**基因样本列表**，这里按同一套坐标补上（液体走「名字 + 桶数」）。
     */
    private void renderDrawnTooltips(GuiGraphics graphics, int mouseX, int mouseY, int sx, int sy) {

        int beeCell = beeCellAt(mouseX, mouseY);
        if (beeCell >= 0) {
            ItemStack cage = menu.slots.get(
                    BeeBreedingFactoryBlockEntity.BEE_START + beeCell).getItem();
            if (!cage.isEmpty()) {
                List<Component> lines = new ArrayList<>(getTooltipFromContainerItem(cage));
                // 蜂种名（和 JEI 里那只蜂的标题同源）：一堆蜂笼长得一样，先把「这是哪只蜂」说清楚
                lines.add(Component.translatable("gui.recursivecraft.bee_factory.bee_species",
                        beeSpeciesName(cage)));
                int total = machine.clientBeeTime(beeCell);
                if (total > 0) {
                    int progress = Math.min(total, machine.clientBeeProgress(beeCell));
                    lines.add(Component.translatable(
                            "gui.recursivecraft.bee_factory.bee_progress",
                            seconds(progress), seconds(total)));
                    lines.add(Component.translatable(
                            "gui.recursivecraft.bee_factory.bee_remaining",
                            seconds(total - progress)));
                } else {
                    lines.add(Component.translatable(
                            "gui.recursivecraft.bee_factory.bee_idle"));
                }
                // 这只蜂的「采蜜条件」—— 和机器真正用的判定、以及 JEI「蜜蜂采蜜」页同源
                // （PB 蜂种数据的 flowerTag / flowerItem / flowerBlock），原样打出来给玩家核验
                String flower = flowerRequirement(cage);
                lines.add(flower == null
                        ? Component.translatable("gui.recursivecraft.bee_factory.bee_flower_any")
                        : Component.translatable(
                                "gui.recursivecraft.bee_factory.bee_flower", flower));
                if (beeCell == machine.clientSelectedBeeSlot()) {
                    lines.add(Component.translatable(
                            "gui.recursivecraft.bee_factory.bee_target"));
                }
                // 小食（= JEI 里那只蜂的「繁殖需求」）：图标 + 中文名一起画在提示里
                List<ItemStack> feed = feedItems(cage);
                java.util.Optional<net.minecraft.world.inventory.tooltip.TooltipComponent> image =
                        java.util.Optional.empty();
                if (!feed.isEmpty()) {

                    String recipeKey = jeiHotkey("key.jei.showRecipe");
                    String usesKey = jeiHotkey("key.jei.showUses");
                    lines.add(recipeKey != null && usesKey != null
                            ? Component.translatable(
                                    "gui.recursivecraft.bee_factory.bee_feed", recipeKey, usesKey)
                            : Component.translatable(
                                    "gui.recursivecraft.bee_factory.bee_feed_plain"));
                    image = java.util.Optional.of(
                            new dev.recursivecraft.content.BeeFeedTooltip(feed));
                }
                GuiLayering.tooltip(graphics, font, lines, image, sx, sy);
                return;
            }
        }
        int fluidCell = centrifugeFluidCellAt(mouseX, mouseY);
        if (fluidCell >= 0) {
            int[] fluidMap = fluidCellMap();
            List<FluidStack> fluids = machine.clientFluids();
            if (fluidMap[fluidCell] >= 0) {
                int amount = fluidMap[OUT_SLOTS + fluidCell];
                graphics.renderTooltip(font, Component.translatable(
                                "gui.recursivecraft.bee_factory.fluid_tooltip",
                                fluids.get(fluidMap[fluidCell]).getHoverName(),
                                trim(amount / 1000.0), amount),
                        sx, sy);
                return;
            }
        }
        // 虚拟数据标记存储：悬停产出口就把里面有什么打出来（真槽位 2600 格之外溢出的那份，
        // 自动回传会把它一起送进 AE，真槽位腾空后自动回填）
        for (int index : new int[]{
                BeeBreedingFactoryMenu.BLOCK_BEE_OUT, BeeBreedingFactoryMenu.BLOCK_CENT_OUT}) {
            List<ItemStack> overflow = overflowOf(index);
            if (overflow.isEmpty()) continue;
            int[] rect = wellRect(index);
            if (!hover(mouseX, mouseY, rect[0], rect[1], rect[2], rect[3])) continue;
            List<Component> lines = new ArrayList<>();
            lines.add(Component.translatable("gui.recursivecraft.bee_factory.overflow.title",
                    Long.toString(BeeBreedingFactoryBlockEntity.overflowCount(overflow))));
            int shown = 0;
            for (ItemStack stack : overflow) {
                if (shown++ >= OVERFLOW_TOOLTIP_LINES) break;
                lines.add(Component.literal(stack.getCount() + " × ").append(stack.getHoverName()));
            }
            if (overflow.size() > OVERFLOW_TOOLTIP_LINES) {
                lines.add(Component.translatable("gui.recursivecraft.bee_factory.overflow.more",
                        overflow.size() - OVERFLOW_TOOLTIP_LINES));
            }
            lines.add(Component.translatable("gui.recursivecraft.bee_factory.overflow.note"));
            GuiLayering.tooltip(graphics, font, lines, sx, sy);
            return;
        }
        List<ItemStack> visible = filteredGenes();
        for (int row = 0; row < GENE_ROWS; row++) {
            for (int col = 0; col < GENE_COLS; col++) {
                int listIndex = (geneScroll + row) * GENE_COLS + col;
                if (listIndex >= visible.size()) continue;
                int rowX = leftPos + GENE_LIST_X + col * (GENE_COL_W + 8);
                int rowY = topPos + GENE_LIST_Y + row * GENE_ROW_H;
                if (!hover(mouseX, mouseY, rowX, rowY, GENE_COL_W, GENE_ROW_H - 1)) continue;
                ItemStack sample = visible.get(listIndex);
                List<Component> lines = new ArrayList<>(getTooltipFromContainerItem(sample));
                lines.add(Component.translatable(isFavorite(sample)
                        ? "gui.recursivecraft.bee_factory.gene.favorite_on"
                        : "gui.recursivecraft.bee_factory.gene.favorite_hint"));
                GuiLayering.tooltip(graphics, font, lines, sx, sy);
                return;
            }
        }
    }

    /** 鼠标压在第几个蜜蜂格上；没命中返回 -1。（JEI 的 R/U 查配方也走这一份命中测试） */
    public int beeCellAt(double mouseX, double mouseY) {
        for (int cell = 0; cell < BeeBreedingFactoryBlockEntity.BEE_SLOTS; cell++) {
            int[] rect = cellRect(BeeBreedingFactoryMenu.BLOCK_BEE_IN, cell);
            if (hover(mouseX, mouseY, rect[0], rect[1], rect[2], rect[3])) return cell;
        }
        return -1;
    }

    /** 毫刻 → 秒（进度内部按千分之一刻累加）。 */
    private static String seconds(int milliTicks) {
        return String.format(java.util.Locale.ROOT, "%.1f", milliTicks / 1000.0 / 20.0);
    }

    @Nullable
    private static String flowerRequirement(ItemStack cage) {
        String beeType = cy.jdkdigital.productivebees.common.item.BeeCage.getBeeType(cage);
        if (beeType == null || beeType.isEmpty()) return null;
        ResourceLocation id = ResourceLocation.tryParse(beeType);
        if (id == null) return null;
        CompoundTag data =
                cy.jdkdigital.productivebees.setup.BeeReloadListener.INSTANCE.getData(id);
        if (data == null) return null;
        for (String key : FLOWER_KEYS) {
            String value = data.getString(key);
            if (!value.isEmpty()) return key + " = " + value;
        }
        return null;
    }

    /** PB 蜂种数据里的花条件字段，按 JEI「蜜蜂采蜜」页的支路顺序排。 */
    private static final String[] FLOWER_KEYS = {
            "flowerTag", "flowerItem", "flowerBlock", "flowerFluid", "flowerType"};

    /** 「任意花」这种默认小食，提示里最多列几种花当图标。 */
    private static final int FEED_ICON_LIMIT = 4;

    /**
     * 这只蜂的**本地化名字**：和 JEI 里那只蜂的标题同源 ——
     * PB 的蜂种名就在 {@code entity.<命名空间>.<蜂种>_bee} 这条 lang 上（发光蜜蜂 / 女王蜜蜂 / 铜蜜蜂……）。
     * 汉化包翻了什么就显示什么；查不到就退回蜂种 id。
     */
    private static String beeSpeciesName(ItemStack cage) {
        String beeType = cy.jdkdigital.productivebees.common.item.BeeCage.getBeeType(cage);
        if (beeType == null || beeType.isEmpty()) return "";
        int colon = beeType.indexOf(':');
        String namespace = colon < 0 ? "productivebees" : beeType.substring(0, colon);
        String path = colon < 0 ? beeType : beeType.substring(colon + 1);
        String key = "entity." + namespace + "." + path + "_bee";
        String localized = Component.translatable(key).getString();
        return localized.equals(key) ? beeType : localized;
    }

    @Nullable
    private static String jeiHotkey(String mappingName) {
        net.minecraft.client.Minecraft minecraft = net.minecraft.client.Minecraft.getInstance();
        if (minecraft.options == null) return null;
        for (net.minecraft.client.KeyMapping mapping : minecraft.options.keyMappings) {
            if (!mappingName.equals(mapping.getName())) continue;
            if (mapping.isUnbound()) return null;
            String key = mapping.getTranslatedKeyMessage().getString();
            return key.isBlank() ? null : key;
        }
        return null;
    }

    private static List<ItemStack> feedItems(ItemStack cage) {
        String beeType = cy.jdkdigital.productivebees.common.item.BeeCage.getBeeType(cage);
        if (beeType == null || beeType.isEmpty()) return List.of();
        ResourceLocation id = ResourceLocation.tryParse(beeType);
        if (id == null) return List.of();
        CompoundTag data =
                cy.jdkdigital.productivebees.setup.BeeReloadListener.INSTANCE.getData(id);
        List<ItemStack> found = new ArrayList<>();
        if (data != null) {
            // ① flowerTag：物品 tag（一个 tag 可能有很多种，列前几种）
            String tagId = data.getString("flowerTag");
            if (!tagId.isEmpty()) {
                net.minecraft.resources.ResourceLocation parsed =
                        ResourceLocation.tryParse(tagId);
                if (parsed != null) {
                    net.minecraft.tags.TagKey<net.minecraft.world.item.Item> tag =
                            net.minecraft.tags.TagKey.create(
                                    net.minecraft.core.registries.Registries.ITEM, parsed);
                    for (var item : BuiltInRegistries.ITEM) {
                        ItemStack stack = new ItemStack(item);
                        if (!stack.is(tag)) continue;
                        found.add(stack);
                        if (found.size() >= FEED_ICON_LIMIT) break;
                    }
                }
            }
            // ② flowerItem：指名的那一种物品
            if (found.isEmpty()) {
                String itemId = data.getString("flowerItem");
                if (!itemId.isEmpty()) {
                    ResourceLocation key = ResourceLocation.tryParse(itemId);
                    var item = key == null ? net.minecraft.world.item.Items.AIR
                            : BuiltInRegistries.ITEM.get(key);
                    if (item != net.minecraft.world.item.Items.AIR) found.add(new ItemStack(item));
                }
            }
            // ③ flowerBlock：方块的物品形态（机器也是这么认的）
            if (found.isEmpty()) {
                String blockId = data.getString("flowerBlock");
                if (!blockId.isEmpty()) {
                    ResourceLocation key = ResourceLocation.tryParse(blockId);
                    var block = key == null ? net.minecraft.world.level.block.Blocks.AIR
                            : BuiltInRegistries.BLOCK.get(key);
                    if (block != net.minecraft.world.level.block.Blocks.AIR) {
                        found.add(new ItemStack(block));
                    }
                }
            }
        }
        if (!found.isEmpty()) return found;
        // 都没写 = 默认「任意花」：取前几种花当图标（和机器默认判定一致）
        for (var item : BuiltInRegistries.ITEM) {
            ItemStack stack = new ItemStack(item);
            if (!stack.is(net.minecraft.tags.ItemTags.FLOWERS)) continue;
            found.add(stack);
            if (found.size() >= FEED_ICON_LIMIT) break;
        }
        return found;
    }

    /**
     * 离心产出框里的**液体格映射**：液体占用那些**空着的格**（按格号从小到大），
     * {@code 1000 mB = 1 格}、最后一格按余量填（规范 01 §2.3）。
     *
     * <p>数组布局：[0..38] = 该格的流体下标（-1 = 不是液体格）、
     * [39..77] = 该格的 mB、[78..116] = 该格在「按流体顺序数」里的第几格
     * （取桶时传给服务端的就是这个号，与服务端 {@code takeFluidBucket} 的走法一致）。
     */
    private int[] fluidCellMap() {
        int[] map = new int[OUT_SLOTS * 3];
        java.util.Arrays.fill(map, 0, OUT_SLOTS, -1);
        java.util.Arrays.fill(map, OUT_SLOTS * 2, OUT_SLOTS * 3, -1);
        List<FluidStack> fluids = machine.clientFluids();
        // ★ 液体格从**最后一条物品之后**开始排，不再"见空就填"——

        int first = 0;
        for (int cell = OUT_SLOTS - 1; cell >= 0; cell--) {
            if (!menu.slots.get(BeeBreedingFactoryBlockEntity.CENT_OUTPUT_START + cell)
                    .getItem().isEmpty()) {
                first = cell + 1;
                break;
            }
        }
        int fluidIndex = -1;
        int remaining = 0;
        int sequential = 0;
        for (int cell = first; cell < OUT_SLOTS; cell++) {
            // ★ 一堆排完了就**换下一堆**（这里是「先 ++ 再取」）—— 踩过的坑：写成
            //   「remaining 归零就重新读当前那堆」的话，同一堆会被无限复用，整页 39 格
            //   全被画成同一种液体，看着像「每格都产 1 桶」。
            while (remaining <= 0) {
                fluidIndex++;
                if (fluidIndex >= fluids.size()) return map;
                remaining = Math.max(0, fluids.get(fluidIndex).getAmount());
            }
            if (!menu.slots.get(BeeBreedingFactoryBlockEntity.CENT_OUTPUT_START + cell)
                    .getItem().isEmpty()) {
                continue;
            }
            int amount = Math.min(1000, remaining);
            map[cell] = fluidIndex;
            map[OUT_SLOTS + cell] = amount;
            map[OUT_SLOTS * 2 + cell] = sequential++;
            remaining -= amount;
        }
        return map;
    }

    /** 鼠标压在哪个液体格上；没命中返回 -1。 */
    private int centrifugeFluidCellAt(double mouseX, double mouseY) {
        int[] map = fluidCellMap();
        for (int cell = 0; cell < OUT_SLOTS; cell++) {
            if (map[cell] < 0) continue;
            int[] rect = cellRect(BeeBreedingFactoryMenu.BLOCK_CENT_OUT, cell);
            if (hover(mouseX, mouseY, rect[0], rect[1], rect[2], rect[3])) return cell;
        }
        return -1;
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBg(graphics, partialTick, mouseX, mouseY);
    }

    /**
     * 标题与「物品栏」标签都由 {@link #renderBg} 自己画（面板位置、字号都跟设计稿走），
     * 所以这里把 {@code AbstractContainerScreen} 那套默认标签整个关掉 —— 不然同一句话会画两遍
     * （实测：屏幕顶边冒出一截被切掉的机器名，面板里还多一行「物品栏」）。
     */
    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        int x = leftPos;
        int y = topPos;
        AeUi.panel(graphics, x, y, PANEL_W, PANEL_H);
        renderTitleBar(graphics, x, y, mouseX, mouseY);
        renderWell(graphics, 0, mouseX, mouseY);
        renderWell(graphics, 1, mouseX, mouseY);
        renderWell(graphics, 2, mouseX, mouseY);
        renderWell(graphics, 3, mouseX, mouseY);
        renderWell(graphics, 4, mouseX, mouseY);
        renderArrows(graphics, x, y);
        renderUpgradeZone(graphics, x, y, BeeBreedingFactoryMenu.UPGRADE_X,
                BeeBreedingFactoryMenu.UPGRADE_Y,
                "gui.recursivecraft.bee_factory.upgrade.native");
        renderUpgradeZone(graphics, x, y, BeeBreedingFactoryMenu.CENT_UPGRADE_X,
                BeeBreedingFactoryMenu.CENT_UPGRADE_Y,
                "gui.recursivecraft.bee_factory.upgrade.centrifuge");
        renderColumnDivider(graphics, x, y);
        renderGeneCard(graphics, x, y, mouseX, mouseY);
        renderPlayerInventory(graphics, x, y);
        renderSearchProfile(graphics, x, y);
    }

    // ================================================================= 标题栏
    private void renderTitleBar(GuiGraphics graphics, int x, int y, int mouseX, int mouseY) {
        graphics.renderItem(cageIcon(), x + PAD, y + 11);
        graphics.drawString(font, Component.translatable("block.recursivecraft.bee_breeding_factory"),
                x + PAD + 22, y + 13, AeUi.TEXT, false);
        boolean bound = machine.clientBound();
        graphics.fill(x + PAD + 96, y + 13, x + PAD + 103, y + 20, AeUi.EDGE);
        graphics.fill(x + PAD + 97, y + 14, x + PAD + 102, y + 19,
                bound ? AeUi.GREEN : AeUi.RED);
        graphics.drawString(font, statusText(), x + PAD + 108, y + 12, AeUi.MUTED, false);
        Component label = Component.translatable("gui.recursivecraft.bee_factory.machine");
        graphics.drawString(font, label, x + PANEL_W - PAD - 30 - font.width(label), y + 14,
                AeUi.TEXT, false);
        drawToggle(graphics, x + PANEL_W - PAD - 22, y + 11,
                machine.clientRunning(), hover(mouseX, mouseY, x + PANEL_W - PAD - 22, y + 11, 22, 12));
    }

    private Component statusText() {
        if (!machine.clientBound()) {
            return Component.translatable("gui.recursivecraft.bee_factory.status.unbound");
        }
        return switch (machine.clientStatus()) {
            case OUT_OF_SPACE ->
                    Component.translatable("gui.recursivecraft.bee_factory.status.full");
            case RUNNING -> Component.translatable("gui.recursivecraft.bee_factory.status.working");
            case PAUSED -> Component.translatable("gui.recursivecraft.bee_factory.status.paused");
            case RESTING -> Component.translatable("gui.recursivecraft.bee_factory.status.resting");
            default -> Component.translatable("gui.recursivecraft.bee_factory.status.idle");
        };
    }

    // ============================================================== 五口真槽位框
    /**
     * 一口槽（输入或产出）的**框 + 槽面**。
     *
     * <p>框严格贴内容：输入口 4 格 → {@code 4×18+2 = 74 × 20}；产出口 39 格 →
     * {@code 13×18+2 = 236 × 56}。槽面用 {@link AeUi#slotFrame} 画在 18px 节距的格盒上，
     * 物品图标由原版 {@code AbstractContainerScreen} 稍后自己画（不要在这里画物品）。
     */
    private void renderWell(GuiGraphics graphics, int index, int mouseX, int mouseY) {
        int x = leftPos + BeeBreedingFactoryMenu.blockX(index);
        int titleY = topPos + BeeBreedingFactoryMenu.blockY(index);
        int wellY = titleY + TITLE_H;
        int frameW = BeeBreedingFactoryMenu.blockFrameWidth(index);
        Component title = Component.translatable(wellTitleKey(index));
        graphics.drawString(font, title, x, titleY, AeUi.TEXT, false);
        // 提示字紧跟在标题后面（原来画在 x+4，标题一长两段就叠在一起了）
        int hintX = x + font.width(title) + 6;

        Component hint = Component.translatable(wellHintKey(index), wellCount(index));

        List<ItemStack> overflow = overflowOf(index);
        long spilled = BeeBreedingFactoryBlockEntity.overflowCount(overflow);
        if (spilled > 0) {
            hint = hint.copy().append(Component.translatable(
                    "gui.recursivecraft.bee_factory.hint.overflow",
                    Long.toString(spilled), overflow.size()));
        }
        int[] ids = wellSwitchIds(index);
        if (ids.length == 0) {
            graphics.drawString(font, hint, x + WELL_W - 5 - font.width(hint), titleY + 1,
                    AeUi.FAINT, false);
        } else {
            // 标题行从右往左排：一颗开关一份「标签 + 轨道」，最后剩下左边那截给提示
            // （一口槽可以有两颗开关 —— 蜂箱口是「提取基因 + 蜂箱」，离心口是「自动补充蜜脾 + 离心」）
            int cursor = x + WELL_W;
            for (int slot = ids.length - 1; slot >= 0; slot--) {
                int id = ids[slot];
                int toggleX = cursor - 22;
                Component label = Component.translatable(switchLabelKey(id));
                drawToggle(graphics, toggleX, titleY - 2, machine.clientSwitch(id),
                        hover(mouseX, mouseY, toggleX, titleY - 2, 22, 12));
                int labelX = toggleX - 5 - font.width(label);
                graphics.drawString(font, label, labelX, titleY, AeUi.TEXT, false);
                cursor = labelX - 8;
            }
            // 一口槽上挂两颗开关时（蜂箱 / 离心），左边剩给提示的宽度可能不够 —— 截断不溢出
            int room = cursor - hintX - 4;
            graphics.drawString(font, fit(hint.getString(), room), hintX, titleY + 1,
                    AeUi.FAINT, false);
        }

        int first = slotStart(index);
        int cells = menuCells(index);
        if (index == BeeBreedingFactoryMenu.BLOCK_FOOD || index == BeeBreedingFactoryMenu.BLOCK_CENT_IN) {
            var origin = menu.getSlot(first);
            MachineSlots.grid(graphics,leftPos+origin.x,topPos+origin.y,OUT_COLS,cells/OUT_COLS);
        } else {
            AeUi.wellFrame(graphics, x, wellY, frameW, BeeBreedingFactoryMenu.blockFrameHeight(index));
            for (int cell = 0; cell < cells; cell++)
                AeUi.slotFrame(graphics, x + 1 + (cell % OUT_COLS) * PITCH,
                        wellY + 1 + (cell / OUT_COLS) * PITCH, AeUi.PANEL);
        }
        if (index == BeeBreedingFactoryMenu.BLOCK_BEE_IN) {
            // 输入槽图标由原版画；这里只数一下「有几格是蜂笼」，给烟测夹具一个读数
            for (int cell = 0; cell < cells; cell++) {
                ItemStack stack = menu.slots.get(first + cell).getItem();
                if (stack.getItem() instanceof cy.jdkdigital.productivebees.common.item.BeeCage) {
                    inputBeeIconCount++;
                }
            }
            for (int cell = 0; cell < cells; cell++) {
                // 每只蜂**自己**的进度条：贴在它那一格槽面的下沿（13 列网格里逐格一条）
                int column = cell % OUT_COLS;
                int row = cell / OUT_COLS;
                renderBeeProgress(graphics, cell, x + 2 + column * PITCH,
                        wellY + 2 + row * PITCH + 14);
            }
            // 被中键选成「基因注入目标」的那只蜂：给它描一圈高亮（替代原来的注入目标框）
            int selected = machine.clientSelectedBeeSlot();
            if (selected >= 0 && selected < cells) {
                outline(graphics, x + 1 + (selected % OUT_COLS) * PITCH,
                        wellY + 1 + (selected / OUT_COLS) * PITCH, PITCH, PITCH, AeUi.ACCENT);
            }
        }
        if (index == BeeBreedingFactoryMenu.BLOCK_CENT_OUT) {

            // 1000 mB 一格，所以物品在真槽位里、液体填在剩下的空格上，同一口框里一起看。
            int[] fluidMap = fluidCellMap();
            List<FluidStack> fluids = machine.clientFluids();
            for (int cell = 0; cell < OUT_SLOTS; cell++) {
                if (fluidMap[cell] < 0) continue;
                drawFluidCell(graphics, fluids.get(fluidMap[cell]), fluidMap[OUT_SLOTS + cell],
                        x + 2 + (cell % OUT_COLS) * PITCH,
                        wellY + 2 + (cell / OUT_COLS) * PITCH);
            }
            renderProgressLine(graphics, x, wellY,
                    machine.clientCentrifugeProgress(), machine.clientCentrifugeTime());
        }
        if (!BeeBreedingFactoryMenu.isInputBlock(index)) {
            // 产出是**滑动窗口**：画面一屏 3 行，底层 13 × 200，滚轮按整行翻（规范 01 §2.5）。
            AeUi.wellScrollbar(graphics, x, wellY, frameW,
                    BeeBreedingFactoryMenu.blockFrameHeight(index),
                    BeeBreedingFactoryMenu.OUTPUT_ROWS, menu.scrollRow(outputWindowOf(index)),
                    BeeBreedingFactoryMenu.OUTPUT_TOTAL_ROWS);
        }
    }

    /** 第 index 口产出对应哪口窗口（0 = 蜜蜂产出 / 1 = 离心产出）。 */
    static int outputWindowOf(int index) {
        return index == BeeBreedingFactoryMenu.BLOCK_BEE_OUT ? 0 : 1;
    }

    /** 第 index 口产出的**虚拟数据标记存储**；输入口没有，返回空表。 */
    private List<ItemStack> overflowOf(int index) {
        return switch (index) {
            case BeeBreedingFactoryMenu.BLOCK_BEE_OUT -> machine.clientBeeOutputOverflow();
            case BeeBreedingFactoryMenu.BLOCK_CENT_OUT -> machine.clientCentrifugeOutputOverflow();
            default -> List.of();
        };
    }

    /** 第 index 口槽在菜单里挂了几格（输入口各有自己的行数，产出是可见的这一屏）。 */
    private static int menuCells(int index) {
        return BeeBreedingFactoryMenu.blockSlots(index);
    }

    private static String wellTitleKey(int index) {
        return switch (index) {
            case 0 -> "gui.recursivecraft.bee_factory.well.bees";
            case 1 -> "gui.recursivecraft.bee_factory.well.food";
            case 2 -> "gui.recursivecraft.bee_factory.well.bee_output";
            case 3 -> "gui.recursivecraft.bee_factory.well.centrifuge_in";
            default -> "gui.recursivecraft.bee_factory.well.centrifuge_out";
        };
    }

    private static String wellHintKey(int index) {
        return switch (index) {
            case 0 -> "gui.recursivecraft.bee_factory.hint.bees";
            case 1 -> "gui.recursivecraft.bee_factory.hint.food";
            case 2 -> "gui.recursivecraft.bee_factory.hint.bee_output";
            case 3 -> "gui.recursivecraft.bee_factory.hint.centrifuge_in";
            default -> "gui.recursivecraft.bee_factory.hint.centrifuge_out";
        };
    }

    /** 一口槽上有哪几颗开关（从右往左排）。 */
    static int[] wellSwitchIds(int index) {
        return switch (index) {
            case 0 -> new int[]{
                    BeeBreedingFactoryBlockEntity.SW_EXTRACT,
                    BeeBreedingFactoryBlockEntity.SW_HIVE};
            case 2 -> new int[]{BeeBreedingFactoryBlockEntity.SW_BEE_RETURN};
            case 3 -> new int[]{
                    BeeBreedingFactoryBlockEntity.SW_REFILL,
                    BeeBreedingFactoryBlockEntity.SW_CENTRIFUGE};
            case 4 -> new int[]{BeeBreedingFactoryBlockEntity.SW_CENT_RETURN};
            default -> new int[0];
        };
    }

    /** 某颗开关的矩形；没画出来就返回 null（绘制与命中测试共用这一份几何）。 */
    private int[] toggleRect(int wellIndex, int id) {
        int cursor = leftPos + BeeBreedingFactoryMenu.blockX(wellIndex) + WELL_W;
        int titleY = topPos + BeeBreedingFactoryMenu.blockY(wellIndex) - 2;
        int[] ids = wellSwitchIds(wellIndex);
        for (int slot = ids.length - 1; slot >= 0; slot--) {
            int toggleX = cursor - 22;
            if (ids[slot] == id) return new int[]{toggleX, titleY, 22, 12};
            Component label = Component.translatable(switchLabelKey(ids[slot]));
            cursor = toggleX - 5 - font.width(label) - 8;
        }
        return null;
    }

    private static String switchLabelKey(int id) {
        return switch (id) {
            case BeeBreedingFactoryBlockEntity.SW_EXTRACT -> "gui.recursivecraft.bee_factory.extract";
            case BeeBreedingFactoryBlockEntity.SW_BEE_RETURN -> "gui.recursivecraft.bee_factory.return";
            case BeeBreedingFactoryBlockEntity.SW_REFILL -> "gui.recursivecraft.bee_factory.refill";
            case BeeBreedingFactoryBlockEntity.SW_CENT_RETURN -> "gui.recursivecraft.bee_factory.return";
            case BeeBreedingFactoryBlockEntity.SW_HIVE -> "gui.recursivecraft.bee_factory.hive";
            case BeeBreedingFactoryBlockEntity.SW_CENTRIFUGE -> "gui.recursivecraft.bee_factory.centrifuge";
            default -> "gui.recursivecraft.bee_factory.purify";
        };
    }

    /** 这一口槽的计数：输入口数「装了几个格」，产出口数「39 格里占了几格」（液体口再加几格）。 */
    private int wellCount(int index) {
        return switch (index) {
            case BeeBreedingFactoryMenu.BLOCK_BEE_IN ->
                    filled(BeeBreedingFactoryBlockEntity.BEE_START,
                            BeeBreedingFactoryBlockEntity.BEE_SLOTS);
            case BeeBreedingFactoryMenu.BLOCK_FOOD ->
                    total(BeeBreedingFactoryBlockEntity.FOOD_START,
                            BeeBreedingFactoryBlockEntity.FOOD_SLOTS);
            case BeeBreedingFactoryMenu.BLOCK_BEE_OUT ->
                    machine.clientBeeOutputCells();
            case BeeBreedingFactoryMenu.BLOCK_CENT_IN ->
                    filled(BeeBreedingFactoryBlockEntity.CENTRIFUGE_START,
                            BeeBreedingFactoryBlockEntity.CENTRIFUGE_SLOTS);
            default -> machine.clientCentrifugeOutputCells() + fluidCells();
        };
    }

    private int filled(int start, int count) {
        int used = 0;
        for (int i = 0; i < count; i++) {
            if (!menu.slots.get(start + i).getItem().isEmpty()) used++;
        }
        return used;
    }

    private int total(int start, int count) {
        int used = 0;
        for (int i = 0; i < count; i++) {
            used += menu.slots.get(start + i).getItem().getCount();
        }
        return used;
    }

    private int fluidCells() {
        int cells = 0;
        for (FluidStack fluid : machine.clientFluids()) {
            cells += Math.max(fluid.isEmpty() ? 0 : 1, (fluid.getAmount() + 999) / 1000);
        }
        return cells;
    }

    /** 第 column 只蜜蜂的进度条（贴在它自己那格的槽面下沿，宽 16、高 2）。 */
    private void renderBeeProgress(GuiGraphics graphics, int column, int cellX, int barY) {
        int time = machine.clientBeeTime(column);
        if (time <= 0) return;
        int filled = Math.max(0, Math.min(16, 16 * machine.clientBeeProgress(column) / time));
        graphics.fill(cellX, barY, cellX + 16, barY + 2, AeUi.FACE);
        if (filled > 0) {
            graphics.fill(cellX, barY, cellX + filled, barY + 2, AeUi.ACCENT);
        }
    }

    /** 第 index 口槽在菜单里的第一个真槽位下标（绘制与夹具共用）。 */
    private static int slotStart(int index) {
        return switch (index) {
            case BeeBreedingFactoryMenu.BLOCK_BEE_IN -> BeeBreedingFactoryBlockEntity.BEE_START;
            case BeeBreedingFactoryMenu.BLOCK_FOOD -> BeeBreedingFactoryBlockEntity.FOOD_START;
            case BeeBreedingFactoryMenu.BLOCK_CENT_IN ->
                    BeeBreedingFactoryBlockEntity.CENTRIFUGE_START;
            case BeeBreedingFactoryMenu.BLOCK_BEE_OUT ->
                    BeeBreedingFactoryBlockEntity.BEE_OUTPUT_START;
            default -> BeeBreedingFactoryBlockEntity.CENT_OUTPUT_START;
        };
    }

    /**
     * 液体格：{@code 1000 mB = 1 格}，最后一格按余量填，右下角写桶数（规范 01 §2.3）。
     *
     * <p>用**原生流体材质**（AE2 的 {@code FluidBlitter} 就是「still 贴图 + 染色」那条正规路），
     * 不是画桶图标。{@code (cellX, cellY)} 给的是 16×16 槽面的左上角。
     */
    private void drawFluidCell(GuiGraphics graphics, FluidStack fluid, int amount,
                               int cellX, int cellY) {
        AeUi.slotFrame(graphics, cellX - 1, cellY - 1, AeUi.PANEL);
        int level = Math.max(1, Math.min(1000, amount) * 16 / 1000);
        boolean textured = false;
        try {
            // ★ 用原生流体材质（AE2 的 FluidBlitter 就是「still 贴图 + 染色」那条正规路），
            // 不是画桶图标。1.21.1 的流体颜色没有公开 API，自己取色只会取到错的。
            appeng.client.gui.style.FluidBlitter.create(fluid)
                    .dest(cellX, cellY, 16, 16).blit(graphics);
            textured = true;
        } catch (RuntimeException error) {
            textured = false;
        }
        if (textured) {
            // 液位：液面以上盖回槽面色（AE 自己的流体格也是这么切的），再给液面一条高光
            if (level < 16) {
                graphics.fill(cellX, cellY, cellX + 16, cellY + 16 - level, AeUi.SUNK);
            }
            graphics.fill(cellX, cellY + 16 - level, cellX + 16, cellY + 17 - level, 0x66FFFFFF);
        } else {
            graphics.fill(cellX, cellY + 16 - level, cellX + 16, cellY + 16, 0xFF4FA3E3);
        }
        String buckets = trim(Math.min(1000, amount) / 1000.0);
        graphics.drawString(font, buckets, cellX + 15 - font.width(buckets), cellY + 8,
                0xFFFFFFFF, true);
    }

    private static String trim(double buckets) {
        String text = String.format(java.util.Locale.ROOT, "%.1f", buckets);
        while (text.endsWith("0")) text = text.substring(0, text.length() - 1);
        if (text.endsWith(".")) text = text.substring(0, text.length() - 1);
        return text.isEmpty() ? "0" : text;
    }

    /** 槽底那条 2px 进度线（离心）：贴在**框外下沿**，不压槽面、不占格子。 */
    private void renderProgressLine(GuiGraphics graphics, int x, int y, int progress, int time) {
        if (time <= 0) return;
        int width = WELL_W - 4;
        int filled = Math.max(0, Math.min(width, width * progress / Math.max(1, time)));
        int barY = y + WELL_H + 1;
        graphics.fill(x + 2, barY, x + 2 + width, barY + 2, AeUi.FACE);
        if (filled > 0) {
            graphics.fill(x + 2, barY, x + 2 + filled, barY + 2, AeUi.ACCENT);
        }
    }

    // ================================================================= 流向箭头

    private void renderArrows(GuiGraphics graphics, int x, int y) {
        int arrowY = y + BeeBreedingFactoryMenu.blockY(BeeBreedingFactoryMenu.BLOCK_BEE_OUT) - 18;
        for (int upper : new int[]{
                BeeBreedingFactoryMenu.BLOCK_FOOD, BeeBreedingFactoryMenu.BLOCK_CENT_IN}) {
            int centerX = x + BeeBreedingFactoryMenu.blockX(upper)
                    + BeeBreedingFactoryMenu.WELL_WIDTH / 2;
            // AE 原生箭头（states.png 的 ARROW_DOWN），按墨迹中心对齐（技能参考 native-resources.md）
            AeUi.icon(graphics, centerX - 8, arrowY, 16, 48);
        }
    }

    // ================================================================= 升级区
    private void renderUpgradeZone(GuiGraphics graphics, int x, int y, int zoneX, int zoneY,
                                   String labelKey) {
        int top = y + zoneY;
        graphics.drawString(font, Component.translatable("gui.recursivecraft.bee_factory.upgrade"),
                x + zoneX, top, AeUi.MUTED, false);
        // 蜜蜂卡 2（每格最多 5 张、叠卡乘算）+ AE 卡 2（每格 1 张）：
        // 加速卡 —— 蜂箱线「总周期 ÷2 且速度 ×2」、离心线「速度 ×2 且批次 ×2」；增收卡 —— 产出 ×2
        MachineSlots.upgrades(graphics, x + zoneX + 3, top + 15, 1, 2, false);
        graphics.drawString(font, Component.translatable(labelKey),
                x + zoneX, top + 53, AeUi.FAINT, false);
        MachineSlots.upgrades(graphics, x + zoneX + BeeBreedingFactoryMenu.UPGRADE_AE_DX + 3, top + 15, 1, 2, false);
        for (Slot slot : menu.slots) {
            boolean inZone = slot.x == zoneX + 3
                    || slot.x == zoneX + BeeBreedingFactoryMenu.UPGRADE_AE_DX + 3;
            if (inZone && slot.y >= zoneY + 15 && slot.y < zoneY + 15 + 2 * PITCH) {
                MachineSlots.upgradeMark(graphics, slot, x, y);
            }
        }
        graphics.drawString(font, Component.translatable("gui.recursivecraft.bee_factory.upgrade.ae"),
                x + zoneX + BeeBreedingFactoryMenu.UPGRADE_AE_DX, top + 53, AeUi.FAINT, false);
    }

    // Existing menu anchors are three pixels inside the upgrade zone.
    private void slotGroup(GuiGraphics graphics, int x, int y, int cols, int rows) {
        MachineSlots.grid(graphics,x+3,y+3,cols,rows);
    }

    /** 左列（蜜蜂组）与中列（蜜脾组）之间的竖向内凹线（规范 01 的槽组线条：暗 1 + 亮 1）。 */
    private void renderColumnDivider(GuiGraphics graphics, int x, int y) {
        int columnX = x + BeeBreedingFactoryMenu.COL_MID - 5;
        int top = y + BeeBreedingFactoryMenu.BLOCK_Y;
        int bottom = y + BeeBreedingFactoryMenu.blockY(BeeBreedingFactoryMenu.BLOCKS_LEFT - 1)
                + TITLE_H + WELL_H;
        graphics.fill(columnX, top, columnX + 1, bottom, AeUi.DIM);
        graphics.fill(columnX + 1, top, columnX + 2, bottom, AeUi.HILITE);
    }

    // ============================================================== 基因样本卡
    private void renderGeneCard(GuiGraphics graphics, int x, int y, int mouseX, int mouseY) {
        AeUi.card(graphics, x + CARD_X, y + CARD_Y, CARD_W, CARD_H);
        graphics.drawString(font, Component.translatable("gui.recursivecraft.bee_factory.genes"),
                x + CARD_X + 12, y + CARD_Y + 9, AeUi.TEXT, false);
        int toggleX = x + CARD_X + CARD_W - 12 - 22;
        int toggleY = y + CARD_Y + 6;
        drawToggle(graphics, toggleX, toggleY,
                machine.clientSwitch(BeeBreedingFactoryBlockEntity.SW_PURIFY),
                hover(mouseX, mouseY, toggleX, toggleY, 22, 12));
        Component purify = Component.translatable("gui.recursivecraft.bee_factory.purify");
        graphics.drawString(font, purify, toggleX - 6 - font.width(purify), y + CARD_Y + 10,
                AeUi.TEXT, false);
        // 刷新按钮（从 AE 网络重新拉基因列表）
        int[] refresh = refreshButtonRect();
        drawButton(graphics, refresh[0], refresh[1], refresh[2], refresh[3],
                Component.translatable("gui.recursivecraft.bee_factory.refresh"), mouseX, mouseY);
        graphics.fill(x + CARD_X + 12, y + CARD_Y + 27, x + CARD_X + CARD_W - 12, y + CARD_Y + 28,
                AeUi.CARD_LIGHT);

        Component hint = Component.translatable("gui.recursivecraft.bee_factory.list_hint");
        graphics.drawString(font, hint, x + CARD_X + 12, y + CARD_Y + 54, AeUi.FAINT, false);
        Component selected = Component.translatable("gui.recursivecraft.bee_factory.selected",
                geneSelection.size());
        graphics.drawString(font, selected, x + CARD_X + CARD_W - 12 - font.width(selected),
                y + CARD_Y + 54, AeUi.MUTED, false);

        List<ItemStack> visible = filteredGenes();
        int totalRows = (visible.size() + GENE_COLS - 1) / GENE_COLS;
        geneScroll = Math.max(0, Math.min(geneScroll, Math.max(0, totalRows - GENE_ROWS)));
        for (int row = 0; row < GENE_ROWS; row++) {
            for (int col = 0; col < GENE_COLS; col++) {
                int listIndex = (geneScroll + row) * GENE_COLS + col;
                int rowX = x + GENE_LIST_X + col * (GENE_COL_W + 8);
                int rowY = y + GENE_LIST_Y + row * GENE_ROW_H;
                if (listIndex >= visible.size()) {
                    graphics.fill(rowX, rowY, rowX + GENE_COL_W, rowY + GENE_ROW_H - 1,
                            AeUi.PANEL);
                    graphics.fill(rowX, rowY, rowX + GENE_COL_W, rowY + 1, AeUi.CARD_LIGHT);
                    continue;
                }
                boolean picked = geneSelection.contains(geneKey(visible.get(listIndex)));
                boolean favorite = isFavorite(visible.get(listIndex));
                graphics.fill(rowX, rowY, rowX + GENE_COL_W, rowY + GENE_ROW_H - 1,
                        picked ? AeUi.SUNK : AeUi.PANEL);
                // 收藏的行把顶线换成高亮色（不占位、不改版式），一眼能认出来
                graphics.fill(rowX, rowY, rowX + GENE_COL_W, rowY + 1,
                        favorite ? AeUi.ACCENT : AeUi.CARD_LIGHT);
                if (picked) {
                    graphics.fill(rowX, rowY, rowX + 1, rowY + GENE_ROW_H - 1, AeUi.ACCENT);
                }
                AeUi.slotFrame(graphics, rowX + 2, rowY + 1, AeUi.PANEL);
                ItemStack sample = visible.get(listIndex);
                graphics.renderItem(sample, rowX + 3, rowY + 2);
                Component name = geneLabel(sample);
                // 右列只剩 304 宽（两列排），长名字要截断；纯度读数贴右沿
                String purity = genePurity(sample);
                // 网络里同一 key 的样本会并成一条：把个数画出来，免得「同一属性的样本有好几份」

                String amount = sample.getCount() > 1 ? "×" + sample.getCount() : "";
                int amountRoom = amount.isEmpty() ? 0 : font.width(amount) + 4;
                int nameRoom = GENE_COL_W - 24 - font.width(purity) - amountRoom - 8 - GENE_MARK_W;
                graphics.drawString(font, fit(name.getString(), nameRoom), rowX + 24, rowY + 7,
                        picked ? AeUi.TEXT : AeUi.MUTED, false);
                if (!amount.isEmpty()) {
                    graphics.drawString(font, amount,
                            rowX + GENE_COL_W - 6 - GENE_MARK_W - font.width(purity) - amountRoom,
                            rowY + 8, AeUi.FAINT, false);
                }
                graphics.drawString(font, purity,
                        rowX + GENE_COL_W - 6 - GENE_MARK_W - font.width(purity),
                        rowY + 8, AeUi.FAINT, false);

                //   就用调色板画一颗 6×5 的菱形 —— 整数行、像素对齐，不会糊。
                if (favorite) {
                    drawFavoriteMark(graphics, rowX + GENE_COL_W - 6 - 6,
                            rowY + (GENE_ROW_H - 1 - 5) / 2);
                }
            }
        }
        if (totalRows > GENE_ROWS) {
            int track = GENE_ROWS * GENE_ROW_H - 2;
            int thumb = Math.max(8, track * GENE_ROWS / Math.max(1, totalRows));
            int thumbY = y + GENE_LIST_Y
                    + (track - thumb) * geneScroll / Math.max(1, totalRows - GENE_ROWS);
            graphics.fill(x + GENE_LIST_X + GENE_LIST_W + 2, y + GENE_LIST_Y,
                    x + GENE_LIST_X + GENE_LIST_W + 4, y + GENE_LIST_Y + track, AeUi.SUNK);
            graphics.fill(x + GENE_LIST_X + GENE_LIST_W + 2, thumbY,
                    x + GENE_LIST_X + GENE_LIST_W + 4, thumbY + thumb, AeUi.ACCENT);
        }

        int bottom = y + BeeBreedingFactoryMenu.geneListBottom();
        drawButton(graphics, x + CARD_X + 12, bottom + 4, 90, 24,
                Component.translatable("gui.recursivecraft.bee_factory.clear"), mouseX, mouseY);
        drawButton(graphics, x + CARD_X + 110, bottom + 4, 74, 24,
                Component.translatable("gui.recursivecraft.bee_factory.select_all"), mouseX, mouseY);
        graphics.fill(x + CARD_X + 12, bottom + 38, x + CARD_X + CARD_W - 12, bottom + 39,
                AeUi.CARD_LIGHT);

        //   选中状态在蜜蜂输入槽那边描一圈高亮，这里只留一行说明。
        int selectedSlot = machine.clientSelectedBeeSlot();
        Component targetName = selectedSlot < 0
                ? Component.translatable("gui.recursivecraft.bee_factory.target.empty")
                : Component.translatable("gui.recursivecraft.bee_factory.target.picked",
                        selectedSlot + 1);
        graphics.drawString(font, targetName, x + CARD_X + 12, bottom + 48, AeUi.MUTED, false);
        drawButton(graphics, x + CARD_X + CARD_W - 12 - 150, bottom + 42, 150, 24,
                Component.translatable("gui.recursivecraft.bee_factory.inject"), mouseX, mouseY);
        graphics.fill(x + CARD_X + 12, bottom + 70, x + CARD_X + CARD_W - 12, bottom + 71,
                AeUi.CARD_LIGHT);
        Component summary = Component.translatable("gui.recursivecraft.bee_factory.summary",
                geneSelection.size());
        graphics.drawString(font, summary, x + CARD_X + 12, bottom + 74, AeUi.MUTED, false);
        graphics.drawString(font, Component.translatable("gui.recursivecraft.bee_factory.note"),
                x + CARD_X + 12, bottom + 88, AeUi.FAINT, false);
    }

    private void renderSearchProfile(GuiGraphics graphics, int x, int y) {
        boolean focused = search != null && search.isFocused();
        graphics.fill(x + FIELD_X, y + FIELD_Y, x + FIELD_X + FIELD_W, y + FIELD_Y + FIELD_H,
                AeUi.HILITE);
        graphics.fill(x + FIELD_X + 1, y + FIELD_Y + 1, x + FIELD_X + FIELD_W - 1,
                y + FIELD_Y + FIELD_H - 1, AeUi.SHADOW);
        graphics.fill(x + FIELD_X + 3, y + FIELD_Y + 3, x + FIELD_X + FIELD_W - 3,
                y + FIELD_Y + FIELD_H - 3, focused ? AeUi.FOCUS : AeUi.FACE);
    }

    private Component geneLabel(ItemStack sample) {
        String attribute = geneAttributeName(sample);
        String value = geneValue(sample);
        return Component.literal(value.isEmpty() ? attribute : attribute + " · " + value);
    }

    private String geneAttributeName(ItemStack sample) {
        String serialized = geneSerialized(sample);
        return Component.translatable("gui.recursivecraft.bee_factory.gene." + serialized)
                .getString();
    }

    private String geneSerialized(ItemStack sample) {
        try {
            var attribute = cy.jdkdigital.productivebees.common.item.Gene.getAttribute(sample);
            return attribute == null ? "unknown" : attribute.getSerializedName();
        } catch (RuntimeException error) {
            return "unknown";
        }
    }

    private String geneValue(ItemStack sample) {
        try {
            String value = cy.jdkdigital.productivebees.common.item.Gene.getValue(sample);
            if (value == null) return "";

            //   属性取值 → productivebees.information.attribute.<属性>.<取值>（很高 / 友好 / 夜行性…）
            //   蜂种取值 → entity.productivebees.<蜂种>_bee（铜蜜蜂…）
            //   本地化不在（别的模组蜂/未来版本）就退回原来的 id 写法。
            String attribute = geneSerialized(sample);
            if (!"type".equals(attribute)) {
                String key = "productivebees.information.attribute." + attribute + "." + value;
                String localized = Component.translatable(key).getString();
                if (!localized.equals(key)) return localized;
            } else {
                int colon = value.indexOf(':');
                String namespace = colon < 0 ? "productivebees" : value.substring(0, colon);
                String path = colon < 0 ? value : value.substring(colon + 1);
                String key = "entity." + namespace + "." + path + "_bee";
                String localized = Component.translatable(key).getString();
                if (!localized.equals(key)) return localized;
            }
            // 取值在数据里是原版 id（productivity_very_high / productivebees:copper）：
            // 去掉命名空间、下划线换空格，读起来至少是人话（真正的本地化在资源蜜蜂那边）。
            int colon = value.indexOf(':');
            if (colon >= 0) value = value.substring(colon + 1);
            return value.replace('_', ' ');
        } catch (RuntimeException error) {
            return "";
        }
    }

    /** 取值的**原始 id**（productivity_very_high / productivebees:copper）：搜索时兜底用。 */
    private String geneRawValue(ItemStack sample) {
        try {
            String value = cy.jdkdigital.productivebees.common.item.Gene.getValue(sample);
            return value == null ? "" : value;
        } catch (RuntimeException error) {
            return "";
        }
    }

    private String genePurity(ItemStack sample) {
        try {
            Integer purity = cy.jdkdigital.productivebees.common.item.Gene.getPurity(sample);
            return purity == null ? "" : purity + "%";
        } catch (RuntimeException error) {
            return "";
        }
    }

    // ============================================================== 玩家物品栏
    @Override protected boolean ordinarySlot(Slot slot) {
        int i = slot.index;
        return i >= BeeBreedingFactoryBlockEntity.PLAYER_START
                || (i >= BeeBreedingFactoryBlockEntity.FOOD_START && i < BeeBreedingFactoryBlockEntity.BEE_OUTPUT_START)
                || (i >= BeeBreedingFactoryBlockEntity.UPGRADE_START && i < BeeBreedingFactoryBlockEntity.GENE_TARGET_START);
    }

    private void renderPlayerInventory(GuiGraphics graphics, int x, int y) {
        // Contents, counts and drag previews belong to AbstractContainerScreen, exactly once.
        MachineSlots.player(graphics, x+BeeBreedingFactoryMenu.INVENTORY_X,
                y+BeeBreedingFactoryMenu.INVENTORY_Y, y+BeeBreedingFactoryMenu.HOTBAR_Y);
        graphics.drawString(font, playerInventoryTitle,
                x + BeeBreedingFactoryMenu.INVENTORY_X,
                y + BeeBreedingFactoryMenu.INVENTORY_Y - 12, AeUi.TEXT, false);
    }

    // ============================================================== 基础绘制
    private void drawToggle(GuiGraphics graphics, int x, int y, boolean on, boolean hovered) {
        AeUi.toggle(graphics, x, y, on, hovered);
    }

    private void drawButton(GuiGraphics graphics, int x, int y, int w, int h, Component label,
                            int mouseX, int mouseY) {
        boolean hovered = hover(mouseX, mouseY, x, y, w, h);
        AeUi.button(graphics, x, y, w, h, hovered);
        graphics.drawString(font, label, x + (w - font.width(label)) / 2, y + (h - 8) / 2 - 2,
                AeUi.buttonText(hovered, true), false);
    }

    private static void outline(GuiGraphics graphics, int x, int y, int w, int h, int color) {
        graphics.fill(x, y, x + w, y + 1, color);
        graphics.fill(x, y + h - 1, x + w, y + h, color);
        graphics.fill(x, y, x + 1, y + h, color);
        graphics.fill(x + w - 1, y, x + w, y + h, color);
    }

    private static boolean hover(int mouseX, int mouseY, int x, int y, int w, int h) {
        return mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
    }

    private static boolean hover(double mouseX, double mouseY, int x, int y, int w, int h) {
        return mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
    }

    /**
     * 把一段文字压进给定像素宽（超了截断加省略号）。
     *
     * <p>右列基因卡改成 304 宽之后，两列排的每格只有 ~135px，「产能 · productivity very high」
     * 这类长名字必然超宽 —— MC 的 {@code drawString} 不会报错、只会压到旁边或顶出格子，
     * 所以统一走这里先量后截（夹具仍然断言「画出来的宽度 ≤ 可用宽」）。
     */
    private String fit(String text, int maxWidth) {
        if (maxWidth <= 0) return "";
        if (font.width(text) <= maxWidth) return text;
        String ellipsis = "…";
        int room = maxWidth - font.width(ellipsis);
        if (room <= 0) return "";
        StringBuilder builder = new StringBuilder();
        for (int index = 0; index < text.length(); index++) {
            String next = builder.toString() + text.charAt(index);
            if (font.width(next) > room) break;
            builder.append(text.charAt(index));
        }
        return builder + ellipsis;
    }

    private static ItemStack cageIcon() {
        var item = BuiltInRegistries.ITEM.get(
                ResourceLocation.fromNamespaceAndPath("productivebees", "bee_cage"));
        if (item == null || item == net.minecraft.world.item.Items.AIR) return ItemStack.EMPTY;
        return new ItemStack(item);
    }

    // ============================================================== 交互
    @Override
    protected boolean clickContent(double mouseX, double mouseY, int button) {
        int x = leftPos;
        int y = topPos;
        // 规范 08：命中搜索框先于其它控件；点面板里别处要先失焦
        if (search != null && hover(mouseX, mouseY, x + FIELD_X, y + FIELD_Y, FIELD_W, FIELD_H)) {
            search.setFocused(true);
            return super.clickContent(mouseX, mouseY, button);
        }
        if (hover(mouseX, mouseY, x, y, PANEL_W, PANEL_H) && search != null) {
            search.setFocused(false);
        }
        if (handleControls(mouseX, mouseY, button)) return true;
        return super.clickContent(mouseX, mouseY, button);
    }

    private boolean handleControls(double mouseX, double mouseY, int button) {
        int x = leftPos;
        int y = topPos;
        // 中键点蜜蜂输入槽 = 指定基因注入目标（设计稿标题行右侧那句「中键 = 注入目标」）
        if (button == 2) {
            for (int cell = 0; cell < BeeBreedingFactoryBlockEntity.BEE_SLOTS; cell++) {
                int[] rect = cellRect(BeeBreedingFactoryMenu.BLOCK_BEE_IN, cell);
                if (!hover(mouseX, mouseY, rect[0], rect[1], rect[2], rect[3])) continue;
                if (!machine.bees().getItem(cell).isEmpty()) {
                    UpgradeClickSound.play();
                    sendAction(BeeFactoryPayloads.ACTION_SET_TARGET, cell);
                    return true;
                }
            }
        }
        // 机器开关
        if (hover(mouseX, mouseY, x + PANEL_W - PAD - 22, y + 11, 22, 12)) {
            sendSwitch(BeeBreedingFactoryBlockEntity.SW_RUNNING);
            return true;
        }
        // 五口槽的开关
        for (int index = 0; index < 5; index++) {
            for (int id : wellSwitchIds(index)) {
                int[] rect = toggleRect(index, id);
                if (rect == null) continue;
                if (hover(mouseX, mouseY, rect[0], rect[1], rect[2], rect[3])) {
                    sendSwitch(id);
                    return true;
                }
            }
        }
        // 基因卡：自动提纯开关
        int purifyX = x + CARD_X + CARD_W - 12 - 22;
        int purifyY = y + CARD_Y + 6;
        int[] refresh = refreshButtonRect();
        if (hover(mouseX, mouseY, refresh[0], refresh[1], refresh[2], refresh[3])) {
            UpgradeClickSound.play();
            sendAction(BeeFactoryPayloads.ACTION_REFRESH_GENES, 0);
            return true;
        }
        if (hover(mouseX, mouseY, purifyX, purifyY, 22, 12)) {
            sendSwitch(BeeBreedingFactoryBlockEntity.SW_PURIFY);
            return true;
        }
        // 基因列表
        List<ItemStack> visible = filteredGenes();
        for (int row = 0; row < GENE_ROWS; row++) {
            for (int col = 0; col < GENE_COLS; col++) {
                int listIndex = (geneScroll + row) * GENE_COLS + col;
                if (listIndex >= visible.size()) continue;
                int rowX = x + GENE_LIST_X + col * (GENE_COL_W + 8);
                int rowY = y + GENE_LIST_Y + row * GENE_ROW_H;
                if (!hover(mouseX, mouseY, rowX, rowY, GENE_COL_W, GENE_ROW_H - 1)) continue;
                if (button == 2) {
                    // 中键 = 收藏 / 取消收藏（收藏的样本在列表里自动置顶）
                    UpgradeClickSound.play();
                    sendAction(BeeFactoryPayloads.ACTION_FAVORITE_GENE,
                            geneIndex(visible.get(listIndex)));
                    return true;
                }
                String key = geneKey(visible.get(listIndex));
                if (button == 1) geneSelection.remove(key);
                else if (!geneSelection.add(key)) geneSelection.remove(key);
                UpgradeClickSound.play();
                return true;
            }
        }
        // 清空 / 全选 / 基因注入
        int bottom = y + BeeBreedingFactoryMenu.geneListBottom();
        if (hover(mouseX, mouseY, x + CARD_X + 12, bottom + 4, 90, 24)) {
            geneSelection.clear();
            UpgradeClickSound.play();
            return true;
        }
        if (hover(mouseX, mouseY, x + CARD_X + 110, bottom + 4, 74, 24)) {
            geneSelection.clear();
            for (ItemStack sample : visible) geneSelection.add(geneKey(sample));
            UpgradeClickSound.play();
            return true;
        }
        if (hover(mouseX, mouseY, x + CARD_X + CARD_W - 12 - 150, bottom + 42, 150, 24)) {
            inject();
            return true;
        }
        // 两口产出（39 格）是**真槽位**：左键/右键/Shift 全部交给原版槽位层，这里不接管。
        // 只剩「离心产出框里的液体格」不是槽位 —— 它照旧按桶取（1000 mB 一格，桶从 AE 拿）。
        int fluidCell = centrifugeFluidCellAt(mouseX, mouseY);
        if (fluidCell >= 0) {
            int[] fluidMap = fluidCellMap();
            BeeFactoryPayloads.sendAction(BeeFactoryPayloads.Action.take(machine,
                    BeeFactoryPayloads.ACTION_TAKE_FLUID, fluidMap[OUT_SLOTS * 2 + fluidCell],
                    takeMode(button, hasShiftDown())));
            return true;
        }
        return false;
    }

    @Override
    protected boolean scrollContent(double mouseX, double mouseY, double scrollX, double scrollY) {
        int x = leftPos;
        int y = topPos;
        // 基因列表
        if (hover(mouseX, mouseY, x + GENE_LIST_X, y + GENE_LIST_Y, GENE_LIST_W,
                GENE_ROWS * GENE_ROW_H)) {
            int rows = (filteredGenes().size() + GENE_COLS - 1) / GENE_COLS;
            if (rows > GENE_ROWS) {
                geneScroll = Math.max(0, Math.min(rows - GENE_ROWS,
                        geneScroll + (scrollY > 0 ? -1 : 1)));
                return true;
            }
            return true;
        }
        // 产出：画面一屏 13 × 3，底层 13 × 200 —— 滚轮按整行翻（规范 01 §2.5）。
        for (int window = 0; window < 2; window++) {
            int[] rect = wellRect(window == 0
                    ? BeeBreedingFactoryMenu.BLOCK_BEE_OUT
                    : BeeBreedingFactoryMenu.BLOCK_CENT_OUT);
            if (!hover(mouseX, mouseY, rect[0], rect[1], rect[2], rect[3])) continue;
            // ★ 发**增量**而不是绝对行号：连滚几下都能算数（绝对值会被同一 tick 的目标值吞掉）
            BeeFactoryPayloads.sendAction(BeeFactoryPayloads.Action.scroll(
                    machine, window, scrollY > 0 ? -1 : 1));
            return true;
        }
        if (hover(mouseX, mouseY, x, y, PANEL_W, PANEL_H)) return true;
        return super.scrollContent(mouseX, mouseY, scrollX, scrollY);
    }

    // ============================================================== 基因工具

    @Override
    protected void renderSlot(GuiGraphics graphics, Slot slot) {
        try (var layoutScope = MachineLayoutCapture.slot(graphics, slot)) {
        ItemStack cage = slot.getItem();

        // 画不上（原版蜂 / 未知蜂种 / 蜂种数据还没读到）就退回原版画法，绝不出现空格子。
        if (isBeeSlot(slot.index) && isFilledCage(cage)
                && BeeIconRenderer.render(graphics, cage, slot.x, slot.y)) {
            return;
        }
        super.renderSlot(graphics, slot);
        }
    }

    /** 这个菜单下标是不是蜜蜂输入格。 */
    private static boolean isBeeSlot(int index) {
        return index >= BeeBreedingFactoryBlockEntity.BEE_START
                && index < BeeBreedingFactoryBlockEntity.BEE_START
                        + BeeBreedingFactoryBlockEntity.BEE_SLOTS;
    }

    /** 装着一只蜂的蜂笼（图标取蜂种，不是取笼子）。 */
    private static boolean isFilledCage(ItemStack stack) {
        return !stack.isEmpty()
                && stack.getItem() instanceof cy.jdkdigital.productivebees.common.item.BeeCage
                && cy.jdkdigital.productivebees.common.item.BeeCage.isFilled(stack);
    }

    private List<ItemStack> filteredGenes() {
        List<ItemStack> all = machine.clientGeneSamples();
        String query = search == null ? "" : search.getValue().trim();
        List<ItemStack> filtered = new ArrayList<>(all.size());
        for (ItemStack sample : all) {
            if (query.isEmpty() || geneMatches(sample, query)) filtered.add(sample);
        }
        List<ItemStack> favorites = machine.clientFavoriteGenes();
        if (favorites.isEmpty() || filtered.isEmpty()) return List.copyOf(filtered);
        // 收藏按「收藏顺序」置顶；用 identity 集合认实例，别拿 equals 去撞重复样本
        List<ItemStack> ordered = new ArrayList<>(filtered.size());
        java.util.Set<ItemStack> added =
                java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        for (ItemStack favorite : favorites) {
            for (ItemStack sample : filtered) {
                if (added.contains(sample)) continue;
                if (!ItemStack.isSameItemSameComponents(favorite, sample)) continue;
                ordered.add(sample);
                added.add(sample);
                break;
            }
        }
        for (ItemStack sample : filtered) {
            if (added.add(sample)) ordered.add(sample);
        }
        return List.copyOf(ordered);
    }

    /** 一条基因样本能不能被这个关键词搜到（属性 / 取值本地化名 / 原始 id / 纯度 / 整行文字）。 */
    private boolean geneMatches(ItemStack sample, String query) {
        String haystack = geneLabel(sample).getString() + " " + geneValue(sample) + " "
                + genePurity(sample) + " " + sample.getHoverName().getString();
        return PinyinSearch.matches(haystack, geneRawValue(sample), query);
    }

    /** 这条样本收藏了没有（列表置顶与行标记都用它）。 */
    private boolean isFavorite(ItemStack sample) {
        for (ItemStack favorite : machine.clientFavoriteGenes()) {
            if (ItemStack.isSameItemSameComponents(favorite, sample)) return true;
        }
        return false;
    }

    /**
     * 收藏标记：一颗 6×5 的菱形（调色板纯色、整数行）。
     *
     * <p>AE 官方图集里没有「星 / 钉」这类图标，按规范「图集里确实没有的才自己 fill」画这一颗；
     * 颜色用 {@link AeUi#ACCENT}（和高亮同一支），跟选中态（槽面转深 + 左侧竖条）不打架。
     */
    private static void drawFavoriteMark(GuiGraphics graphics, int x, int y) {
        graphics.fill(x + 2, y, x + 4, y + 1, AeUi.ACCENT);
        graphics.fill(x + 1, y + 1, x + 5, y + 2, AeUi.ACCENT);
        graphics.fill(x, y + 2, x + 6, y + 3, AeUi.ACCENT);
        graphics.fill(x + 1, y + 3, x + 5, y + 4, AeUi.ACCENT);
        graphics.fill(x + 2, y + 4, x + 4, y + 5, AeUi.ACCENT);
    }

    /**
     * 样本指纹：属性 + 取值 + 纯度。
     *
     * <p>选中状态与「全选」都按它认 —— 比列表下标稳（列表会被注入、自动刷新、搜索改来改去）。
     */
    private String geneKey(ItemStack sample) {
        return geneSerialized(sample) + "|" + geneRawValue(sample) + "|" + genePurity(sample);
    }

    /** 基因样本在服务端列表里的下标（注入时按它回传）。 */
    private int geneIndex(ItemStack stack) {
        List<ItemStack> all = machine.clientGeneSamples();
        for (int index = 0; index < all.size(); index++) {
            if (all.get(index) == stack) return index;
        }
        for (int index = 0; index < all.size(); index++) {
            if (ItemStack.isSameItemSameComponents(all.get(index), stack)) return index;
        }
        return -1;
    }

    private void inject() {
        // 每次注入都**按当前列表**把选中指纹翻译成下标：列表变了（样本被消耗/新拉回来）
        // 也不会把下标指到别的样本上。
        List<ItemStack> all = machine.clientGeneSamples();
        List<Integer> picked = new ArrayList<>(geneSelection.size());
        for (int index = 0; index < all.size(); index++) {
            if (geneSelection.contains(geneKey(all.get(index)))) picked.add(index);
        }
        if (picked.isEmpty()) {
            OperationFeedback.show(Component.literal("请先选择基因样本"), true);
            return;
        }
        int[] indices = new int[picked.size()];
        for (int index = 0; index < indices.length; index++) indices[index] = picked.get(index);
        UpgradeClickSound.play();
        // index 带**列表版本号**：服务端拿它认「这批下标是不是按当前列表解析出来的」，

        sendAction(BeeFactoryPayloads.ACTION_INJECT_GENES, machine.clientGeneRevision(), indices);

        //   （样本被消耗掉的条目在列表里自然消失，选中指纹留着，等网络里再有同样的样本就又能用）
    }

    private void sendSwitch(int id) {
        UpgradeClickSound.play();
        sendAction(BeeFactoryPayloads.ACTION_TOGGLE_SWITCH, id);
    }

    private void sendDiscardGene(int index) {
        UpgradeClickSound.play();
        sendAction(BeeFactoryPayloads.ACTION_DISCARD_GENE, index);
    }

    private void sendAction(int action, int index) {
        sendAction(action, index, new int[0]);
    }

    /**
     * 取物手势映射（与 {@code ChunkMinerScreen.takeMode} 一字不差，夹具可直接断言）：
     * <pre>
     * 左键            → 整组上光标
     * 右键            → 一半上光标（原版是 (n+1)/2）
     * Shift + 左/右键 → 快捷转移（原版不看左右键，两个键等价）
     * </pre>
     */
    public static BeeFactoryPayloads.TakeMode takeMode(int button, boolean shift) {
        if (shift) return BeeFactoryPayloads.TakeMode.QUICK_MOVE;
        return button == 1 ? BeeFactoryPayloads.TakeMode.PICKUP_HALF
                : BeeFactoryPayloads.TakeMode.PICKUP;
    }

    private void sendAction(int action, int index, int[] selection) {
        if (Boolean.getBoolean("recursivecraft.beeUiSmoke")) {
            System.out.println("BEE_ACTION_SENT action=" + action + " index=" + index
                    + " pos=" + machine.getBlockPos());
        }
        BeeFactoryPayloads.sendAction(
                BeeFactoryPayloads.Action.of(machine, action, index, selection));
    }

    /** 夹具用：把「注入按钮」的矩形报出来（避免在夹具里另抄一份坐标）。 */
    public int[] injectButtonRect() {
        int bottom = topPos + BeeBreedingFactoryMenu.geneListBottom();
        return new int[]{leftPos + CARD_X + CARD_W - 12 - 150, bottom + 42, 150, 24};
    }

    /** 夹具用：第 index 口槽的框矩形（输入 74×20 / 产出 236×56，跟菜单同一份几何）。 */
    public int[] wellRect(int index) {
        int[] block = BeeBreedingFactoryMenu.blockFrame(index);
        return new int[]{leftPos + block[0], topPos + block[1], block[2], block[3]};
    }

    /** 夹具用：第 index 口槽第 cell 格（0 起）的 18×18 格盒矩形。 */
    public int[] cellRect(int index, int cell) {
        boolean input = BeeBreedingFactoryMenu.isInputBlock(index);
        int boxX = leftPos + BeeBreedingFactoryMenu.blockX(index) + 1
                + (input ? cell : cell % OUT_COLS) * PITCH;
        int boxY = topPos + BeeBreedingFactoryMenu.blockY(index) + TITLE_H + 1
                + (input ? 0 : cell / OUT_COLS) * PITCH;
        return new int[]{boxX, boxY, PITCH, PITCH};
    }

    /** 夹具用：第 index 口槽的开关矩形（没有开关返回 null）。 */
    public int[] switchRect(int index) {
        int[] ids = wellSwitchIds(index);
        return ids.length == 0 ? null : toggleRect(index, ids[0]);
    }

    /** 夹具用：指定开关的矩形。 */
    public int[] switchRect(int index, int id) {
        return toggleRect(index, id);
    }

    /** 基因卡上那颗「刷新」按钮的矩形（从 AE 网络重新拉基因列表）。 */
    public int[] refreshButtonRect() {
        Component purify = Component.translatable("gui.recursivecraft.bee_factory.purify");
        int toggleX = leftPos + CARD_X + CARD_W - 12 - 22;
        int right = toggleX - 6 - font.width(purify) - 8;
        return new int[]{right - 46, topPos + CARD_Y + 4, 46, 14};
    }

    /**
     * 搜索框：**只重写渲染**，输入 / 过滤 / 焦点 / 点击全部沿用 {@link EditBox}。
     *
     * <p>照抄 {@code ChunkMinerScreen.FilterSearchBox}（规范 08 §2.A-1）：原版把文字画在自己的
     * 盒子里，完全不认我们这套「亮线 1 + 内阴影 2 + 面」的文本域剖面，且
     * {@code setBordered(false)} 之后文字直接落在控件顶边、压住亮线。这里自己画：文字对着框内的
     * **面**居中（{@code getY() + (height - 8) / 2}），空值画提示色，聚焦时文字转亮。
     */
    private final class FilterSearchBox extends EditBox {
        private final Component hint;

        private FilterSearchBox(int x, int y, int width, int height, Component hint) {
            super(font, x, y, width, height, hint);
            this.hint = hint;
            setHint(hint);
            setBordered(false);
        }

        @Override
        public void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partial) {
            if (!isVisible()) return;
            String value = getValue();
            boolean empty = value.isEmpty();
            boolean focused = isFocused();
            String shown = empty ? hint.getString() : value;
            int limit = width - 8;
            if (font.width(shown) > limit) shown = tail(shown, limit);
            int textY = getY() + (height - 8) / 2;
            // 聚焦态面是 #4D4D67，正文/提示都要跟着转亮，否则深底深字看不见。
            int color = AeUi.HILITE;
            graphics.drawString(font, shown, getX() + 4, textY, color, false);
            if (focused && !empty && (net.minecraft.Util.getMillis() / 300L) % 2L == 0L) {
                int caretX = getX() + 4 + font.width(shown);
                graphics.fill(caretX, textY - 1, caretX + 1, textY + 9, AeUi.HILITE);
            }
        }

        /** 超宽时留**尾巴**（搜索框的光标在末尾，留头会把刚敲的字裁掉）。 */
        private String tail(String text, int limit) {
            int start = 0;
            while (start < text.length() - 1 && font.width(text.substring(start)) > limit) start++;
            return text.substring(start);
        }
    }

}

