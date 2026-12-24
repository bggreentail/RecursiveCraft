package dev.recursivecraft.schematic;

import it.unimi.dsi.fastutil.ints.IntArrayFIFOQueue;
import java.util.BitSet;

/** Bounded breadth-first wave from the clicked cell, including disconnected structure pieces. */
public final class ProjectionScanOrder {
    private final int width,height,length;
    private final BitSet visited=new BitSet();
    private final IntArrayFIFOQueue queue=new IntArrayFIFOQueue();
    public ProjectionScanOrder(int width,int height,int length,int x,int y,int z) {
        this.width=width;this.height=height;this.length=length;
        offer(x,y,z);
    }
    private void offer(int x,int y,int z) {
        if(x<0||y<0||z<0||x>=width||y>=height||z>=length)return;
        int index=(y*length+z)*width+x;
        if(!visited.get(index)) { visited.set(index);queue.enqueue(index); }
    }
    public boolean hasNext() { return !queue.isEmpty(); }
    public int peek() { return queue.firstInt(); }
    public int next() {
        int index=queue.dequeueInt(),x=index%width,z=index/width%length,y=index/(width*length);
        offer(x-1,y,z);offer(x+1,y,z);offer(x,y-1,z);offer(x,y+1,z);offer(x,y,z-1);offer(x,y,z+1);
        return index;
    }
}
