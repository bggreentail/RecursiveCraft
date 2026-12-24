package dev.recursivecraft.mixin;
import appeng.api.networking.*;
import appeng.parts.p2p.P2PTunnelPart;
import dev.recursivecraft.runtime.AePowerTelemetry;
import java.util.function.Consumer;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
/** AE2's tax callbacks are static lambdas; retain the owning part around their execution. */
@Mixin(value=P2PTunnelPart.class,remap=false)
public abstract class AeP2pPowerMixin {
    @Redirect(method={"deductEnergyCost","deductTransportCost","queueTunnelDrain"},at=@At(value="INVOKE",target="Lappeng/api/networking/IManagedGridNode;ifPresent(Ljava/util/function/Consumer;)Z"),require=1)
    private boolean scope(IManagedGridNode node,Consumer<IGrid> action) {
        return AePowerTelemetry.scoped(this,()->node.ifPresent(action));
    }
}
