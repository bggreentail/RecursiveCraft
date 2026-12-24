package dev.recursivecraft.client;
/** A held key (including OS repeat clicks) fires once until released. */
public final class PressEdge {
    private boolean held;
    public boolean update(boolean down,boolean clicked){boolean fire=!held&&(down||clicked);held=down;return fire;}
}
