package dev.recursivecraft.client;

import com.google.gson.*;
import dev.recursivecraft.network.RecipeEditorPayloads;
import dev.recursivecraft.recipe.*;
import java.util.*;
import mezz.jei.api.gui.handlers.IGuiProperties;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.*;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.neoforged.neoforge.network.PacketDistributor;

/** Virtual recipe markers, never inventory slots. JEI can drag into the exact same rectangles. */
public final class RecipeEditorScreen extends Screen {
    private JsonObject catalog;
    private final List<JsonObject> entries = new ArrayList<>(), filtered = new ArrayList<>();
    private JsonObject entry;
    private RecipeEditorDraft draft;
    private final RecipeEditorSession session = new RecipeEditorSession();
    private final Map<String, Integer> selectedSlots = new HashMap<>();
    private boolean syncingFields;
    private RecipeEditorLayout layout;
    private EditBox search, material, quantity;
    private Button save, restore, disable, json, set;
    private String query = "", selectedId;
    private int scroll, selectedSlot;
    private boolean dirty, busy;
    private String notice = "";
    private long noticeUntil;
    public RecipeEditorScreen(JsonObject catalog, String selectedId) {
        super(Component.literal("自定义配方")); this.catalog = catalog; this.selectedId = selectedId; readCatalog();
    }
    private void readCatalog() {
        entries.clear(); catalog.getAsJsonArray("entries").forEach(value -> entries.add(value.getAsJsonObject()));
        entry = entries.stream().filter(value -> value.get("id").getAsString().equals(selectedId)).findFirst().orElse(entries.isEmpty() ? null : entries.getFirst());
        if (entry != null) { selectedId = entry.get("id").getAsString(); draft = session.select(entry); }
        else draft = null;
        dirty = session.changed(selectedId); filter();
    }
    private void filter() {
        filtered.clear(); entries.stream().filter(value -> (name(value) + " " + value.get("id").getAsString()).toLowerCase(Locale.ROOT).contains(query.toLowerCase(Locale.ROOT))).forEach(filtered::add);
        scroll = Math.max(0, Math.min(scroll, filtered.size() - (layout == null ? 5 : layout.rows())));
    }
    public void receive(JsonObject catalog, String message) {
        String previousId = selectedId;
        boolean invalidField = !busy && !captureField();
        String input = material == null ? "" : material.getValue(), amount = quantity == null ? "" : quantity.getValue();
        if (message.startsWith("已保存 ")) { session.saved(); busy = false; }
        else if (message.startsWith("未保存：") || !catalog.get("editable").getAsBoolean()) busy = false;
        this.catalog = catalog; session.refresh(); readCatalog();
        if (!message.isEmpty()) notify(message);
        rebuildWidgets();
        if (invalidField && Objects.equals(previousId, selectedId)) { material.setValue(input); quantity.setValue(amount); updateButtons(); }
    }
    private static String name(JsonObject value) {
        String id = value.get("id").getAsString();
        if (id.startsWith("recursivecraft:virtual_upgrade/")) return Component.translatable("gui.recursivecraft.linker_upgrade." + id.substring(id.lastIndexOf('/') + 1)).getString();
        if (id.startsWith("recursivecraft:virtual_mimetic_upgrade/")) {
            var upgrade = dev.recursivecraft.content.MimeticToolData.Upgrade.valueOf(id.substring(id.lastIndexOf('/') + 1).toUpperCase(Locale.ROOT));
            return upgrade.title;
        }
        return value.get("name").getAsString();
    }
    @Override public void resize(net.minecraft.client.Minecraft minecraft, int width, int height) {
        boolean invalidField = !captureField();
        String input = material == null ? "" : material.getValue(), amount = quantity == null ? "" : quantity.getValue();
        super.resize(minecraft, width, height);
        if (invalidField) { material.setValue(input); quantity.setValue(amount); updateButtons(); }
    }
    @Override protected void init() {
        layout = RecipeEditorLayout.fit(width, height);
        int x = layout.x(), y = layout.y(), ex = layout.editorX(), ew = layout.editorWidth();
        search = addRenderableWidget(ProjectionUi.edit(x + 12, y + 26, layout.width() - 28, 10, Component.literal("搜索配方")));
        search.setMaxLength(128); search.setValue(query); search.setResponder(value -> { query = value; scroll = 0; filter(); });
        material = addRenderableWidget(ProjectionUi.edit(ex + 4, y + 117, ew - 44, 10, Component.literal("物品或标签")));
        material.setMaxLength(4096); material.setTooltip(Tooltip.create(Component.literal("材料 ID；#命名空间:标签；备选用 | 分隔。空值移除标记。")));
        quantity = addRenderableWidget(ProjectionUi.edit(ex + ew - 31, y + 117, 26, 10, Component.literal("数量")));
        quantity.setMaxLength(2); quantity.setFilter(value -> value.isEmpty() || value.matches("[0-9]{1,2}"));
        set = addRenderableWidget(ProjectionUi.create(ex, y + 134, 42, 16, Component.literal("写入格"), b -> applyField()));
        json = addRenderableWidget(ProjectionUi.create(ex + 46, y + 134, 42, 16, Component.literal("JSON"), b -> { if (captureField()) minecraft.setScreen(new RecipeEditorJsonScreen(this, draft.json(), false)); }));
        json.setTooltip(Tooltip.create(Component.literal("编辑完整配方 JSON；特殊配方、流体、时间和其他参数在此修改")));
        int footer = y + layout.height() - 26;
        // Keep field tools above the footer even in the narrow 180-GUI-pixel window.
        if (layout.height() < 186) { set.setY(y + 132); json.setY(y + 132); footer = y + layout.height() - 19; }
        save = addRenderableWidget(ProjectionUi.create(x + 8, footer, 64, 16, Component.literal("保存全部"), b -> submitAll()));
        restore = addRenderableWidget(ProjectionUi.create(x + 76, footer, 64, 16, Component.literal("恢复默认"), b -> confirm("将此配方恢复默认加入草稿？保存全部后生效。", () -> { draft = session.restore(entry); dirty = session.changed(selectedId); fields(); updateButtons(); })));
        disable = addRenderableWidget(ProjectionUi.create(x + 144, footer, 48, 16, Component.literal("停用"), b -> confirm("将此配方停用加入草稿？保存全部后生效。", () -> { session.disable(entry); dirty = true; updateButtons(); })));
        addRenderableWidget(ProjectionUi.create(x + layout.width() - 52, footer, 44, 16, Component.literal("返回"), b -> onClose()));
        addRenderableWidget(ProjectionUi.create(x - 25, y + 4, 24, 24, Component.literal("?"), b -> { if (!busy && captureField()) minecraft.setScreen(new RecipeEditorJsonScreen(this, null, true)); }));
        fields(); updateButtons();
        material.setResponder(value -> { if (!syncingFields) updateButtons(); });
        quantity.setResponder(value -> { if (!syncingFields) updateButtons(); });
    }
    private boolean editable() { return catalog.get("editable").getAsBoolean() && entry != null && !busy; }
    private void updateButtons() {
        save.active = editable() && (session.dirty() || pendingField());
        save.setTooltip(Tooltip.create(Component.literal("保存全部 " + session.size() + " 个配方草稿；整批校验通过才生效")));
        restore.active = editable() && (entry.get("custom").getAsBoolean() || session.changed(selectedId));
        disable.active = editable() && !session.disabled(entry); json.active = editable();
        set.active = editable() && draft.visual() && !(draft.upgrade() && selectedSlot == 9);
        material.active = quantity.active = set.active;
    }
    private void fields() {
        if (draft == null || material == null || quantity == null) return;
        syncingFields = true;
        try {
            material.setValue(selectedSlot == 9 ? draft.resultId() : RecipeEditorDraft.ingredientText(draft.ingredient(selectedSlot)));
            quantity.setValue(Integer.toString(draft.count(selectedSlot)));
        } finally { syncingFields = false; }
    }
    private boolean pendingField() {
        if (draft == null || material == null || quantity == null || !draft.visual() || (draft.upgrade() && selectedSlot == 9)) return false;
        String expected = selectedSlot == 9 ? draft.resultId() : RecipeEditorDraft.ingredientText(draft.ingredient(selectedSlot));
        return !material.getValue().equals(expected) || !quantity.getValue().equals(Integer.toString(draft.count(selectedSlot)));
    }
    private boolean captureField() { return !pendingField() || !editable() || applyField(); }
    private boolean applyField() {
        try {
            draft.set(selectedSlot, material.getValue(), Integer.parseInt(quantity.getValue())); session.edit(entry, draft);
            dirty = session.changed(selectedId); fields(); updateButtons(); return true;
        } catch (Exception error) { notify(error.getMessage()); return false; }
    }
    public void replaceJson(JsonObject json) {
        try { var candidate = new RecipeEditorDraft(json, draft.upgrade()); draft = candidate; session.edit(entry, draft); dirty = session.changed(selectedId); fields(); updateButtons(); }
        catch (Exception error) { notify("JSON 无法预览：" + error.getMessage()); }
    }
    private void submitAll() {
        if (!captureField() || !session.dirty()) return;
        try {
            String encoded = RecipeEditorBatch.encode(session.changes());
            busy = true; updateButtons();
            PacketDistributor.sendToServer(new RecipeEditorPayloads.Batch(catalog.get("revision").getAsLong(), encoded));
        } catch (Exception error) { busy = false; updateButtons(); notify("未保存：" + error.getMessage()); }
    }
    private void confirm(String message, Runnable action) {
        String input = material.getValue(), amount = quantity.getValue();
        minecraft.setScreen(new ConfirmScreen(ok -> {
            minecraft.setScreen(this);
            if (ok) action.run();
            else { material.setValue(input); quantity.setValue(amount); updateButtons(); }
        }, Component.literal(message), Component.empty()));
    }
    private void choose(JsonObject value) {
        if (busy || !captureField()) return;
        selectedSlots.put(selectedId, selectedSlot);
        entry = value; selectedId = entry.get("id").getAsString(); draft = session.select(entry);
        selectedSlot = selectedSlots.getOrDefault(selectedId, 0); dirty = session.changed(selectedId); fields(); updateButtons();
    }
    private void notify(String message) { notice = message == null ? "输入无效" : message; noticeUntil = System.currentTimeMillis() + 5000; }
    @Override public void render(GuiGraphics g, int mx, int my, float partial) {
        g.fill(0, 0, width, height, 0xA0000000);
        RecipeEditorUi.draw(g, layout, draft != null && draft.visual(), selectedSlot, scroll, filtered.size());
        g.drawString(font, session.dirty() ? title.copy().append(" · " + session.size()) : title, layout.x() + 9, layout.y() + 8, AeUi.TEXT, false);
        String version = "v" + catalog.get("revision").getAsLong();
        g.drawString(font, version, layout.x() + layout.width() - font.width(version) - 10, layout.y() + 8, AeUi.MUTED, false);
        for (int i = 0; i < layout.rows() && scroll + i < filtered.size(); i++) {
            var value = filtered.get(scroll + i); var r = layout.row(i);
            if (value == entry || r.contains(mx, my)) g.fill(r.x(), r.y(), r.x() + r.width(), r.y() + r.height(), value == entry ? AeUi.SUNK : AeUi.CARD);
            String prefix = session.changed(value.get("id").getAsString()) ? "* " : value.has("inactive") && !value.get("inactive").getAsString().isEmpty() ? "! " : value.get("disabled").getAsBoolean() ? "× " : value.get("custom").getAsBoolean() ? "* " : "";
            g.drawString(font, font.plainSubstrByWidth(prefix + name(value), r.width() - 5), r.x() + 2, r.y() + 5, session.disabled(value) ? AeUi.MUTED : AeUi.TEXT, false);
        }
        if (draft != null) {
            g.drawString(font, font.plainSubstrByWidth(name(entry) + (dirty || pendingField() ? " *" : ""), layout.editorWidth()), layout.editorX(), layout.y() + 42, AeUi.TEXT, false);
            if (draft.visual()) {
                for (int i = 0; i < 10; i++) { var rect = i == 9 ? layout.output() : layout.input(i); var stack = stack(i); if (!stack.isEmpty()) { g.renderItem(stack, rect.x() + 1, rect.y() + 1); g.renderItemDecorations(font, stack, rect.x() + 1, rect.y() + 1); } }
            } else g.drawString(font, "完整参数由 JSON 编辑", layout.editorX(), layout.y() + 76, AeUi.MUTED, false);
        }
        super.render(g, mx, my, partial);
        if (System.currentTimeMillis() < noticeUntil) g.renderTooltip(font, Component.literal(notice), Math.min(mx, width - 20), Math.min(my, height - 20));
        else {
            int slot = layout.slotAt(mx, my);
            if (draft != null && draft.visual() && slot >= 0) { var stack = stack(slot); if (!stack.isEmpty()) g.renderTooltip(font, stack, mx, my); }
            for (int i = 0; i < layout.rows() && scroll + i < filtered.size(); i++) if (layout.row(i).contains(mx, my)) {
                var value = filtered.get(scroll + i); var tooltip = new ArrayList<Component>();
                tooltip.add(Component.literal(name(value))); tooltip.add(Component.literal(value.get("id").getAsString()));
                if (value.has("inactive") && !value.get("inactive").getAsString().isEmpty()) tooltip.add(Component.literal("自定义值暂未应用：" + value.get("inactive").getAsString()));
                g.renderTooltip(font, tooltip, Optional.empty(), mx, my);
            }
        }
    }
    private ItemStack stack(int index) {
        try {
            if (index == 9) {
                String id = draft.upgrade() ? selectedId.replace("virtual_mimetic_upgrade/", "virtual_mimetic_upgrade_").replace("virtual_upgrade/", "virtual_upgrade_") : draft.resultId();
                var item = BuiltInRegistries.ITEM.get(ResourceLocation.parse(id)); return new ItemStack(item, draft.upgrade() ? 1 : draft.count(9));
            }
            if (draft.ingredient(index).isJsonNull()) return ItemStack.EMPTY;
            var values = Ingredient.CODEC.parse(minecraft.level.registryAccess().createSerializationContext(com.mojang.serialization.JsonOps.INSTANCE), draft.ingredient(index)).getOrThrow().getItems();
            return values.length == 0 ? ItemStack.EMPTY : values[(int)(System.currentTimeMillis() / 1000 % values.length)].copyWithCount(draft.count(index));
        } catch (Exception ignored) { return ItemStack.EMPTY; }
    }
    @Override public boolean mouseClicked(double mx, double my, int button) {
        if (super.mouseClicked(mx, my, button)) return true;
        for (int i = 0; i < layout.rows() && scroll + i < filtered.size(); i++) if (layout.row(i).contains(mx, my)) { choose(filtered.get(scroll + i)); UpgradeClickSound.play(); return true; }
        int slot = layout.slotAt(mx, my);
        if (draft != null && draft.visual() && slot >= 0) {
            if (busy || !captureField()) return true;
            selectedSlot = slot; fields(); updateButtons();
            if (button == 1 && editable() && slot < 9) { material.setValue(""); applyField(); }
            UpgradeClickSound.play(); return true;
        }
        return false;
    }
    @Override public boolean mouseScrolled(double mx, double my, double dx, double dy) {
        if (new RecipeEditorLayout.Rect(layout.x() + 8, layout.y() + 44, layout.listWidth() + 10, layout.rows() * 18).contains(mx, my)) { scroll = Math.max(0, Math.min(Math.max(0, filtered.size() - layout.rows()), scroll - (int)Math.signum(dy))); return true; }
        return super.mouseScrolled(mx, my, dx, dy);
    }
    public List<Rect2i> dropAreas() {
        if (layout == null || !editable() || draft == null || !draft.visual()) return List.of();
        var result = new ArrayList<Rect2i>();
        int size = draft.upgrade() ? 9 : draft.type().contains("crafting_") ? 9 : draft.type().equals("minecraft:smithing_transform") ? 3 : 1;
        for (int i = 0; i < size; i++) { var r = layout.input(i); result.add(new Rect2i(r.x(), r.y(), r.width(), r.height())); }
        if (!draft.upgrade()) { var r = layout.output(); result.add(new Rect2i(r.x(), r.y(), r.width(), r.height())); }
        return result;
    }
    public void drop(ItemStack stack, Rect2i rect) {
        int index = layout.slotAt(rect.getX() + 1, rect.getY() + 1);
        if (index < 0 || !editable() || !captureField()) return;
        selectedSlot = index;
        try { draft.set(index, BuiltInRegistries.ITEM.getKey(stack.getItem()).toString(), draft.count(index)); session.edit(entry, draft); dirty = session.changed(selectedId); fields(); updateButtons(); UpgradeClickSound.play(); }
        catch (Exception error) { notify(error.getMessage()); }
    }
    public ItemStack ingredientAt(double mx, double my) { if (layout == null) return ItemStack.EMPTY; int index = layout.slotAt(mx, my); return draft == null || !draft.visual() || index < 0 ? ItemStack.EMPTY : stack(index); }
    public IGuiProperties jeiGuiProperties() {
        // ScreenEvent.Opening runs before Screen.init; JEI queries geometry in that event.
        var window = net.minecraft.client.Minecraft.getInstance().getWindow();
        return RecipeEditorGuiProperties.forSize(window.getGuiScaledWidth(), window.getGuiScaledHeight());
    }
    @Override public void renderBackground(GuiGraphics g, int mx, int my, float partial) {
        // Screen.render calls this after our panel, labels and items. Blur here would blur that foreground.
        // The dim layer is drawn once at the start of render; the inherited background pass is suppressed.
    }
    @Override public void onClose() {
        if (busy) { notify("正在保存全部配方"); return; }
        if (session.dirty() || pendingField()) confirm("放弃全部尚未保存的配方草稿？", () -> { session.saved(); dirty = false; super.onClose(); });
        else super.onClose();
    }
    @Override public boolean isPauseScreen() { return false; }
}
