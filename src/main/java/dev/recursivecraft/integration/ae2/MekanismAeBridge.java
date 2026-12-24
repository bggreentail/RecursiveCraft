package dev.recursivecraft.integration.ae2;

import appeng.api.stacks.AEKey;
import dev.recursivecraft.runtime.CraftResource;
import me.ramidzkh.mekae2.ae2.MekanismKey;
import mekanism.api.MekanismAPI;
import mekanism.api.chemical.Chemical;
import mekanism.api.chemical.ChemicalStack;

/** Loaded only when both Mekanism and Applied Mekanistics are present. */
final class MekanismAeBridge {
    private MekanismAeBridge() {
    }

    static CraftResource resource(AEKey key) {
        return key instanceof MekanismKey chemical
                ? CraftResource.chemical(chemical.getId()) : null;
    }

    static AEKey key(CraftResource resource) {
        Chemical chemical = MekanismAPI.CHEMICAL_REGISTRY.get(resource.id());
        return chemical == null || chemical == MekanismAPI.EMPTY_CHEMICAL
                ? null : MekanismKey.of(new ChemicalStack(chemical, 1));
    }
}
