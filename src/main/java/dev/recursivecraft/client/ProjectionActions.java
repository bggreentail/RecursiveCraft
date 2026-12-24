package dev.recursivecraft.client;

import net.minecraft.client.Minecraft;
import dev.recursivecraft.network.CraftlinePayloads;
import net.neoforged.neoforge.network.PacketDistributor;

final class ProjectionActions {
    static boolean terminalOrigin;
    static void standalone() { terminalOrigin=false; Minecraft.getInstance().setScreen(new ProjectionMainScreen()); }
    static void open(int action,boolean terminal) {
        terminalOrigin=terminal;
        var mc=Minecraft.getInstance();
        switch(action) {
            case 0 -> { ProjectionClipboardClient.reset(); ProjectionClientState.beginSelection(); mc.setScreen(null); }
            case 1 -> mc.setScreen(new ProjectionHelperScreen());
            case 2 -> mc.setScreen(new ProjectionUndoScreen());
            case 3 -> mc.setScreen(new ProjectionStructureScreen());
            case 4 -> mc.setScreen(new ProjectionScanModeScreen());
            default -> throw new IllegalArgumentException("Unknown projection action");
        }
    }
    static void back() {
        if (!terminalOrigin) { standalone(); return; }
        Minecraft.getInstance().setScreen(null);
        NetworkLinkerUpgradeClient.afterJeiTransfer("projection");
        PacketDistributor.sendToServer(new CraftlinePayloads.OpenAeTerminal());
    }
}
