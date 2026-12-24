package dev.recursivecraft.runtime;
import java.util.List;
/** Eligibility precedes preferences; equal candidates keep the current/earlier tool. */
public final class ToolSelection {
    private ToolSelection(){}
    public record Candidate<T>(T value,boolean applicable,boolean safe,boolean sword,boolean marked,
            int fortune,int silk,int efficiency,double damage,double speed,int storageIndex){
        public Candidate(T value,boolean applicable,boolean safe,boolean sword,boolean marked,
                int fortune,int silk,int efficiency,double damage,double speed) {
            this(value,applicable,safe,sword,marked,fortune,silk,efficiency,damage,speed,-1);
        }
    }
    public static <T> Candidate<T> choose(List<Candidate<T>> candidates,boolean combat,int policy) {
        if (!combat && policy==ToolPriorities.STORAGE_ORDER) return choose(candidates,false,new int[]{policy});
        Candidate<T> best=null;
        for(var c:candidates)if(c.applicable()&&c.safe()&&(best==null||compare(c,best,combat,policy)>0))best=c;
        return best;
    }
    public static <T> Candidate<T> choose(List<Candidate<T>> candidates,boolean combat,int[] priorities) {
        Candidate<T> best=null;int bestIndex=-1;
        for(int index=0;index<candidates.size();index++) {
            var c=candidates.get(index);if(!c.applicable()||!c.safe())continue;
            int comparison=0;
            if(best!=null)for(int policy:priorities){
                comparison=!combat&&policy==ToolPriorities.STORAGE_ORDER
                        ? Integer.compare(best.storageIndex()<0?bestIndex:best.storageIndex(),c.storageIndex()<0?index:c.storageIndex())
                        : Double.compare(priority(c,combat,policy),priority(best,combat,policy));
                if(comparison!=0)break;
            }
            if(best==null||comparison>0||comparison==0&&(combat?c.damage()>best.damage():c.speed()>best.speed())){best=c;bestIndex=index;}
        }
        return best;
    }
    public static <T> Candidate<T> harvest(List<Candidate<T>> candidates,int[] priorities,boolean silkOnly){
        return choose(silkOnly?candidates.stream().filter(c->c.silk()>0).toList():candidates,false,priorities);
    }
    private static int compare(Candidate<?> a,Candidate<?> b,boolean combat,int policy){
        int p=Double.compare(priority(a,combat,policy),priority(b,combat,policy));if(p!=0)return p;
        if(combat)return Double.compare(a.damage(),b.damage());
        p=Boolean.compare(a.marked(),b.marked());return p!=0?p:Double.compare(a.speed(),b.speed());
    }
    private static double priority(Candidate<?> c,boolean combat,int policy){
        if(combat)return switch(policy){case 0->c.sword()?1:0;case 1->c.damage();default->c.marked()?1:0;};
        return switch(policy){case 0->c.fortune();case 1->c.silk();case 2->c.efficiency();default->c.marked()?1:0;};
    }
}
