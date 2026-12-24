package dev.recursivecraft.search;

/** Mapping packets precede vanilla tags. Keep the old complete publication until the tag barrier. */
public final class SearchMappingPublication<T> {
    private T current,staged;
    public T current(){return current;}
    public void stage(T next){staged=next;}
    public boolean tagsUpdated(){if(staged==null)return false;current=staged;staged=null;return true;}
    public void clear(){current=null;staged=null;}
}
