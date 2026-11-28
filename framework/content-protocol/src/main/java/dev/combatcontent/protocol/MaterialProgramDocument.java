package dev.combatcontent.protocol;

import com.google.gson.*;
import java.util.*;
import static dev.combatcontent.protocol.ProtocolJson.*;

/** Explicit ordered unlit surface passes. No shader code, source flags, clocks or gameplay writes. */
public record MaterialProgramDocument(ContentId id,ContentId model,String shading,String ordering,List<Surface> surfaces){
    public static final List<Float> IDENTITY_UV=List.of(1f,0f,0f,0f,1f,0f);
    public record Pass(String id,ContentId texture,List<Float> color,List<Float> emission,List<Float> uvTransform,
                       String blend,Float alphaCutoff,boolean depthTest,boolean depthWrite,String cull){
        public Pass{
            ModelDocument.name(id);color=ModelDocument.components(color,4);emission=ModelDocument.components(emission,3);uvTransform=ModelDocument.components(uvTransform,6);
            for(float v:color)if(v<0||v>1)throw bad("material pass color outside[0,1]");for(float v:emission)if(v<0)throw bad("negative material pass emission");
            if(!Set.of("opaque","source_over","additive").contains(blend)||!Set.of("back","none").contains(cull)||depthWrite&&!depthTest||alphaCutoff!=null&&(!Float.isFinite(alphaCutoff)||alphaCutoff<0||alphaCutoff>1))throw bad("unsupported material pass policy");
        }
    }
    public record Surface(String material,List<Pass> passes){
        public Surface{ModelDocument.name(material);passes=List.copyOf(passes);if(passes.isEmpty()||passes.size()>8||passes.stream().map(Pass::id).distinct().count()!=passes.size())throw bad("material pass count/identity");}
    }
    public MaterialProgramDocument{
        Objects.requireNonNull(id);Objects.requireNonNull(model);if(!"unlit_encoded_srgb".equals(shading)||!"mesh_then_pass".equals(ordering))throw bad("unsupported material program backend/order");surfaces=List.copyOf(surfaces);
        if(surfaces.isEmpty()||surfaces.size()>4096||surfaces.stream().map(Surface::material).distinct().count()!=surfaces.size()||surfaces.stream().mapToInt(s->s.passes().size()).sum()>8192)throw bad("material surface/program budget");
    }
    public void bind(ModelDocument document,Map<ContentId,TextureDocument> textures){
        if(!model.equals(document.id()))throw bad("material program/model identity differs");var ids=new HashSet<String>();document.materials().forEach(m->ids.add(m.id()));
        if(!ids.equals(surfaces.stream().map(Surface::material).collect(java.util.stream.Collectors.toSet())))throw bad("material program must cover the complete model");
        for(var surface:surfaces)for(var pass:surface.passes())if(pass.texture()!=null&&!textures.containsKey(pass.texture()))throw bad("material pass texture absent");
    }
    public byte[] encode(){
        var root=new JsonObject();root.addProperty("format","combat-material-program");root.addProperty("version",1);root.addProperty("id",id.value());root.addProperty("model",model.value());root.addProperty("shading",shading);root.addProperty("ordering",ordering);var rows=new JsonArray();var gson=new Gson();
        for(var surface:surfaces){var row=new JsonObject();row.addProperty("material",surface.material());var passes=new JsonArray();for(var p:surface.passes()){var pass=new JsonObject();pass.addProperty("id",p.id());pass.add("texture",p.texture()==null?JsonNull.INSTANCE:new JsonPrimitive(p.texture().value()));pass.add("color",gson.toJsonTree(p.color()));pass.add("emission",gson.toJsonTree(p.emission()));pass.add("uvTransform",gson.toJsonTree(p.uvTransform()));pass.addProperty("blend",p.blend());pass.add("alphaCutoff",p.alphaCutoff()==null?JsonNull.INSTANCE:new JsonPrimitive(p.alphaCutoff()));pass.addProperty("depthTest",p.depthTest());pass.addProperty("depthWrite",p.depthWrite());pass.addProperty("cull",p.cull());passes.add(pass);}row.add("passes",passes);rows.add(row);}root.add("surfaces",rows);return ProtocolJson.encode(root);
    }
    public static MaterialProgramDocument decode(byte[] bytes){
        var r=parse(bytes);fields(r,"format","version","id","model","shading","ordering","surfaces");if(!string(r.get("format")).equals("combat-material-program")||integer(r.get("version"))!=1)throw bad("material program format/version");var surfaces=new ArrayList<Surface>();
        for(var value:array(r.get("surfaces"))){var row=object(value);fields(row,"material","passes");var passes=new ArrayList<Pass>();for(var entry:array(row.get("passes"))){var p=object(entry);fields(p,"id","texture","color","emission","uvTransform","blend","alphaCutoff","depthTest","depthWrite","cull");passes.add(new Pass(string(p.get("id")),p.get("texture").isJsonNull()?null:new ContentId(string(p.get("texture"))),vector(p.get("color"),4),vector(p.get("emission"),3),vector(p.get("uvTransform"),6),string(p.get("blend")),p.get("alphaCutoff").isJsonNull()?null:number(p.get("alphaCutoff")),bool(p.get("depthTest")),bool(p.get("depthWrite")),string(p.get("cull"))));}surfaces.add(new Surface(string(row.get("material")),passes));}
        return new MaterialProgramDocument(new ContentId(string(r.get("id"))),new ContentId(string(r.get("model"))),string(r.get("shading")),string(r.get("ordering")),surfaces);
    }
}
