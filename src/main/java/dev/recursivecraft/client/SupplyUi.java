package dev.recursivecraft.client;

import net.minecraft.client.gui.GuiGraphics;

/** Lower half is a settings list; the picker is a read-only map of real backpack indices. */
public final class SupplyUi {
    public record Row(boolean occupied,boolean enabled,String current,String target,int destination,double progress) {}
    private SupplyUi() {}
    public static void draw(GuiGraphics g,int mx,int my,int selected,boolean editing,Row[] rows,boolean editable,int scroll,boolean picker,int destination){
        g.fill(8,148,ReplenishmentLayout.WIDTH-8,149,AeUi.HILITE);
        ReplenishmentUi.text(g,"供货升级",8,154,100);
        if(picker){
            var back=ReplenishmentLayout.pickerBack();ProjectionUi.drawButton(g,back.x(),back.y(),back.w(),back.h(),"返回",back.contains(mx,my),true);
            for(int i=0;i<36;i++){var slot=ReplenishmentLayout.pickerSlot(i);AeUi.textFieldFrame(g,slot.x(),slot.y(),slot.w(),slot.h(),i==destination||slot.contains(mx,my));}
            return;
        }
        ReplenishmentUi.text(g,"槽内",60,164,72);ReplenishmentUi.text(g,"维持量",136,164,72);
        for(int i=0;i<ReplenishmentLayout.SUPPLY_ROWS;i++){
            var row=ReplenishmentLayout.supplyRow(i);var data=rows[i];var item=ReplenishmentLayout.supplyItem(i);var field=ReplenishmentLayout.supplyField(i);
            AeUi.textFieldFrame(g,item.x(),item.y(),20,20,i==selected);
            AeUi.textFieldFrame(g,60,row.y(),72,20,false);AeUi.textFieldFrame(g,field.x(),field.y(),field.w(),field.h(),i==selected&&editing);
            if(!data.occupied())continue;
            AeUi.toggle(g,8,row.y()+4,data.enabled(),editable&&new ReplenishmentLayout.Box(8,row.y()+4,23,12).contains(mx,my));
            ReplenishmentUi.text(g,data.current(),64,ReplenishmentLayout.textY(field),64);
            if(i!=selected)ReplenishmentUi.text(g,data.target(),140,ReplenishmentLayout.textY(field),64);
            var dest=ReplenishmentLayout.supplyDestination(i);ProjectionUi.drawButton(g,dest.x(),dest.y(),dest.w(),dest.h(),data.destination()<0?"选槽":""+(data.destination()+1),dest.contains(mx,my),editable);
            g.fill(60,row.y()+21,208,row.y()+23,AeUi.SHADOW);int filled=(int)(148*Math.clamp(data.progress(),0,1));if(filled>0)g.fill(60,row.y()+21,60+filled,row.y()+23,data.enabled()?0xFF62A674:AeUi.FACE);
        }
        var track=ReplenishmentLayout.supplyScrollbar();AeUi.textFieldFrame(g,track.x(),track.y(),track.w(),track.h(),false);
        var thumb=ReplenishmentLayout.supplyThumb(64,scroll);AeUi.button(g,thumb.x(),thumb.y(),thumb.w(),thumb.h(),thumb.contains(mx,my));
    }
}
