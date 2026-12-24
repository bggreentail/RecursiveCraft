package dev.recursivecraft.client;

import com.google.gson.*;
import com.mojang.math.Transformation;
import java.util.*;
import java.util.function.Function;
import net.minecraft.client.renderer.block.model.*;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.*;
import net.minecraft.core.Direction;
import net.neoforged.neoforge.client.model.*;
import net.neoforged.neoforge.client.model.geometry.*;

/** Reference mesh baked into normal chunk/item models once per resource reload, never a per-tick renderer. */
public final class PowerNodeModelLoader implements IGeometryLoader<PowerNodeModelLoader.Geometry> {
    public static final PowerNodeModelLoader INSTANCE=new PowerNodeModelLoader();
    @Override public Geometry read(JsonObject json,JsonDeserializationContext context){
        if(!json.has("format_version")||json.get("format_version").getAsInt()!=1)throw new JsonParseException("Unsupported power node mesh format");
        var faces=new ArrayList<Face>();
        for(var value:json.getAsJsonArray("faces")){
            var face=value.getAsJsonObject();float[][] vertices=new float[4][5];float[] normal=new float[3],color={1,1,1};
            for(int i=0;i<4;i++)for(int j=0;j<5;j++)vertices[i][j]=finite(face.getAsJsonArray("v").get(i).getAsJsonArray().get(j));
            for(int i=0;i<3;i++)normal[i]=finite(face.getAsJsonArray("n").get(i));
            if(face.has("color"))for(int i=0;i<3;i++)color[i]=Math.clamp(finite(face.getAsJsonArray("color").get(i)),0,1);
            String material=face.get("m").getAsString();
            if(!json.getAsJsonObject("textures").has(material))throw new JsonParseException("Missing power node material: "+material);
            Direction cull=face.has("cull")?Direction.byName(face.get("cull").getAsString()):null;
            faces.add(new Face(material,vertices,normal,color,face.has("emissive")&&face.get("emissive").getAsBoolean(),cull));
        }
        return new Geometry(List.copyOf(faces));
    }
    private static float finite(JsonElement element){float value=element.getAsFloat();if(!Float.isFinite(value))throw new JsonParseException("Non-finite power node vertex");return value;}
    public record Face(String material,float[][] vertices,float[] normal,float[] color,boolean emissive,Direction cull){}
    public record Geometry(List<Face> faces) implements IUnbakedGeometry<Geometry> {
        @Override public BakedModel bake(IGeometryBakingContext context,ModelBaker baker,Function<Material,TextureAtlasSprite> sprites,ModelState state,ItemOverrides overrides){
            var builder=IModelBuilder.of(context.useAmbientOcclusion(),context.useBlockLight(),context.isGui3d(),context.getTransforms(),overrides,
                    sprites.apply(context.getMaterial("particle")),context.getRenderType(context.getRenderTypeHint()));
            Transformation transform=state.getRotation().compose(context.getRootTransform()).blockCenterToCorner();
            for(var face:faces){
                var sprite=sprites.apply(context.getMaterial(face.material()));var quad=pack(face,sprite);
                QuadTransformers.applying(transform).processInPlace(quad);
                quad=new BakedQuad(quad.getVertices(),quad.getTintIndex(),Direction.rotate(transform.getMatrix(),quad.getDirection()),sprite,quad.isShade(),quad.hasAmbientOcclusion());
                if(face.cull()==null)builder.addUnculledFace(quad);
                else builder.addCulledFace(Direction.rotate(transform.getMatrix(),face.cull()),quad);
            }
            return builder.build();
        }
    }
    /** Pure packing is also exercised offline with a unit-UV sprite; no window or OpenGL context needed. */
    static BakedQuad pack(Face face,TextureAtlasSprite sprite){
        int stride=IQuadTransformer.STRIDE;int[] data=new int[4*stride];
        int normal=0;for(int i=0;i<3;i++)normal|=(Math.round(face.normal()[i]*127)&255)<<(8*i);
        int color=0xFF000000|Math.round(face.color()[0]*255)|Math.round(face.color()[1]*255)<<8|Math.round(face.color()[2]*255)<<16;
        for(int i=0;i<4;i++){
            int at=i*stride;var v=face.vertices()[i];
            for(int j=0;j<3;j++)data[at+IQuadTransformer.POSITION+j]=Float.floatToRawIntBits(v[j]);
            data[at+IQuadTransformer.COLOR]=color;
            // Keep sampling inside the sprite without changing the authored geometric boundaries.
            data[at+IQuadTransformer.UV0]=Float.floatToRawIntBits(sprite.getU(Math.clamp(v[3],.00001f,.99999f)));
            data[at+IQuadTransformer.UV0+1]=Float.floatToRawIntBits(sprite.getV(Math.clamp(v[4],.00001f,.99999f)));
            data[at+IQuadTransformer.UV2]=face.emissive()?0x00F000F0:0;
            data[at+IQuadTransformer.NORMAL]=normal;
        }
        return new BakedQuad(data,-1,Direction.getNearest(face.normal()[0],face.normal()[1],face.normal()[2]),sprite,!face.emissive(),!face.emissive());
    }
}
