package dev.recursivecraft.client;

import dev.recursivecraft.network.CraftlinePayloads;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Read-only raw-material summary for a completed planning preview, including craftable plans. */
final class PlanningMaterialsScreen extends Screen {
    record Material(String resource, long required, long missing) { }
    private final Screen previous;
    private final List<Material> materials;
    private final Component status;
    private final int statusColor;
    private int scroll;
    private int desiredWidth=400;
    private final Map<String,Long> available = new LinkedHashMap<>();
    static final Comparator<Material> MATERIAL_ORDER=Comparator.comparing((Material m)->m.missing()<=0)
            .thenComparing(Comparator.comparingLong(Material::required).reversed()).thenComparing(Material::resource);

    PlanningMaterialsScreen(Screen previous, CraftlinePayloads.PlanPreview preview) {
        super(Component.translatable("gui.recursivecraft.material_list"));
        this.previous = previous;
        this.materials = summarize(preview);
        preview.nodes().forEach(node -> available.merge(node.item(),node.available(),Math::max));
        this.status = Component.translatable(preview.craftable()
                ? "gui.recursivecraft.materials_ready" : "gui.recursivecraft.materials_missing");
        this.statusColor = preview.craftable() ? 0xFF17683B : 0xFF885000;
    }

    PlanningMaterialsScreen(Screen previous, List<Material> materials, Component title, Component status, int statusColor) {
        super(title);
        this.previous = previous;
        this.materials = materials.stream().sorted(MATERIAL_ORDER).toList();
        this.status = status;
        this.statusColor = statusColor;
    }

    static List<Material> summarize(CraftlinePayloads.PlanPreview preview) {
        if (preview == null) return List.of();
        if(!preview.requiredMaterials().isEmpty()) {
            var missing=new LinkedHashMap<String,Long>();
            preview.missing().forEach(value->missing.merge(value.item(),value.amount(),Math::max));
            return preview.requiredMaterials().stream().map(value->new Material(value.item(),value.amount(),
                    missing.getOrDefault(value.item(),0L)))
                    .sorted(MATERIAL_ORDER).toList();
        }
        Map<String, long[]> merged = new LinkedHashMap<>();
        Map<String, Long> seeds = new LinkedHashMap<>();
        // Nodes without a selected recipe are the terminal inputs of the plan.
        // Their required amounts include stock already held by AE, so the list
        // stays useful when the plan is craftable and missing() is empty.
        for (var node : preview.nodes()) {
            if (node.required() <= 0 || !node.recipe().isEmpty() || node.pruned()) continue;
            // Cycle leaves are working inventory reused in successive waves, not
            // independent purchases. The planner's global deficit is authoritative.
            if(node.cycle()) {seeds.merge(node.item(),node.required(),Math::max);continue;}
            long[] amounts = merged.computeIfAbsent(node.item(), ignored -> new long[2]);
            amounts[0] = saturatedAdd(amounts[0], node.required());
        }
        seeds.forEach((resource,amount)->{
            long[] values=merged.computeIfAbsent(resource,ignored->new long[2]);
            values[0]=Math.max(values[0],amount);
        });
        for (var missing : preview.missing()) {
            long[] amounts = merged.computeIfAbsent(missing.item(), ignored -> new long[2]);
            amounts[0] = Math.max(amounts[0], missing.amount());
            amounts[1] = Math.max(amounts[1], missing.amount());
        }
        List<Material> result = new ArrayList<>();
        merged.forEach((resource, amounts) -> result.add(new Material(resource, amounts[0], amounts[1])));
        result.sort(MATERIAL_ORDER);
        return List.copyOf(result);
    }

    private static long saturatedAdd(long left, long right) {
        return left > Long.MAX_VALUE - right ? Long.MAX_VALUE : left + right;
    }

    private MaterialListLayout layout(){return new MaterialListLayout(width,height,materials.size(),desiredWidth);}
    private int panelWidth(){return layout().width();}
    private int panelHeight(){return layout().height();}
    private int left(){return layout().left();}
    private int top(){return layout().top();}
    private int visibleRows(){return layout().visibleRows();}
    private int totalRows(){return materials.size();}

    @Override
    protected void init() {
        int nameWidth=materials.stream().mapToInt(m->font.width(CraftlineTerminalScreen.resourceName(m.resource()))).max().orElse(80);
        desiredWidth=Math.clamp(nameWidth+220,300,520);
        scroll=Math.clamp(scroll,0,layout().maxScroll());
        addRenderableWidget(AeStyleButton.createTerminal(left() + panelWidth() - 80,
                top() + panelHeight() - 29, 68, 20,
                Component.translatable("gui.recursivecraft.materials_back"), button -> onClose())).setTone(AeStyleButton.Tone.QUIET);
    }

