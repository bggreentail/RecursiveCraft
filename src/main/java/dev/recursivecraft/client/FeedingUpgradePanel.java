package dev.recursivecraft.client;

import dev.recursivecraft.content.FeedingBuffRule;
import dev.recursivecraft.network.*;
import dev.recursivecraft.runtime.*;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.*;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/** Compact feeding pages attached to the real terminal; samples never become real slots. */
@EventBusSubscriber(modid = "recursivecraft", value = Dist.CLIENT)
public final class FeedingUpgradePanel {
    public static final int HEIGHT = 200, PAD = 8, TOGGLE_Y = 38;
    public static final int STRATEGY_Y = 62, ALL_Y = 86, MODE_Y = 114, WELL_Y = 138;
    public static final int SETTINGS_Y = 86, BUFF_Y = 116, RULES_Y = 116, TOTEM_Y = 150;
    public static int allButtonX() { return PAD + JoinedUpgradeSidecar.buttonWidth("gui.recursivecraft.feeding.settings_button") + 6; }
    public static int rulesButtonX() { return 168 - JoinedUpgradeSidecar.buttonWidth("gui.recursivecraft.feeding.rules"); }
    public static int toggleX(String key) { return JoinedUpgradeSidecar.toggleBesideLabelX(key, PAD); }
    public static final int HARMFUL_Y = 38, RARE_Y = 62, RESERVE_Y = 90;
    public static final int COLS = 8, ROWS = 3, WELL_W = 160, WELL_H = 56;
    private static FeedingStatePayload feeding = empty();
    private static Session current;
    private static FeedingStatePayload empty() { return new FeedingStatePayload(true, true, 0, false, ItemStack.EMPTY, 0, 0, 0, 0); }
    private FeedingUpgradePanel() { }
    public static void receiveFeeding(FeedingStatePayload next) {
        feeding = next;
        if (current != null) current.updated();
    }
    private static boolean eating() { return !feeding.food().isEmpty(); }
    private static String actionKey() { return eating() || feeding.batch() ? "gui.recursivecraft.feeding.stop" : "gui.recursivecraft.compact.feed_all"; }
    static void attach(Screen screen, NetworkLinkerUpgradePayloads.State state) {
        if (!(screen instanceof AbstractContainerScreen<?> container)) return;
        NetworkLinkerUpgradeClient.preparePanel(screen,"feeding");
        if (current == null || current.screen != screen) current = new Session(container, state);
        else current.state = state;
        current.open = true; current.shell.show();
        if (screen instanceof NativeSmeltingTerminal terminal) terminal.recursivecraft$openUpgrade("feeding");
        relayout(container);
    }
    static void receive(NetworkLinkerUpgradePayloads.State state) {
        if (current != null && current.screen == Minecraft.getInstance().screen) current.state = state;
    }
    @SubscribeEvent public static void resume(ScreenEvent.Init.Post event) {
        if (event.getScreen() instanceof NativeSmeltingTerminal terminal && terminal.recursivecraft$upgradePage().equals("feeding")
                && !isOpenOn(event.getScreen()) && NetworkLinkerUpgradeClient.mayResume(event.getScreen(),"feeding"))
            NetworkLinkerUpgradeClient.open("feeding");
    }
    public static NetworkLinkerUpgradePayloads.State stateOn(Screen screen) { return isOpenOn(screen) ? current.state : null; }
    public static boolean isOpenOn(Screen screen) { return current != null && current.open && current.screen == screen; }
    public static void closeOn(Screen screen) {
        if (!isOpenOn(screen)) return;
        current.open = false; current.shell.close(); current.captured = false;
        if (screen instanceof NativeSmeltingTerminal terminal && terminal.recursivecraft$upgradePage().equals("feeding"))
            terminal.recursivecraft$openUpgrade("");
        relayout(current.screen);
    }
    private static void relayout(Screen screen) {
        var mc = Minecraft.getInstance();
        screen.resize(mc, mc.getWindow().getGuiScaledWidth(), mc.getWindow().getGuiScaledHeight());
    }
    public static boolean handleClick(Screen screen, double x, double y, int button) {
        if (!isOpenOn(screen)) return false;
        return current.click(current.shell.mouseX(x), current.shell.mouseY(y), button);
    }
    public static boolean handleDrag(Screen screen, double x, double y, int button) {
        if (!isOpenOn(screen) || !current.captured) return false;
        if (button == 0) current.drag(current.shell.mouseY(y));
        return true;
    }
    public static boolean handleRelease(Screen screen, double x, double y, int button) {
        if (!isOpenOn(screen) || !current.captured) return false;
        current.release(button); current.captured = false; return true;
    }
    public static boolean handleScroll(Screen screen, double x, double y, double delta) {
        if (!isOpenOn(screen)) return false;
        var s = current;
        double mx = s.shell.mouseX(x), my = s.shell.mouseY(y);
        if (!s.shell.inside(mx, my)) return false;
        if (s.view == 1 && s.hit(mx, my, PAD, WELL_Y, WELL_W, WELL_H))
            s.scroll = Math.clamp(s.scroll - (int)Math.signum(delta), 0, Math.max(0, (s.state.feedFilter().size() + 7) / 8 - 3));
        else if (s.view == 2 && s.hit(mx, my, PAD, 62, s.shell.width - 16, s.visibleRows() * FeedingRuleLayout.STRIDE) && s.dragged < 0)
            s.scroll = Math.clamp(s.scroll - (int)Math.signum(delta), 0, Math.max(0, feeding.rules().size() - s.visibleRows()));
        else if (s.view == 4 && s.hit(mx, my, PAD, 38, 180, s.sampleRows() * 18))
            s.scroll = Math.clamp(s.scroll - (int)Math.signum(delta), 0, Math.max(0, (s.samples.size() + 9) / 10 - s.sampleRows()));
        else if (s.view == 3 && s.hit(mx, my, PAD, 62, s.shell.width - 16, s.effectRows() * 24))
            s.scroll = Math.clamp(s.scroll - (int)Math.signum(delta), 0, Math.max(0, s.choices().size() - s.effectRows()));
        return true;
    }
    public static boolean handleKey(Screen screen, int key, int scan, int modifiers) {
        if (!isOpenOn(screen) || key != 256) return false;
        current.back(); return true;
    }
    public static boolean handleChar(Screen screen, char c, int modifiers) { return false; }
    public static Rect2i filterDropArea(Screen screen) {
        if (!isOpenOn(screen)) return null;
        return current.view == 1 ? current.shell.rect(PAD, WELL_Y, WELL_W, WELL_H)
                : current.view == 2 ? current.shell.rect(PAD, 38, current.shell.width - 16, 18) : null;
    }
    public static boolean acceptsMarker(Screen screen, ItemStack stack) {
        return filterDropArea(screen) != null && FoodBuffs.acceptsSample(stack, Minecraft.getInstance().player, current.view == 2);
    }
    public static boolean dropMarker(Screen screen, ItemStack stack) {
        if (!acceptsMarker(screen, stack)) return false;
        current.configure(current.view == 2 ? "feed_buff_add" : "feed_add", CraftResource.item(stack).wire(), 0); return true;
    }
    @SubscribeEvent public static void logout(net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent.LoggingOut event) { current = null; feeding = empty(); }
    @SubscribeEvent public static void render(ScreenEvent.Render.Post event) {
        if (isOpenOn(event.getScreen())) current.render(event.getGuiGraphics(),
                (int)current.shell.mouseX(event.getMouseX()), (int)current.shell.mouseY(event.getMouseY()));
    }
    @SubscribeEvent public static void closing(ScreenEvent.Closing event) {
        if (current != null && current.screen == event.getScreen()) { current.shell.close(); current = null; }
    }
    @SubscribeEvent public static void hud(net.neoforged.neoforge.client.event.RenderGuiEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.screen != null || mc.options.hideGui || !eating()) return;
        var g = event.getGuiGraphics(); int x = 8, y = g.guiHeight() - 32;
        AeUi.hintPanel(g, x, y, 114, 24, AeUi.ACCENT); g.renderItem(feeding.food(), x + 4, y + 4);
        g.fill(x + 25, y + 10, x + 106, y + 14, AeUi.SUNK);
        g.fill(x + 25, y + 10, x + 25 + (int)(81 * progress()), y + 14, AeUi.ACCENT);
    }
    private static double progress() { return feeding.duration() <= 0 ? 0 : Math.clamp(1d - (double)feeding.remaining() / feeding.duration(), 0, 1); }
    private static String label(String suffix) { return Component.translatable("gui.recursivecraft.feeding." + suffix).getString(); }

    private static final class Session {
        final AbstractContainerScreen<?> screen;
        JoinedUpgradeSidecar shell;
        NetworkLinkerUpgradePayloads.State state;
        boolean open, captured, moved;
        int view, scroll, left, top, dragged = -1;
        double dragStart, dragY;
        String editFood = "";
        List<FeedingBuffRule> dragRules = List.of();
        List<ItemStack> samples = List.of();
        String pendingEdit = "";
        ArrayList<Integer> order;
        Session(AbstractContainerScreen<?> screen, NetworkLinkerUpgradePayloads.State state) {
            this.screen = screen; this.state = state; shell = new JoinedUpgradeSidecar(screen, HEIGHT);
            shell.feedingWindowFit = true;
        }
        int visibleRows() { return Math.max(1, Math.min(6, feeding.rules().size())); }
        int effectRows() { return Math.max(1, Math.min(6, choices().size())); }
        int sampleRows() { return Math.max(1, Math.min(4, (samples.size() + 9) / 10)); }
        void page(int next) {
            shell.close(); view = next; scroll = 0; dragged = -1; order = null;
            if (next == 4) {
                var unique = new LinkedHashMap<String, ItemStack>();
                var foods = new ArrayList<ItemStack>();
                if (screen instanceof NativeSmeltingTerminal terminal) foods.addAll(terminal.recursivecraft$foodSamples());
                foods.addAll(Minecraft.getInstance().player.getInventory().items);
                for (var food : foods) if (!food.isEmpty() && !FoodBuffs.maintainable(food, Minecraft.getInstance().player).isEmpty())
                    unique.putIfAbsent(CraftResource.item(food).wire(), food.copyWithCount(1));
                samples = unique.values().stream().sorted(Comparator.comparing(s -> s.getHoverName().getString())).limit(512).toList();
            }
            int width = next == 4 ? 196 : next >= 2 ? 224 : 176;
            int height = next == 0 ? HEIGHT : next == 1 ? 200 : next == 2 ? FeedingRuleLayout.panelHeight(visibleRows()) : next == 4 ? 44 + sampleRows() * 18 : 100 + effectRows() * 24;
            shell = new JoinedUpgradeSidecar(screen, width, height);
            shell.feedingWindowFit = true;
            shell.show();
            relayout(screen); layout();
        }
        void updated() {
            if (order != null && dragged < 0) {
                var expected = order.stream().map(i -> dragRules.get(i).food()).toList();
                if (expected.equals(feeding.rules().stream().map(FeedingBuffRule::food).toList())) order = null;
            }
            if (view == 3 && ruleIndex() < 0) page(2);
            if (view == 2 && shell.height != FeedingRuleLayout.panelHeight(visibleRows()) && dragged < 0) page(2);
            if (!pendingEdit.isEmpty() && feeding.rules().stream().anyMatch(r -> r.food().equals(pendingEdit))) {
                editFood = pendingEdit; pendingEdit = ""; page(3);
            }
        }
        void layout() { var g = shell.layout(); left = g.x(); top = g.y(); }
        int fx(int x) { return left + 1 + x; } int fy(int y) { return top + 1 + y; }
        boolean hit(double mx, double my, int x, int y, int w, int h) { layout(); return mx >= fx(x) && mx < fx(x) + w && my >= fy(y) && my < fy(y) + h; }
        void configure(String action, String value, int number) { PacketDistributor.sendToServer(new NetworkLinkerUpgradePayloads.Configure("feeding", action, value, number)); }
        void send(String action, String value, int number) { UpgradeClickSound.play(); configure(action, value, number); }
        void back() { UpgradeClickSound.play(); if (view == 0) closeOn(screen); else page(view >= 3 ? 2 : 0); }
        int ruleIndex() { for (int i = 0; i < feeding.rules().size(); i++) if (feeding.rules().get(i).food().equals(editFood)) return i; return -1; }
        ItemStack sample(String wire) { var r = CraftResource.parse(wire); return r == null || Minecraft.getInstance().level == null ? ItemStack.EMPTY : r.itemStack(Minecraft.getInstance().level.registryAccess()); }
        List<net.minecraft.world.effect.MobEffectInstance> choices() { return FoodBuffs.maintainable(sample(editFood), Minecraft.getInstance().player); }
        int buttonWidth(String key) { return JoinedUpgradeSidecar.buttonWidth(key); }
        boolean buttonHit(double x, double y, int px, int py, String key) { return hit(x, y, px, py, buttonWidth(key), 18); }
        boolean toggleHit(double x, double y, String key, int py) { return hit(x, y, toggleX(key), py, 34, 24); }
        boolean click(double mx, double my, int button) {
            layout(); if (!shell.inside(mx, my)) return false;
            captured = true;
            if (button != 0) return true;
            if (hit(mx, my, shell.width - 19, -6, 18, 20)) { back(); return true; }
            if (view == 0) {
                if (toggleHit(mx, my, "gui.recursivecraft.compact.feeding_enabled", TOGGLE_Y)) send("feeding", Integer.toString(state.feedStrategy()), state.feedEnabled() ? 0 : 1);
                else if (hit(mx, my, 168 - strategyWidth(), STRATEGY_Y, strategyWidth(), 18)) send("feeding", Integer.toString((state.feedStrategy() + 1) % 4), state.feedEnabled() ? 1 : 0);
                else if (toggleHit(mx, my, "gui.recursivecraft.feeding.buff_enabled", BUFF_Y)) send("feed_buff", "", feeding.buffEnabled() ? 0 : 1);
                else if (toggleHit(mx, my, "gui.recursivecraft.feeding.totem_enabled", TOTEM_Y)) send("feed_totem", "", feeding.totemEnabled() ? 0 : 1);
                else if (buttonHit(mx, my, rulesButtonX(), RULES_Y, "gui.recursivecraft.feeding.rules")) { UpgradeClickSound.play(); page(2); }
                else if (buttonHit(mx, my, PAD, SETTINGS_Y, "gui.recursivecraft.feeding.settings_button")) { UpgradeClickSound.play(); page(1); }
                else if (buttonHit(mx, my, allButtonX(), ALL_Y, actionKey())) send(eating() || feeding.batch() ? "feed_stop" : "feed_all", "", 0);
            } else if (view == 1) {
                if (toggleHit(mx, my, "gui.recursivecraft.feeding.avoid_harmful", HARMFUL_Y)) send("feed_harmful", "", feeding.avoidHarmful() ? 0 : 1);
                else if (toggleHit(mx, my, "gui.recursivecraft.feeding.protect_rare", RARE_Y)) send("feed_rare", "", feeding.protectRare() ? 0 : 1);
                else if (hit(mx, my, 100, RESERVE_Y, 22, 18)) send("feed_reserve", "", Math.max(0, feeding.reserve() - (Screen.hasShiftDown() ? 8 : 1)));
                else if (hit(mx, my, 146, RESERVE_Y, 22, 18)) send("feed_reserve", "", Math.min(64, feeding.reserve() + (Screen.hasShiftDown() ? 8 : 1)));
                else if (hit(mx, my, 168 - modeWidth(), MODE_Y, modeWidth(), 18)) send("feed_mode", "", state.feedWhitelist() ? 0 : 1);
                else if (hit(mx, my, PAD, WELL_Y, WELL_W, WELL_H)) {
                    if (!screen.getMenu().getCarried().isEmpty()) { UpgradeClickSound.play(); PacketDistributor.sendToServer(new NetworkLinkerUpgradePayloads.PlaceCarried("feeding", "filter", 0)); }
                    else {
                        int col = (int)(mx - fx(PAD) - 1) / 18, row = (int)(my - fy(WELL_Y) - 1) / 18;
                        int index = (scroll + row) * COLS + col;
                        if (col >= 0 && col < COLS && row >= 0 && row < ROWS && index < state.feedFilter().size()) send("feed_remove", "", index);
                    }
                }
            } else if (view == 2) {
                if (order != null && dragged < 0) return true;
                if (hit(mx, my, PAD, 38, shell.width - 16, 18)) {
                    if (!screen.getMenu().getCarried().isEmpty()) { UpgradeClickSound.play(); PacketDistributor.sendToServer(new NetworkLinkerUpgradePayloads.PlaceCarried("feeding", "buff", 0)); }
                    else { UpgradeClickSound.play(); page(4); }
                } else {
                    int visibleIndex = FeedingRuleLayout.index(my - fy(0));
                    int index = scroll + visibleIndex;
                    if (hit(mx, my, PAD, 62, shell.width - 16, visibleRows() * FeedingRuleLayout.STRIDE) && visibleIndex >= 0 && index >= 0 && index < feeding.rules().size()) {
                        if (hit(mx, my, ruleToggleX(feeding.rules().get(index)), FeedingRuleLayout.y(index - scroll), 34, FeedingRuleLayout.TOGGLE_HEIGHT)) send("feed_buff_toggle", "", index);
                        else {
                            UpgradeClickSound.play(); dragged = index; dragStart = my; dragY = (index - scroll) * FeedingRuleLayout.STRIDE; moved = false;
                            dragRules = List.copyOf(feeding.rules()); order = new ArrayList<>();
                            for (int i = 0; i < dragRules.size(); i++) order.add(i);
                        }
                    }
                }
            } else if (view == 4) {
                if (hit(mx, my, PAD, 38, 180, sampleRows() * 18)) {
                    int col = (int)(mx - fx(PAD)) / 18, row = (int)(my - fy(38)) / 18;
                    int index = (scroll + row) * 10 + col;
                    if (index >= 0 && index < samples.size()) {
                        pendingEdit = CraftResource.item(samples.get(index)).wire(); send("feed_buff_add", pendingEdit, 0);
                    }
                }
            } else if (view == 3) {
                int index = ruleIndex(); if (index < 0) return true;
                if (buttonHit(mx, my, PAD, shell.height - 28, "gui.recursivecraft.feeding.remove_rule")) send("feed_buff_remove", "", index);
                else {
                    int choice = scroll + (int)(my - fy(62)) / 24;
                    if (hit(mx, my, PAD, 62, shell.width - 16, effectRows() * 24) && choice >= 0 && choice < choices().size())
                        send("feed_buff_effect", FoodBuffs.id(choices().get(choice)), index);
                }
            }
            return true;
        }
        void drag(double my) {
            if (dragged < 0 || order == null) return;
            if (Math.abs(my - dragStart) > 3) moved = true;
            dragY = Math.clamp(my - fy(FeedingRuleLayout.TOP) - FeedingRuleLayout.HEIGHT / 2d, 0, (visibleRows() - 1) * FeedingRuleLayout.STRIDE);
            int target = Math.clamp(scroll + (int)Math.round(dragY / FeedingRuleLayout.STRIDE), 0, order.size() - 1);
            int from = order.indexOf(dragged);
            if (from != target) { order.remove(from); order.add(target, dragged); }
        }
        void release(int button) {
            if (dragged < 0 || button != 0) return;
            int row = dragged; dragged = -1;
            if (moved) configure("feed_buff_order", order.stream().map(String::valueOf).collect(java.util.stream.Collectors.joining(",")), 0);
            else { editFood = dragRules.get(row).food(); page(3); }
        }
        int strategyWidth() { return JoinedUpgradeSidecar.buttonWidth("gui.recursivecraft.linker_upgrade.feed_strategy_0", "gui.recursivecraft.linker_upgrade.feed_strategy_1", "gui.recursivecraft.linker_upgrade.feed_strategy_2", "gui.recursivecraft.linker_upgrade.feed_strategy_3"); }
        int modeWidth() { return JoinedUpgradeSidecar.buttonWidth("gui.recursivecraft.linker_upgrade.whitelist", "gui.recursivecraft.linker_upgrade.blacklist"); }
        void text(GuiGraphics g, String key, int x, int y) { JoinedUpgradeSidecar.drawText(g, Component.translatable(key).getString(), fx(x), fy(y), AeUi.TEXT); }
        void plain(GuiGraphics g, String value, int x, int y, int width, int color) { var font = Minecraft.getInstance().font; JoinedUpgradeSidecar.drawText(g, font.plainSubstrByWidth(value, width), fx(x), fy(y), color); }
        void button(GuiGraphics g, int mx, int my, int x, int y, String key) { button(g, mx, my, x, y, buttonWidth(key), key); }
        void button(GuiGraphics g, int mx, int my, int x, int y, int w, String key) {
            var font = Minecraft.getInstance().font; boolean hover = hit(mx, my, x, y, w, 18);
            AeUi.button(g, fx(x), fy(y), w, 18, hover);
            String value = Component.translatable(key).getString();
            g.drawString(font, value, fx(x) + (w - font.width(value)) / 2, fy(y + 3), AeUi.buttonText(hover, true), false);
        }
        void toggle(GuiGraphics g, int mx, int my, String key, int y, boolean on) {
            text(g, key, PAD, y + 6); JoinedUpgradeSidecar.toggleRow(g, fx(toggleX(key)), fy(y), on, toggleHit(mx, my, key, y));
        }
        void render(GuiGraphics g, int mx, int my) {
            layout(); shell.begin(g);
            var font = Minecraft.getInstance().font;
            g.renderItem((view >= 2 ? Items.SUSPICIOUS_STEW : Items.GOLDEN_APPLE).getDefaultInstance(), fx(PAD), fy(10));
            text(g, view == 0 ? "gui.recursivecraft.linker_upgrade.feeding" : "gui.recursivecraft.feeding." + (view == 1 ? "settings" : view == 2 ? "rules" : view == 4 ? "select_food" : "edit_rule"), 30, JoinedUpgradeSidecar.headerTextY(10));
            JoinedUpgradeSidecar.returnButton(g, fx(shell.width - 19), fy(-6), hit(mx, my, shell.width - 19, -6, 18, 20));
            g.fill(fx(PAD), fy(33), fx(shell.width - PAD), fy(34), AeUi.HILITE);
            if (view == 0) {
                toggle(g, mx, my, "gui.recursivecraft.compact.feeding_enabled", TOGGLE_Y, state.feedEnabled());
                text(g, "gui.recursivecraft.compact.feed_strategy", PAD, STRATEGY_Y + 5);
                button(g, mx, my, 168 - strategyWidth(), STRATEGY_Y, strategyWidth(), "gui.recursivecraft.linker_upgrade.feed_strategy_" + state.feedStrategy());
                toggle(g, mx, my, "gui.recursivecraft.feeding.buff_enabled", BUFF_Y, feeding.buffEnabled());
                button(g, mx, my, rulesButtonX(), RULES_Y, "gui.recursivecraft.feeding.rules");
                toggle(g, mx, my, "gui.recursivecraft.feeding.totem_enabled", TOTEM_Y, feeding.totemEnabled());
                button(g, mx, my, PAD, SETTINGS_Y, "gui.recursivecraft.feeding.settings_button");
                button(g, mx, my, allButtonX(), ALL_Y, actionKey());
                g.fill(fx(PAD), fy(110), fx(168), fy(111), AeUi.HILITE);
                g.fill(fx(PAD), fy(144), fx(168), fy(145), AeUi.HILITE);
                if (eating()) {
                    g.renderItem(feeding.food(), fx(PAD), fy(176));
                    plain(g, feeding.food().getHoverName().getString(), 30, 176, 138, AeUi.TEXT);
                    g.fill(fx(30), fy(188), fx(168), fy(192), AeUi.SUNK);
                    g.fill(fx(30), fy(188), fx(30) + (int)(138 * progress()), fy(192), AeUi.ACCENT);
                } else if (Minecraft.getInstance().player != null) text(g, Component.translatable("gui.recursivecraft.feeding.bars", Minecraft.getInstance().player.getFoodData().getFoodLevel()).getString(), PAD, 180);
                if (hit(mx, my, PAD, BUFF_Y, 160, 24)) tip(g, mx, my, label("buff_tip"));
                else if (hit(mx, my, PAD, TOTEM_Y, 160, 24)) tip(g, mx, my, label("totem_tip"));
                else if (hit(mx, my, PAD, STRATEGY_Y, 160, 18)) tip(g, mx, my, label("strategy_" + state.feedStrategy()));
            } else if (view == 1) {
                toggle(g, mx, my, "gui.recursivecraft.feeding.avoid_harmful", HARMFUL_Y, feeding.avoidHarmful());
                toggle(g, mx, my, "gui.recursivecraft.feeding.protect_rare", RARE_Y, feeding.protectRare());
                text(g, "gui.recursivecraft.feeding.reserve", PAD, RESERVE_Y + 5);
                button(g, mx, my, 100, RESERVE_Y, 22, "gui.recursivecraft.feeding.minus");
                button(g, mx, my, 146, RESERVE_Y, 22, "gui.recursivecraft.feeding.plus");
                String n = Integer.toString(feeding.reserve()); g.drawString(font, n, fx(134) - font.width(n) / 2, fy(RESERVE_Y + 5), AeUi.TEXT, false);
                text(g, "gui.recursivecraft.compact.feed_filter", PAD, MODE_Y + 5);
                button(g, mx, my, 168 - modeWidth(), MODE_Y, modeWidth(), state.feedWhitelist() ? "gui.recursivecraft.linker_upgrade.whitelist" : "gui.recursivecraft.linker_upgrade.blacklist");
                AeUi.wellFrame(g, fx(PAD), fy(WELL_Y), WELL_W, WELL_H);
                for (int i = scroll * COLS; i < state.feedFilter().size() && i < (scroll + ROWS) * COLS; i++) {
                    int x = PAD + 1 + i % COLS * 18, y = WELL_Y + 1 + (i / COLS - scroll) * 18;
                    AeUi.slotFrame(g, fx(x), fy(y), AeUi.PANEL); UpgradeResourceIcons.draw(g, state.feedFilter().get(i), fx(x + 1), fy(y + 1));
                    if (hit(mx, my, x, y, 18, 18)) g.renderTooltip(font, sample(state.feedFilter().get(i)), mx, my);
                }
                AeUi.wellScrollbar(g, fx(PAD), fy(WELL_Y), WELL_W, WELL_H, ROWS, scroll, Math.max(ROWS, (state.feedFilter().size() + 7) / 8));
                if (hit(mx, my, PAD, HARMFUL_Y, 160, 24)) tip(g, mx, my, label("harmful_tip"));
                else if (hit(mx, my, PAD, RARE_Y, 160, 24)) tip(g, mx, my, label("rare_tip"));
                else if (hit(mx, my, PAD, RESERVE_Y, 160, 18)) tip(g, mx, my, label("reserve_tip"));
            } else if (view == 2) {
                button(g, mx, my, PAD, 38, "gui.recursivecraft.feeding.add_rule");
                if (hit(mx, my, PAD, 38, shell.width - 16, 18)) tip(g, mx, my, label("sample_tip"));
                var rows = order == null ? feeding.rules() : order.stream().map(dragRules::get).toList();
                for (int i = scroll; i < rows.size() && i < scroll + visibleRows(); i++) {
                    var rule = rows.get(i);
                    if (dragged >= 0 && rule.equals(dragRules.get(dragged))) continue;
                    row(g, mx, my, rule, i + 1, FeedingRuleLayout.y(i - scroll), false);
                }
                if (dragged >= 0) row(g, mx, my, dragRules.get(dragged), order.indexOf(dragged) + 1, FeedingRuleLayout.TOP + (int)dragY, true);
                AeUi.wellScrollbar(g, fx(PAD), fy(62), shell.width - 16, visibleRows() * FeedingRuleLayout.STRIDE, visibleRows(), scroll, Math.max(visibleRows(), rows.size()));
            } else if (view == 4) {
                for (int i = scroll * 10; i < samples.size() && i < (scroll + sampleRows()) * 10; i++) {
                    int x = PAD + i % 10 * 18, y = 38 + (i / 10 - scroll) * 18;
                    AeUi.slotFrame(g, fx(x), fy(y), AeUi.PANEL); g.renderItem(samples.get(i), fx(x + 1), fy(y + 1));
                    if (hit(mx, my, x, y, 18, 18)) g.renderTooltip(font, samples.get(i), mx, my);
                }
                AeUi.wellScrollbar(g, fx(PAD), fy(38), 180, sampleRows() * 18, sampleRows(), scroll, Math.max(sampleRows(), (samples.size() + 9) / 10));
            } else {
                int index = ruleIndex();
                if (index >= 0) {
                    var rule = feeding.rules().get(index); var sample = sample(rule.food());
                    g.renderItem(sample, fx(PAD), fy(40)); plain(g, sample.getHoverName().getString(), 30, 43, shell.width - 40, AeUi.TEXT);
                    var choices = choices();
                    for (int i = scroll; i < choices.size() && i < scroll + effectRows(); i++) {
                        var effect = choices.get(i); int y = 62 + (i - scroll) * 24;
                        plain(g, Component.translatable(effect.getDescriptionId()).getString(), PAD, y + 6, shell.width - 65, AeUi.TEXT);
                        String effectLabel = font.plainSubstrByWidth(Component.translatable(effect.getDescriptionId()).getString(), shell.width - 65);
                        JoinedUpgradeSidecar.toggleRow(g, fx(PAD + font.width(effectLabel) + 8 - 11), fy(y), rule.effects().contains(FoodBuffs.id(effect)), hit(mx, my, PAD, y, shell.width - 16, 24));
                        if (hit(mx, my, PAD, y, shell.width - 16, 24)) tip(g, mx, my, Component.translatable(effect.getDescriptionId()).getString() + " " + (effect.getAmplifier() + 1) + " · " + effect.getDuration() / 20 + "s");
                    }
                    AeUi.wellScrollbar(g, fx(PAD), fy(62), shell.width - 16, effectRows() * 24, effectRows(), scroll, Math.max(effectRows(), choices.size()));
                    button(g, mx, my, PAD, shell.height - 28, "gui.recursivecraft.feeding.remove_rule");
                }
            }
            shell.end(g);
        }
        String ruleLabel(FeedingBuffRule rule) { return Minecraft.getInstance().font.plainSubstrByWidth(sample(rule.food()).getHoverName().getString(), FeedingRuleLayout.titleWidth(shell.width)); }
        int ruleToggleX(FeedingBuffRule rule) { return FeedingRuleLayout.toggleX(shell.width); }
        void row(GuiGraphics g, int mx, int my, FeedingBuffRule rule, int rank, int y, boolean held) {
            var font = Minecraft.getInstance().font; boolean hover = held || hit(mx, my, PAD, y, shell.width - 16, FeedingRuleLayout.HEIGHT);
            g.pose().pushPose(); if (held) g.pose().translate(0, 0, 20);
            if (held) g.fill(fx(PAD), fy(y), fx(shell.width - PAD), fy(y + FeedingRuleLayout.HEIGHT), AeUi.PANEL);
            plain(g, rank + ".", 13, y + 10, 20, AeUi.TEXT); var food = sample(rule.food()); g.renderItem(food, fx(32), fy(y + 6));
            plain(g, ruleLabel(rule), FeedingRuleLayout.TITLE_X, y + FeedingRuleLayout.TITLE_Y, FeedingRuleLayout.titleWidth(shell.width), AeUi.TEXT);
            int index = feeding.rules().indexOf(rule);
            String status = index >= 0 && index < feeding.statuses().size() ? feeding.statuses().get(index) : "waiting";
            var key = net.minecraft.resources.ResourceLocation.tryParse(rule.effects().getFirst());
            var effect = key == null ? null : net.minecraft.core.registries.BuiltInRegistries.MOB_EFFECT.get(key);
            String summary = (effect == null ? rule.effects().getFirst() : Component.translatable(effect.getDescriptionId()).getString()) + " · " + label("status." + status);
            AeUi.textFieldFrame(g, fx(FeedingRuleLayout.TITLE_X), fy(y + FeedingRuleLayout.EFFECT_Y),
                    FeedingRuleLayout.effectWidth(shell.width), FeedingRuleLayout.EFFECT_HEIGHT, false);
            plain(g, summary, FeedingRuleLayout.TITLE_X + 4, y + FeedingRuleLayout.SUMMARY_Y,
                    FeedingRuleLayout.effectWidth(shell.width) - 8, AeUi.HILITE);
            JoinedUpgradeSidecar.toggleRow(g, fx(ruleToggleX(rule)), fy(y), rule.enabled(), hit(mx, my, ruleToggleX(rule), y, 34, FeedingRuleLayout.TOGGLE_HEIGHT));
            if (!held && hover) tip(g, mx, my, summary + "\n" + label("rule_tip"));
            g.pose().popPose();
        }
        void tip(GuiGraphics g, int mx, int my, String value) { g.renderTooltip(Minecraft.getInstance().font, Minecraft.getInstance().font.split(Component.literal(value), 210), mx, my); }
    }
}

