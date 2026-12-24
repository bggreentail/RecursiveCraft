package dev.recursivecraft.client;

import appeng.client.gui.me.common.MEStorageScreen;
import dev.recursivecraft.network.NetworkLinkerUpgradePayloads;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.neoforged.neoforge.network.PacketDistributor;

/** All upgrade entries share one terminal owner, including specialized reply channels. */
@net.neoforged.fml.common.EventBusSubscriber(modid=dev.recursivecraft.RecursiveCraftMod.MOD_ID,value=net.neoforged.api.distmarker.Dist.CLIENT)
public final class NetworkLinkerUpgradeClient {
    private static final UpgradePanelNavigation navigation = new UpgradePanelNavigation();
    private static String transferredPage = "";
    private static int transferWait;
    private NetworkLinkerUpgradeClient() { }
    public static void afterJeiTransfer(String page) { transferredPage=page; transferWait=100; }
    @net.neoforged.bus.api.SubscribeEvent
    public static void tick(net.neoforged.neoforge.client.event.ClientTickEvent.Post event) {
        if (transferredPage.isEmpty()) return;
        var mc=Minecraft.getInstance();
        if (mc.screen instanceof NativeSmeltingTerminal) {
            String page=transferredPage; transferredPage=""; open(page);
        } else if (--transferWait<=0 || mc.player==null) transferredPage="";
    }
    public static boolean mayResume(Screen screen, String page) { return navigation.mayResume(screen, page); }
    static boolean awaiting(Screen screen, String page) { return navigation.awaiting(screen, page); }
    static boolean acceptFeature(Screen screen, String page) { return navigation.accept(screen, page); }
    static void preparePanel(Screen screen, String page) {
        TerminalFeaturesClient.cancelPendingExcept(page);
        navigation.activate(screen, page, () -> closePanels(screen, page));
    }
    private static void closePanels(Screen screen, String keep) {
        if (!"power".equals(keep)) PowerUpgradePanel.cancelPending();
        if (!"info".equals(keep)) PowerInfoPanel.closeOn(screen);
        if (!"magnet".equals(keep)) MagnetUpgradePanel.closeOn(screen);
        if (!"lighting".equals(keep)) LightingUpgradePanel.closeOn(screen);
        if (!"experience".equals(keep)) ExperienceUpgradePanel.closeOn(screen);
        if (!"feeding".equals(keep)) FeedingUpgradePanel.closeOn(screen);
        if (!"fluid".equals(keep)) FluidUpgradePanel.closeOn(screen);
        if (!"acceleration".equals(keep)) AccelerationUpgradePanel.closeOn(screen);
        if (TerminalSidecarPanel.isOpenOn(screen) && !TerminalSidecarPanel.active.page.equals(keep))
            TerminalSidecarPanel.closeOn(screen);
        if (screen instanceof NativeSmeltingTerminal terminal && terminal.recursivecraft$isUpgradeOpen()
                && !terminal.recursivecraft$upgradePage().equals(keep)) terminal.recursivecraft$openUpgrade("");
    }
    private static void beginOpen(Screen screen, String page) {
        transferredPage=""; TerminalFeaturesClient.cancelPendingOpen();
        navigation.request(screen, page, () -> closePanels(screen, null));
    }
    public static void open(String page) {
        var mc=Minecraft.getInstance(); beginOpen(mc.screen, page);
        if (UpgradePanelNavigation.COMPACT.contains(page) && !(mc.screen instanceof NativeSmeltingTerminal)) {
            afterJeiTransfer(page);
            PacketDistributor.sendToServer(new dev.recursivecraft.network.CraftlinePayloads.OpenAeTerminal()); return;
        }
        if (page.equals("power")) { PowerUpgradePanel.requestOpen(mc.screen); return; }
        if (page.equals("replenishment")) {
            var intent=new net.minecraft.nbt.CompoundTag();intent.putString("action","open");
            PacketDistributor.sendToServer(new dev.recursivecraft.network.ReplenishmentPayloads.Action(intent));return;
        }
        if (java.util.Set.of("growth","detector","demagnet").contains(page)) { TerminalFeaturesClient.open(page); return; }
        if (page.equals("acceleration")) { TerminalFeaturesClient.send(page,"open","",0); return; }
        if (UpgradePanelNavigation.COMPACT.contains(page)) {
            PacketDistributor.sendToServer(new NetworkLinkerUpgradePayloads.Request(page)); return;
        }
        if (mc.screen instanceof MEStorageScreen<?> && mc.screen instanceof NativeSmeltingTerminal terminal)
            terminal.recursivecraft$openUpgrade(page);
    }
    static void onAccelerationState(net.minecraft.nbt.CompoundTag data) {
        var screen=Minecraft.getInstance().screen;
        if (navigation.accept(screen,"acceleration")) AccelerationUpgradePanel.attach(screen,data);
    }
    static void onToolsState() {
        var screen=Minecraft.getInstance().screen;
        if (navigation.accept(screen,"tools")) ToolUpgradePanel.attach(screen);
    }
    public static void openWorkstation(String page) { openWorkstation(page,java.util.List.of()); }
    public static void openWorkstation(String page, java.util.List<String> ingredients) {
        beginOpen(Minecraft.getInstance().screen,page); PortableWorkstationAeOverlay.expect(page);
        PacketDistributor.sendToServer(new NetworkLinkerUpgradePayloads.OpenWorkstation(page,ingredients));
    }
    public static void receive(NetworkLinkerUpgradePayloads.State state) {
        var mc=Minecraft.getInstance();
        var owner=mc.screen;
        mc.execute(() -> {
            if (mc.screen!=owner) return;
            PortableWorkstationAeOverlay.receive(state);
            var screen=mc.screen; String page=state.page();
            if (!navigation.matches(screen,page)) return;
            // Specialized pages must wait for their typed data, never fall through to the legacy screen.
            if (UpgradePanelNavigation.TYPED_REPLY.contains(page)) return;
            if (UpgradePanelNavigation.COMPACT.contains(page) && navigation.awaiting(screen,page)) {
                if (!navigation.acceptState(screen,page)) return;
                switch (page) {
                    case "magnet" -> MagnetUpgradePanel.attach(screen,state);
                    case "lighting" -> LightingUpgradePanel.attach(screen,state);
                    case "experience" -> ExperienceUpgradePanel.attach(screen,state);
                    case "fluid" -> FluidUpgradePanel.attach(screen,state);
                    case "feeding" -> FeedingUpgradePanel.attach(screen,state);
                    case "smelting" -> SmeltingUpgradePanel.receive(screen,state,true);
                    case "projection" -> ProjectionUpgradePanel.attach(screen);
                    case "mining" -> MiningUpgradePanel.attach(screen);
                    default -> { }
                }
                return;
            }
            if (page.equals("smelting") && TerminalSidecarPanel.isOpenOn(screen)
                    && TerminalSidecarPanel.active instanceof SmeltingUpgradePanel) {
                SmeltingUpgradePanel.receive(screen,state,false); return;
            }
            if (page.equals("magnet") && MagnetUpgradePanel.isOpenOn(screen)) MagnetUpgradePanel.receive(state);
            else if (page.equals("lighting") && LightingUpgradePanel.isOpenOn(screen)) LightingUpgradePanel.receive(state);
            else if (page.equals("experience") && ExperienceUpgradePanel.isOpenOn(screen)) ExperienceUpgradePanel.receive(state);
            else if (page.equals("fluid") && FluidUpgradePanel.isOpenOn(screen)) FluidUpgradePanel.receive(state);
            else if (page.equals("feeding") && FeedingUpgradePanel.isOpenOn(screen)) FeedingUpgradePanel.receive(state);
            if (screen instanceof NativeSmeltingTerminal terminal && terminal.recursivecraft$upgradePage().equals(page))
                terminal.recursivecraft$updateUpgrade(state);
        });
    }
    @net.neoforged.bus.api.SubscribeEvent
    public static void closing(net.neoforged.neoforge.client.event.ScreenEvent.Closing event) {
        navigation.cancel(event.getScreen()); TerminalFeaturesClient.cancelPendingOn(event.getScreen());
    }
    @net.neoforged.bus.api.SubscribeEvent
    public static void logout(net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent.LoggingOut event) {
        navigation.clear(); transferredPage="";
        TerminalFeaturesClient.cancelPendingOpen(); PowerUpgradePanel.cancelPending();
    }
}
