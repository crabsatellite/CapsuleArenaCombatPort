package dev.combatcontent.tools.gltf;

import com.google.gson.*;
import dev.combatcontent.protocol.*;
import java.io.*;
import java.util.*;
import static dev.combatcontent.tools.gltf.Json.*;

final class GltfMaterials {
    final GltfSource source;final ImportPlan plan;final Map<Integer,ModelDocument.Material> materials=new TreeMap<>();final Map<ContentId,TextureDocument> textures=new LinkedHashMap<>();final List<MaterialProgramDocument.Surface> surfaces=new ArrayList<>();final JsonArray dispositions=new JsonArray();private long pixels;
    GltfMaterials(GltfSource source,ImportPlan plan){this.source=source;this.plan=plan;}
    ModelDocument.Material material(int index)throws IOException{
        var found=materials.get(index);if(found!=null)return found;var m=at(array(source.root,"materials"),index);var ext=obj(m.get("extensions"));if(!ext.keySet().equals(Set.of("KHR_materials_unlit"))||!obj(ext.get("KHR_materials_unlit")).isEmpty())throw bad("only declared KHR_materials_unlit is currently supported");
        var p=m.has("pbrMetallicRoughness")?obj(m.get("pbrMetallicRoughness")):new JsonObject();noExtensions(p);var color=vector(p,"baseColorFactor",List.of(1f,1f,1f,1f));ContentId texture=null;
        if(p.has("baseColorTexture")){var ref=obj(p.get("baseColorTexture"));noExtensions(ref);if(integer(ref,"texCoord",0)!=0)throw bad("only TEXCOORD_0 supported");texture=texture(integer(ref.get("index")));}
        String alpha=str(m,"alphaMode","OPAQUE");if(!Set.of("OPAQUE","MASK","BLEND").contains(alpha))throw bad("unknown alpha coverage");float cutoff=m.has("alphaCutoff")?number(m.get("alphaCutoff")):.5f;boolean both=bool(m,"doubleSided",false);String name=String.format(Locale.ROOT,"m%04d",index);
        found=new ModelDocument.Material(name,texture,color,List.of(0f,0f,0f),alpha.toLowerCase(Locale.ROOT),cutoff,both);materials.put(index,found);
        var pass=new MaterialProgramDocument.Pass("base",texture,color,List.of(0f,0f,0f),MaterialProgramDocument.IDENTITY_UV,alpha.equals("BLEND")?"source_over":"opaque",alpha.equals("MASK")?cutoff:null,true,!alpha.equals("BLEND"),both?"none":"back");surfaces.add(new MaterialProgramDocument.Surface(name,List.of(pass)));
        var ignored=new JsonObject();ignored.addProperty("material",index);ignored.addProperty("disposition","lighting-only PBR fields do not participate in KHR_materials_unlit; no PBR fallback");ignored.add("source",m.deepCopy());dispositions.add(ignored);return found;
    }
    private ContentId texture(int index)throws IOException{
        var id=new ContentId(plan.model().value()+"/texture_"+index);if(textures.containsKey(id))return id;var declaration=at(array(source.root,"textures"),index);noExtensions(declaration);var image=at(array(source.root,"images"),integer(declaration.get("source")));noExtensions(image);byte[] bytes;
        if(image.has("uri")){if(image.has("bufferView"))throw bad("ambiguous image carriers");bytes=source.uri(str(image.get("uri")));}else{if(!str(image.get("mimeType")).equals("image/png"))throw bad("only embedded PNG8 images supported");bytes=source.view(integer(image.get("bufferView")));}if(image.has("mimeType")&&!str(image.get("mimeType")).equals("image/png"))throw bad("only PNG8 image MIME supported");
        var sampler=declaration.has("sampler")?at(array(source.root,"samplers"),integer(declaration.get("sampler"))):new JsonObject();noExtensions(sampler);int fallback=plan.defaultFilter().equals("nearest")?9728:9729,mag=integer(sampler,"magFilter",fallback),min=integer(sampler,"minFilter",fallback);
        if(min!=mag||!Set.of(9728,9729).contains(min))throw bad("distinct/mipmapped texture filters are not representable by this profile");String u=wrap(integer(sampler,"wrapS",10497)),v=wrap(integer(sampler,"wrapT",10497));var png=PngPixels.decode(bytes);pixels+=(long)png.width()*png.height()*4;if(pixels>64L*1024*1024)throw bad("aggregate decoded RGBA budget");textures.put(id,new TextureDocument(id,png.width(),png.height(),min==9728?"nearest":"linear",u,v,png.rgba()));return id;
    }
    private static String wrap(int value){return switch(value){case 10497->"repeat";case 33071->"clamp";default->throw bad("mirrored/unknown texture wrapping not supported");};}
}
