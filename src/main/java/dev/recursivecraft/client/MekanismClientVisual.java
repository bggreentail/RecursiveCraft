package dev.recursivecraft.client;

import dev.recursivecraft.runtime.CraftResource;
import mekanism.api.MekanismAPI;
import mekanism.api.chemical.Chemical;
import mekanism.api.chemical.ChemicalStack;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/** Client-only visual adapter loaded only while Mekanism is present. */
final class MekanismClientVisual {
    private MekanismClientVisual() {
    }

    static Data resolve(CraftResource resource) {
        Chemical value = MekanismAPI.CHEMICAL_REGISTRY.get(resource.id());
        // JEI's chemical renderer scales its fill against one bucket. A 1 mB
        // display stack becomes a nearly invisible line instead of its list icon.
        ChemicalStack chemical = value == null ? ChemicalStack.EMPTY : new ChemicalStack(value, 1_000);
        if (chemical.isEmpty()) return null;
        return new Data(chemical.getTextComponent(),
                0xFF000000 | chemical.getChemicalTint(), value.getIcon(), chemical);
    }

    record Data(Component name, int color, ResourceLocation texture, ChemicalStack ingredient) {
    }
}
