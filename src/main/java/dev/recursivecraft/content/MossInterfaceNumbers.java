package dev.recursivecraft.content;

/** Numeric editor contract: blank is an editing state, and commits normalize it to zero. */
public final class MossInterfaceNumbers {
    private MossInterfaceNumbers(){}
    public record Values(long reserve,int maintain){}
    private static boolean accepts(String text,int digits,long maximum){
        if(text==null||text.length()>digits||!text.matches("[0-9]*"))return false;
        if(text.isEmpty())return true;
        try{return Long.parseLong(text)<=maximum;}catch(NumberFormatException invalid){return false;}
    }
    public static boolean reserveText(String text){return accepts(text,19,Long.MAX_VALUE);}
    public static boolean maintainText(String text){return accepts(text,7,1_000_000);}
    public static Values parse(String reserve,String maintain){
        if(!reserveText(reserve)||!maintainText(maintain))throw new IllegalArgumentException("保留量或输出维持数量超出范围");
        return new Values(reserve.isEmpty()?0:Long.parseLong(reserve),maintain.isEmpty()?0:Integer.parseInt(maintain));
    }
    public static int exposed(long available,long reserve,int maintain,int stackLimit){return (int)Math.min(Math.min(Math.max(0,available-reserve),Math.max(0,maintain)),Math.max(0,stackLimit));}
}
