package dev.recursivecraft.runtime;

import dev.recursivecraft.network.CraftlinePayloads;
import mekanism.api.MekanismAPI;
import mekanism.api.chemical.Chemical;
import mekanism.api.chemical.ChemicalStack;
import net.minecraft.world.item.Items;

/** Chemical inference row factory loaded only with Mekanism. */
final class MekanismInferenceView {
    private MekanismInferenceView() {
    }

    static CraftlinePayloads.InferenceItem create(
            CraftResource resource, long amount, boolean accepted, int relevance) {
        Chemical chemical = MekanismAPI.CHEMICAL_REGISTRY.get(resource.id());
        if (chemical == null || chemical == MekanismAPI.EMPTY_CHEMICAL) return null;
        ChemicalStack stack = new ChemicalStack(chemical, 1_000);
        return new CraftlinePayloads.InferenceItem(resource.wire(),
                Items.GLASS_BOTTLE.getDefaultInstance(), stack.getTextComponent().getString(),
                0xFF000000 | stack.getChemicalTint(), amount, accepted, relevance);
    }
}
