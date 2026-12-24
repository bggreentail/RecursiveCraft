package dev.recursivecraft.client;

/** Paint, wheel and pointer use the same viewport, even with the failure panel open. */
record ExecutionGrid(int x,int top,int bottom,int columns,int width,int rows,int pitch) {
    static ExecutionGrid of(int x,int body,int bottom,int detailWidth,boolean wide,int notice) {
        int gap=detailWidth>=390?4:2;
        int cols=Math.clamp((detailWidth-12+gap)/(94+gap),1,4);
        int width=(detailWidth-12-gap*(cols-1))/cols;
        int start=body+(wide?29:44)+(notice>0?notice+5:0);
        // Failure text replaces the footer, so reclaim that space for the last card.
        int end=bottom-(notice>0?3:22);
        return new ExecutionGrid(x+6,start,end,cols,width,Math.max(1,(end-start+3)/46),width+gap);
    }
    static int noticeHeight(int height,boolean wide){
        int available=height-80-12-3-(wide?29:44)-5-43;
        return Math.min(available,Math.clamp((height-165)/2,44,110));
    }
    boolean contains(double mx,double my){
        return mx>=x && mx<x+(columns-1)*pitch+width && my>=top && my<bottom;
    }
    int left(int i){return x+(i%columns)*pitch;}
    int y(int i){return top+i/columns*46;}
    int maxScroll(int count){return Math.max(0,(count+columns-1)/columns-rows);}
    static boolean frozen(String status){
        return status.equals("PAUSED")||status.equals("CANCELLED")||status.equals("ERROR");
    }
    static String state(String order,String step,boolean done,boolean busy){
        if(done)return "COMPLETE";
        if(frozen(order))return order;
        if(frozen(step))return step;
        return busy?"RUNNING":step;
    }
    static int surface(String state){
        return switch(state){
            case "COMPLETE" -> 0xFFACD1C2;
            case "RUNNING" -> 0xFF9BC9C1;
            case "PENDING","QUEUED","WAITING_INPUTS" -> 0xFFDBCF9E;
            case "WAITING_NETWORK","WAITING_MACHINE" -> 0xFFE4C598;
            case "ERROR" -> 0xFFE3B6B4;
            case "PAUSED","CANCELLED" -> 0xFFA8ACBF;
            default -> 0xFFBFC4D3;
        };
    }
    static int tone(String state){
        return switch(state){
            case "COMPLETE","RUNNING" -> 0xFF176859;
            case "WAITING_INPUTS","WAITING_NETWORK","WAITING_MACHINE" -> 0xFF78521B;
            case "ERROR","CANCELLED" -> 0xFFA62D3A;
            default -> 0xFF525B74;
        };
    }
    static int progress(String state){
        if(state.equals("ERROR")||state.equals("CANCELLED"))return 0xFFB14646;
        if(state.startsWith("WAITING")||state.equals("PAUSED"))return 0xFFB88723;
        return 0xFF287D89;
    }
}
