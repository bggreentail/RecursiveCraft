package dev.recursivecraft.client;

import java.util.*;

/** BVH for card and edge rectangles; cost follows intersections instead of every expanded node. */
final class TreeViewportIndex {
    record Rect(int id,float left,float top,float right,float bottom) {
        boolean intersects(float l,float t,float r,float b){return right>=l&&left<=r&&bottom>=t&&top<=b;}
    }
    private static final class Branch {
        final float l,t,r,b;final Branch a,c;final List<Rect> entries;
        Branch(List<Rect> values,int depth) {
            float minX=Float.MAX_VALUE,minY=Float.MAX_VALUE,maxX=-Float.MAX_VALUE,maxY=-Float.MAX_VALUE;
            for(var v:values){minX=Math.min(minX,v.left);minY=Math.min(minY,v.top);maxX=Math.max(maxX,v.right);maxY=Math.max(maxY,v.bottom);}
            l=minX;t=minY;r=maxX;b=maxY;
            if(values.size()<=12){entries=List.copyOf(values);a=c=null;}
            else {
                values.sort((r-l>b-t)?Comparator.comparingDouble(v->v.left+v.right):Comparator.comparingDouble(v->v.top+v.bottom));
                int mid=values.size()/2;entries=List.of();
                a=new Branch(new ArrayList<>(values.subList(0,mid)),depth+1);
                c=new Branch(new ArrayList<>(values.subList(mid,values.size())),depth+1);
            }
        }
        void query(float left,float top,float right,float bottom,List<Integer> out){
            if(r<left||l>right||b<top||t>bottom)return;
            if(a!=null){a.query(left,top,right,bottom,out);c.query(left,top,right,bottom,out);}
            else for(var v:entries)if(v.intersects(left,top,right,bottom))out.add(v.id);
        }
    }
    private final Branch root;
    TreeViewportIndex(List<Rect> entries){root=entries.isEmpty()?null:new Branch(new ArrayList<>(entries),0);}
    List<Integer> query(float l,float t,float r,float b){
        var result=new ArrayList<Integer>();if(root!=null)root.query(l,t,r,b,result);return result;
    }
}
