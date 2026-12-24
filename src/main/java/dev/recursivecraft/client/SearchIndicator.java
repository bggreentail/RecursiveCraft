package dev.recursivecraft.client;

import dev.recursivecraft.search.EnhancedSearchIndex.Condition;
import net.minecraft.client.gui.GuiGraphics;

/** Small, fixed category markers. No item models or asset lookups are needed per row. */
public enum SearchIndicator {
    ITEM,FLUID,CHEMICAL,BLOCK,FOOD,TOOL,ROOT,MATERIAL,PURPOSE,ATTRIBUTE,MOD,TAG,OPERATOR;
    public static SearchIndicator of(Condition c){
        return switch(c.id()){
            case "type:item"->ITEM;case "type:fluid"->FLUID;case "type:chemical"->CHEMICAL;
            case "type:block"->BLOCK;case "type:food"->FOOD;case "type:tool"->TOOL;
            default->category(c);
        };
    }
    private static SearchIndicator category(Condition c){
        return switch(c.category()){
            case "物品标签"->ITEM;case "方块标签"->BLOCK;case "流体标签"->FLUID;case "化学品标签"->CHEMICAL;
            case "词根"->ROOT;case "材料"->MATERIAL;case "用途"->PURPOSE;case "属性"->ATTRIBUTE;case "模组","入口"->MOD;
            case "连接词","分组","放宽建议"->OPERATOR;default->TAG;
        };
    }
    public void draw(GuiGraphics g,int x,int y){
        // The item/fluid sprites are AE2 19.2.17's actual type-filter icons, scaled to 10px.
        if(this==ITEM||this==FLUID){(this==ITEM?appeng.client.gui.Icon.TYPE_FILTER_ITEMS:appeng.client.gui.Icon.TYPE_FILTER_FLUIDS).getBlitter().dest(x,y,10,10).blit(g);return;}
        int ink=AeUi.TEXT;
        switch(this){
            case BLOCK->{g.fill(x+1,y+2,x+8,y+9,0xFF647690);g.fill(x+3,y,x+10,y+7,0xFFAAC2DC);g.fill(x+3,y+3,x+10,y+9,0xFF839CB7);g.fill(x+1,y+2,x+3,y+9,0xFF53677F);}
            case CHEMICAL->{g.fill(x+3,y,x+7,y+2,ink);g.fill(x+4,y+2,x+6,y+5,ink);g.fill(x+2,y+5,x+8,y+9,ink);g.fill(x+3,y+6,x+7,y+8,0xFF73C89E);}
            case FOOD->{g.fill(x+4,y,x+7,y+2,0xFF56A675);g.fill(x+2,y+3,x+8,y+8,0xFFD8717A);g.fill(x+3,y+8,x+7,y+9,0xFFAF4E5C);}
            case TOOL->{g.fill(x+1,y+1,x+9,y+3,0xFF96B8CA);g.fill(x+4,y+3,x+6,y+9,0xFFA68B69);g.fill(x+1,y+3,x+3,y+5,ink);}
            case ROOT->{g.fill(x+4,y,x+6,y+7,ink);g.fill(x+1,y+4,x+9,y+6,ink);g.fill(x,y+6,x+2,y+9,0xFF83AFE3);g.fill(x+8,y+6,x+10,y+9,0xFF83AFE3);}
            case MATERIAL->{g.fill(x+1,y+3,x+9,y+8,0xFFBE9A61);g.fill(x+2,y+2,x+8,y+4,0xFFE8C98B);g.fill(x+1,y+7,x+9,y+9,0xFF957349);}
            case PURPOSE->{g.fill(x+2,y,x+8,y+5,0xFFDAC674);g.fill(x+3,y+5,x+7,y+7,0xFFC4AA54);g.fill(x+3,y+8,x+7,y+10,ink);}
            case ATTRIBUTE->{for(int i=0;i<3;i++){g.fill(x+1,y+1+i*3,x+9,y+2+i*3,ink);int knob=x+2+i*2;g.fill(knob,y+i*3,knob+2,y+3+i*3,0xFF82BBD5);}}
            case MOD->{for(int i=0;i<4;i++){int dx=x+(i%2)*5,dy=y+(i/2)*5;g.fill(dx,dy,dx+4,dy+4,0xFF76AF7A);}}
            case OPERATOR->{g.fill(x+1,y+4,x+9,y+6,ink);g.fill(x+6,y+2,x+8,y+8,0xFFB6A6DE);}
            default->{g.fill(x+1,y+1,x+9,y+9,0xFF9A94BD);g.fill(x+3,y+3,x+5,y+5,AeUi.CARD);g.fill(x+5,y+5,x+8,y+6,ink);}
        }
    }
}
