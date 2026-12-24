package dev.recursivecraft.mixin;

import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.AEKeyType;
import appeng.api.stacks.AEKeyTypes;
import appeng.client.gui.me.common.MEStorageScreen;
import appeng.client.gui.me.common.Repo;
import appeng.client.gui.me.common.RepoSlot;
import appeng.client.gui.style.TerminalStyle;
import appeng.client.gui.widgets.AETextField;
import appeng.menu.me.common.GridInventoryEntry;
import appeng.menu.me.common.MEStorageMenu;
import appeng.util.prioritylist.IPartitionList;
import dev.recursivecraft.client.NativeSmeltingTerminal;
import dev.recursivecraft.client.NativeSmeltingTerminalPanel;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import dev.recursivecraft.integration.ae2.ExperienceFluidCompat;
import dev.recursivecraft.network.CraftlinePayloads;
import dev.recursivecraft.network.NetworkLinkerUpgradePayloads;
import dev.recursivecraft.runtime.CraftResource;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.neoforged.neoforge.network.PacketDistributor;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Native AE repository integration shared by every linker upgrade drawer. */
@Mixin(value = MEStorageScreen.class, remap = false)
public abstract class MeStorageScreenCtrlClickMixin implements NativeSmeltingTerminal {
    private static final String UNEATEN = "#uneaten_food";
    @Shadow @Final private AETextField searchField;
    @Shadow @Final protected Repo repo;
    @Shadow @Final private TerminalStyle style;
    @Shadow private int rows;
    @Unique private String recursivecraft$upgradePage = "";
    @Unique private int recursivecraft$upgradeRefresh;
    @Unique private IPartitionList recursivecraft$previousPartition;
    @Unique private Map<AEKeyType, Boolean> recursivecraft$previousKeyTypes;
    @Unique private dev.recursivecraft.client.UpgradeInventoryPartition recursivecraft$upgradePartition;
    @Unique private NetworkLinkerUpgradePayloads.State recursivecraft$upgradeState;
    @Unique private int recursivecraft$fullWidth;
    @Unique private String recursivecraft$timePreviousSearch;
    @Override public void recursivecraft$inventoryUpdated(Repo source) {
        if (source == repo && recursivecraft$isUpgradeOpen()) recursivecraft$pruneAndPromote();
    }

    @Override
    public void recursivecraft$openUpgrade(String page) {
        if (page == null) return;
        if(recursivecraft$upgradePage.equals("acceleration")&&!page.equals("acceleration")&&recursivecraft$timePreviousSearch!=null){
            searchField.setValue(recursivecraft$timePreviousSearch);repo.setSearchString(recursivecraft$timePreviousSearch);recursivecraft$timePreviousSearch=null;
        }
        if(page.equals("acceleration")&&!recursivecraft$upgradePage.equals("acceleration")){
            recursivecraft$timePreviousSearch=searchField.getValue();searchField.setValue("");repo.setSearchString("");
        }
        if (page.isBlank()) {
            if (!recursivecraft$isUpgradeOpen()) return;
            recursivecraft$upgradePage = "";
            recursivecraft$upgradeState = null;
            recursivecraft$upgradePartition = null;
            repo.setPartitionList(recursivecraft$previousPartition);
            MEStorageScreen<?> screen = (MEStorageScreen<?>)(Object)this;
            if (recursivecraft$previousKeyTypes != null)
                recursivecraft$previousKeyTypes.forEach(screen.getMenu()::selectKeyType);
            repo.updateView();
            screen.resize(screen.getMinecraft(),screen.width,screen.height);
            return;
        }
        if (recursivecraft$upgradePage.isEmpty()) {
            recursivecraft$previousPartition =
                    ((RepoPartitionAccessor) (Object) repo).recursivecraft$getPartitionList();
            MEStorageMenu menu = ((MEStorageScreen<?>) (Object) this).getMenu();
            recursivecraft$previousKeyTypes = new HashMap<>(menu.getClientKeyTypeSelection().keyTypes());
        }
        recursivecraft$upgradePage = page;
        recursivecraft$upgradeState = null;
        recursivecraft$upgradePartition = new dev.recursivecraft.client.UpgradeInventoryPartition(page);
        repo.setPartitionList(recursivecraft$upgradePartition);
        recursivecraft$selectKeyTypes(page);
        repo.updateView();
        recursivecraft$pruneAndPromote();
        recursivecraft$upgradeRefresh = 0;
        PacketDistributor.sendToServer(new NetworkLinkerUpgradePayloads.Request(page));
        {
            MEStorageScreen<?> screen = (MEStorageScreen<?>) (Object) this;
            screen.resize(screen.getMinecraft(), screen.width, screen.height);
        }
    }

