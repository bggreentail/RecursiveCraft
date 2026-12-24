package dev.recursivecraft.client;

/** Screen-local identity: identical targets and counts still belong to distinct clicks. */
final class PlanningRequestIdentity {
    private long requestId;
    void begin(long id) { requestId = id; }
    boolean accepts(long id) { return requestId == 0 || requestId == id; }

    /** A recipe's server-resolved product may differ from its JEI display components.
     * This is only a presentation gate, never an inventory/component matching rule. */
    boolean acceptsTarget(long id, String pending, String resolved) {
        if (!accepts(id)) return false;
        if (pending == null || pending.equals(resolved)) return true;
        // Legacy/unidentified responses cannot authorize a target change.
        if (requestId == 0 || id == 0) return false;
        var expected = dev.recursivecraft.runtime.CraftResource.parse(pending);
        var actual = dev.recursivecraft.runtime.CraftResource.parse(resolved);
        return expected != null && actual != null
                && expected.kind() == dev.recursivecraft.runtime.CraftResource.Kind.ITEM
                && actual.kind() == expected.kind() && actual.id().equals(expected.id());
    }
}
