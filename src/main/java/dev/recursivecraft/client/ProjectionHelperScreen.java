package dev.recursivecraft.client;

/** Blueprint browser, shared by the standalone tool and terminal upgrade. */
public final class ProjectionHelperScreen extends ProjectionBrowserScreen {
    public ProjectionHelperScreen() { super(false); }
    public void refreshBlueprints() { refreshFiles(); }
}
