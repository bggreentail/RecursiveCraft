package dev.recursivecraft.client;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

/** Visual grouping only: every selectable child retains its original option index. */
final class SelectionRowsLayout {
    record Row(String family,int optionIndex,int height) {
        boolean header(){return optionIndex<0;}
    }
    record Slot(Row row,int y) { }
    static List<Row> rows(List<String> families,boolean recipes) {
        var rows=new ArrayList<Row>();
        if(!recipes) {for(int i=0;i<families.size();i++)rows.add(new Row("",i,28));}
        else {
            var groups=new LinkedHashMap<String,List<Integer>>();
            for(int i=0;i<families.size();i++)groups.computeIfAbsent(families.get(i),key->new ArrayList<>()).add(i);
            groups.forEach((family,indices)->{
                rows.add(new Row(family,-1,24));
                indices.forEach(index->rows.add(new Row(family,index,28)));
            });
        }
        return List.copyOf(rows);
    }
    static int bodyHeight(List<Row> rows,int available) {
        return Math.max(28,Math.min(Math.max(28,available),rows.stream().mapToInt(Row::height).sum()));
    }
    static int maxScroll(List<Row> rows,int height) {
        int start=rows.size(),used=0;
        while(start>0 && used+rows.get(start-1).height()<=height)used+=rows.get(--start).height();
        return Math.min(Math.max(0,rows.size()-1),start);
    }
    static List<Slot> slots(List<Row> rows,int scroll,int height) {
        var slots=new ArrayList<Slot>();int y=0;
        for(int i=Math.clamp(scroll,0,maxScroll(rows,height));i<rows.size()&&y<height;i++) {
            Row row=rows.get(i);slots.add(new Slot(row,y));y+=row.height();
        }
        return List.copyOf(slots);
    }
    static int optionAt(List<Slot> slots,int y,int height) {
        if(y<0||y>=height)return -1;
        return slots.stream().filter(slot->y>=slot.y()&&y<slot.y()+slot.row().height()-2)
                .mapToInt(slot->slot.row().optionIndex()).findFirst().orElse(-1);
    }
}
