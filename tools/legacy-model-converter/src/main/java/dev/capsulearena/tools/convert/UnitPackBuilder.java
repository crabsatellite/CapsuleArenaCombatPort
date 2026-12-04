package dev.capsulearena.tools.convert;

import com.google.gson.*;
import dev.capsulearena.animation.obs.SourcePresentationProjection;
import dev.combatcontent.protocol.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import javax.imageio.ImageIO;

/** Builds the engine packs of a new unit from its generic protocol pack and a unit spec: the same documents
 * the exporters produce for the original units, so the unit loads through the same path.
 * <ul><li>{@code <unit>-media}: the model (rigid per-node meshes, {@link UnitModelBuilder}) with its
 * presentation program, and its clips ({@link UnitClipBuilder}), behind a media index;</li>
 * <li>{@code <unit>-resources}: its textures in Minecraft's resource layout;</li>
 * <li>{@code <unit>-stage}: a rest-pose OBJ for inspection (not a pack).</li></ul> */
public final class UnitPackBuilder {
    private UnitPackBuilder(){}

    public static int run(String[] args,PrintStream out)throws IOException{
        if(args.length!=2)throw new IllegalArgumentException("--build-unit <unit-spec.json> <output-root>");
        Path specPath=Path.of(args[0]).toRealPath();var spec=JsonParser.parseString(Files.readString(specPath)).getAsJsonObject();
        Path source=specPath.getParent().resolve(spec.get("source").getAsString()).normalize();
        if(!Boolean.getBoolean("capsulearena.unitPackIgnoreLocal")){
            Path local=specPath.getParent().resolve("../../../content/builtin").resolve(source.getFileName()).normalize();
            if(Files.isDirectory(local)){out.println("local pack: "+local);source=local;}
        }
        Path output=Path.of(args[1]).toAbsolutePath().normalize();
        String unit=spec.get("unit").getAsString(),modelName=spec.get("model").getAsString(),license=spec.get("license").getAsString();
        if(!modelName.matches("\\d+")||!unit.matches("[a-z0-9_]+"))throw new IllegalArgumentException("unit id [a-z0-9_]+ and numeric model id required");
        var pack=FolderPack.load(source);
        var model=pack.models().get(new ContentId(spec.get("modelDocument").getAsString()));
        var skin=spec.has("skin")?pack.skins().get(new ContentId(spec.get("skin").getAsString())):null;
        if(model==null||spec.has("skin")&&skin==null)throw new IllegalArgumentException("model or skin absent from "+source);
        var textures=new LinkedHashMap<String,String>();var materialSpecs=new LinkedHashMap<String,UnitModelBuilder.MaterialSpec>();
        var materialTextures=spec.getAsJsonObject("textures");
        for(var e:materialTextures.entrySet()){
            var obj=e.getValue().getAsJsonObject();
            textures.put(e.getKey(),obj.get("id").getAsString());
            float[] diff=obj.has("alpha")?new float[]{1f,1f,1f,obj.get("alpha").getAsFloat()}:null;
            float[] emit=null;
            if(obj.has("emissive")){var arr=obj.getAsJsonArray("emissive");emit=new float[]{arr.get(0).getAsFloat(),arr.get(1).getAsFloat(),arr.get(2).getAsFloat(),1f};}
            if(diff!=null||emit!=null)materialSpecs.put(e.getKey(),new UnitModelBuilder.MaterialSpec(diff,emit));
        }
        var nodeProperties=new LinkedHashMap<String,Integer>();
        if(spec.has("nodeProperties"))for(var e:spec.getAsJsonObject("nodeProperties").entrySet())nodeProperties.put(e.getKey(),e.getValue().getAsInt());
        float height=spec.get("height").getAsFloat(),overlap=spec.get("overlap").getAsFloat();
        float top=0;for(var mesh:model.meshes())for(var v:mesh.vertices())top=Math.max(top,v.position().get(1));
        float scale=height/top;

        Path media=output.resolve(unit+"-media"),resources=output.resolve(unit+"-resources"),stage=output.resolve(unit+"-stage");
        for(Path p:List.of(media,resources,stage))if(Files.exists(p))throw new IOException("unit pack exists; remove it first: "+p);
        Files.createDirectories(media.resolve("models"));Files.createDirectories(media.resolve("clips"));Files.createDirectories(stage);
        var entries=new ArrayList<PackManifest.Entry>();var index=new JsonObject();

        // Model geometry.
        String modelBase="builtin:model/models/"+modelName;var modelId=new ContentId(modelBase);
        var built=UnitModelBuilder.build(model,skin,textures,materialSpecs,nodeProperties,scale,overlap,modelName+".mod",new ContentId(modelBase+"/rig"),modelId);
        byte[] layout=new HostDataDocument(new ContentId(modelBase+"/layout"),ModelPackExporter.LAYOUT_PROFILE,json(built.documents().binding())).encode();

        // Clips, one per engine clip id, and the presentation program naming each action's clip.
        var clips=spec.getAsJsonObject("clips");var frames=new HashMap<String,Integer>();
        for(var e:clips.entrySet()){
            String clipName=e.getKey();if(!clipName.matches("\\d+"))throw new IllegalArgumentException("numeric clip id required: "+clipName);
            var row=e.getValue().getAsJsonObject();var animation=pack.animations().get(new ContentId(row.get("animation").getAsString()));
            if(animation==null)throw new IllegalArgumentException("animation absent: "+row.get("animation"));
            double from=row.has("from")?row.get("from").getAsDouble():0,to=row.has("to")?row.get("to").getAsDouble():animation.sampleDuration();
            byte[] ani=UnitClipBuilder.build(animation,model,built,scale,clipName+".ani",from,to);
            frames.put(clipName,Byte.toUnsignedInt(ani[5])+1);
            var converted=ClipPackExporter.convert(clipName,clipName,clipName+".ani",ani);
            String base="clips/"+clipName;
            entries.add(member(media,converted.clip(),"animation",base+".canim",converted.curves()));
            entries.add(member(media,converted.rigId(),"animation_rig",base+".crig.json",converted.rig()));
            entries.add(member(media,converted.layoutId(),"host_data",base+".layout.json",converted.layout()));
            var r=new JsonObject();r.addProperty("clip",converted.clip().value());r.addProperty("rig",converted.rigId().value());r.addProperty("layout",converted.layoutId().value());
            index.add((ToolContentIdentity.root()+"/animations/")+clipName+".ani",r);
        }
        var actions=UnitActionEvents.actions(spec.getAsJsonObject("actions"),spec.has("actionEvents")?spec.getAsJsonObject("actionEvents"):null);
        var presentation=SourcePresentationProjection.capture(UnitActionEvents.presentation(actions,frames),new ContentId(modelBase+"/program"),modelId);
        byte[] binding=new HostDataDocument(new ContentId(modelBase+"/obs"),ModelPackExporter.OBS_PROFILE,json(presentation.binding())).encode();
        String modelPath="models/"+modelName;
        entries.add(member(media,new ContentId(modelBase+"/rig"),"model_rig",modelPath+".cmrig.json",built.documents().rig().encode()));
        entries.add(member(media,new ContentId(modelBase+"/mesh"),"mesh_data",modelPath+".ccmd",built.documents().geometry().encode()));
        entries.add(member(media,new ContentId(modelBase+"/layout"),"host_data",modelPath+".layout.json",layout));
        entries.add(member(media,new ContentId(modelBase+"/program"),"presentation_program",modelPath+".cprogram.json",presentation.program().encode()));
        entries.add(member(media,new ContentId(modelBase+"/obs"),"host_data",modelPath+".obs.json",binding));
        var modelRow=new JsonObject();for(String part:List.of("rig","mesh","layout","program","obs"))modelRow.addProperty(part,modelBase+"/"+part);
        modelRow.addProperty("sourceSha256",FolderPack.sha256(built.prefix()));index.add((ToolContentIdentity.root()+"/models/")+modelName+".mod",modelRow);

        // The unit document and its rows in the engine tables, appended after every original row.
        if(spec.has("definition")){
            int unitId=spec.get("unitId").getAsInt();var definition=spec.getAsJsonObject("definition").deepCopy();definition.remove("_provenance");
            definition.addProperty("model",modelName);var animations=new JsonObject();var runtimeResources=new JsonObject();var runtimeAnimations=new JsonObject();
            for(var e:spec.getAsJsonObject("actions").entrySet()){animations.addProperty(e.getKey(),e.getValue().getAsString());runtimeAnimations.addProperty(e.getKey(),(ToolContentIdentity.namespace()+":"+ToolContentIdentity.root()+"/animations/")+e.getValue().getAsString()+".ani");}
            runtimeResources.add("animations",runtimeAnimations);definition.add("animations",animations);definition.add("runtimeResources",runtimeResources);
            if(spec.has("weaponActions"))for(var w:spec.getAsJsonObject("weaponActions").entrySet()){
                var weapon=definition.getAsJsonObject("combat").getAsJsonObject("weaponSlots").getAsJsonObject(w.getKey());
                if(weapon==null)throw new IllegalArgumentException("weapon actions for an absent weapon slot: "+w.getKey());
                UnitActionEvents.weaponTiming(weapon,w.getValue().getAsJsonObject(),actions,frames,modelName);
            }
            // HUD theme: the SD battle HUD's elements drawn from the unit's own atlas at these origins.
            if(spec.has("hudTheme")){
                var theme=spec.getAsJsonObject("hudTheme");var texture=hudTexture(pack,theme);var hudTheme=new JsonObject();
                hudTheme.addProperty("atlas",theme.get("atlas").getAsString());hudTheme.addProperty("width",texture.width());hudTheme.addProperty("height",texture.height());
                hudTheme.add("elements",theme.getAsJsonObject("elements").deepCopy());definition.add("hudTheme",hudTheme);
            }
            // Persona HUD: the unit's own texts baked into its atlas, with the elements, counters and rules that show them.
            if(spec.has("hudPersona")){
                var persona=spec.getAsJsonObject("hudPersona").deepCopy();var texture=hudTexture(pack,persona);persona.remove("texture");
                persona.addProperty("width",texture.width());persona.addProperty("height",texture.height());definition.add("hudPersona",persona);
            }
            // Per-unit movement loop audio override (thruster / spaceIdle).
            if(spec.has("movementAudio")){
                var srcAudio=spec.getAsJsonObject("movementAudio");var sounds=spec.has("sounds")?spec.getAsJsonObject("sounds"):new JsonObject();
                var outAudio=new JsonObject();
                for(String key:List.of("thruster","spaceIdle")){
                    if(!srcAudio.has(key)||!srcAudio.get(key).isJsonObject())continue;
                    var row=srcAudio.getAsJsonObject(key);String sid=row.get("sound").getAsString();
                    if(!sid.matches("\\d+")||!sounds.has(sid))throw new IllegalArgumentException("movementAudio "+key+" names absent sound: "+sid);
                    var entry=new JsonObject();entry.addProperty("path","sdrs\\"+sid+".zsd");
                    entry.addProperty("nearRaw",row.has("nearRaw")?row.get("nearRaw").getAsFloat():1000.0f);
                    entry.addProperty("farRaw",row.has("farRaw")?row.get("farRaw").getAsFloat():3000.0f);
                    outAudio.add(key,entry);
                }
                if(outAudio.size()>0)definition.add("movementAudio",outAudio);
            }
            var document=new UnitDocument(new ContentId("builtin:unit/"+unit),UnitPackExporter.PROFILE,unitId,definition);
            entries.add(member(media,document.id(),"unit","unit.cunit.json",document.encode()));
            var rows=new ArrayList<TableFragmentDocument.Row>();int at=0;
            for(var item:spec.getAsJsonArray("tableRows")){
                var row=item.getAsJsonObject();var path=new ArrayList<String>();row.getAsJsonArray("path").forEach(p->path.add(p.getAsString()));
                String rowSha=FolderPack.sha256(row.toString().getBytes(StandardCharsets.UTF_8));
                var substitutions=new Substitutions(unitId,modelName,frames,rowSha);
                String key=row.get("key").isJsonNull()?null:substitutions.text(row.get("key").getAsString());
                // Positions above every original row (originals use their own order, far below 2^40). A table
                // skeleton (no path, no key) is at position 0, so the same skeleton from several packs merges.
                long position=path.isEmpty()&&key==null?0:(1L<<40)+(long)unitId*256+at++;
                rows.add(new TableFragmentDocument.Row(row.get("table").getAsString(),path,key,position,substitutions.value(row.get("value"))));
            }
            // The model's action controls, derived from the same events as its presentation (equal by construction).
            var controls=UnitActionEvents.controlsTable(actions);
            if(controls.size()>0)rows.add(new TableFragmentDocument.Row("runtime/model_action_controls.json",List.of("models"),modelName,(1L<<40)+(long)unitId*256+at++,controls));
            if(spec.has("catalogPortrait")&&spec.get("catalogPortrait").isJsonObject()){
                var cp=spec.getAsJsonObject("catalogPortrait");
                for(String[] pair:List.of(new String[]{"id","texture"},new String[]{"dimId","dimTexture"})){
                    if(!cp.has(pair[0])||!cp.has(pair[1]))continue;
                    String pid=cp.get(pair[0]).getAsString();
                    var ptex=pack.textures().get(new ContentId(cp.get(pair[1]).getAsString()));
                    if(ptex==null)throw new IllegalArgumentException("catalog portrait texture absent: "+cp.get(pair[1]).getAsString());
                    String texKey="catalog/txrs\\"+pid+".txr",sprKey="catalog/sprs\\"+pid+".spr";
                    var texVal=new JsonObject();
                    texVal.addProperty("resource",ToolContentIdentity.namespace()+":textures/"+ToolContentIdentity.root()+"/catalog-ui/"+pid+".png");
                    texVal.addProperty("width",ptex.width());texVal.addProperty("height",ptex.height());
                    var uv=new JsonObject();uv.addProperty("left",0.0);uv.addProperty("top",0.0);uv.addProperty("right",1.0);uv.addProperty("bottom",1.0);
                    var frame=new JsonObject();frame.addProperty("durationSourceUpdates",20);frame.addProperty("width",122);frame.addProperty("height",122);
                    frame.add("uv",uv);frame.addProperty("colorArgb",4294967295L);frame.addProperty("texturePath",texKey);
                    var framesArr=new JsonArray();framesArr.add(frame);
                    var sprVal=new JsonObject();sprVal.addProperty("playbackRate",1.0);sprVal.add("frames",framesArr);
                    for(String table:List.of("world-catalog.json","catalog-ui.json")){
                        rows.add(new TableFragmentDocument.Row(table,List.of("textures"),texKey,(1L<<40)+(long)unitId*256+at++,texVal));
                        rows.add(new TableFragmentDocument.Row(table,List.of("sprites"),sprKey,(1L<<40)+(long)unitId*256+at++,sprVal));
                    }
                }
            }
            var fragment=new TableFragmentDocument(new ContentId("builtin:tables/"+unit),rows);
            entries.add(member(media,fragment.id(),"table_fragment","tables.ctable.json",fragment.encode()));
        }

        var mediaIndex=new HostDataDocument(new ContentId("builtin:media-index/"+unit),ClipPackExporter.INDEX_PROFILE,index);
        entries.add(member(media,mediaIndex.id(),"media_index","media-index.json",mediaIndex.encode()));
        Files.write(media.resolve("pack.json"),new PackManifest(new ContentId("builtin:"+unit+"-media"),license,entries).encode(),StandardOpenOption.CREATE_NEW);

        // Textures: protocol RGBA8 documents or a flat colour, as PNG under the engine texture ids.
        Path textureDir=resources.resolve(("assets/"+ToolContentIdentity.namespace()+"/textures/"+ToolContentIdentity.root()));Files.createDirectories(textureDir);
        Files.writeString(resources.resolve("pack.mcmeta"),"{\"pack\": {\"pack_format\": 34, \"description\": \"built-in unit "+unit+"\"}}\n",StandardOpenOption.CREATE_NEW);
        // The unit's catalog item model, as the code mod gives every original unit's item (or bespoke 2D icon when provided).
        if(spec.has("unitId")){
            int itemUnitId=spec.get("unitId").getAsInt();
            Path items=Files.createDirectories(resources.resolve("assets/capsulearena/models/item"));
            if(spec.has("itemIcon")&&spec.get("itemIcon").isJsonObject()){
                String texId=spec.getAsJsonObject("itemIcon").get("texture").getAsString();
                var iconTex=pack.textures().get(new ContentId(texId));
                if(iconTex==null)throw new IllegalArgumentException("item icon texture absent: "+texId);
                Path iconDir=Files.createDirectories(resources.resolve("assets/capsulearena/textures/item"));
                ImageIO.write(image(iconTex),"png",iconDir.resolve("mech_"+itemUnitId+".png").toFile());
                Files.writeString(items.resolve("mech_"+itemUnitId+".json"),
                        "{\"parent\":\"minecraft:item/generated\",\"textures\":{\"layer0\":\"capsulearena:item/mech_"+itemUnitId+"\"}}\n",StandardOpenOption.CREATE_NEW);
            }else{
                Files.writeString(items.resolve("mech_"+itemUnitId+".json"),"{\"parent\":\"minecraft:item/template_spawn_egg\"}\n",StandardOpenOption.CREATE_NEW);
            }
        }
        if(spec.has("catalogPortrait")&&spec.get("catalogPortrait").isJsonObject()){
            var cp=spec.getAsJsonObject("catalogPortrait");
            Path catDir=Files.createDirectories(resources.resolve("assets/"+ToolContentIdentity.namespace()+"/textures/"+ToolContentIdentity.root()+"/catalog-ui"));
            for(String[] pair:List.of(new String[]{"id","texture"},new String[]{"dimId","dimTexture"})){
                if(!cp.has(pair[0])||!cp.has(pair[1]))continue;
                String pid=cp.get(pair[0]).getAsString();if(!pid.matches("[a-z0-9_]+"))throw new IllegalArgumentException("invalid catalog portrait id: "+pid);
                var ptex=pack.textures().get(new ContentId(cp.get(pair[1]).getAsString()));
                if(ptex==null)throw new IllegalArgumentException("catalog portrait texture absent: "+cp.get(pair[1]).getAsString());
                ImageIO.write(image(ptex),"png",catDir.resolve(pid+".png").toFile());
            }
        }
        if(spec.has("sounds"))UnitSounds.write(pack,spec.getAsJsonObject("sounds"),resources);
        if(spec.has("hudTheme")){
            var theme=spec.getAsJsonObject("hudTheme");Path hud=Files.createDirectories(resources.resolve(("assets/"+ToolContentIdentity.namespace()+"/textures/"+ToolContentIdentity.root()+"/hud")));
            ImageIO.write(image(hudTexture(pack,theme)),"png",hud.resolve(theme.get("atlas").getAsString()+".png").toFile());
        }
        if(spec.has("hudPersona")){
            var persona=spec.getAsJsonObject("hudPersona");Path hud=Files.createDirectories(resources.resolve(("assets/"+ToolContentIdentity.namespace()+"/textures/"+ToolContentIdentity.root()+"/hud")));
            ImageIO.write(image(hudTexture(pack,persona)),"png",hud.resolve(persona.get("atlas").getAsString()+".png").toFile());
        }
        if(spec.has("effects"))UnitEffects.write(pack,spec.getAsJsonObject("effects"),spec.has("effectTextures")?spec.getAsJsonObject("effectTextures"):null,resources);
        var materials=new HashMap<String,ModelDocument.Material>();for(var m:model.materials())materials.put(m.id(),m);
        for(var e:materialTextures.entrySet()){
            var m=materials.get(e.getKey());if(m==null)throw new IllegalArgumentException("material absent: "+e.getKey());
            BufferedImage image;
            if(m.texture()!=null){var t=pack.textures().get(m.texture());if(t==null)throw new IllegalArgumentException("texture absent: "+m.texture());image=image(t);}
            else{image=new BufferedImage(4,4,BufferedImage.TYPE_INT_ARGB);int argb=argb(m.color());for(int y=0;y<4;y++)for(int x=0;x<4;x++)image.setRGB(x,y,argb);}
            ImageIO.write(image,"png",textureDir.resolve(e.getValue().getAsJsonObject().get("id").getAsString()+".png").toFile());
        }
        obj(built,stage.resolve(modelName+"-rest.obj"));
        int meshes=0,triangles=0;for(var b:built.model().getBones())if(b.getMesh()!=null){meshes++;triangles+=b.getMesh().getIndices().length/3;}
        out.println("UNIT_PACK unit="+unit+" model="+modelName+" nodes="+built.model().getBones().size()+" meshNodes="+meshes+" triangles="+triangles
                +" clips="+clips.size()+" actions="+spec.getAsJsonObject("actions").size()+" sounds="+(spec.has("sounds")?spec.getAsJsonObject("sounds").size():0)+" effects="+(spec.has("effects")?spec.getAsJsonObject("effects").size():0)+" scale="+scale);
        return 0;
    }

