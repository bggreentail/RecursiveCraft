package dev.recursivecraft.client;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;

/** Shared production drawing for binding results and startup indexing; also used by offline previews. */
final class BindingHudUi {
    private BindingHudUi(){}
    record Box(int x,int y,int width,int height){}
    static final int GAP=4, INDEX_HEIGHT=43, COMPACT_INDEX_HEIGHT=32;
    static int hudBottom(int screenHeight,int leftHeight,int rightHeight){
        return screenHeight-Math.max(39,Math.max(leftHeight,rightHeight))-GAP;
    }
    static int indexHeight(int bottom,boolean bindingVisible){
        return bindingVisible&&bottom-8<59+GAP+INDEX_HEIGHT?COMPACT_INDEX_HEIGHT:INDEX_HEIGHT;
    }
    static int bindingRows(int bottom,int indexHeight){
        return Math.clamp((bottom-8-(indexHeight>0?indexHeight+GAP:0)-26)/11,0,5);
    }
    static Box bindingBox(int screenWidth,int bottom,int contentWidth,int rows){
        int width=Math.min(Math.max(160,contentWidth+32),Math.min(300,Math.max(48,screenWidth-16)));
        int height=26+Math.max(0,rows)*11;
        return new Box((screenWidth-width)/2,Math.max(8,bottom-height),width,height);
    }
    static List<String> wrap(Font font,String text,int width,int limit){
        var result=new ArrayList<String>();
        String remaining=text==null?"":text.replace('\n',' ');
        while(!remaining.isEmpty()&&result.size()<limit){
            String part=font.plainSubstrByWidth(remaining,Math.max(1,width));
            if(part.isEmpty())break;
            if(part.length()<remaining.length()&&Character.isLetter(part.charAt(part.length()-1))
                    &&part.charAt(part.length()-1)<128&&Character.isLetter(remaining.charAt(part.length()))){
                int space=part.lastIndexOf(' ');if(space>part.length()/2)part=part.substring(0,space+1);
            }
            remaining=remaining.substring(part.length());
            if(result.size()==limit-1&&!remaining.isEmpty())part=font.plainSubstrByWidth(part,Math.max(1,width-font.width("…")))+"…";
            result.add(part);
        }
        return List.copyOf(result);
    }
    static Box binding(GuiGraphics g,Font font,int sw,int bottom,int maxRows,String title,String target,String detail,boolean failed){
        int content=Math.max(font.width(title),Math.max(font.width(target),font.width(detail)));
        var provisional=bindingBox(sw,bottom,content,0);
        int available=provisional.width()-32;
        int separator=target.lastIndexOf(" · ");
        int targetLimit=Math.min(2,Math.max(0,maxRows-1));
        var targetLines=font.width(target)>available&&separator>0&&targetLimit>1
                ?List.of(font.plainSubstrByWidth(target.substring(0,separator),Math.max(1,available-font.width("…")))+"…",
                        font.plainSubstrByWidth(target.substring(separator+3),available))
                :wrap(font,target,available,targetLimit);
        if(targetLimit==1&&separator>0&&font.width(target)>available){
            String coordinates=target.substring(separator+3);
            int nameWidth=available-font.width("… · "+coordinates);
            targetLines=List.of((nameWidth>0?font.plainSubstrByWidth(target.substring(0,separator),nameWidth)+"… · ":"")+coordinates);
        }
        var detailLines=wrap(font,detail,available,Math.min(3,maxRows-targetLines.size()));
        var box=bindingBox(sw,bottom,content,targetLines.size()+detailLines.size());
        AeUi.hintPanel(g,box.x(),box.y(),box.width(),box.height(),failed?AeUi.RED:AeUi.GREEN);
        g.drawString(font,font.plainSubstrByWidth(title,box.width()-32),box.x()+16,box.y()+6,AeUi.TEXT,false);
        int row=box.y()+19;
        for(var text:targetLines){g.drawString(font,text,box.x()+16,row,AeUi.TEXT,false);row+=11;}
        for(var text:detailLines){g.drawString(font,text,box.x()+16,row,AeUi.MUTED,false);row+=11;}
        return box;
    }
    static Box indexing(GuiGraphics g,Font font,int sw,int bottom,int height,int processed,int total,String title){
        int width=Math.min(280,Math.max(48,sw-16));
        var box=new Box((sw-width)/2,Math.max(8,bottom-height),width,height);
        int safeTotal=Math.max(1,total),done=Math.clamp(processed,0,safeTotal);
        String percent=Math.round(done*100.0/safeTotal)+"%";
        AeUi.hintPanel(g,box.x(),box.y(),width,box.height(),AeUi.ACCENT);
        g.drawString(font,font.plainSubstrByWidth(title,Math.max(1,width-40-font.width(percent))),box.x()+16,box.y()+6,AeUi.TEXT,false);
        g.drawString(font,percent,box.x()+width-16-font.width(percent),box.y()+6,AeUi.TEXT,false);
        String count=done+" / "+safeTotal;
        g.drawString(font,font.plainSubstrByWidth(count,width-32),box.x()+16,box.y()+19,AeUi.MUTED,false);
        int x=box.x()+16,y=box.y()+31,w=width-32;
        if(height==COMPACT_INDEX_HEIGHT){
            x+=font.width(count)+8;y=box.y()+21;w=box.x()+width-16-x;
        }
        g.fill(x,y,x+w,y+5,AeUi.SHADOW);
        g.fill(x+1,y+1,x+w-1,y+4,AeUi.SUNK);
        int filled=(int)Math.round((w-2)*done/(double)safeTotal);
        if(filled>0)g.fill(x+1,y+1,x+1+filled,y+4,AeUi.ACCENT);
        return box;
    }
}
