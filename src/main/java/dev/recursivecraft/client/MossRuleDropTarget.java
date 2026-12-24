package dev.recursivecraft.client;

import java.util.*;
import net.minecraft.client.gui.GuiGraphics;

/** A rule drag carries the JEI query and its saved meanings, not JEI result stacks. */
public interface MossRuleDropTarget {
    Optional<Boolean> ruleDropDirection(double x,double y);
    void importRule(boolean input,String text,Map<String,String> bindings);
    void drawRuleDropTargets(GuiGraphics graphics);
}