    /** Spec placeholders: {@code $unit} (id text), {@code $unitNumber} (id number), {@code $model},
     * {@code $frames:<clip>} (frame count of a built clip), {@code $rowSha256} (digest of the spec row),
     * {@code $catalogIndex} (the catalog position after the originals); a {@code $model/} key prefix. */
    private record Substitutions(int unitId,String model,Map<String,Integer> frames,String rowSha256){
        String text(String value){return value.startsWith("$model/")?model+value.substring("$model".length()):value.equals("$unit")?Integer.toString(unitId):value.equals("$model")?model:value;}
        JsonElement value(JsonElement value){
            if(value.isJsonArray()){var out=new JsonArray();value.getAsJsonArray().forEach(v->out.add(value(v)));return out;}
            if(value.isJsonObject()){var out=new JsonObject();value.getAsJsonObject().entrySet().forEach(e->out.add(e.getKey(),value(e.getValue())));return out;}
            if(!value.isJsonPrimitive()||!value.getAsJsonPrimitive().isString())return value.deepCopy();
            String text=value.getAsString();
            if(text.startsWith("$frames:")){var f=frames.get(text.substring(8));if(f==null)throw new IllegalArgumentException("frames of an unbuilt clip: "+text);return new JsonPrimitive(f);}
            if(text.equals("$unitNumber"))return new JsonPrimitive(unitId);
            if(text.equals("$rowSha256"))return new JsonPrimitive(rowSha256);
            if(text.equals("$catalogIndex"))return new JsonPrimitive(unitId);
            if(text.startsWith("$")&&!text.startsWith("$model/")&&!text.equals("$unit")&&!text.equals("$model"))throw new IllegalArgumentException("unknown spec placeholder: "+text);
            return new JsonPrimitive(text(text));
        }
    }

