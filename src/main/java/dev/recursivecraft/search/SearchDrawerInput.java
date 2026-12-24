package dev.recursivecraft.search;

/** Host-independent key contract, tested without opening a game or an input method. */
public final class SearchDrawerInput {
    public enum Action { HOST, FINISH, CLOSE, ACCEPT, UP, DOWN }
    private SearchDrawerInput(){}
    public static Action key(int key,int modifiers,boolean enhanced,boolean open,int selected,int count,boolean waiting,boolean composing){
        if(!enhanced||composing||modifiers!=0)return Action.HOST;
        if(key==257||key==335)return Action.FINISH;
        if(!open)return Action.HOST;
        if(key==256)return Action.CLOSE;
        if(waiting||selected<0||selected>=count)return Action.HOST;
        return switch(key){case 258->Action.ACCEPT;case 265->Action.UP;case 264->Action.DOWN;default->Action.HOST;};
    }
}
