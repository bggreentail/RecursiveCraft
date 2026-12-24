package dev.recursivecraft.client;

/** Structure browser, shared by the standalone tool and terminal upgrade. */
public final class ProjectionStructureScreen extends ProjectionBrowserScreen {
    public ProjectionStructureScreen() { super(true); }
    public void refreshStructures() { refreshFiles(); }
}
