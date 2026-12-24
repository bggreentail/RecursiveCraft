package dev.recursivecraft.client;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.gui.GuiGraphics;

/** Decorative, bounded UI paint driven by the existing execution and receipt states. */
final class OrderCrystalEffects {
    private static final Map<UUID,Long> COMPLETIONS=new LinkedHashMap<>();
    private static int color(int rgb,int alpha){return (Math.clamp(alpha,0,255)<<24)|(rgb&0xFFFFFF);}
    private static void dot(GuiGraphics g,double x,double y,int size,int color){
        int px=(int)Math.round(x),py=(int)Math.round(y);g.fill(px,py,px+size,py+size,color);
    }
    static void step(GuiGraphics g,int x,int y,int w,int h,int seed,String family,
                     boolean working,boolean complete,float receipt,long now) {
        if(w<36||h<20)return;
        // Raised rim: light top/left face and a deeper lower/right bevel.
        g.fill(x,y,x+w,y+1,0xFF526378);
        g.fill(x,y,x+1,y+h,0xFF526378);
        g.fill(x+1,y+1,x+w-2,y+2,0xFFF2FFF8);
        g.fill(x+1,y+2,x+2,y+h-3,0xFFDFF6EE);
        g.fill(x+2,y+h-3,x+w-1,y+h-1,0xFF547A78);
        g.fill(x+w-2,y+2,x+w,y+h,0xFF4D656F);
        if(!working && receipt<=0)return;
        int rgb=switch(style(family)){
            case 1 -> 0xAE6A14;
            case 3 -> 0x7945BE;
            case 4 -> 0x127CAF;
            default -> 0x087D79;
        };
        double phase=(now%120000)/1000.0+seed*.71;
        int cx=x+w-14,cy=y+11;
        orbit(g,cx,cy,10,phase*2.8,rgb,220);
        ring(g,cx,cy,11,-phase,0xD5FFF9,205,32);
        if(working){
            int at=(int)((now+seed*157L)%920*(w-19)/920);
            int px=x+13+at;
            g.fill(Math.max(x+6,px-15),y+h-4,px,y+h-3,color(rgb,138));
            spark(g,px,y+h-4,0xFFDBFFFF);
        }
        if(receipt>0){
            double age=1-receipt;
            int alpha=(int)(receipt*210);
            wave(g,cx,cy,12+age*11,rgb,alpha);
            int front=x+Math.round((w-2)*receipt);
            g.fill(front,y+2,Math.min(x+w-2,front+7),y+h-3,color(0xFFFFFF,alpha/4));
            for(int i=0;i<10;i++){
                double a=i*2.4;
                double r=age*(12+i*1.4);
                dot(g,cx+Math.cos(a)*r,cy+Math.sin(a)*r,1,color(0xEBFFFF,alpha));
            }
        }
    }

    private static void spark(GuiGraphics g,int x,int y,int c){
        g.fill(x-3,y,x+4,y+1,c);g.fill(x,y-3,x+1,y+4,c);
        g.fill(x-1,y-1,x+2,y+2,0xD0FFFFFF);
    }

    /** The trail travels through grid gutters only; a narrow header gets a local pulse. */
    static void receiptTrail(GuiGraphics g,int lane,int y,int rail,int gutter,int stop,int bar,float remaining){
        if(remaining<=0 || remaining>=1)return;
        // At narrow GUI scales the bar is immediately above the grid.
        if(rail-bar<15)gutter=stop;
        int up=Math.max(0,y-rail),across=Math.abs(lane-gutter),rise=Math.max(0,rail-bar);
        int length=up+across+rise+Math.abs(stop-gutter);
        int head=Math.round((1-remaining)*length);
        for(int i=0;i<18 && i<=head;i++){
            int d=head-i;
            int px=lane+Integer.signum(gutter-lane)*Math.clamp(d-up,0,across)
                    +Integer.signum(stop-gutter)*Math.max(0,d-up-across-rise);
            int py=y-Math.min(d,up)-Math.clamp(d-up-across,0,rise);
            if(i==0)spark(g,px,py,0xFFE7FFFC);
            else dot(g,px,py,2,color(0x72FFEB,240-i*12));
        }
    }

