package dev.recursivecraft.client;

import dev.recursivecraft.client.integration.jei.JeiCatalystIndex;
import appeng.items.tools.GuideItem;
import guideme.GuidesCommon;
import guideme.PageAnchor;
import guideme.internal.screen.GuideScreen;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/** Client-side chooser used when JEI maps one machine catalyst to several recipe categories. */
public final class MachineMappingSelectionScreen extends Screen {
    private final Screen parent;
    private final BlockPos position;
    private final boolean chain;
    private final MachineMappingSelection<ResourceLocation> selection;
    private final List<Button> rows = new ArrayList<>();
    private MachineMappingLayout layout;
    private int left, top;
    private double grabOffset;
    private boolean draggingScroll;
    private Button all, none, confirm;
    private ItemStack catalyst = ItemStack.EMPTY;
    private String machine = "";

    MachineMappingSelectionScreen(Screen parent, BlockPos position, List<ResourceLocation> types, boolean chain) {
        super(label("title"));
        this.parent = parent;
        this.position = position.immutable();
        this.chain = chain;
        this.selection = new MachineMappingSelection<>(types);
    }

    private static Component label(String key) { return Component.translatable("gui.recursivecraft.mapping." + key); }

    @Override
    protected void init() {
        layout = MachineMappingLayout.fit(width, height, selection.count(),
                ProjectionUi.buttonWidth(label("all").getString()), ProjectionUi.buttonWidth(label("none").getString()),
                ProjectionUi.buttonWidth(label("confirm").getString()), ProjectionUi.buttonWidth(label("cancel").getString()));
        left = layout.left(width); top = layout.top(height);
        selection.fitRows(layout.visibleRows());
        draggingScroll = false;
        rows.clear();
        if (minecraft.level != null) {
            var block = minecraft.level.getBlockState(position).getBlock();
            catalyst = new ItemStack(block);
            machine = block.getName().getString();
        }
        for (int i = 0; i < layout.visibleRows(); i++) {
            final int index = i;
            var r = layout.row(i);
            rows.add(addRenderableWidget(new Button(left + r.x(), top + r.y(), r.width(), r.height(),
                    Component.empty(), button -> {
                        var type = selection.visibleOption(index);
                        if (type != null) { selection.toggle(type); updateControls(); }
                    }, supplier -> supplier.get()) {
                @Override protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partial) {
                    var type = selection.visibleOption(index);
                    if (type != null) MachineMappingUi.row(g, font, layout, left, top, index,
                            JeiCatalystIndex.titleFor(type).getString(), type.toString(), selection.isSelected(type), isHoveredOrFocused());
                }
            }));
        }
        all = action(layout.all(), "all", button -> { selection.selectAll(); updateControls(); });
        none = action(layout.none(), "none", button -> { selection.clear(); updateControls(); });
        confirm = action(layout.confirm(), "confirm", button -> confirm());
        action(layout.cancel(), "cancel", button -> onClose());
        var help = layout.help();
        var helpButton = addRenderableWidget(new Button(left + help.x(), top + help.y(), help.width(), help.height(),
                label("guide"), button -> openGuide(), supplier -> supplier.get()) {
            @Override protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partial) {
                AeUi.iconButton(g, getX(), getY(), 176, 0, isHoveredOrFocused());
            }
        });
        helpButton.setTooltip(Tooltip.create(label("guide")));
        updateControls();
    }

    private Button action(MachineMappingLayout.Rect r, String key, Button.OnPress press) {
        return addRenderableWidget(ProjectionUi.create(left + r.x(), top + r.y(), r.width(), r.height(), label(key), press));
    }

    private void updateControls() {
        all.active = !selection.allSelected();
        none.active = confirm.active = selection.canConfirm();
        for (int i = 0; i < rows.size(); i++) {
            var button = rows.get(i);
            var type = selection.visibleOption(i);
            button.visible = button.active = type != null;
            if (type != null) {
                String name = JeiCatalystIndex.titleFor(type).getString();
                button.setMessage(Component.literal(name + " · " + type + " · "
                        + label(selection.isSelected(type) ? "selected_state" : "unselected_state").getString()));
                button.setTooltip(Tooltip.create(Component.literal(name + "\n" + type)));
            }
        }
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        g.fill(0, 0, width, height, 0xB0000000);
        MachineMappingUi.frame(g, font, layout, left, top, title.getString(), machine,
                position.getX() + " / " + position.getY() + " / " + position.getZ(),
                Component.translatable("gui.recursivecraft.mapping.selected", selection.selected().size(), selection.count()).getString(),
                label(chain ? "chain" : "single").getString());
        if (!catalyst.isEmpty()) g.renderItem(catalyst, left + 8, top + 8);
        MachineMappingUi.scrollbar(g, layout, left, top, selection.count(), selection.scroll());
        super.render(g, mouseX, mouseY, partial);
        if (layout.context().contains(mouseX - left, mouseY - top)) {
            GuiLayering.beginTooltip(g);
            g.renderComponentTooltip(font, List.of(Component.literal(machine), Component.literal(position.toShortString())), mouseX, mouseY);
            GuiLayering.endTooltip(g);
        }
    }

    @Override public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partial) {}

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0 && selection.maxScroll() > 0 && layout.scrollbar().contains(mouseX - left, mouseY - top)) {
            var thumb = layout.thumb(selection.count(), selection.scroll());
            grabOffset = thumb.contains(mouseX - left, mouseY - top) ? mouseY - top - thumb.y() : thumb.height() / 2.0;
            draggingScroll = true;
            scrollAt(mouseY);
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    private void scrollAt(double mouseY) {
        var rail = layout.scrollbar(); var thumb = layout.thumb(selection.count(), selection.scroll());
        selection.scrollTo((mouseY - top - rail.y() - 1 - grabOffset) / Math.max(1, rail.height() - 2 - thumb.height()));
        updateControls();
    }

    @Override public boolean mouseDragged(double mouseX, double mouseY, int button, double deltaX, double deltaY) {
        if (button == 0 && draggingScroll) { scrollAt(mouseY); return true; }
        return super.mouseDragged(mouseX, mouseY, button, deltaX, deltaY);
    }

    @Override public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (button == 0 && draggingScroll) { draggingScroll = false; return true; }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (scrollY != 0 && selection.maxScroll() > 0 && layout.list().contains(mouseX - left, mouseY - top)) {
            selection.scrollBy(scrollY); updateControls(); return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    private void openGuide() {
        GuidesCommon.openGuide(minecraft.player, GuideItem.GUIDE_ID,
                PageAnchor.page(ResourceLocation.parse("recursivecraft:machine_binding.md")));
        if (minecraft.screen instanceof GuideScreen guide) guide.setReturnToOnClose(this);
    }

    private void confirm() {
        if (!selection.canConfirm()) return;
        RecursiveCraftClient.sendMachineBinding(position,
                selection.selected().stream().map(ResourceLocation::toString).toList(), false, chain);
        onClose();
    }

    @Override public void onClose() { minecraft.setScreen(parent); }
    @Override public boolean isPauseScreen() { return false; }
}
