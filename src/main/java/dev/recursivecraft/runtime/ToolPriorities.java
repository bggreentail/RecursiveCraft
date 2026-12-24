package dev.recursivecraft.runtime;
import java.util.stream.IntStream;
public final class ToolPriorities {
    private ToolPriorities() { }
    public static final int STORAGE_ORDER = 4, MINING_SIZE = 5;
    public static int[] miningOrder(int[] order,int first) {
        if (order.length==0 && (first==0 || first==STORAGE_ORDER)
                || java.util.Arrays.equals(order,new int[]{0,1,2,3})) return new int[]{4,0,1,2,3};
        return normalize(order,MINING_SIZE,first);
    }
    public static int[] decodeMining(int code) {
        int[] values=new int[MINING_SIZE];
        for(int i=0;i<values.length;i++)values[i]=((code>>>(i*4))&15)-1;
        return values[4]<0 ? miningOrder(java.util.Arrays.copyOf(values,4),0) : normalize(values,MINING_SIZE,STORAGE_ORDER);
    }
    public static int[] normalize(int[] order,int size,int first) {
        if(order.length==size && IntStream.of(order).allMatch(n->n>=0&&n<size) && IntStream.of(order).distinct().count()==size)return order.clone();
        if(order.length>0 && order.length<size && IntStream.of(order).allMatch(n->n>=0&&n<order.length)
                && IntStream.of(order).distinct().count()==order.length)
            return IntStream.concat(IntStream.of(order),IntStream.range(order.length,size)).toArray();
        return IntStream.concat(IntStream.of(Math.clamp(first,0,size-1)),IntStream.range(0,size).filter(n->n!=Math.clamp(first,0,size-1))).toArray();
    }
    public static int encode(int[] values){int code=0;for(int i=0;i<values.length;i++)code|=(values[i]+1)<<(i*4);return code;}
    public static int[] decode(int code,int size){int[] values=new int[size];for(int i=0;i<size;i++)values[i]=((code>>>(i*4))&15)-1;return normalize(values,size,0);}
}
