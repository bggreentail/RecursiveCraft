package dev.recursivecraft.client;

import dev.recursivecraft.ui.MachineLayoutDocument;
import java.util.*;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.inventory.Slot;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** Records and transforms the production paint path only while the layout editor owns a frame. */
public final class MachineLayoutCapture {
    private MachineLayoutCapture() { }
    private static final StackWalker WALKER = StackWalker.getInstance();
    private static final Deque<Scope> scopes = new ArrayDeque<>();
    private static final Map<String,Integer> occurrences = new HashMap<>();
    static final Map<String, View> views = new LinkedHashMap<>();
    static boolean active;
    static Matrix4f rootInverse;
    static Matrix4f rootMatrix;
    public static boolean active() { return active; }
    public static int clipX(int x) { return active ? Math.round(rootMatrix.transformPosition(new Vector3f(x,0,0)).x) : x; }
    public static int clipY(int y) { return active ? Math.round(rootMatrix.transformPosition(new Vector3f(0,y,0)).y) : y; }
    public record View(String id, MachineLayoutDocument.Rect rect, double unitX, double unitY) { }
    static void begin(GuiGraphics g) {
        active = true; scopes.clear(); occurrences.clear(); views.clear(); rootMatrix = new Matrix4f(g.pose().last().pose()); rootInverse = new Matrix4f(rootMatrix).invert();
    }
    static void end() { active = false; scopes.clear(); }
    private static String source() {
        return WALKER.walk(stream -> stream.filter(f -> f.getClassName().startsWith("dev.recursivecraft.")
                && !f.getClassName().contains("MachineLayout") && !f.getClassName().contains(".mixin.")
                && !f.getClassName().endsWith("AeUi") && !f.getClassName().endsWith("ProjectionUi")
                && !f.getClassName().endsWith("JoinedUpgradeSidecar"))
                .limit(3).map(f -> f.getClassName()+"#"+f.getMethodName()+":"+f.getLineNumber()).reduce((a,b)->a+" <- "+b).orElse("native"));
    }
    public static Scope part(GuiGraphics g, String kind, String label, int x, int y, int w, int h) {
        if (!active || w <= 0 || h <= 0) return Scope.NONE;
        if(kind.equals("rectangle") && x==0 && y==0 && w==MachineLayoutEditor.screen().width && h==MachineLayoutEditor.screen().height) return Scope.NONE;
        boolean text = kind.equals("text");
        if (scopes.stream().anyMatch(s -> s.kind.equals("text") || (!text && !s.kind.equals("widget")))) return Scope.NONE;
        String source = source();
        String key = kind+":"+source;
        String id = key+"["+occurrences.merge(key,1,Integer::sum)+"]";
        return open(g, id, source, kind, label, x, y, w, h);
    }
    public static Scope widget(GuiGraphics g, AbstractWidget widget) {
        if (!active || !widget.visible) return Scope.NONE;
        int index = MachineLayoutEditor.screen().children().indexOf(widget);
        return open(g,"widget:"+index+":"+widget.getClass().getName(),widget.getClass().getName(),"widget",widget.getMessage().getString(),
                widget.getX(),widget.getY(),widget.getWidth(),widget.getHeight());
    }
    public static Scope slot(GuiGraphics g, Slot slot) {
        if (!active || scopes.stream().anyMatch(s->s.kind.equals("slot"))) return Scope.NONE;
        return open(g,"slot:"+slot.index,"Menu Slot #"+slot.index,"slot",slot.hasItem()?slot.getItem().getHoverName().getString():"槽 "+slot.index,
                slot.x-1,slot.y-1,18,18);
    }
    public static Scope slotFrame(GuiGraphics g, int x, int y) {
        if (!active) return Scope.NONE;
        if (MachineLayoutEditor.screen() instanceof AbstractContainerScreen<?> screen) {
            for (Slot slot : screen.getMenu().slots) if (slot.isActive() && x == MachineLayoutEditor.originX()+slot.x-1 && y == MachineLayoutEditor.originY()+slot.y-1)
                return open(g,"slot:"+slot.index,"Menu Slot #"+slot.index,"slot","槽 "+slot.index,x,y,18,18);
        }
        return part(g,"slot-frame","虚拟槽框",x,y,18,18);
    }
    private static Scope open(GuiGraphics g,String id,String source,String kind,String label,int x,int y,int w,int h) {
        var doc = MachineLayoutEditor.document();
        var p = doc.parts.computeIfAbsent(id,k->new MachineLayoutDocument.Part());
        p.source=source; p.kind=kind; p.label=label;
        p.parent=scopes.isEmpty()?"":scopes.peek().id;
        Matrix4f before=new Matrix4f(rootInverse).mul(g.pose().last().pose());
        Vector3f a=before.transformPosition(new Vector3f(x,y,0));
        Vector3f b=before.transformPosition(new Vector3f(x+w,y+h,0));
        p.baseX=a.x-MachineLayoutEditor.originX();p.baseY=a.y-MachineLayoutEditor.originY();p.baseWidth=b.x-a.x;p.baseHeight=b.y-a.y;
        double unitX=Math.max(.01, Math.abs(before.m00())),unitY=Math.max(.01, Math.abs(before.m11()));
        g.pose().pushPose();g.pose().translate(x+p.dx,y+p.dy,p.z);g.pose().scale((float)(p.hidden?0:p.scaleX),(float)(p.hidden?0:p.scaleY),1);g.pose().translate(-x,-y,0);
        Matrix4f after=new Matrix4f(rootInverse).mul(g.pose().last().pose());
        a=after.transformPosition(new Vector3f(x,y,0));b=after.transformPosition(new Vector3f(x+w,y+h,0));
        p.finalX=a.x-MachineLayoutEditor.originX();p.finalY=a.y-MachineLayoutEditor.originY();p.finalWidth=b.x-a.x;p.finalHeight=b.y-a.y;
        views.put(id,new View(id,new MachineLayoutDocument.Rect(p.finalX,p.finalY,Math.max(2,p.finalWidth),Math.max(2,p.finalHeight)),unitX,unitY));
        Scope scope=new Scope(g,id,kind,p);scopes.push(scope);return scope;
    }
    public static int color(int original) {
        if (!active) return original;
        for (Scope scope : scopes) if (!scope.part.color.isEmpty()) return (int)Long.parseLong(scope.part.color,16);
        return original;
    }
    public static final class Scope implements AutoCloseable {
        static final Scope NONE=new Scope(null,"","",null);
        final GuiGraphics graphics;final String id,kind;final MachineLayoutDocument.Part part;
        Scope(GuiGraphics g,String id,String kind,MachineLayoutDocument.Part part){this.graphics=g;this.id=id;this.kind=kind;this.part=part;}
        @Override public void close(){if(graphics!=null){scopes.pop();graphics.pose().popPose();}}
    }
}
