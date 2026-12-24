package dev.recursivecraft.client;

import java.util.*;

/** Row-major JEI cells. Every folder reserves a rectangle; ordinary bookmarks fill its free neighbours. */
public final class BookmarkFolderPacking {
    public record Unit(String id,int count,int columns,int rows,boolean folder) { }
    public record Cell(String unit,int member) { }
    private BookmarkFolderPacking() { }
    public static List<Cell> pack(List<Unit> units,int gridColumns){
        int columns=Math.max(1,gridColumns);var occupied=new BitSet();var cells=new ArrayList<Cell>();
        for(var unit:units){
            if(unit.count<1)continue;
            int width=unit.folder?Math.clamp(unit.columns<=0?columns:unit.columns,1,columns):1;
            int height=unit.folder?(unit.rows>0?Math.max(width==1?2:1,Math.clamp(unit.rows,1,64)):(unit.count+width-1)/width):1;
            int start=occupied.nextClearBit(0);
            while(true){
                if(start%columns+width>columns){start=occupied.nextClearBit((start/columns+1)*columns);continue;}
                boolean free=true;
                for(int row=0;row<height;row++){int first=start+row*columns;int used=occupied.nextSetBit(first);if(used>=0&&used<first+width){free=false;break;}}
                if(free)break;start=occupied.nextClearBit(start+1);
            }
            int member=0;
            for(int row=0;row<height;row++)for(int col=0;col<width;col++){
                int position=start+row*columns+col;while(cells.size()<=position)cells.add(null);
                cells.set(position,new Cell(unit.id,member<unit.count?member:-1));occupied.set(position);member++;
            }
        }
        return Collections.unmodifiableList(cells);
    }
    public static int capacity(int columns,int rows,int gridColumns){int width=Math.clamp(columns,1,Math.max(1,gridColumns));return width*Math.max(width==1?2:1,Math.clamp(rows,1,64))-1;}
}
