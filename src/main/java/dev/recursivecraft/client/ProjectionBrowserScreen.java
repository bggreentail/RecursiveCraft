package dev.recursivecraft.client;

import dev.recursivecraft.network.ProjectionPayloads;
import dev.recursivecraft.schematic.*;
import dev.recursivecraft.runtime.CraftResource;
import java.nio.file.*;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModList;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.network.PacketDistributor;

/** Shared compact blueprint/structure browser. File parsing and statistics never run in render(). */
abstract class ProjectionBrowserScreen extends ProjectionPage {
    private static final Map<Boolean,String> REMEMBERED=new HashMap<>();
    final boolean structure;
    List<String> files=List.of();
    String selected,search="",error="";
    Schematic schematic;
    List<SchematicStatistics.ModBlocks> statistics=List.of();
    SchematicCompatibility.Report compatibility;
    List<ProjectionPayloads.GapEntry> gaps=List.of();
    boolean loading,gapLoading,mods,spatialMatrix;
    int fileScroll,infoScroll,loadGeneration;
    private Button apply,rename,delete,aux,matrix,air,replace,stats,materials,warning;
    private boolean previewDragging;
    static final int WIDTH=560,HEIGHT=340,LIST_X=8,LIST_Y=86,LIST_W=176,LIST_H=114;
    static final int PREVIEW_X=190,PREVIEW_Y=86,PREVIEW_W=362,PREVIEW_H=218;
    static final int INFO_Y=226,INFO_H=78;
    ProjectionBrowserScreen(boolean structure) {
        super(Component.literal(structure?"结构生成":"建造蓝图"));this.structure=structure;spatialMatrix=structure;refreshFiles();
    }
    Path directory() {
        Path root=FMLPaths.GAMEDIR.get().resolve("schematics");
        return structure?root.resolve(ProjectionStructureService.FOLDER):root;
    }
    @Override protected void init() {
        fit(WIDTH,HEIGHT);refreshFiles();backButton(ProjectionActions::back);
        var searchBox=ProjectionUi.edit(12,42,LIST_W-8,10,Component.literal("搜索"));
        searchBox.setHint(Component.literal("搜索"));searchBox.setValue(search);searchBox.setResponder(s->{search=s;fileScroll=0;});addRenderableWidget(searchBox);
        matrix=addRenderableWidget(ProjectionUi.create(190,36,ProjectionUi.buttonWidth("空间矩阵 ×1"),18,Component.empty(),b->{spatialMatrix=!spatialMatrix;updateButtons();}));
        String warningLabel="⚠️兼容警告";
        warning=addRenderableWidget(ProjectionUi.create(PREVIEW_X+PREVIEW_W-6-ProjectionUi.buttonWidth(warningLabel),PREVIEW_Y+6,
                ProjectionUi.buttonWidth(warningLabel),18,Component.literal(warningLabel),
                b->Minecraft.getInstance().setScreen(new ProjectionCompatibilityScreen(this,compatibility))));
        replace=addRenderableWidget(ProjectionUi.create(190,60,ProjectionUi.buttonWidth("替换原方块：关"),18,Component.empty(),b->{ProjectionClientState.replaceBlocks=!ProjectionClientState.replaceBlocks;updateButtons();}));
        air=addRenderableWidget(ProjectionUi.create(190+ProjectionUi.buttonWidth("替换原方块：关")+6,60,ProjectionUi.buttonWidth("蓝图空气：保留"),18,Component.empty(),b->{ProjectionClientState.replaceAir=!ProjectionClientState.replaceAir;updateButtons();}));
        stats=addRenderableWidget(ProjectionUi.create(8,206,ProjectionUi.buttonWidth("模组统计"),18,Component.literal(mods?"材料清单":"模组统计"),b->{mods=!mods;infoScroll=0;stats.setMessage(Component.literal(mods?"材料清单":"模组统计"));}));
        materials=addRenderableWidget(ProjectionUi.create(8+ProjectionUi.buttonWidth("模组统计")+6,206,
                ProjectionUi.buttonWidth("统计材料"),18,Component.literal("统计材料"),b->openMaterials()));
        rename=addRenderableWidget(ProjectionUi.create(8,314,ProjectionUi.buttonWidth("重命名"),18,Component.literal("重命名"),b->Minecraft.getInstance().setScreen(new ProjectionRenameScreen(this,structure,selected))));
        delete=addRenderableWidget(ProjectionUi.create(8+ProjectionUi.buttonWidth("重命名")+6,314,ProjectionUi.buttonWidth("删除蓝图"),18,Component.literal(structure?"删除结构":"删除蓝图"),b->confirmDelete()));
        String action=structure?"生成结构":"应用投影",extra=structure?"另存蓝图":"保存到 JEI";
        int aw=ProjectionUi.buttonWidth(action),ew=ProjectionUi.buttonWidth(extra);
        apply=addRenderableWidget(ProjectionUi.create(WIDTH-8-aw,314,aw,18,Component.literal(action),b->apply()));
        aux=addRenderableWidget(ProjectionUi.create(WIDTH-14-aw-ew,314,ew,18,Component.literal(extra),b->{
            if(structure)PacketDistributor.sendToServer(new ProjectionPayloads.SaveStructureBlueprint(selected));
            else { boolean ok=ProjectionMaterialSummaryTracker.bookmark(selected,gaps);OperationFeedback.show(Component.literal(ok?"已保存到 JEI":"JEI 尚未就绪"),!ok); }
        }));
        updateButtons();
        if(selected==null && files.contains(REMEMBERED.get(structure)))select(REMEMBERED.get(structure));
    }
    void refreshFiles() {
        try {
            Files.createDirectories(directory());
            try(var paths=Files.walk(directory(),structure?1:4)) {
                files=paths.filter(Files::isRegularFile).filter(p->structure||!p.startsWith(directory().resolve(ProjectionStructureService.FOLDER)))
                        .map(p->directory().relativize(p).toString()).filter(n->{String v=n.toLowerCase(Locale.ROOT);return v.endsWith(".schem")||v.endsWith(".schematic")||v.endsWith(".litematic")||v.endsWith(".nbt");})
                        .sorted(String.CASE_INSENSITIVE_ORDER).toList();
            }
        }catch(Exception e){files=List.of();error="无法读取蓝图目录";}
        if(selected!=null&&!files.contains(selected)){selected=null;schematic=null;statistics=List.of();compatibility=null;gaps=List.of();loading=false;loadGeneration++;SchematicGuiPreview.release();}
        updateButtons();
    }
    List<String> filtered() { return search.isBlank()?files:files.stream().filter(n->PinyinSearch.matches(display(n),n,search)).toList(); }
    private String display(String n) { return structure?ProjectionStructureService.displayName(n):n; }
    void select(String name) {
        selected=name;REMEMBERED.put(structure,name);schematic=null;statistics=List.of();compatibility=null;gaps=List.of();infoScroll=0;error="";loading=true;gapLoading=!structure;
        int generation=++loadGeneration;SchematicGuiPreview.release();updateButtons();
        var mc=Minecraft.getInstance();if(mc.level==null)return;
        var registry=mc.level.registryAccess();Path path=directory().resolve(name);
        java.util.concurrent.CompletableFuture.supplyAsync(()->{
            var decoded=SchematicReader.readAny(path,registry);
            SchematicCompatibility.Report report=null;
            try { report=SchematicCompatibility.inspect(path); }
            catch(java.io.IOException | RuntimeException ignored) { }
            return decoded==null?null:new Loaded(decoded,SchematicStatistics.count(decoded),report);
        },net.minecraft.Util.ioPool()).whenComplete((value,failure)->mc.execute(()->{
            if(generation!=loadGeneration)return;
            loading=false;
            if(failure!=null||value==null){error="蓝图读取失败";gapLoading=false;}
            else {schematic=value.schematic();statistics=value.statistics();compatibility=value.compatibility();if(!structure)PacketDistributor.sendToServer(new ProjectionPayloads.RequestGap(name));}
            updateButtons();
        }));
    }
    private record Loaded(Schematic schematic,List<SchematicStatistics.ModBlocks> statistics,SchematicCompatibility.Report compatibility) {}
    public void updateGap(String name,List<ProjectionPayloads.GapEntry> entries) {
        if(!Objects.equals(name,selected))return;gaps=List.copyOf(entries);gapLoading=false;updateButtons();
    }
    private void updateButtons() {
        if(apply==null)return;
        // A missing or still-loading material checklist does not prevent opening
        // the projection. Placement itself checks materials block by block.
        apply.active=schematic!=null;
        materials.active=schematic!=null;
        warning.visible=compatibility!=null&&compatibility.warns();
        rename.active=delete.active=selected!=null;
        aux.active=structure?selected!=null:schematic!=null;
        matrix.setMessage(Component.literal(spatialMatrix?"空间矩阵 ×1":structure?"结构矩阵 ×1":"普通材料"));
        replace.setMessage(Component.literal("替换原方块："+(ProjectionClientState.replaceBlocks?"开":"关")));
        air.visible=ProjectionClientState.replaceBlocks;air.active=air.visible;
        air.setMessage(Component.literal("蓝图空气："+(ProjectionClientState.replaceAir?"替换":"保留")));
    }
    private void apply() {
        if(!apply.active)return;
        if(structure)ProjectionClientState.setStructureGhost(schematic,selected);
        else ProjectionClientState.setGhost(schematic,selected,0,false,false,gaps);
        ProjectionClientState.ghostWarning=compatibility!=null&&compatibility.warns()?compatibility.summary():"";
        ProjectionClientState.useSpatialMatrix(spatialMatrix);Minecraft.getInstance().setScreen(null);
    }
    private void openMaterials() {
        if(schematic==null)return;
        Map<String,Long> missing=new HashMap<>();
        for(var entry:gaps)missing.put(entry.id(),entry.missing());
        List<PlanningMaterialsScreen.Material> rows=new ArrayList<>();
        schematic.materials().forEach((item,required)->{
            String id=BuiltInRegistries.ITEM.getKey(item).toString();
            String resource=CraftResource.item(new ItemStack(item)).wire();
            rows.add(new PlanningMaterialsScreen.Material(resource,required,missing.getOrDefault(id,0L)));
        });
        rows.sort(Comparator.comparingLong(PlanningMaterialsScreen.Material::required).reversed()
                .thenComparing(PlanningMaterialsScreen.Material::resource));
        boolean shortfall=rows.stream().anyMatch(row->row.missing()>0);
        Minecraft.getInstance().setScreen(new PlanningMaterialsScreen(this,rows,
                Component.literal("投影材料统计"),Component.literal(structure?"结构方块材料":shortfall?"部分材料缺失":"蓝图方块材料"),
                shortfall?0xFF885000:0xFF17683B));
    }
    private void confirmDelete() {
        if(selected==null)return;
        String file=selected;
        Minecraft.getInstance().setScreen(new ProjectionDeleteScreen(this,display(file),()->
                PacketDistributor.sendToServer(new ProjectionPayloads.ManageFile(structure,"delete",file,""))));
    }
    @Override protected void renderPage(GuiGraphics g,int mx,int my,float partial) {
        ProjectionUi.frame(g,0,0,WIDTH,HEIGHT,title.getString());
        text(g,"蓝图 "+filtered().size(),8,67,AeUi.MUTED);
        AeUi.wellFrame(g,LIST_X,LIST_Y,LIST_W,LIST_H);
        var visible=filtered();int rows=(LIST_H-4)/18;fileScroll=Math.min(fileScroll,Math.max(0,visible.size()-rows));
        for(int row=0;row<rows && row+fileScroll<visible.size();row++) {
            String n=visible.get(row+fileScroll);int y=LIST_Y+2+row*18;
            if(n.equals(selected)||inside(mx,my,LIST_X+1,y,LIST_W-2,18))g.fill(LIST_X+1,y,LIST_X+LIST_W-1,y+18,n.equals(selected)?AeUi.ACCENT:AeUi.SUNK);
            text(g,font.plainSubstrByWidth(display(n),LIST_W-10),LIST_X+4,y+4,AeUi.TEXT);
        }
        AeUi.wellScrollbar(g,LIST_X,LIST_Y,LIST_W,LIST_H,rows,fileScroll,visible.size());
        AeUi.wellFrame(g,PREVIEW_X,PREVIEW_Y,PREVIEW_W,PREVIEW_H);
        // 1.21.1 GuiGraphics does not apply its pose to scissor coordinates.
        // The page is centred/scaled, so using local coordinates clips its right
        // and bottom half at a fixed screen-space line, regardless of depth.
        g.flush();
        var clip=IconClipBounds.transform(g.pose().last().pose(),PREVIEW_X+2,PREVIEW_Y+2,PREVIEW_W-4,PREVIEW_H-4);
        g.enableScissor(clip.left(),clip.top(),clip.right(),clip.bottom());
        if(schematic!=null)SchematicGuiPreview.render(g,schematic,PREVIEW_X+6,PREVIEW_Y+6,PREVIEW_W-12,PREVIEW_H-26);
        else text(g,loading?"正在读取蓝图…":error.isEmpty()?"选择蓝图":error,PREVIEW_X+12,PREVIEW_Y+12,AeUi.MUTED);
        g.flush();
        g.disableScissor();
        g.pose().pushPose();g.pose().translate(0,0,700);
        if(schematic!=null)text(g,schematic.width()+" × "+schematic.height()+" × "+schematic.length(),PREVIEW_X+8,PREVIEW_Y+PREVIEW_H-16,AeUi.MUTED);
        renderInfo(g,mx,my);
        super.renderPage(g,mx,my,partial);
        g.pose().popPose();
    }
    private void renderInfo(GuiGraphics g,int mx,int my) {
        AeUi.wellFrame(g,8,INFO_Y,LIST_W,INFO_H);
        int rowHeight=mods?30:22,rows=(INFO_H-4)/rowHeight;
        int count=mods?statistics.size():gaps.size();infoScroll=Math.min(infoScroll,Math.max(0,count-rows));
        if(!mods&&(structure||spatialMatrix)) {text(g,spatialMatrix?"空间矩阵 ×1":"结构矩阵 ×1",14,INFO_Y+8,AeUi.TEXT);return;}
        if(!mods&&gapLoading){text(g,"正在读取材料…",14,INFO_Y+8,AeUi.MUTED);return;}
        for(int row=0;row<rows&&row+infoScroll<count;row++) {
            int y=INFO_Y+3+row*rowHeight;
            if(mods) {
                var entry=statistics.get(row+infoScroll);
                String label=entry.id().equals("minecraft")?"Minecraft":ModList.get().getModContainerById(entry.id()).map(m->m.getModInfo().getDisplayName()).orElse(entry.id());
                text(g,font.plainSubstrByWidth(label,LIST_W-12),14,y+2,AeUi.TEXT);
                text(g,entry.blocks()+" 方块 · "+entry.kinds()+" 种",14,y+15,AeUi.MUTED);
            } else {
                var entry=gaps.get(row+infoScroll);var id=ResourceLocation.tryParse(entry.id());
                if(id!=null)g.renderItem(new ItemStack(BuiltInRegistries.ITEM.get(id)),12,y+1);
                text(g,font.plainSubstrByWidth(entry.name(),75),32,y+5,AeUi.TEXT);
                boolean hovered=inside(mx,my,8,y,LIST_W,22);
                if(entry.missing()>0&&hovered) {
                    ProjectionUi.button(g,118,y,"AE",inside(mx,my,118,y,24,18));
                    ProjectionUi.button(g,146,y,"规划",inside(mx,my,146,y,28,18));
                } else {
                    String amount=entry.missing()>0?entry.required()+"/"+entry.missing():"×"+entry.required();
                    text(g,font.plainSubstrByWidth(amount,66),110,y+5,entry.missing()>0?0xFFAE2719:AeUi.MUTED);
                }
                if(hovered&&mx<118)
                    GuiLayering.tooltip(g,font,Component.literal(entry.name()+" · 需 "+entry.required()+" / 缺 "+entry.missing()),mx,my);
            }
        }
        AeUi.wellScrollbar(g,8,INFO_Y,LIST_W,INFO_H,rows,infoScroll,count);
    }
    @Override protected boolean clicked(double x,double y,int button) {
        if(super.clicked(x,y,button))return true;
        setFocused(null);
        if(button!=0)return false;
        if(inside(x,y,LIST_X+1,LIST_Y+2,LIST_W-2,LIST_H-4)) {
            int index=fileScroll+((int)y-LIST_Y-2)/18;var f=filtered();if(index<f.size()){UpgradeClickSound.play();select(f.get(index));}return true;
        }
        if(inside(x,y,PREVIEW_X,PREVIEW_Y,PREVIEW_W,PREVIEW_H)){previewDragging=true;return true;}
        if(!mods&&!spatialMatrix&&!structure&&inside(x,y,8,INFO_Y,LIST_W,INFO_H)) {
            int row=((int)y-INFO_Y-3)/22,index=infoScroll+row,top=INFO_Y+3+row*22;
            if(row>=0&&row<(INFO_H-4)/22&&index<gaps.size()&&gaps.get(index).missing()>0) {
                var entry=gaps.get(index);boolean ae=inside(x,y,118,top,24,18),plan=inside(x,y,146,top,28,18);
                if(ae||plan){UpgradeClickSound.play();if(plan)RecursiveCraftClient.expectModTerminalOpen();PacketDistributor.sendToServer(new ProjectionPayloads.RequestMissingMaterial(entry.id(),entry.missing(),ae));return true;}
            }
        }
        return false;
    }
    @Override protected boolean dragged(double x,double y,int button,double dx,double dy) {
        if(previewDragging&&button==0){SchematicGuiPreview.rotate((float)dx*.6f,0);return true;}return super.dragged(x,y,button,dx,dy);
    }
    @Override protected boolean released(double x,double y,int button) {if(previewDragging){previewDragging=false;return true;}return super.released(x,y,button);}
    @Override protected boolean scrolled(double x,double y,double dx,double dy) {
        if(inside(x,y,PREVIEW_X,PREVIEW_Y,PREVIEW_W,PREVIEW_H)){SchematicGuiPreview.zoomBy((float)dy);return true;}
        if(inside(x,y,8,INFO_Y,LIST_W,INFO_H)){infoScroll=Math.max(0,infoScroll-(int)Math.signum(dy));return true;}
        if(inside(x,y,LIST_X,LIST_Y,LIST_W,LIST_H)){fileScroll=Math.max(0,fileScroll-(int)Math.signum(dy));return true;}
        return super.scrolled(x,y,dx,dy);
    }
    @Override public void onClose() {ProjectionActions.back();}
    @Override public void removed() {SchematicGuiPreview.release();super.removed();}
}
