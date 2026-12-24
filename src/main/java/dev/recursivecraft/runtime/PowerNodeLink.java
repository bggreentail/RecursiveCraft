package dev.recursivecraft.runtime;

import appeng.api.networking.*;
import java.util.function.BiFunction;

/** One explicit wireless AE connection; never treats a node's singleton grid as a connection. */
public final class PowerNodeLink {
    private final BiFunction<IGridNode,IGridNode,IGridConnection> factory;
    private IGridNode local,target;
    private IGridConnection connection;
    public PowerNodeLink(){this(GridHelper::createConnection);}
    PowerNodeLink(BiFunction<IGridNode,IGridNode,IGridConnection> factory){this.factory=factory;}
    public static boolean connected(IGridNode node){return node!=null&&!node.getConnections().isEmpty();}
    public void update(IGridNode nextLocal,IGridNode nextTarget){
        if(nextLocal==local&&nextTarget==target&&connection!=null&&local.getConnections().contains(connection))return;
        clear();
        if(nextLocal==null||nextTarget==null||nextLocal==nextTarget)return;
        local=nextLocal;target=nextTarget;connection=factory.apply(local,target);
    }
    public void clear(){
        if(connection!=null&&local!=null&&local.getConnections().contains(connection))connection.destroy();
        connection=null;local=target=null;
    }
}
