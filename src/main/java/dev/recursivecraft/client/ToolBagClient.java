package dev.recursivecraft.client;

import dev.recursivecraft.network.ToolBagPayloads;
import net.minecraft.client.Minecraft;

/** Routes server-authoritative bag state into either the inventory view or radial selector. */
public final class ToolBagClient {
    private ToolBagClient() { }

    public static void receive(ToolBagPayloads.State state) {
        Minecraft minecraft = Minecraft.getInstance();
        if (!state.wheel() && minecraft.screen instanceof ToolBagScreen screen
                && screen.id().equals(state.id())) {
            screen.update(state);
            return;
        }
        minecraft.setScreen(state.wheel()
                ? new ToolWheelScreen(state)
                : new ToolBagScreen(state));
    }
}