    @Override
    public void onClose() { minecraft.setScreen(previous); }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double deltaX, double deltaY) {
        scroll = Math.clamp(scroll - (int) Math.signum(deltaY), 0,
                Math.max(0, totalRows() - visibleRows()));
        return true;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        g.fill(0, 0, width, height, 0x88000000);
        int x = left(), y = top(), w = panelWidth(), h = panelHeight();
        AeUi.panel(g, x, y, w, h);
        g.drawString(font,font.plainSubstrByWidth(title.getString(),Math.max(1,w-font.width(status)-36)),x+12,y+12,AeUi.TEXT,false);
        g.drawString(font, status, x + w - font.width(status) - 12,
                y + 12, statusColor, false);
        g.fill(x + 12, y + 30, x + w - 12, y + 31, AeUi.HILITE);
        int bodyX=x+12,bodyY=y+50,bodyW=w-24,bodyH=visibleRows()*MaterialListLayout.ROW_HEIGHT+4;
        int amountWidth=Math.clamp(bodyW/5,36,80);
        int missingRight=bodyX+bodyW-9,requiredRight=missingRight-amountWidth-6;
        g.drawString(font,"材料",bodyX+24,y+36,AeUi.MUTED,false);
        g.drawString(font,"已有/需求",requiredRight-font.width("已有/需求"),y+36,AeUi.MUTED,false);
        g.drawString(font,"缺少数量",missingRight-font.width("缺少数量"),y+36,AeUi.MUTED,false);
        TerminalUiPaint.recess(g, bodyX, bodyY, bodyW, bodyH);
        g.enableScissor(bodyX+2,bodyY+2,bodyX+bodyW-2,bodyY+bodyH-2);
        Component hoveredName=null;
        for(int slot=0;slot<visibleRows();slot++) {
            int index=scroll+slot;if(index>=materials.size())break;
            Material material=materials.get(index);
            int cellX=bodyX+3,cellY=bodyY+2+slot*MaterialListLayout.ROW_HEIGHT;
            boolean highlight=mouseX>=cellX&&mouseX<bodyX+bodyW-3&&mouseY>=cellY&&mouseY<cellY+24;
            TerminalUiPaint.insetRow(g,cellX,cellY,bodyW-6,24,false,highlight);
            AeUi.slotFrame(g,cellX+2,cellY+3,highlight?AeUi.CARD_LIGHT:AeUi.CARD);
            CraftlineTerminalScreen.renderMaterialIcon(g,material.resource(),cellX+3,cellY+4);
            String name=CraftlineTerminalScreen.resourceName(material.resource()).getString();
            String required=CraftlineTerminalScreen.materialAmount(material.resource(),material.required());
            String missing=CraftlineTerminalScreen.materialAmount(material.resource(),material.missing());
            String held=CraftlineTerminalScreen.materialAmount(material.resource(),available.getOrDefault(material.resource(),Math.max(0,material.required()-material.missing())));
            String shownRequired=font.plainSubstrByWidth(held+"/"+required,amountWidth+30);
            String shownMissing=font.plainSubstrByWidth(missing,amountWidth);
            g.drawString(font,font.plainSubstrByWidth(name,Math.max(8,requiredRight-amountWidth-cellX-57)),cellX+25,cellY+8,AeUi.TEXT,false);
            g.drawString(font,shownRequired,requiredRight-font.width(shownRequired),cellY+8,AeUi.MUTED,false);
            g.drawString(font,shownMissing,missingRight-font.width(shownMissing),cellY+8,material.missing()>0?0xFFAE2719:AeUi.MUTED,false);
            if(highlight)hoveredName=Component.literal(name+" · 需要 "+required+" · 缺少 "+missing+"\n"+material.resource());
        }
        g.disableScissor();
        AeUi.wellScrollbar(g, bodyX, bodyY, bodyW, bodyH, visibleRows(), scroll, totalRows());
        if (materials.isEmpty()) g.drawCenteredString(font, Component.translatable("gui.recursivecraft.materials_empty"), x + w / 2,
                bodyY + bodyH / 2, AeUi.MUTED);
        super.render(g, mouseX, mouseY, partialTick);
        if (hoveredName != null) GuiLayering.tooltip(g, font, hoveredName, mouseX, mouseY);
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        // Screen.render invokes this after our foreground. Vanilla's blur would
        // therefore blur the material list itself, not just the world behind it.
    }
}
