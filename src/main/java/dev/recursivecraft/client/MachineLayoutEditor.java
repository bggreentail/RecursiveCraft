package dev.recursivecraft.client;

import dev.recursivecraft.RecursiveCraftMod;
import dev.recursivecraft.network.MachineLayoutPayloads;
import dev.recursivecraft.ui.MachineLayoutDocument;
import dev.recursivecraft.ui.MachineLayoutSnap;
import java.nio.file.Path;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.*;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.client.event.*;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

/** An isolated paint editor on the real machine screen; no editing gesture reaches its Menu. */
@EventBusSubscriber(modid=RecursiveCraftMod.MOD_ID,value=Dist.CLIENT,bus=EventBusSubscriber.Bus.GAME)
public final class MachineLayoutEditor {
    private static final Set<String> MACHINES=Set.of("ChunkMinerScreen","AutoFarmScreen","VillagerTradeStationScreen",
            "LootFabricatorScreen","EnchantmentExchangerScreen","MythicSpawnerScreen","SelfIteratingSimChamberScreen",
            "OmniLootFabricatorScreen","BeeBreedingFactoryScreen","PowerNodeScreen","ManualPatternProviderScreen");
    private static Screen target,pending;
    private static MachineLayoutDocument doc;
    private static final LinkedHashSet<String> selected=new LinkedHashSet<>();
    private static final Deque<MachineLayoutDocument> undo=new ArrayDeque<>(),redo=new ArrayDeque<>();
    private static final List<AbstractWidget> controls=new ArrayList<>();
    private static final Map<String,EditBox> fields=new LinkedHashMap<>();
    private static int originX,originY,baseW,baseH,inspectorX,listTop,listScroll,lastW,lastH;
    private static double factorX,factorY,canvasX,canvasY,startX,startY,dragFactorX,dragFactorY;
    private static final Map<String,double[]> starts=new LinkedHashMap<>();
    private static MachineLayoutDocument.Rect startRect;
    private static boolean dragging,resizing,panning,showAll,help,browse,exportPending;
    private static Double guideX,guideY;
    private static String status="";private static long statusUntil;
    private static List<String> listed=List.of();
    private MachineLayoutEditor() { }
    static Screen screen(){return target;}
    static MachineLayoutDocument document(){return doc;}
    static int originX(){return originX;}static int originY(){return originY;}
    public static boolean supported(Screen screen){return screen!=null&&screen.getClass().getPackageName().equals("dev.recursivecraft.client")&&MACHINES.contains(screen.getClass().getSimpleName());}
    public static boolean editing(Screen screen){return target==screen;}
    private static Path directory(){return FMLPaths.GAMEDIR.get().resolve("config/recursivecraft/ui-layouts");}
    private static Path file(boolean export){return directory().resolve(target.getClass().getSimpleName()+(export?".final.json":".draft.json"));}
    public static void permission(boolean enabled){
        if(!enabled){if(pending!=null&&Minecraft.getInstance().player!=null)Minecraft.getInstance().player.displayClientMessage(Component.literal("先执行 /recursivecraft debug on，再在机器界面按 F8"),true);pending=null;if(target!=null)finish();return;}
        if(pending==Minecraft.getInstance().screen&&supported(pending)){target=pending;pending=null;open();}
    }
    private static void message(String text){status=text;statusUntil=System.currentTimeMillis()+5000;}
    private static void open(){
        doc=new MachineLayoutDocument();doc.screen=target.getClass().getName();
        doc.version=net.neoforged.fml.ModList.get().getModContainerById("recursivecraft").map(c->c.getModInfo().getVersion().toString()).orElse("dev");
        try{if(java.nio.file.Files.exists(file(false)))doc=MachineLayoutDocument.read(file(false),doc.screen);}catch(Exception e){
            try{java.nio.file.Files.copy(file(false),file(false).resolveSibling(file(false).getFileName()+".invalid-"+System.currentTimeMillis()));}
            catch(Exception backup){RecursiveCraftMod.LOGGER.warn("Layout backup failed",backup);target=null;return;}
            message("草稿读取失败，原文件已备份");RecursiveCraftMod.LOGGER.warn("Layout draft read failed",e);}
        try{var digest=java.security.MessageDigest.getInstance("SHA-256");for(Class<?> type:new Class<?>[]{target.getClass(),AeUi.class,ProjectionUi.class})try(var in=type.getResourceAsStream("/"+type.getName().replace('.','/')+".class")){if(in!=null)digest.update(in.readAllBytes());}doc.paintFingerprint=java.util.HexFormat.of().formatHex(digest.digest());}catch(Exception e){RecursiveCraftMod.LOGGER.warn("Layout fingerprint unavailable",e);}
        selected.clear();undo.clear();redo.clear();listScroll=0;lastW=0;help=browse=exportPending=false;
        target.setFocused(null);for(var child:target.children())if(child instanceof EditBox box)box.setFocused(false);
        rebuild();
    }
    private static void remember(){undo.push(doc.copy());while(undo.size()>40)undo.removeLast();redo.clear();}
    private static void history(boolean back){commit();var from=back?undo:redo;var to=back?redo:undo;if(!from.isEmpty()){to.push(doc.copy());doc=from.pop();rebuild();save(false);}}
    private static void save(boolean export){
        if(target==null||doc==null)return;
        try{MachineLayoutDocument output=export?doc.finalReference():doc;
            output.write(file(export));message(export?"定稿已导出，可读取坐标固化源码":"草稿已保存");}
        catch(Exception e){message("布局保存失败："+e.getMessage());RecursiveCraftMod.LOGGER.warn("Layout save failed",e);}
    }
    private static void finish(){commit();save(false);target=null;pending=null;controls.clear();fields.clear();dragging=panning=false;MachineLayoutCapture.end();}
    private static void button(int x,int y,int w,String text,Runnable action){controls.add(ProjectionUi.create(x,y,w,18,Component.literal(text),b->action.run()));}
    private static String number(double v){return String.format(java.util.Locale.ROOT,"%.2f",v).replaceAll("\\.?0+$","");}
    private static void field(String id,String label,double value,int y){
        EditBox box=ProjectionUi.edit(inspectorX+64,y+4,92,9,Component.literal(label));box.setMaxLength(24);box.setValue(number(value));
        fields.put(id,box);controls.add(box);
    }
    private static MachineLayoutDocument.Part part(){return selected.isEmpty()?null:doc.parts.get(selected.iterator().next());}
    private static void rebuild(){
        controls.clear();fields.clear();lastW=target.width;lastH=target.height;inspectorX=Math.max(0,target.width-174);
        int x=inspectorX+8,y=8;
        button(x,y,48,"草稿",()->{commit();save(false);});button(x+52,y,100,"导出定稿",()->{commit();exportPending=true;});y+=22;
        button(x,y,48,"撤销",()->history(true));button(x+52,y,48,"重做",()->history(false));button(x+104,y,48,"结束",MachineLayoutEditor::finish);y+=22;
        button(x,y,48,"页面",()->{commit();selected.clear();browse=false;rebuild();});button(x+52,y,72,browse?"组件参数":"组件列表",()->{commit();browse=!browse;rebuild();});button(x+128,y,24,"?",()->help=!help);y+=24;
        if(browse){button(x,y,152,showAll?"全部组件（含矩形）":"主要组件",()->{showAll=!showAll;listScroll=0;rebuild();});listTop=y+32;return;}
        var p=part();
        if(p==null){field("pageWidth","页面宽",doc.pageWidth,y);field("pageHeight","页面高",doc.pageHeight,y+16);
            field("zoom","预览缩放",doc.zoom,y+32);field("offsetX","画布 X",doc.offsetX,y+48);field("offsetY","画布 Y",doc.offsetY,y+64);field("grid","网格",doc.grid,y+80);y+=100;
            button(x,y,72,"适应画布",()->{commit();remember();fit();rebuild();save(false);});
            button(x+76,y,76,"重置页面",()->{commit();remember();doc.pageWidth=baseW;doc.pageHeight=baseH;fit();rebuild();save(false);});y+=22;
        }else{
            field("x","位置 X",p.finalX,y);field("y","位置 Y",p.finalY,y+16);field("w","宽",p.finalWidth,y+32);field("h","高",p.finalHeight,y+48);
            field("scaleX","横向比例",p.scaleX,y+64);field("scaleY","纵向比例",p.scaleY,y+80);field("z","层级",p.z,y+96);
            EditBox color=ProjectionUi.edit(inspectorX+64,y+116,92,9,Component.literal("ARGB"));color.setMaxLength(8);color.setValue(p.color);fields.put("color",color);controls.add(color);y+=132;
            button(x,y,48,p.hidden?"显示":"隐藏",()->{commit();remember();p.hidden=!p.hidden;rebuild();save(false);});
            button(x+52,y,48,p.locked?"解锁":"锁定",()->{commit();remember();p.locked=!p.locked;rebuild();save(false);});
            button(x+104,y,48,"重置",()->{commit();remember();p.dx=p.dy=p.z=0;p.scaleX=p.scaleY=1;p.hidden=p.locked=false;p.color="";rebuild();save(false);});y+=22;
        }
        listTop=y+14;
    }
    private static void fit(){doc.zoom=MachineLayoutDocument.scale(Math.min(1,Math.min((inspectorX-16)/Math.max(1,doc.pageWidth),(target.height-16)/Math.max(1,doc.pageHeight))));doc.offsetX=doc.offsetY=0;}
    private static void commit(){
        if(doc==null||fields.isEmpty()||fields.values().stream().noneMatch(EditBox::isFocused))return;
        MachineLayoutDocument before=doc.copy();
        try {
            var p=part();
            for(var entry:fields.entrySet())if(entry.getValue().isFocused()){
                String id=entry.getKey();
                if(p==null){double value=val(id);switch(id){
                    case "pageWidth"->doc.pageWidth=Math.clamp(value,32,4096);case "pageHeight"->doc.pageHeight=Math.clamp(value,32,4096);
                    case "zoom"->doc.zoom=value;case "offsetX"->doc.offsetX=value;case "offsetY"->doc.offsetY=value;case "grid"->doc.grid=(int)value;}}
                else if(!p.locked){
                    var view=MachineLayoutCapture.views.get(selected.iterator().next());double ux=view==null?1:view.unitX(),uy=view==null?1:view.unitY();
                    if(id.equals("color")){String color=entry.getValue().getValue();if(!color.isEmpty()&&!color.matches("(?i)[0-9a-f]{8}"))throw new IllegalArgumentException();p.color=color;}
                    else {double value=val(id);switch(id){case "x"->p.dx+=(value-p.finalX)/ux;case "y"->p.dy+=(value-p.finalY)/uy;
                        case "w"->p.scaleX=p.scaleX*value/Math.max(.01,p.hidden?p.baseWidth*p.scaleX:p.finalWidth);
                        case "h"->p.scaleY=p.scaleY*value/Math.max(.01,p.hidden?p.baseHeight*p.scaleY:p.finalHeight);
                        case "scaleX"->p.scaleX=value;case "scaleY"->p.scaleY=value;case "z"->p.z=value;}}
                }
            }
            doc.sanitize();if(!MachineLayoutDocument.JSON.toJson(before).equals(MachineLayoutDocument.JSON.toJson(doc))){undo.push(before);redo.clear();save(false);}
        }catch(RuntimeException e){doc=before;message("请输入有效数值；颜色使用 8 位 ARGB");}
        fields.values().forEach(box->box.setFocused(false));
    }
    private static double val(String name){double value=Double.parseDouble(fields.get(name).getValue());if(!Double.isFinite(value))throw new IllegalArgumentException();return value;}
    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void render(ScreenEvent.Render.Pre e){
        if(!editing(e.getScreen()))return;
        if(lastW!=target.width||lastH!=target.height){commit();rebuild();}
        GuiGraphics g=e.getGuiGraphics();
        if(target instanceof AbstractContainerScreen<?> container){
            var accessor=(dev.recursivecraft.mixin.AbstractContainerScreenAccessor)container;originX=accessor.recursivecraft$getLeftPos();originY=accessor.recursivecraft$getTopPos();baseW=accessor.recursivecraft$getImageWidth();baseH=accessor.recursivecraft$getImageHeight();}
        else return;
        doc.sourcePageWidth=baseW;doc.sourcePageHeight=baseH;
        if(doc.pageWidth==0||doc.pageHeight==0){doc.pageWidth=baseW;doc.pageHeight=baseH;fit();rebuild();}
        factorX=doc.zoom*doc.pageWidth/Math.max(1,baseW);factorY=doc.zoom*doc.pageHeight/Math.max(1,baseH);
        canvasX=(inspectorX-doc.pageWidth*doc.zoom)/2+doc.offsetX;canvasY=(target.height-doc.pageHeight*doc.zoom)/2+doc.offsetY;
        g.fill(0,0,target.width,target.height,0xFF20242B);g.pose().pushPose();
        try {
            g.pose().translate(canvasX,canvasY,0);g.pose().scale((float)factorX,(float)factorY,1);g.pose().translate(-originX,-originY,0);
            MachineLayoutCapture.begin(g);target.render(g,-10000,-10000,e.getPartialTick());
        }finally{MachineLayoutCapture.end();g.pose().popPose();}
        if(exportPending){exportPending=false;save(true);}
        draw(g,e.getMouseX(),e.getMouseY(),e.getPartialTick());e.setCanceled(true);
    }
    private static void outline(GuiGraphics g,int x,int y,int w,int h,int color){g.fill(x,y,x+w,y+1,color);g.fill(x,y+h-1,x+w,y+h,color);g.fill(x,y,x+1,y+h,color);g.fill(x+w-1,y,x+w,y+h,color);}
    private static void draw(GuiGraphics g,int mx,int my,float partial){
        g.pose().pushPose();g.pose().translate(0,0,1000);
        outline(g,(int)canvasX,(int)canvasY,(int)(doc.pageWidth*doc.zoom),(int)(doc.pageHeight*doc.zoom),0xFF6681A0);
        for(String id:selected){var view=MachineLayoutCapture.views.get(id);if(view==null)continue;var r=view.rect();int x=(int)(canvasX+r.x()*factorX),y=(int)(canvasY+r.y()*factorY),w=(int)(r.width()*factorX),h=(int)(r.height()*factorY);
            outline(g,x,y,w,h,0xFF50DAD0);g.fill(x+w-3,y+h-3,x+w+3,y+h+3,0xFF50DAD0);}
        if(selected.isEmpty())g.fill((int)(canvasX+doc.pageWidth*doc.zoom)-3,(int)(canvasY+doc.pageHeight*doc.zoom)-3,(int)(canvasX+doc.pageWidth*doc.zoom)+3,(int)(canvasY+doc.pageHeight*doc.zoom)+3,0xFF50DAD0);
        if(guideX!=null){int x=(int)(canvasX+guideX*factorX);g.fill(x,0,x+1,target.height,0xFFE79CFF);}
        if(guideY!=null){int y=(int)(canvasY+guideY*factorY);g.fill(0,y,inspectorX,y+1,0xFFE79CFF);}
        AeUi.panel(g,inspectorX,0,174,target.height);
        for(var widget:controls)widget.render(g,mx,my,partial);
        int y=76;String[] labels=part()==null?new String[]{"页面宽","页面高","预览缩放","画布 X","画布 Y","网格"}:new String[]{"位置 X","位置 Y","宽","高","横向比例","纵向比例","层级","ARGB"};
        if(!browse)for(String label:labels){JoinedUpgradeSidecar.drawText(g,label,inspectorX+8,y+5,AeUi.TEXT);y+=16;}
        var p=part();String title=p==null?"页面":p.kind+" · "+p.label;
        g.drawString(Minecraft.getInstance().font,Minecraft.getInstance().font.plainSubstrByWidth(title,158),inspectorX+8,listTop-12,AeUi.TEXT,false);
        listed=MachineLayoutCapture.views.keySet().stream().filter(id->{var item=doc.parts.get(id);return showAll||!item.kind.equals("rectangle");}).toList();
        int rows=Math.max(0,(target.height-listTop-8)/18);listScroll=Math.clamp(listScroll,0,Math.max(0,listed.size()-rows));
        for(int i=0;i<rows&&i+listScroll<listed.size();i++){String id=listed.get(i+listScroll);var item=doc.parts.get(id);int ry=listTop+i*18;
            if(selected.contains(id))g.fill(inspectorX+6,ry,inspectorX+168,ry+17,AeUi.ACCENT);
            String label=(item.hidden?"× ":"")+item.kind+" "+item.label;
            g.drawString(Minecraft.getInstance().font,Minecraft.getInstance().font.plainSubstrByWidth(label,154),inspectorX+8,ry+4,AeUi.TEXT,false);
        }
        if(help){AeUi.panel(g,8,8,Math.min(306,Math.max(170,inspectorX-16)),132);String[] lines={"F8 进入 / 退出布局调试","左键拖动；右下角拖动改尺寸","Shift 多选 / 等比缩放；中键平移","Ctrl 暂停吸附；方向键微调","Ctrl+Z / Y 撤销 / 重做","紫色线：边缘 / 中心 / 页面吸附","草稿自动保存；定稿导出供源码固化"};for(int i=0;i<lines.length;i++)JoinedUpgradeSidecar.drawText(g,lines[i],16,18+i*16,AeUi.TEXT);}
        if(System.currentTimeMillis()<statusUntil)g.drawString(Minecraft.getInstance().font,status,8,target.height-14,0xFFFFFFFF,false);
        g.pose().popPose();
    }
    private static boolean childOfSelection(String id){var p=doc.parts.get(id);int guard=0;while(p!=null&&!p.parent.isEmpty()&&guard++<100){if(selected.contains(p.parent))return true;p=doc.parts.get(p.parent);}return false;}
    private static List<MachineLayoutDocument.Rect> targets(){return MachineLayoutCapture.views.values().stream().filter(v->!selected.contains(v.id())&&!childOfSelection(v.id())&&!doc.parts.get(v.id()).hidden).map(MachineLayoutCapture.View::rect).toList();}
    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void click(ScreenEvent.MouseButtonPressed.Pre e){
        if(!editing(e.getScreen()))return;e.setCanceled(true);double mx=e.getMouseX(),my=e.getMouseY();
        if(mx>=inspectorX){for(var widget:controls)if(widget.isMouseOver(mx,my)){if(!(widget instanceof EditBox))commit();else if(!((EditBox)widget).isFocused())commit();widget.mouseClicked(mx,my,e.getButton());return;}
            commit();int row=(int)((my-listTop)/18)+listScroll;if(my>=listTop&&row>=0&&row<listed.size()){if(!Screen.hasShiftDown())selected.clear();selected.add(listed.get(row));browse=false;rebuild();}return;}
        commit();startX=mx;startY=my;panning=e.getButton()==2;
        if(panning){remember();starts.clear();starts.put("page",new double[]{doc.offsetX,doc.offsetY});return;}
        if(e.getButton()!=0)return;
        double px=(mx-canvasX)/factorX,py=(my-canvasY)/factorY;dragFactorX=factorX;dragFactorY=factorY;
        var view=selected.size()==1?MachineLayoutCapture.views.get(selected.iterator().next()):null;
        startRect=view==null?new MachineLayoutDocument.Rect(0,0,baseW,baseH):view.rect();
        resizing=selected.size()<=1&&Math.abs(mx-(canvasX+startRect.x()*factorX+startRect.width()*factorX))<6&&Math.abs(my-(canvasY+startRect.y()*factorY+startRect.height()*factorY))<6;
        if(!resizing){
            var hit=MachineLayoutCapture.views.values().stream().filter(v->v.rect().contains(px,py)&&!doc.parts.get(v.id()).hidden)
                    .min(Comparator.comparingDouble(v->v.rect().width()*v.rect().height())).orElse(null);
            if(hit==null){selected.clear();rebuild();return;}
            if(!selected.contains(hit.id())){if(!Screen.hasShiftDown())selected.clear();selected.add(hit.id());}
            view=MachineLayoutCapture.views.get(selected.iterator().next());startRect=view.rect();
        }
        remember();starts.clear();
        for(String id:selected){var p=doc.parts.get(id);if(!p.locked&&!childOfSelection(id))starts.put(id,new double[]{p.dx,p.dy,p.scaleX,p.scaleY});}
        if(resizing&&selected.isEmpty())starts.put("page",new double[]{doc.pageWidth,doc.pageHeight});
        dragging=!starts.isEmpty();browse=false;rebuild();
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void drag(ScreenEvent.MouseDragged.Pre e){
        if(!editing(e.getScreen()))return;e.setCanceled(true);
        if(panning){double[] a=starts.get("page");doc.offsetX=a[0]+e.getMouseX()-startX;doc.offsetY=a[1]+e.getMouseY()-startY;return;}
        if(!dragging)return;double dx=(e.getMouseX()-startX)/dragFactorX,dy=(e.getMouseY()-startY)/dragFactorY;
        guideX=guideY=null;
        if(resizing&&selected.isEmpty()){doc.pageWidth=Math.clamp(starts.get("page")[0]+dx,32,4096);doc.pageHeight=Math.clamp(starts.get("page")[1]+dy,32,4096);return;}
        var result=resizing?MachineLayoutSnap.resize(startRect.x()+startRect.width()+dx,startRect.y()+startRect.height()+dy,targets(),baseW,baseH,4/doc.zoom)
                :MachineLayoutSnap.move(startRect,startRect.x()+dx,startRect.y()+dy,targets(),baseW,baseH,4/doc.zoom);
        if(!Screen.hasControlDown()){guideX=result.guideX();guideY=result.guideY();dx=(guideX==null?doc.snap(startRect.x()+(resizing?startRect.width():0)+dx)-startRect.x()-(resizing?startRect.width():0):result.x()-(resizing?startRect.x()+startRect.width():startRect.x()));dy=(guideY==null?doc.snap(startRect.y()+(resizing?startRect.height():0)+dy)-startRect.y()-(resizing?startRect.height():0):result.y()-(resizing?startRect.y()+startRect.height():startRect.y()));}
        for(var entry:starts.entrySet()){var p=doc.parts.get(entry.getKey());var view=MachineLayoutCapture.views.get(entry.getKey());if(view==null)continue;double[] a=entry.getValue();
            if(resizing){p.scaleX=MachineLayoutDocument.scale(a[2]*(startRect.width()+dx)/Math.max(1,startRect.width()));p.scaleY=MachineLayoutDocument.scale(a[3]*(startRect.height()+dy)/Math.max(1,startRect.height()));if(Screen.hasShiftDown())p.scaleY=a[3]*(p.scaleX/a[2]);}
            else{p.dx=a[0]+dx/view.unitX();p.dy=a[1]+dy/view.unitY();}
        }
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void release(ScreenEvent.MouseButtonReleased.Pre e){if(!editing(e.getScreen()))return;e.setCanceled(true);if(dragging||panning){dragging=panning=false;guideX=guideY=null;save(false);rebuild();}for(var w:controls)w.mouseReleased(e.getMouseX(),e.getMouseY(),e.getButton());}
    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void scroll(ScreenEvent.MouseScrolled.Pre e){if(!editing(e.getScreen()))return;e.setCanceled(true);commit();if(e.getMouseX()>=inspectorX)listScroll-=Math.signum(e.getScrollDeltaY())*3;
        else if(Screen.hasControlDown()){remember();doc.zoom=MachineLayoutDocument.scale(doc.zoom+e.getScrollDeltaY()*.1);rebuild();save(false);}}
    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void key(ScreenEvent.KeyPressed.Pre e){
        if(e.getKeyCode()==GLFW.GLFW_KEY_F8&&supported(e.getScreen())){e.setCanceled(true);if(target!=null)finish();else{pending=e.getScreen();PacketDistributor.sendToServer(new MachineLayoutPayloads.Request());}return;}
        if(!editing(e.getScreen()))return;e.setCanceled(true);
        if(e.getKeyCode()==GLFW.GLFW_KEY_ESCAPE){finish();return;}
        for(var box:fields.values())if(box.isFocused()){if(e.getKeyCode()==257||e.getKeyCode()==335){commit();rebuild();}else box.keyPressed(e.getKeyCode(),e.getScanCode(),e.getModifiers());return;}
        if(Screen.hasControlDown()&&(e.getKeyCode()==GLFW.GLFW_KEY_Z||e.getKeyCode()==GLFW.GLFW_KEY_Y)){history(e.getKeyCode()==GLFW.GLFW_KEY_Z);return;}
        int dx=e.getKeyCode()==262?1:e.getKeyCode()==263?-1:0,dy=e.getKeyCode()==264?1:e.getKeyCode()==265?-1:0;
        if(dx!=0||dy!=0){remember();for(String id:selected){var p=doc.parts.get(id);var v=MachineLayoutCapture.views.get(id);if(!p.locked&&!childOfSelection(id)&&v!=null){p.dx+=dx*(Screen.hasShiftDown()?10:1)/v.unitX();p.dy+=dy*(Screen.hasShiftDown()?10:1)/v.unitY();}}rebuild();save(false);}
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void character(ScreenEvent.CharacterTyped.Pre e){if(!editing(e.getScreen()))return;e.setCanceled(true);for(var box:fields.values())if(box.isFocused())box.charTyped(e.getCodePoint(),e.getModifiers());}
    @SubscribeEvent public static void closing(ScreenEvent.Closing e){if(editing(e.getScreen()))finish();if(pending==e.getScreen())pending=null;}
    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut e){if(target!=null)finish();pending=null;}
}
