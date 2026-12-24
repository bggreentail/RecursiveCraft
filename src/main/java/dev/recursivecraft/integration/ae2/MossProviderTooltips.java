package dev.recursivecraft.integration.ae2;

import appeng.api.integrations.igtooltip.BaseClassRegistration;
import appeng.api.integrations.igtooltip.TooltipProvider;
import dev.recursivecraft.content.ManualPatternProviderBlock;
import dev.recursivecraft.content.ManualPatternProviderBlockEntity;

/** Register with AE's own tooltip pipeline, including its native grid-state provider. */
public final class MossProviderTooltips implements TooltipProvider {
    @Override
    public void registerBlockEntityBaseClasses(BaseClassRegistration registration) {
        registration.addBaseBlockEntity(ManualPatternProviderBlockEntity.class, ManualPatternProviderBlock.class);
    }
}
