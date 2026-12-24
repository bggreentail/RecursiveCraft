package dev.recursivecraft.planner;

import java.util.*;

/** Moves identical later work to its first occurrence only across safe consumers of its output. */
public final class OrderCoalescer {
    private OrderCoalescer() { }
    public record Work<K,R>(K key, long operations, Set<R> inputs, Set<R> outputs, boolean barrier) {
        public Work { inputs = Set.copyOf(inputs); outputs = Set.copyOf(outputs); }
    }
    public record Group(int source, long operations) { }
    private record Candidate(int group, int lastSource) { }

    /** Map durable progress and in-flight reservations to their merged step. */
    public static <K,R> int[] mapping(List<Work<K,R>> work, List<Group> groups) {
        Map<Integer, Integer> starts = new HashMap<>();
        for (int i = 0; i < groups.size(); i++) starts.put(groups.get(i).source(), i);
        Map<K, Integer> latest = new HashMap<>();
        int[] result = new int[work.size()];
        for (int i = 0; i < work.size(); i++) {
            Integer group = starts.get(i);
            if (group != null) latest.put(work.get(i).key(), group);
            Integer mapped = latest.get(work.get(i).key());
            if (mapped == null) throw new IllegalArgumentException("Unmapped operation");
            result[i] = mapped;
        }
        return result;
    }

    /** Batch the entire acyclic material graph, including repeated upstream producers. */
    public static <K,R> List<Group> mergeAcyclic(List<Work<K,R>> work) {
        List<Group> result=new ArrayList<>();int start=0;
        for(int i=0;i<=work.size();i++) {
            boolean boundary=i==work.size() || work.get(i).barrier() || !Collections.disjoint(work.get(i).inputs(),work.get(i).outputs());
            if(!boundary)continue;
            if(start<i) {
                List<Work<K,R>> segment=work.subList(start,i);List<Group> merged=acyclicSegment(segment);
                if(merged==null)merged=merge(segment);
                for(var group:merged)result.add(new Group(start+group.source(),group.operations()));
            }
            if(i<work.size())result.add(new Group(i,work.get(i).operations()));
            start=i+1;
        }
        return List.copyOf(result);
    }
    private static <K,R> List<Group> acyclicSegment(List<Work<K,R>> work) {
        Map<K,Integer> ids=new LinkedHashMap<>();List<Group> groups=new ArrayList<>();
        List<Set<R>> inputs=new ArrayList<>(),outputs=new ArrayList<>();
        for(int i=0;i<work.size();i++) {
            var item=work.get(i);Integer id=ids.get(item.key());
            if(id==null) {id=groups.size();ids.put(item.key(),id);groups.add(new Group(i,item.operations()));inputs.add(item.inputs());outputs.add(item.outputs());}
            else {
                var old=groups.get(id);
                if(old.operations()>Long.MAX_VALUE-item.operations() || !inputs.get(id).equals(item.inputs()) || !outputs.get(id).equals(item.outputs()))return null;
                groups.set(id,new Group(old.source(),old.operations()+item.operations()));
            }
        }
        Map<R,List<Integer>> producers=new HashMap<>();
        for(int i=0;i<groups.size();i++)for(R resource:outputs.get(i))producers.computeIfAbsent(resource,ignored->new ArrayList<>()).add(i);
        List<Set<Integer>> next=new ArrayList<>();for(int i=0;i<groups.size();i++)next.add(new HashSet<>());
        int[] pending=new int[groups.size()];int edges=0;
        for(int consumer=0;consumer<groups.size();consumer++)for(R resource:inputs.get(consumer))
            for(int producer:producers.getOrDefault(resource,List.of()))if(producer!=consumer && next.get(producer).add(consumer)) {
                pending[consumer]++;if(++edges>250_000)return null;
            }
        var ready=new PriorityQueue<Integer>(Comparator.comparingInt(i->groups.get(i).source()));
        for(int i=0;i<pending.length;i++)if(pending[i]==0)ready.add(i);
        List<Group> ordered=new ArrayList<>();
        while(!ready.isEmpty()) {int id=ready.remove();ordered.add(groups.get(id));for(int child:next.get(id))if(--pending[child]==0)ready.add(child);}
        return ordered.size()==groups.size()?ordered:null;
    }

    public static <K,R> List<Group> merge(List<Work<K,R>> work) {
        List<Group> groups = new ArrayList<>();
        Map<K,Candidate> candidates = new HashMap<>();
        Map<R,Integer> reads = new HashMap<>(), writes = new HashMap<>();
        int barrier = -1;
        for (int index = 0; index < work.size(); index++) {
            Work<K,R> next = work.get(index);
            Candidate prior = candidates.get(next.key());
            boolean safe = prior != null && !next.barrier() && barrier < prior.lastSource()
                    && Collections.disjoint(next.inputs(), next.outputs());
            if (safe) {
                Work<K,R> original = work.get(groups.get(prior.group()).source());
                safe = original.inputs().equals(next.inputs()) && original.outputs().equals(next.outputs());
            }
            if (safe) {
                for (R input : next.inputs()) {
                    if (reads.getOrDefault(input, -1) > prior.lastSource()
                            || writes.getOrDefault(input, -1) > prior.lastSource()) safe = false;
                }
                for (R output : next.outputs()) {
                    if (writes.getOrDefault(output, -1) > prior.lastSource()) safe = false;
                }
                if (groups.get(prior.group()).operations() > Long.MAX_VALUE - next.operations()) safe = false;
            }
            int group = safe ? prior.group() : groups.size();
            if (safe) {
                Group old = groups.get(group);
                groups.set(group, new Group(old.source(), old.operations() + next.operations()));
            } else groups.add(new Group(index, next.operations()));
            if (next.barrier()) { barrier = index; candidates.remove(next.key()); }
            else candidates.put(next.key(), new Candidate(group, index));
            for (R input : next.inputs()) reads.put(input, index);
            for (R output : next.outputs()) writes.put(output, index);
        }
        return List.copyOf(groups);
    }
}
