package dev.recursivecraft.client;

import net.minecraft.client.gui.GuiGraphics;

/**
 * Planning-tree motion paint: beams, the closure reflow, the root lock brackets and the
 * card wipe geometry. Pure rectangles on purpose; the terminal is AE hard-edged, so no
 * alpha-fade or scaled cards here.
 */
final class PlanningTreePaint {
    private PlanningTreePaint() { }

    /** Incoming edge: a 2px core, a faint halo and a spark that leads the beam. */
    static void drawBeam(GuiGraphics graphics, int sx, int sy, int ex, int ey,
                         float progress, int color, float zoom) {
        if (progress <= 0) return;
        int core = Math.max(1, Math.round(2 * zoom));
        int halo = zoom < .5F ? core + 1 : core + 2;
        int length = pathLength(sx, sy, ex, ey);
        int travelled = Math.round(length * Math.min(1, progress));
        int settled = zoom < .5F ? 110 : 150;
        int alpha = progress >= 1 ? settled : Math.round(120 + 80 * progress);
        strokeRange(graphics, sx, sy, ex, ey, 0, travelled, core, withAlpha(color, alpha));
        strokeRange(graphics, sx, sy, ex, ey, 0, travelled, halo,
                withAlpha(color, progress < 1 ? 26 : 16));
        if (progress < 1) {
            int[] head = headPosition(sx, sy, ex, ey, travelled);
            spark(graphics, head[0], head[1], zoom, color);
        }
    }

    /**
     * Closure sweep: a comet travelling leaves-to-root. Only the lit window is drawn, so
     * a finished edge returns to its branch color instead of turning into a white cable.
     */
    static void drawReflow(GuiGraphics graphics, int sx, int sy, int ex, int ey,
                           float progress, int color, float zoom) {
        if (progress <= 0) return;
        int length = pathLength(sx, sy, ex, ey);
        // Distance is always measured from the parent elbow. Traverse it in reverse.
        int head = Math.round(length * (1 - Math.min(1,progress)));
        int tail = Math.min(length,head+Math.max(12,Math.round(32*zoom)));
        int core = Math.max(1,Math.round(2*zoom));
        strokeRange(graphics,sx,sy,ex,ey,head,tail,core+3,withAlpha(color,48));
        strokeRange(graphics,sx,sy,ex,ey,head,tail,core,withAlpha(color,220));
        int[] tip=headPosition(sx,sy,ex,ey,head);
        spark(graphics,tip[0],tip[1],zoom,color);
    }

    /** Diagnosis route: the travelled path stays lit so the critical route reads as one line. */
    static void drawRoute(GuiGraphics graphics, int sx, int sy, int ex, int ey,
                          float progress, int color, float zoom) {
        if (progress <= 0) return;
        int head = Math.round(pathLength(sx, sy, ex, ey) * Math.min(1, progress));
        int core = Math.max(1, Math.round(2 * zoom));
        strokeRange(graphics, sx, sy, ex, ey, 0, head, core + 2, withAlpha(color, 52));
        strokeRange(graphics, sx, sy, ex, ey, 0, head, core, withAlpha(color, 225));
        if (progress < 1) {
            int[] tip = headPosition(sx, sy, ex, ey, head);
            spark(graphics, tip[0], tip[1], zoom, 0xFFFFF2F4);
        }
    }

