package dev.recursivecraft.content;
import java.util.*;
import net.minecraft.core.BlockPos;
/** Common ordering and numeric contract for the server, controls and offline checks. */
public final class MossTransferSettings {
 public static final int MAX_RATE=2_100_000_000,DEFAULT_RATE=384;
 private MossTransferSettings(){}
 public enum Order {
  SEQUENTIAL("顺序"),REVERSE("反向"),ROUND_ROBIN("轮询"),RANDOM("随机"),NEAREST("近处优先"),FARTHEST("远处优先");
  public final String label;Order(String label){this.label=label;}
  public boolean forBooks(){return ordinal()<4;}
 }
 public static Order readOrder(String name,Order fallback){try{return Order.valueOf(name);}catch(IllegalArgumentException ignored){return fallback;}}
 public static int clamp(long value){return (int)Math.clamp(value,0L,(long)MAX_RATE);}
 public static int parse(String text){if(text==null||!text.matches("[0-9]{1,10}"))throw new IllegalArgumentException("请输入数字");return clamp(Long.parseLong(text));}
 public static int fromSlider(double ratio){return clamp(Math.round(Math.expm1(Math.clamp(ratio,0d,1d)*Math.log1p(MAX_RATE))));}
 public static double toSlider(int value){return Math.log1p(clamp(value))/Math.log1p(MAX_RATE);}
 public static <T> List<T> order(List<T> values,Order order,int cursor,Random random){var result=new ArrayList<>(values);switch(order){case REVERSE->Collections.reverse(result);case ROUND_ROBIN->{if(!result.isEmpty())Collections.rotate(result,-Math.floorMod(cursor,result.size()));}case RANDOM->Collections.shuffle(result,random);default->{}}return result;}
 public static List<MossBusEndpoint> containers(List<MossBusEndpoint> values,BlockPos origin,Order order,int cursor,Random random){
  var result=order(values,order,cursor,random);
  if(order==Order.NEAREST||order==Order.FARTHEST){Comparator<MossBusEndpoint> distance=Comparator.comparingDouble(e->origin.distSqr(e.pos()));if(order==Order.FARTHEST)distance=distance.reversed();result.sort(distance);}
  return result;
 }
 /** Separate live-second quotas. Configuration changes cannot reset spent work in the same second. */
 public static final class Quota {
  private long window=Long.MIN_VALUE;private final long[] used={0,0};
  private void advance(long tick){long next=Math.floorDiv(tick,20);if(next!=window){window=next;Arrays.fill(used,0);}}
  public int remaining(long tick,boolean input,int rate){advance(tick);return clamp((long)rate-used[input?0:1]);}
  public void consume(long tick,boolean input,long count){advance(tick);int index=input?0:1;used[index]=Math.min(MAX_RATE,used[index]+Math.max(0,Math.min(MAX_RATE,count)));}
 }
}
