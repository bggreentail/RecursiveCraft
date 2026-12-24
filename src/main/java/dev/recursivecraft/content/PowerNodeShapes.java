package dev.recursivecraft.content;

import com.google.gson.JsonParser;
import java.io.*;
import java.nio.charset.StandardCharsets;
import net.minecraft.world.phys.shapes.*;

/** Generated with the visual mesh; six recessed/raised ports have cached selection and collision. */
public final class PowerNodeShapes {
    private static final VoxelShape INPUT=load("input"),OUTPUT=load("output");
    private PowerNodeShapes(){}
    public static VoxelShape of(boolean input){return input?INPUT:OUTPUT;}
    private static VoxelShape load(String name){
        String path="/data/recursivecraft/power_node_shapes/"+name+".json";
        try(var stream=PowerNodeShapes.class.getResourceAsStream(path)){
            if(stream==null)throw new IllegalStateException("Missing power node collision: "+path);
            var json=JsonParser.parseReader(new InputStreamReader(stream,StandardCharsets.UTF_8)).getAsJsonObject();
            if(json.get("format_version").getAsInt()!=1)throw new IllegalStateException("Unsupported power node collision format");
            VoxelShape shape=Shapes.empty();
            for(var value:json.getAsJsonArray("boxes")){
                var b=value.getAsJsonArray();double[] v=new double[6];
                for(int i=0;i<6;i++){v[i]=b.get(i).getAsDouble();if(!Double.isFinite(v[i])||v[i]<0||v[i]>1)throw new IllegalStateException("Invalid power node bounds");}
                shape=Shapes.or(shape,Shapes.box(v[0],v[1],v[2],v[3],v[4],v[5]));
            }
            return shape.optimize();
        }catch(IOException e){throw new UncheckedIOException("Could not read power node collision",e);}
    }
}