    static void drawCardFrame(GuiGraphics g,int x,int y,int w,int h,int accent,int status,
                              boolean hovered,float settle) {
        int edge=status==0xFFFF818B ? status:accent;
        int base=status==0xFFFF818B?0xFF301F2D:0xFF112635;
        int face=tint(base,edge,hovered?.14F:.025F);
        g.fill(x+2,y+3,x+w+2,y+h+2,0x55000000);
        g.fill(x,y+5,x+w,y+h-5,face);
        for(int d=0;d<5;d++){
            g.fill(x+5-d,y+d,x+w,y+d+1,face);
            g.fill(x,y+h-1-d,x+w-5+d,y+h-d,face);
        }
        g.fill(x+5,y+1,x+39,y+h-1,withAlpha(edge,12));
        int border=withAlpha(edge,hovered?240:148);
        g.fill(x+5,y,x+w,y+1,border);
        g.fill(x,y+h-1,x+w-5,y+h,border);
        g.fill(x,y+5,x+1,y+h,border);
        g.fill(x+w-1,y,x+w,y+h-5,border);
        for(int d=0;d<5;d++){
            square(g,x+5-d,y+d,1,edge);
            square(g,x+w-6+d,y+h-1-d,1,edge);
        }
        g.fill(x+5,y,x+20,y+1,edge);
        g.fill(x+w-18,y+h-1,x+w-5,y+h,edge);
        g.fill(x+1,y+8,x+3,y+8+Math.round(38*settle),status);
        g.fill(x+43,y+18,x+w-8,y+19,0x27CBE6FF);
    }

    /** 12px exchange glyph. The bevel leaves the card's diagonal and its status rail visible. */
    static void drawExchange(GuiGraphics g, int x, int y, int accent, boolean hover) {
        int face=tint(0xFF0D1B29,accent,hover ? .31F : .09F);
        int upper=hover?0xFFFFFFFF:tint(0xFFDBF6FF,accent,.22F);
        int lower=hover?0xFF91FFED:tint(0xFF69E5DA,accent,.27F);
        g.fill(x+2,y,x+12,y+1,face);
        g.fill(x+1,y+1,x+12,y+2,face);
        g.fill(x,y+2,x+12,y+12,face);
        // Opposing shafts and stepped tips, independent of the active font.
        g.fill(x+2,y+3,x+11,y+4,upper);
        g.fill(x+1,y+8,x+10,y+9,lower);
        for (int d=1;d<=2;d++) {
            g.fill(x+9-d,y+3-d,x+11-d,y+4-d,upper);
            g.fill(x+9-d,y+3+d,x+11-d,y+4+d,upper);
            g.fill(x+1+d,y+8-d,x+3+d,y+9-d,lower);
            g.fill(x+1+d,y+8+d,x+3+d,y+9+d,lower);
        }
    }

    static void socket(GuiGraphics g,int x,int y,int size,int edge,float light){
        g.fill(x-2,y-2,x+size+2,y+size+2,0xFF081722);
        box(g,x-2,y-2,size+4,size+4,withAlpha(edge,90+Math.round(140*light)));
        for(int i=-1;i<=1;i++){
            int xx=x+size/2+i*6;
            g.fill(xx-2,y+size+4,xx+2,y+size+5,withAlpha(edge,i==-1?210:100));
        }
    }

    static void drawResonance(GuiGraphics g,int cx,int cy,float p,float zoom){
        if(p<=0||p>=1||zoom<.45F)return;
        double r=(38+85*(1-Math.pow(1-p,3)))*zoom;
        int strength=(int)(Math.sin(p*Math.PI)*205);
        for(int i=0;i<96;i++){
            double a=i*Math.PI/48+p*.4;
            double dx=Math.cos(a),dy=Math.sin(a)*.88;
            int x=cx+(int)Math.round(dx*r),y=cy+(int)Math.round(dy*r);
            if(i%12==0)spark(g,x,y,zoom,withAlpha(0xFF74F3D5,strength));
            if(i%12<9)square(g,x,y,i%3==0?2:1,withAlpha(0xFF74F3D5,strength));
            if(i%4==0)square(g,cx+(int)(dx*(r-10*zoom)),cy+(int)(dy*(r-10*zoom)),2,
                    withAlpha(0xFFAFFFEA,strength/2));
        }
    }

    static void glint(GuiGraphics g,int x,int y,int w,int h,float brightness,int color){
        if(brightness<=0)return;
        int head=x+w-Math.round(w*Math.min(1,(1-brightness)*2));
        for(int j:new int[]{y,y+h-1}){
            g.fill(head,j,Math.min(x+w,head+24),j+1,withAlpha(color,(int)(240*brightness)));
            if(brightness>.5F)spark(g,head,j,1,color);
        }
    }

