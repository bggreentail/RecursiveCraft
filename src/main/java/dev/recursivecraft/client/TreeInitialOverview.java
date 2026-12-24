package dev.recursivecraft.client;

import dev.recursivecraft.network.CraftlinePayloads;
import java.util.List;
import java.util.Set;

/** Only folds presentation. All descendants remain available to search and missing-material navigation. */
final class TreeInitialOverview {
    static void apply(List<CraftlinePayloads.TreeNodeView> nodes,Set<String> seen,
                      Set<String> expanded,Set<String> collapsed) {
        // Default visibility includes every solved descendant. Only player actions
        // may add entries to collapsed; progressive previews must leave it intact.
    }
}
