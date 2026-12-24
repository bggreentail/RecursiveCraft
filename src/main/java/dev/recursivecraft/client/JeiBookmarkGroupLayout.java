package dev.recursivecraft.client;

import java.util.*;

/** Merge only occupied group cells. Exclusion gaps and neighbouring groups are never painted over. */
public final class JeiBookmarkGroupLayout {
    public record Cell(String group,JeiBookmarkSelectionLayout.Area area) { }
    public record Frame(String group,JeiBookmarkSelectionLayout.Area area) { }
    private JeiBookmarkGroupLayout() { }
    public static List<Frame> frames(List<Cell> cells) {
        List<Cell> sorted=new ArrayList<>(cells);
        sorted.sort(Comparator.comparingInt((Cell c)->c.area.y()).thenComparingInt(c->c.area.x()));
        List<Frame> rows=new ArrayList<>();
        for(Cell c:sorted){
            if(!rows.isEmpty()){
                Frame previous=rows.getLast();var a=previous.area();var b=c.area();
                if(previous.group().equals(c.group())&&a.y()==b.y()&&a.height()==b.height()&&a.right()==b.x()){
                    rows.set(rows.size()-1,new Frame(c.group(),new JeiBookmarkSelectionLayout.Area(a.x(),a.y(),a.width()+b.width(),a.height())));continue;
                }
            }
            rows.add(new Frame(c.group(),c.area()));
        }
        List<Frame> result=new ArrayList<>();
        for(Frame row:rows){boolean merged=false;
            for(int i=0;i<result.size();i++){
                Frame previous=result.get(i);var a=previous.area();var b=row.area();
                if(previous.group().equals(row.group())&&a.x()==b.x()&&a.width()==b.width()&&a.bottom()==b.y()){
                    result.set(i,new Frame(row.group(),new JeiBookmarkSelectionLayout.Area(a.x(),a.y(),a.width(),a.height()+b.height())));merged=true;break;
                }
            }
            if(!merged)result.add(row);
        }
        return List.copyOf(result);
    }
}
