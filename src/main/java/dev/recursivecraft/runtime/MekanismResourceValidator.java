package dev.recursivecraft.runtime;

import mekanism.api.MekanismAPI;

/** Optional registry validation kept off the base class-loading path. */
final class MekanismResourceValidator {
    private MekanismResourceValidator() {
    }

    static boolean valid(CraftResource resource) {
        return MekanismAPI.CHEMICAL_REGISTRY.containsKey(resource.id())
                && MekanismAPI.CHEMICAL_REGISTRY.get(resource.id()) != MekanismAPI.EMPTY_CHEMICAL;
    }
}