    @Override public void recursivecraft$refreshTime(){if(recursivecraft$upgradePage.equals("acceleration"))repo.updateView();}
    @Override public java.util.List<ItemStack> recursivecraft$foodSamples() {
        return repo.getAllEntries().stream().filter(e -> e.getStoredAmount() > 0)
                .map(e -> e.getWhat() instanceof appeng.api.stacks.AEItemKey key ? key.toStack(1) : ItemStack.EMPTY)
                .filter(s -> dev.recursivecraft.runtime.FoodBuffs.isConsumable(s, Minecraft.getInstance().player)).toList();
    }
    @Override public boolean recursivecraft$isUpgradeOpen() { return !recursivecraft$upgradePage.isEmpty(); }
    @Override public String recursivecraft$upgradePage() { return recursivecraft$upgradePage; }
    @Override public int recursivecraft$upgradePanelTop() {
        return ((MEStorageScreen<?>) (Object) this).getGuiTop()
                + style.getHeader().getSrcHeight()
                + Math.max(2, rows) * style.getRow().getSrcHeight();
    }
    @Override public void recursivecraft$updateUpgrade(NetworkLinkerUpgradePayloads.State state) {
        if (recursivecraft$upgradePage.equals(state.page())) {
            recursivecraft$upgradeState = state;
            recursivecraft$pruneAndPromote();
        }
    }
    @Override public NetworkLinkerUpgradePayloads.State recursivecraft$upgradeState() {
        return recursivecraft$upgradeState;
    }

