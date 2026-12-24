package dev.recursivecraft.runtime;

import appeng.api.config.Actionable;
import appeng.api.config.PowerMultiplier;
import appeng.api.networking.IGrid;
import dev.recursivecraft.content.DetectorSettings;
import dev.recursivecraft.network.UtilityItemPayloads;
import dev.recursivecraft.schematic.ProjectionBuildService;
import java.util.List;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

/** Pays the terminal detector upgrade's upkeep and publishes its active target set. */
public final class ItemDetectorService {
    private static final int FE_PER_SCAN = 2_000;
    private static final int FE_PER_AE = 2;

    private ItemDetectorService() { }

    public static void tickTerminal(ServerPlayer player,ItemStack terminal,IGrid grid) {
        if (!DetectorSettings.enabled(terminal) || (player.tickCount+player.getId())%20!=0)return;
        boolean debug=ProjectionBuildService.isDebug(player);
        double cost=4.0*FE_PER_SCAN/FE_PER_AE;
        if(!debug && grid.getEnergyService().extractAEPower(cost,Actionable.SIMULATE,PowerMultiplier.CONFIG)<cost) {
            send(player,List.of(),false);return;
        }
        if(!debug)grid.getEnergyService().extractAEPower(cost,Actionable.MODULATE,PowerMultiplier.CONFIG);
        send(player,DetectorSettings.targetSettings(terminal).stream().filter(DetectorSettings.TargetSetting::enabled).map(setting->
                new UtilityItemPayloads.TargetHighlight(setting.key(),setting.color())).toList(),true,DetectorSettings.range(terminal));
    }

    private static void send(
            ServerPlayer player, List<UtilityItemPayloads.TargetHighlight> targets, boolean powered) {
        send(player, targets, powered, DetectorSettings.DEFAULT_RANGE);
    }
    private static void send(ServerPlayer player, List<UtilityItemPayloads.TargetHighlight> targets, boolean powered, int range) {
        PacketDistributor.sendToPlayer(player,
                new UtilityItemPayloads.DetectorHighlights(targets, powered, range));
    }
}