    private static JsonObject json(byte[] bytes){return JsonParser.parseString(new String(bytes,StandardCharsets.UTF_8)).getAsJsonObject();}
    private static PackManifest.Entry member(Path folder,ContentId id,String kind,String path,byte[] bytes)throws IOException{
        Files.write(folder.resolve(path),bytes,StandardOpenOption.CREATE_NEW);return new PackManifest.Entry(id,kind,path,FolderPack.sha256(bytes));
    }
    private static TextureDocument hudTexture(FolderPack pack,JsonObject theme){
        String atlas=theme.get("atlas").getAsString();if(!atlas.matches("\\d+"))throw new IllegalArgumentException("numeric HUD atlas id required: "+atlas);
        var texture=pack.textures().get(new ContentId(theme.get("texture").getAsString()));
        if(texture==null)throw new IllegalArgumentException("HUD texture absent: "+theme.get("texture"));return texture;
    }
    static BufferedImage image(TextureDocument t){
        var image=new BufferedImage(t.width(),t.height(),BufferedImage.TYPE_INT_ARGB);byte[] p=t.rgba();
        for(int y=0;y<t.height();y++)for(int x=0;x<t.width();x++){int i=(y*t.width()+x)*4;image.setRGB(x,y,(p[i+3]&255)<<24|(p[i]&255)<<16|(p[i+1]&255)<<8|(p[i+2]&255));}
        return image;
    }
    private static int argb(List<Float> c){int r=Math.round(c.get(0)*255),g=Math.round(c.get(1)*255),b=Math.round(c.get(2)*255),a=Math.round((c.size()>3?c.get(3):1f)*255);return a<<24|r<<16|g<<8|b;}

    /** Rest-pose world-space OBJ of the engine model (for inspection only; never an input). */
    private static void obj(UnitModelBuilder.Built built,Path path)throws IOException{
        var text=new StringBuilder();int base=1;
        for(var bone:built.model().getBones()){
            var mesh=bone.getMesh();if(mesh==null)continue;float[] w=bone.getWorldTM();text.append("o ").append(bone.getName()).append('\n');
            for(var v:mesh.getVertices()){float[] p=UnitModelBuilder.point(w,new float[]{v.x(),v.y(),v.z()});text.append(String.format(Locale.ROOT,"v %.5f %.5f %.5f%nvt %.5f %.5f%n",p[0],p[1],p[2],v.u(),1-v.v()));}
            short[] idx=mesh.getIndices();for(int i=0;i<idx.length;i+=3){int a=base+Short.toUnsignedInt(idx[i]),b=base+Short.toUnsignedInt(idx[i+1]),c=base+Short.toUnsignedInt(idx[i+2]);text.append("f ").append(a).append('/').append(a).append(' ').append(b).append('/').append(b).append(' ').append(c).append('/').append(c).append('\n');}
            base+=mesh.getVertices().length;
        }
        Files.writeString(path,text);
    }
}
