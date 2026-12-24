package dev.recursivecraft.ui;

import java.util.List;

/** Geometry shared by editor dragging and offline alignment checks. */
public final class MachineLayoutSnap {
    private MachineLayoutSnap() { }
    public record Result(double x, double y, Double guideX, Double guideY) { }
    public static Result move(MachineLayoutDocument.Rect moving, double x, double y,
            List<MachineLayoutDocument.Rect> targets, double pageW, double pageH, double threshold) {
        double bestX=threshold+1,bestY=threshold+1,correctionX=0,correctionY=0;
        Double guideX=null,guideY=null;
        var all=new java.util.ArrayList<>(targets);all.add(new MachineLayoutDocument.Rect(0,0,pageW,pageH));
        for(var target:all) {
            for(double a:new double[]{x,x+moving.width()/2,x+moving.width()})
                for(double b:new double[]{target.x(),target.x()+target.width()/2,target.x()+target.width()})
                    if(Math.abs(b-a)<bestX){bestX=Math.abs(b-a);correctionX=b-a;guideX=b;}
            for(double a:new double[]{y,y+moving.height()/2,y+moving.height()})
                for(double b:new double[]{target.y(),target.y()+target.height()/2,target.y()+target.height()})
                    if(Math.abs(b-a)<bestY){bestY=Math.abs(b-a);correctionY=b-a;guideY=b;}
        }
        return new Result(bestX<=threshold?x+correctionX:x,bestY<=threshold?y+correctionY:y,
                bestX<=threshold?guideX:null,bestY<=threshold?guideY:null);
    }
    public static Result resize(double right,double bottom,List<MachineLayoutDocument.Rect> targets,double pageW,double pageH,double threshold) {
        return move(new MachineLayoutDocument.Rect(0,0,0,0),right,bottom,targets,pageW,pageH,threshold);
    }
}