    /** 1-px print head at the wipe edge; drawn in screen space by the caller. */
    static void drawWipeFront(GuiGraphics graphics, int x, int y, int height, float wipe) {
        if (wipe <= 0 || wipe >= 1) return;
        int alpha = Math.round(90 + 130 * (float) Math.sin(Math.PI * wipe));
        graphics.fill(x,y,x+1,y+height,withAlpha(0xFFFFFFFF,alpha));
        spark(graphics,x,y,.8F,0xFF74F3D5);
        spark(graphics,x,y+height,.8F,0xFF74F3D5);
    }

    /** Four corner brackets that grow inward, then release the card wipe. */
    static void drawLockBrackets(GuiGraphics graphics, int x, int y, int width, int height,
                                 float progress, int color, float zoom) {
        int arm = Math.max(4, Math.round(14 * zoom));
        int grow = Math.max(1, Math.round(arm * Math.max(0, Math.min(1, progress))));
        int gap = Math.max(2, Math.round(3 * zoom));
        int left = x - gap;
        int top = y - gap;
        int right = x + width + gap;
        int bottom = y + height + gap;
        graphics.fill(left, top, left + grow, top + 1, color);
        graphics.fill(left, top, left + 1, top + grow, color);
        graphics.fill(right - grow, top, right, top + 1, color);
        graphics.fill(right - 1, top, right, top + grow, color);
        graphics.fill(left, bottom - 1, left + grow, bottom, color);
        graphics.fill(left, bottom - grow, left + 1, bottom, color);
        graphics.fill(right - grow, bottom - 1, right, bottom, color);
        graphics.fill(right - 1, bottom - grow, right, bottom, color);
    }

    private static void box(GuiGraphics graphics, int x, int y, int width, int height, int color) {
        if (width <= 2 || height <= 2) {
            graphics.fill(x, y, x + Math.max(1, width), y + Math.max(1, height), color);
            return;
        }
        graphics.fill(x, y, x + width, y + 1, color);
        graphics.fill(x, y + height - 1, x + width, y + height, color);
        graphics.fill(x, y, x + 1, y + height, color);
        graphics.fill(x + width - 1, y, x + width, y + height, color);
    }

