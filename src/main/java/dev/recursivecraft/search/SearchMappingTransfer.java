package dev.recursivecraft.search;

/** Bounded, versioned transfer: publish only a complete document, discard old fragments. */
public final class SearchMappingTransfer {
    public static final int CHUNK=16_000,MAX_CHUNKS=256;
    private long accepted=-1,pending=-1;private String[] parts;private int received;
    public void clear(){accepted=-1;pending=-1;parts=null;received=0;}
    public static java.util.List<String> split(String text){
        var result=new java.util.ArrayList<String>();for(int start=0;start<text.length();){int end=Math.min(text.length(),start+CHUNK);
            if(end<text.length()&&Character.isHighSurrogate(text.charAt(end-1))&&Character.isLowSurrogate(text.charAt(end)))end--;
            result.add(text.substring(start,end));start=end;
        }if(result.isEmpty())result.add("");return java.util.List.copyOf(result);
    }
    public String accept(long version,int index,int total,String data){
        if(version<0||version<=accepted||version<pending||total<1||total>MAX_CHUNKS||index<0||index>=total||data.length()>CHUNK)return null;
        if(version>pending){pending=version;parts=new String[total];received=0;}
        if(parts==null||parts.length!=total)return null;
        if(parts[index]==null){parts[index]=data;received++;}else if(!parts[index].equals(data))return null;
        if(received!=total)return null;
        String result=String.join("",parts);accepted=version;parts=null;return result;
    }
}
