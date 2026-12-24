package dev.recursivecraft.client;

import com.google.gson.*;
import dev.recursivecraft.recipe.WorldRecipeService;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.MultiLineEditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Scrollable advanced editor and compact help page. Confirmation only changes the local draft. */
final class RecipeEditorJsonScreen extends Screen {
    private final RecipeEditorScreen parent;
    private final boolean help;
    private String text;
    private MultiLineEditBox field;
    private int x, y, w, h;
    private String error = "";
    RecipeEditorJsonScreen(RecipeEditorScreen parent, JsonObject json, boolean help) {
        super(Component.literal(help ? "配方编辑指南" : "配方 JSON")); this.parent = parent; this.help = help;
        text = help ? "仅管理员可编辑当前世界的 应用能源：共生网络 配方。\n\n左侧选择物品或升级配方。材料格是虚拟标记，不消耗真实物品。\n\n从 JEI 拖入材料；点击材料格后，可输入物品 ID、#标签或用 | 分隔的备选物品，数量在右侧输入，点击“写入格”。右键材料格清除标记。\n\n物品配方遵循原序列化器的消耗规则；升级九格均可放置材料，每格支持 1–64 件，空格不计入消耗；不要求排列顺序。升级目标、效果和前置等级固定。\n\nJSON 可编辑特殊配方、流体、时间、能量及组件。确认返回草稿；可连续切换并编辑多个配方，点击“保存全部”一起提交。服务端确认后，当前世界立即生效并刷新 JEI。\n\n* 表示自定义或未提交，× 表示停用。恢复默认使用当前数据包原配方；停用和恢复有确认，先进入草稿，保存全部后生效。\n\n正在执行或回收的订单使用该配方时，服务端拒绝修改；完成或取消订单后重试。\n\n保存位置：世界/serverconfig/recursivecraft-recipes.json；保留上次文件 .bak。重新进世界及 /reload 后重新应用。" : WorldRecipeService.GSON.toJson(json);
    }
    @Override protected void init() {
        w = Math.min(320, width - 30); h = Math.min(help ? 234 : 250, height - 12); x = (width - w) / 2; y = (height - h) / 2;
        field = addRenderableWidget(new MultiLineEditBox(font, x + 8, y + 26, w - 22, h - 58, Component.empty(), title));
        field.setCharacterLimit(WorldRecipeService.MAX_JSON); field.setValue(text); field.setValueListener(value -> text = value);
        if (!help) addRenderableWidget(ProjectionUi.create(x + w - 62, y + h - 24, 54, 16, Component.literal("确认"), b -> {
            try { var json = JsonParser.parseString(field.getValue()).getAsJsonObject(); parent.replaceJson(json); minecraft.setScreen(parent); }
            catch (Exception failure) { error = "JSON 格式无效"; }
        }));
        addRenderableWidget(ProjectionUi.create(x + 8, y + h - 24, 44, 16, Component.literal("返回"), b -> onClose()));
    }
    @Override public void render(GuiGraphics g, int mx, int my, float partial) {
        g.fill(0, 0, width, height, 0xA0000000); AeUi.panel(g, x, y, w, h); g.drawString(font, title, x + 8, y + 8, AeUi.TEXT, false);
        super.render(g, mx, my, partial); if (!error.isEmpty()) g.renderTooltip(font, Component.literal(error), mx, my);
    }
    @Override public void renderBackground(GuiGraphics g, int mx, int my, float partial) {
        // Screen.render must not run the vanilla blur pass over the panel and title already drawn above.
    }
    @Override public void onClose() { minecraft.setScreen(parent); }
    @Override public boolean isPauseScreen() { return false; }
}