    /** Match recipe family first, machine id as fallback. Unknown machines keep their actual icon. */
    static int style(String id){
        if(id.contains("lightning"))return 3;
        if(id.contains("crush")||id.contains("grind")||id.contains("macerat")||id.contains("mill")||id.contains("pulver"))return 2;
        if(id.contains("fluid")||id.contains("filling")||id.contains("inject")||id.contains("washing")||id.contains("liquid"))return 4;
        if(id.equals("crafting")||id.equals("smithing")||id.contains("press")||id.contains("forging"))return 1;
        return 0;
    }
    static void machine(GuiGraphics g,int x,int y,int type,long now){
        long time=now%120000;
        double p=(time%920)/920.0;
        int base=0xFF35465A;
        if(type==1){workstation(g,x,y,time);return;}
        g.fill(x+1,y+13,x+16,y+16,base);
        if(type==2){
            gear(g,x+5,y+8,4,6.28*p);
            gear(g,x+12,y+5,3,-6.28*p);
            if(p<.24)spark(g,x+9,y+9,0xFFB7FFFF);
        }else if(type==3){
            for(int j=0;j<2;j++){
                int xx=x+2+11*j;
                g.fill(xx-1,y+2,xx+2,y+14,base);
                for(int i=3;i<12;i+=3)g.fill(xx-2,y+i,xx+3,y+i+1,0xFF70598F);
            }
            for(int i=0;i<11;i++){
                int yy=y+5+(int)(Math.sin((time/80+i)*2.7)*2.6);
                g.fill(x+3+i,yy-1,x+4+i,yy+3,0xFF9C60E4);
                g.fill(x+3+i,yy,x+4+i,yy+2,0xFFFFFFFF);
            }
        }else if(type==4){
            g.fill(x+2,y+1,x+14,y+15,base);
            int level=y+10-(int)(7*p);
            g.fill(x+3,level,x+13,y+13,0xFF209CC7);
            g.fill(x+3,level,x+13,level+1,0xFFFFFFFF);
            for(int j=0;j<3;j++)dot(g,x+5+j*3,y+12-((p+j*.4)%1)*(y+12-level),1,0xFFE9FFFF);
        }
    }
    private static void gear(GuiGraphics g,int x,int y,int r,double phase){
        for(int i=0;i<16;i++){
            double a=phase+i*Math.PI/8;
            dot(g,x+Math.cos(a)*r-1,y+Math.sin(a)*r-1,2,0xFF25394B);
            if(i%2==0)dot(g,x+Math.cos(a)*(r+1)-1,y+Math.sin(a)*(r+1)-1,2,0xFF25394B);
        }
        dot(g,x-1,y-1,2,0xFFCEFFF9);
    }
    private static void orbit(GuiGraphics g,double cx,double cy,double r,double phase,int rgb,int alpha) {
        // Two short continuous arcs, clear of the item, with a bright leading tip.
        for(int arc=0;arc<2;arc++) for(int i=0;i<22;i++) {
            double a=phase+arc*Math.PI+i*.055;
            int opacity=(int)(alpha*(.35+.65*i/21.0));
            dot(g,cx+Math.cos(a)*r,cy+Math.sin(a)*r,1,color(rgb,opacity));
            if(i==21)dot(g,cx+Math.cos(a)*r,cy+Math.sin(a)*r,1,color(0xB8FFF1,alpha));
        }
    }
    private static void wave(GuiGraphics g,double cx,double cy,double r,int rgb,int alpha) {
        int points=(int)Math.ceil(2*Math.PI*r);
        for(int i=0;i<points;i++) {
            double a=2*Math.PI*i/points;
            dot(g,cx+Math.cos(a)*r,cy+Math.sin(a)*r,1,color(rgb,alpha));
        }
    }
    private static void ring(GuiGraphics g,double cx,double cy,double radius,double phase,int rgb,int alpha,int points){
        for(int i=0;i<points;i++){
            if((i+(int)(phase*5))%8>=5)continue;
            double a=i*Math.PI*2/points+phase;
            dot(g,cx+Math.cos(a)*radius,cy+Math.sin(a)*radius,1,color(rgb,alpha));
        }
    }
    /** Original pixel drawing with the familiar raise/strike/spark loading-animation rhythm. */
    static void workstation(GuiGraphics g,int x,int y,long now) {
        double phase=(now%700)/700.0;
        int lift=(int)(Math.sin(phase*Math.PI)*6);
        g.fill(x+2,y+9,x+14,y+12,0xFF4C596B);
        g.fill(x+4,y+9,x+12,y+10,0xFFD5E5EA);
        g.fill(x+6,y+12,x+10,y+15,0xFF677485);
        g.fill(x+3,y+15,x+13,y+16,0xFF364553);
        int hy=y+6-lift;
        g.fill(x+10,hy+2,x+12,hy+8,0xFF795334);
        g.fill(x+6,hy,x+14,hy+3,0xFF3E4C60);
        g.fill(x+7,hy,x+13,hy+1,0xFFCFE1E9);
        if(phase<.18 || phase>.88)for(int i=0;i<5;i++) {
            double a=-Math.PI*.9+i*.65;
            double r=2+((phase+.12)%1)*12;
            dot(g,x+8+Math.cos(a)*r,y+9+Math.sin(a)*r,2,color(i%2==0?0xFFE3A0:0xF49C39,235));
        }
    }
    static void completion(GuiGraphics g,UUID order,int x,int y,int width,long now){
        if(order==null||width<40)return;
        Long start=COMPLETIONS.get(order);
        if(start==null){
            if(COMPLETIONS.size()>=128)COMPLETIONS.remove(COMPLETIONS.keySet().iterator().next());
            COMPLETIONS.put(order,now);start=now;
        }
        long age=now-start;
        if(age<0||age>1400)return;
        double t=age/1400.0;
        // Completed summary only: a brief crystal wave, then the quiet original panel.
        int sweep=x+2+(int)((width-4)*t);
        g.fill(Math.max(x+2,sweep-18),y+2,Math.min(x+width-2,sweep+18),y+3,color(0x71EBD6,(int)((1-t)*210)));
        g.fill(Math.max(x+2,sweep-10),y+43,Math.min(x+width-2,sweep+10),y+44,color(0x71EBD6,(int)((1-t)*190)));
        if(width>=280){
            int cx=x+width-47,cy=y+23;
            int size=(int)(16*Math.sin(t*Math.PI));
            for(int i=0;i<size;i++){
                int half=size-i;
                g.fill(cx-half,cy-i,cx,cy-i+1,0xFF157D85);
                g.fill(cx,cy-i,cx+half,cy-i+1,0xFFABFFF5);
                g.fill(cx-half,cy+i,cx,cy+i+1,0xFF70EADC);
                g.fill(cx,cy+i,cx+half,cy+i+1,0xFF30978B);
            }
            for(int side:new int[]{-1,1}){
                for(int i=0;i<3;i++){
                    int xx=cx+side*(size+5+i*8);
                    for(int d=-5;d<=5;d++)dot(g,xx-side*Math.abs(d),cy+d,1,
                            color(0x127E83,(int)(Math.sin(t*Math.PI)*210)));
                }
                for(int i=0;i<7;i++){
                    double phase=Math.clamp((t-i*.035)*1.8,0,1);
                    if(phase>0 && phase<1)dot(g,cx+side*(1-phase)*43,cy+Math.sin(i*3.8)*13,2,0xFFB4FFFC);
                }
            }
        }
        ring(g,x+16,y+16,9+t*11,t*3,0x65D8C5,(int)((1-t)*210),32);
    }
}