    /** Mix two opaque colors for the card face. */
    static int tint(int base, int color, float amount) {
        float keep = 1 - Math.max(0, Math.min(1, amount));
        int r = Math.round(((base >> 16) & 255) * keep + ((color >> 16) & 255) * (1 - keep));
        int g = Math.round(((base >> 8) & 255) * keep + ((color >> 8) & 255) * (1 - keep));
        int b = Math.round((base & 255) * keep + (color & 255) * (1 - keep));
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    /** Blend a color toward the canvas so non-critical edges recede during diagnosis. */
    static int dim(int color, float amount) {
        float keep = 1 - Math.max(0, Math.min(1, amount));
        int r = Math.round(((color >> 16) & 255) * keep + 6 * (1 - keep));
        int g = Math.round(((color >> 8) & 255) * keep + 14 * (1 - keep));
        int b = Math.round((color & 255) * keep + 20 * (1 - keep));
        return (color & 0xFF000000) | (r << 16) | (g << 8) | b;
    }

    /** Card reveal width in GUI pixels; 1 keeps the first sliver visible on frame one. */
    static int revealWidth(int width, float progress) {
        return Math.max(1, Math.min(width, Math.round(width * Math.max(0, Math.min(1, progress)))));
    }

    /** Screen-space reveal width for a card drawn under {@code zoom}. */
    static int revealWidth(int width, float zoom, float progress) {
        int scaled = Math.max(1, Math.round(width * zoom));
        return Math.max(1, Math.min(scaled, Math.round(width * zoom * Math.max(0, Math.min(1, progress)))));
    }

    private static void spark(GuiGraphics graphics, int x, int y, float zoom, int color) {
        int arm = Math.max(2, Math.round(3 * zoom));
        graphics.fill(x - arm, y, x + arm + 1, y + 1, withAlpha(0xFFFFFFFF, 170));
        graphics.fill(x, y - arm, x + 1, y + arm + 1, withAlpha(0xFFFFFFFF, 170));
        int s1 = Math.max(1, Math.round(zoom));
        int s3 = Math.max(1, Math.round(3 * zoom));
        int s5 = Math.max(3, Math.round(5 * zoom));
        int s7 = Math.max(5, Math.round(7 * zoom));
        square(graphics, x, y, s7, withAlpha(color, 26));
        square(graphics, x, y, s5, withAlpha(color, 60));
        square(graphics, x, y, s3, withAlpha(0xFFFFFFFF, 150));
        square(graphics, x, y, s1, 0xFFFFFFFF);
    }

    private static void square(GuiGraphics graphics, int x, int y, int size, int color) {
        int half = size / 2;
        graphics.fill(x - half, y - half, x - half + size, y - half + size, color);
    }

    private static int pathLength(int sx, int sy, int ex, int ey) {
        int mid = elbowX(sx, ex);
        return Math.abs(mid - sx) + Math.abs(ey - sy) + Math.abs(ex - mid);
    }

    /**
     * The vertical drop hugs the parent card instead of floating in the column gap, so
     * siblings share one trunk and the edge reads as a branch, not as a bracket.
     */
    private static int elbowX(int sx, int ex) {
        int gap = Math.max(1, ex - sx);
        return sx + Math.max(2, Math.min(12, gap / 3));
    }

    /** Stroke the part of the polyline inside {@code [from, to]} path pixels. */
    private static void strokeRange(GuiGraphics graphics, int sx, int sy, int ex, int ey,
                                    int from, int to, int thickness, int color) {
        if (to <= from) return;
        int mid = elbowX(sx, ex);
        int first = Math.abs(mid - sx);
        int vertical = Math.abs(ey - sy);
        int start = 0;
        int end = first;
        int run = Math.min(to, end) - Math.max(from, start);
        if (run > 0) {
            int a = Math.max(from, start);
            int b = Math.min(to, end);
            run(graphics, sx + a, sy, sx + b, sy, thickness, color);
        }
        start = first;
        end = first + vertical;
        run = Math.min(to, end) - Math.max(from, start);
        if (run > 0) {
            int a = Math.max(from, start) - first;
            int b = Math.min(to, end) - first;
            run(graphics, mid, sy + Integer.signum(ey - sy) * a,
                    mid, sy + Integer.signum(ey - sy) * b, thickness, color);
        }
        start = first + vertical;
        end = start + Math.abs(ex - mid);
        run = Math.min(to, end) - Math.max(from, start);
        if (run > 0) {
            int a = Math.max(from, start) - start;
            int b = Math.min(to, end) - start;
            run(graphics, mid + a, ey, mid + b, ey, thickness, color);
        }
    }

    private static int[] headPosition(int sx, int sy, int ex, int ey, int travelled) {
        int mid = elbowX(sx, ex);
        int remaining = travelled;
        int first = Math.abs(mid - sx);
        if (remaining <= first) return new int[]{sx + remaining, sy};
        remaining -= first;
        int vertical = Math.abs(ey - sy);
        if (remaining <= vertical) return new int[]{mid, sy + Integer.signum(ey - sy) * remaining};
        remaining -= vertical;
        return new int[]{mid + Math.min(remaining, Math.abs(ex - mid)), ey};
    }

    private static void run(GuiGraphics graphics, int x1, int y1, int x2, int y2, int thickness, int color) {
        int half = thickness / 2;
        if (y1 == y2) {
            int left = Math.min(x1, x2);
            int right = Math.max(x1, x2);
            graphics.fill(left, y1 - half, right + 1, y1 - half + thickness, color);
        } else {
            int top = Math.min(y1, y2);
            int bottom = Math.max(y1, y2);
            graphics.fill(x1 - half, top, x1 - half + thickness, bottom + 1, color);
        }
    }

    private static int withAlpha(int color, int alpha) {
        return (Math.clamp(alpha, 0, 255) << 24) | (color & 0xFFFFFF);
    }
}
