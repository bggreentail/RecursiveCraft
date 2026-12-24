package dev.recursivecraft.client;

import org.joml.Matrix4f;
import org.joml.Vector3f;

/** GuiGraphics scissors use screen coordinates, even when its pose is scaled or translated. */
record IconClipBounds(int left, int top, int right, int bottom) {
    static IconClipBounds transform(Matrix4f matrix, int x, int y, int size) {
        return transform(matrix,x,y,size,size);
    }
    static IconClipBounds transform(Matrix4f matrix, int x, int y, int width, int height) {
        float minX=Float.POSITIVE_INFINITY,minY=Float.POSITIVE_INFINITY;
        float maxX=Float.NEGATIVE_INFINITY,maxY=Float.NEGATIVE_INFINITY;
        var point=new Vector3f();
        for (int corner=0;corner<4;corner++) {
            matrix.transformPosition(x+(corner%2)*width,y+(corner/2)*height,0,point);
            minX=Math.min(minX,point.x); minY=Math.min(minY,point.y);
            maxX=Math.max(maxX,point.x); maxY=Math.max(maxY,point.y);
        }
        return new IconClipBounds((int)Math.floor(minX),(int)Math.floor(minY),(int)Math.ceil(maxX),(int)Math.ceil(maxY));
    }
}