    @Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true)
    private void recursivecraft$physicalClick(double x, double y, int button,
            org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Boolean> callback) {
        if (dev.recursivecraft.client.TerminalSidecarPanel.handleClick((MEStorageScreen<?>) (Object) this, x, y, button)) { callback.setReturnValue(true); return; }

        // 磁铁升级面板：挂在终端右边的附加面板，输入必须走这里 —— AE 覆盖了 mouseClicked，
        // 靠 ScreenEvent.*.Pre 的写法收不到点击（实测整个面板全哑）。
        if (dev.recursivecraft.client.FeedingUpgradePanel.handleClick(
                (MEStorageScreen<?>) (Object) this, x, y, button)) {
            callback.setReturnValue(true);
            return;
        }
        if (dev.recursivecraft.client.MagnetUpgradePanel.handleClick(
                (MEStorageScreen<?>) (Object) this, x, y, button)) {
            callback.setReturnValue(true);
            return;
        }
        // 照明升级是同一套附加面板骨架（终端右边那块侧车），输入走同一条注入。
        if (dev.recursivecraft.client.LightingUpgradePanel.handleClick(
                (MEStorageScreen<?>) (Object) this, x, y, button)) {
            callback.setReturnValue(true);
            return;
        }
        if (dev.recursivecraft.client.ExperienceUpgradePanel.handleClick(
                (MEStorageScreen<?>) (Object) this, x, y, button)) {
            callback.setReturnValue(true);
            return;
        }
        if (dev.recursivecraft.client.AccelerationUpgradePanel.handleClick(
                (MEStorageScreen<?>) (Object) this, x, y, button)) {
            callback.setReturnValue(true);
            return;
        }
        if (dev.recursivecraft.client.FluidUpgradePanel.handleClick(
                (MEStorageScreen<?>) (Object) this, x, y, button)) {
            callback.setReturnValue(true);
            return;
        }
        if (dev.recursivecraft.client.PowerInfoPanel.handleClick(
                (MEStorageScreen<?>) (Object) this, x, y, button)) {
            callback.setReturnValue(true);
            return;
        }
        if (!recursivecraft$isUpgradeOpen()) return;
        MEStorageScreen<?> screen = (MEStorageScreen<?>)(Object)this;
        Slot slot = screen.getSlotUnderMouse();
        if (!(slot instanceof RepoSlot repoSlot)
                || x < screen.getGuiLeft()+slot.x || x >= screen.getGuiLeft()+slot.x+16
                || y < screen.getGuiTop()+slot.y || y >= screen.getGuiTop()+slot.y+16) return;
        if ((button == 0 || button == 1) && !screen.getMenu().getCarried().isEmpty()) {
            screen.getMenu().handleInteraction(-1, button == 1 ? appeng.helpers.InventoryAction.SPLIT_OR_PLACE_SINGLE
                    : appeng.helpers.InventoryAction.PICKUP_OR_SET_DOWN);
            callback.setReturnValue(true); return;
        }
        var entry = repoSlot.getEntry();
        if(button==2 && entry!=null && recursivecraft$upgradePage.equals("smelting")
                && screen.getMenu().getCarried().isEmpty()
                && dev.recursivecraft.client.SmeltingUpgradePanel.selectKey(entry.getWhat())) {
            callback.setReturnValue(true);return;
        }
        if(entry!=null&&recursivecraft$upgradePage.equals("acceleration")){
            boolean time=dev.recursivecraft.client.AccelerationUpgradeClient.isTime(entry.getWhat());
            boolean fluid=dev.recursivecraft.client.AccelerationUpgradeClient.isFluid(entry.getWhat());
            if(button==2&&(time||fluid)){dev.recursivecraft.client.UpgradeClickSound.play();dev.recursivecraft.client.AccelerationUpgradeClient.source(fluid);callback.setReturnValue(true);return;}
            if(time){callback.setReturnValue(true);return;}
        }
        if (button == 2 && entry != null && entry.getStoredAmount() > 0
                && screen.getMenu().getCarried().isEmpty()
                && java.util.Set.of("fluid","lighting","magnet","feeding").contains(recursivecraft$upgradePage)) {
            var resource = recursivecraft$resource(entry.getWhat());
            if (resource != null) {
                PacketDistributor.sendToServer(new NetworkLinkerUpgradePayloads.Configure(
                        recursivecraft$upgradePage,"mark",resource.wire(),0));
                callback.setReturnValue(true);
            }
        }
    }

    // 注意：鼠标「拖动 / 松手」不能在这里注入 —— 这两个方法 MEStorageScreen 没声明（是继承来的），
    // mixin 会静默跳过（配置 required:false），滑条就永远发不出值。它们改注入在 Screen 上，
    // 见 ScreenMagnetPanelInputMixin。
    @Inject(method = "mouseScrolled", at = @At("HEAD"), cancellable = true)
    private void recursivecraft$magnetPanelScroll(double x, double y, double scrollX, double scrollY,
                                                  CallbackInfoReturnable<Boolean> callback) {
        if (dev.recursivecraft.client.TerminalSidecarPanel.handleScroll((MEStorageScreen<?>) (Object) this, x, y, scrollY)) { callback.setReturnValue(true); return; }

        if (dev.recursivecraft.client.FeedingUpgradePanel.handleScroll(
                (MEStorageScreen<?>) (Object) this, x, y, scrollY)) {
            callback.setReturnValue(true);
        }
        if (dev.recursivecraft.client.MagnetUpgradePanel.handleScroll(
                (MEStorageScreen<?>) (Object) this, x, y, scrollY)) {
            callback.setReturnValue(true);
        }
        if (dev.recursivecraft.client.PowerInfoPanel.handleScroll(
                (MEStorageScreen<?>) (Object) this, x, y, scrollY)) {
            callback.setReturnValue(true);
        }
    }

    @Inject(method = "charTyped", at = @At("HEAD"), cancellable = true)
    private void recursivecraft$magnetPanelChar(char codePoint, int modifiers,
                                                CallbackInfoReturnable<Boolean> callback) {
        if (dev.recursivecraft.client.TerminalSidecarPanel.handleChar((MEStorageScreen<?>) (Object) this, codePoint, modifiers)) { callback.setReturnValue(true); return; }

        if (dev.recursivecraft.client.PowerInfoPanel.handleChar(
                (MEStorageScreen<?>) (Object) this, codePoint, modifiers)) {
            callback.setReturnValue(true);
            return;
        }
        if (dev.recursivecraft.client.FeedingUpgradePanel.handleChar(
                (MEStorageScreen<?>) (Object) this, codePoint, modifiers)) {
            callback.setReturnValue(true);
            return;
        }
        if (dev.recursivecraft.client.MagnetUpgradePanel.handleChar(
                (MEStorageScreen<?>) (Object) this, codePoint, modifiers)) {
            callback.setReturnValue(true);
            return;
        }
        if (dev.recursivecraft.client.AccelerationUpgradePanel.handleChar(
                (MEStorageScreen<?>) (Object) this, codePoint, modifiers)) {
            callback.setReturnValue(true);
            return;
        }
        if (dev.recursivecraft.client.LightingUpgradePanel.handleChar(
                (MEStorageScreen<?>) (Object) this, codePoint, modifiers)) {
            callback.setReturnValue(true);
            return;
        }
        // 经验面板那个「维持等级」数字框：字符同样要喂给它
        if (dev.recursivecraft.client.ExperienceUpgradePanel.handleChar(
                (MEStorageScreen<?>) (Object) this, codePoint, modifiers)) {
            callback.setReturnValue(true);
        }
    }

    @Inject(method = "handleGridInventoryEntryMouseClick", at = @At("HEAD"), cancellable = true)
    private void recursivecraft$handleNativeSelection(GridInventoryEntry entry, int mouseButton,
                                                       ClickType clickType, CallbackInfo callback) {
        MEStorageScreen<?> screen = (MEStorageScreen<?>)(Object)this;
        if (entry == null) return;
        if(mouseButton==2 && recursivecraft$upgradePage.equals("smelting")
                && screen.getMenu().getCarried().isEmpty()
                && dev.recursivecraft.client.SmeltingUpgradePanel.selectKey(entry.getWhat())) {
            callback.cancel();return;
        }
        if(recursivecraft$upgradePage.equals("acceleration") && (dev.recursivecraft.client.AccelerationUpgradeClient.isTime(entry.getWhat())||dev.recursivecraft.client.AccelerationUpgradeClient.isFluid(entry.getWhat()))){
            if(mouseButton==2){dev.recursivecraft.client.UpgradeClickSound.play();dev.recursivecraft.client.AccelerationUpgradeClient.source(dev.recursivecraft.client.AccelerationUpgradeClient.isFluid(entry.getWhat()));callback.cancel();return;}
            if(dev.recursivecraft.client.AccelerationUpgradeClient.isTime(entry.getWhat())){callback.cancel();return;}
        }
        if (mouseButton == 2 && recursivecraft$isUpgradeOpen()
                && java.util.Set.of("fluid","lighting","magnet").contains(recursivecraft$upgradePage)
                && entry.getStoredAmount() > 0 && screen.getMenu().getCarried().isEmpty()) {
            CraftResource resource = recursivecraft$resource(entry.getWhat());
            if (resource != null) {
                PacketDistributor.sendToServer(new NetworkLinkerUpgradePayloads.Configure(
                        recursivecraft$upgradePage, "mark", resource.wire(), 0));
                callback.cancel(); return;
            }
        }
        if (mouseButton != 0 || clickType != ClickType.PICKUP
                || !(entry.getWhat() instanceof AEItemKey) || entry.getStoredAmount() <= 0
                || !screen.getMenu().getCarried().isEmpty()) return;
        if (Screen.hasControlDown()) {
            PacketDistributor.sendToServer(new CraftlinePayloads.CtrlTransferAeItem(
                    screen.getMenu().containerId, entry.getSerial()));
            callback.cancel();
            return;
        }
        // Inventory clicks only transfer inventory. Function slots own cancellation.
    }

    @Inject(method = "keyPressed", at = @At("HEAD"), cancellable = true)
    private void recursivecraft$completeUneatenSearch(int keyCode, int scanCode, int modifiers,
                                                       CallbackInfoReturnable<Boolean> callback) {
        if (dev.recursivecraft.client.TerminalSidecarPanel.handleKey((MEStorageScreen<?>) (Object) this, keyCode, scanCode, modifiers)) { callback.setReturnValue(true); return; }
        if (dev.recursivecraft.client.FeedingUpgradePanel.handleKey(
                (MEStorageScreen<?>) (Object) this, keyCode, scanCode, modifiers)) {
            callback.setReturnValue(true);
            return;
        }
        if (dev.recursivecraft.client.MagnetUpgradePanel.handleKey(
                (MEStorageScreen<?>) (Object) this, keyCode, scanCode, modifiers)) {
            callback.setReturnValue(true);
            return;
        }
        if (dev.recursivecraft.client.LightingUpgradePanel.handleKey(
                (MEStorageScreen<?>) (Object) this, keyCode, scanCode, modifiers)) {
            callback.setReturnValue(true);
            return;
        }
        if (dev.recursivecraft.client.ExperienceUpgradePanel.handleKey(
                (MEStorageScreen<?>) (Object) this, keyCode, scanCode, modifiers)) {
            callback.setReturnValue(true);
            return;
        }
        if (dev.recursivecraft.client.AccelerationUpgradePanel.handleKey(
                (MEStorageScreen<?>) (Object) this, keyCode, scanCode, modifiers)) {
            callback.setReturnValue(true);
            return;
        }
        if (dev.recursivecraft.client.FluidUpgradePanel.handleKey(
                (MEStorageScreen<?>) (Object) this, keyCode, scanCode, modifiers)) {
            callback.setReturnValue(true);
            return;
        }
        if (dev.recursivecraft.client.PowerInfoPanel.handleKey(
                (MEStorageScreen<?>) (Object) this, keyCode, scanCode, modifiers)) {
            callback.setReturnValue(true);
            return;
        }
        if (keyCode != 258 || !searchField.isFocused()) return;
        String value = searchField.getValue().trim().toLowerCase(java.util.Locale.ROOT);
        if (value.isEmpty() || !UNEATEN.startsWith(value)) return;
        searchField.setValue(UNEATEN);
        repo.setSearchString(UNEATEN);
        repo.updateView();
        callback.setReturnValue(true);
    }

    @Inject(method = "containerTick", at = @At("TAIL"))
    private void recursivecraft$refreshUpgradeState(CallbackInfo callback) {
        if (!recursivecraft$isUpgradeOpen()) return;
        if (++recursivecraft$upgradeRefresh < 10) return;
        recursivecraft$upgradeRefresh = 0;
        PacketDistributor.sendToServer(new NetworkLinkerUpgradePayloads.Request(recursivecraft$upgradePage));
    }

    @Inject(method = "init", at = @At("HEAD"))
    private void recursivecraft$reserveUpgradeRows(CallbackInfo callback) {
        MEStorageScreen<?> screen = (MEStorageScreen<?>)(Object)this;
        recursivecraft$fullWidth=screen.width;
        if (dev.recursivecraft.client.JoinedUpgradeSidecar.isOpenOn(screen)) {
            screen.width -= dev.recursivecraft.client.JoinedUpgradeSidecar.reserveWidth(screen);
            return;
        }
        if (dev.recursivecraft.client.AccelerationUpgradePanel.isOpenOn(screen)) {
            screen.width -= dev.recursivecraft.client.AccelerationUpgradePanel.reserveWidth(screen);
            return;
        }
        if (dev.recursivecraft.client.PowerInfoPanel.isOpenOn(screen)) {
            screen.width -= dev.recursivecraft.client.PowerInfoPanel.reserveWidth(screen);
            return;
        }
        // 让位量：让 init() 算出来的 leftPos 把「原面板 + 缝 + 侧边栏」当**一组**居中。

        //   磁铁附加面板 = 352 宽贴在终端右边 → 让出「缝 + 面板宽」；
        //   232 宽的抽屉 → 让出它自己的 288（这里取 292，留一点余量）。
        if (screen.width>=426) {
            int reserve = recursivecraft$isUpgradeOpen() ? 292 : 0;
            if (reserve>0) screen.width-=Math.min(reserve, screen.width-280);
        }
    }

    /** Upgrade page changes preserve AE's native repository row count. */
    @ModifyArg(method = "init", at = @At(value = "INVOKE", target = "Ljava/lang/Math;max(II)I", ordinal = 0), index = 1)
    private int recursivecraft$compactFeedingRows(int requestedRows) {
        return requestedRows;
    }

    @Inject(method = "init", at = @At("TAIL"))
    private void recursivecraft$extendUpgradeLayout(CallbackInfo callback) {
        ((MEStorageScreen<?>)(Object)this).width=recursivecraft$fullWidth;
        dev.recursivecraft.client.JoinedUpgradeSidecar.afterInit((MEStorageScreen<?>)(Object)this);
        dev.recursivecraft.client.AccelerationUpgradePanel.afterInit((MEStorageScreen<?>)(Object)this);
        dev.recursivecraft.client.PowerInfoPanel.afterInit((MEStorageScreen<?>)(Object)this);
        dev.recursivecraft.client.RecentCraftedItems.attach(repo, ((MEStorageScreen<?>)(Object)this).getMenu());
    }

    @Inject(method = "drawBG", at = @At("TAIL"))
    private void recursivecraft$drawUpgradeLayout(GuiGraphics graphics, int offsetX, int offsetY,
                                                   int mouseX, int mouseY, float partialTicks,
                                                   CallbackInfo callback) {
        // AE owns its entire background and player inventory again. The sidecar
        // is drawn independently, never by duplicating terminal inventory rows.
    }

    @Inject(method = "removed", at = @At("HEAD"))
    private void recursivecraft$restoreKeyTypes(CallbackInfo callback) {
        if (recursivecraft$previousKeyTypes == null) return;
        MEStorageMenu menu = ((MEStorageScreen<?>) (Object) this).getMenu();
        recursivecraft$previousKeyTypes.forEach(menu::selectKeyType);
    }

    @Inject(method = "renderSlot", at = @At("TAIL"))
    private void recursivecraft$markSelected(GuiGraphics graphics, Slot slot, CallbackInfo callback) {
        if (!(slot instanceof RepoSlot repoSlot) || !recursivecraft$isSelected(repoSlot.getEntry())) return;
        int x = slot.x;
        int y = slot.y;
        graphics.fill(x - 1, y - 1, x + 17, y, 0xFF22D3A7);
        graphics.fill(x - 1, y + 16, x + 17, y + 17, 0xFF22D3A7);
        graphics.fill(x - 1, y, x, y + 16, 0xFF22D3A7);
        graphics.fill(x + 16, y, x + 17, y + 16, 0xFF22D3A7);
        graphics.fill(x + 12, y + 12, x + 17, y + 17, 0xFFFFB51C);
    }

    @Unique private void recursivecraft$selectKeyTypes(String page) {
        MEStorageMenu menu = ((MEStorageScreen<?>) (Object) this).getMenu();
        // UpgradePartition already narrows the visible entries. Never persist a
        // fluid-only selection: closing the menu can prevent a restore packet
        // from reaching the old server menu, leaking that selection to next open.
        for (AEKeyType type : AEKeyTypes.getAll()) {
            menu.selectKeyType(type, true);
        }
    }

    @Unique private void recursivecraft$pruneAndPromote() {
        if (recursivecraft$upgradePartition == null) return;
        RepoPartitionAccessor accessor = (RepoPartitionAccessor) (Object) repo;
        accessor.recursivecraft$getPinnedRow().removeIf(
                entry -> !recursivecraft$upgradePartition.isListed(entry.getWhat()));
        var view = accessor.recursivecraft$getView();
        var selected = new java.util.ArrayList<GridInventoryEntry>();
        var remaining = new java.util.ArrayList<GridInventoryEntry>();
        for (var entry : view) {
            (recursivecraft$isSelected(entry) ? selected : remaining).add(entry);
        }
        view.clear();
        view.addAll(selected);
        view.addAll(remaining);
        if(recursivecraft$upgradePage.equals("acceleration"))dev.recursivecraft.client.AccelerationUpgradeClient.promote(view);
    }

    @Unique private static CraftResource recursivecraft$resource(AEKey key) {
        try {
            return AeStorageAccess.resource(key);
        } catch (RuntimeException invalidComponents) {
            // An unencodable key stays visible; it cannot become a plain-item selection.
            return null;
        }
    }

    @Unique private boolean recursivecraft$isSelected(GridInventoryEntry entry) {
        if(entry!=null && recursivecraft$upgradeState!=null && recursivecraft$upgradePage.equals("smelting")) {
            if(dev.recursivecraft.integration.ae2.AeFeFuelBridge.isFE(entry.getWhat()))return recursivecraft$upgradeState.smeltPower();
            if(entry.getWhat() instanceof AEItemKey fuel && !recursivecraft$upgradeState.smeltFuel().isEmpty()
                    && fuel.matches(recursivecraft$upgradeState.smeltFuel()))return true;
            if(entry.getWhat() instanceof appeng.api.stacks.AEFluidKey fluid && fluid.getFluid()==net.minecraft.world.level.material.Fluids.LAVA
                    && recursivecraft$upgradeState.smeltFuel().is(net.minecraft.world.item.Items.LAVA_BUCKET))return true;
        }
        if(entry!=null&&recursivecraft$upgradePage.equals("acceleration"))return dev.recursivecraft.client.AccelerationUpgradeClient.selected(entry.getWhat());
        if (entry == null || recursivecraft$upgradeState == null) return false;
        CraftResource resource = recursivecraft$resource(entry.getWhat());
        if (resource == null) return false;
        String wire = resource.wire();
        return switch (recursivecraft$upgradePage) {
            case "fluid" -> wire.equals(recursivecraft$upgradeState.fluidFilter());
            case "lighting" -> wire.equals(recursivecraft$upgradeState.lightSource());
            case "magnet" -> recursivecraft$upgradeState.magnetFilter().contains(wire);
            case "feeding" -> recursivecraft$upgradeState.feedFilter().contains(wire);
            case "smelting" -> recursivecraft$upgradeState.smeltInputs().contains(wire)
                    || recursivecraft$upgradeState.smeltHeat().contains(wire);
            case "anvil", "smithing", "stonecutting" -> recursivecraft$upgradeState.workInputs().stream()
                    .anyMatch(stack -> entry.getWhat() instanceof AEItemKey key
                            && key.matches(stack));
            default -> false;
        };
    }

    @Unique private void recursivecraft$cancelSelected(GridInventoryEntry entry) {
        if (recursivecraft$upgradeState == null) return;
        CraftResource resource = recursivecraft$resource(entry.getWhat());
        if (resource == null) return;
        String wire = resource.wire();
        switch (recursivecraft$upgradePage) {
            case "fluid" -> PacketDistributor.sendToServer(new NetworkLinkerUpgradePayloads.Configure(
                    "fluid", "fluid", "", recursivecraft$upgradeState.fluidEnabled() ? 1 : 0));
            case "magnet" -> {
                java.util.ArrayList<String> filter = new java.util.ArrayList<>(
                        recursivecraft$upgradeState.magnetFilter());
                filter.removeIf(wire::equals);
                String value = recursivecraft$upgradeState.magnetEnabled() + "|"
                        + recursivecraft$upgradeState.magnetNbt() + "|"
                        + recursivecraft$upgradeState.magnetToAe() + "|"
                        + recursivecraft$upgradeState.magnetRadius() + "|"
                        + recursivecraft$upgradeState.magnetInterval() + "|"
                        + recursivecraft$upgradeState.magnetWhitelist() + "|"
                        + String.join(",", filter);
                PacketDistributor.sendToServer(new NetworkLinkerUpgradePayloads.Configure(
                        "magnet", "magnet", value, 0));
            }
            case "smelting" -> {
                for (int i = 0; i < recursivecraft$upgradeState.smeltInputs().size(); i++) {
                    if (wire.equals(recursivecraft$upgradeState.smeltInputs().get(i))) {
                        PacketDistributor.sendToServer(new NetworkLinkerUpgradePayloads.Configure(
                                "smelting", "smelt_return_input", "", i));
                    }
                }
                for (int i = 0; i < recursivecraft$upgradeState.smeltHeat().size(); i++) {
                    if (wire.equals(recursivecraft$upgradeState.smeltHeat().get(i))) {
                        PacketDistributor.sendToServer(new NetworkLinkerUpgradePayloads.Configure(
                                "smelting", "smelt_clear_heat", "", i));
                    }
                }
            }
            case "anvil", "smithing", "stonecutting" -> {
                if (!(entry.getWhat() instanceof AEItemKey key)) return;
                for (int i = 0; i < recursivecraft$upgradeState.workInputs().size(); i++) {
                    if (key.matches(recursivecraft$upgradeState.workInputs().get(i))) {
                        PacketDistributor.sendToServer(new NetworkLinkerUpgradePayloads.WorkstationAction(
                                recursivecraft$upgradePage, "clear", i));
                    }
                }
            }
            default -> { }
        }
    }

}
