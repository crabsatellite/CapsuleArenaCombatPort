package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.*;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.fml.ModList;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;

/** Private acceptance observer only. Production readers/namespace identities are unchanged. */
public final class ExternalPrivateContentProbe {
    private static final List<String> PATHS=List.of(
        ("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/models/0228.mod"),("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/animations/11863.ani"),
        ("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/runtime/transform_action_timing.json"),("assets/"+ContentIdentity.namespace()+"/sounds/"+ContentIdentity.root()+"/ambience/0942.ogg"),
        ("assets/"+ContentIdentity.namespace()+"/shaders/core/"+ContentIdentity.root()+"_model_material.fsh"),("assets/"+ContentIdentity.namespace()+"/lang/en_us.json"));
    /** The mod's own data moved out of the private content input (step 2d) and into the code mod. */
    private static final List<String> CODE_PATHS=List.of(
        "data/capsulearena/recipe/mech_assembly_kit.json","data/capsulearena/structure/empty.nbt");
    private ExternalPrivateContentProbe(){}
    public static JsonObject classloader(){
        if(dev.capsulearena.content.OriginalContentRoot.get()!=null)return folder();
        if(dev.capsulearena.content.ContentPacks.configured())return packs();
        try{
            var mod=Objects.requireNonNull(ModList.get().getModFileById(ContentIdentity.contentMod()),"required private content mod absent");
            boolean packaged=Boolean.getBoolean("capsulearena.tests.requireExternalContent");var actual=mod.getFile().getFilePath().toRealPath();
            if(packaged&&!Files.isSameFile(actual,Path.of(System.getProperty("capsulearena.tests.contentJar")).toRealPath()))throw new IllegalStateException("content is not the selected raw artifact");
            var root=new JsonObject();root.addProperty("packaged",packaged);root.addProperty("contentPath",actual.toString());root.addProperty("contentClassesPresent",false);var rows=new JsonArray();
            for(String name:PATHS){
                var urls=Collections.list(ExternalPrivateContentProbe.class.getClassLoader().getResources(name));
                if(urls.size()!=1)throw new IllegalStateException("missing/shadowed content resource "+name+" "+urls);
                String url=urls.getFirst().toString();
                if(packaged&&!url.contains("private-content-1.0.0-SNAPSHOT.jar"))throw new IllegalStateException("resource fell back outside content artifact "+url);
                byte[] bytes;try(var stream=urls.getFirst().openStream()){bytes=stream.readAllBytes();}
                var row=new JsonObject();row.addProperty("path",name);row.addProperty("url",url);row.addProperty("bytes",bytes.length);row.addProperty("sha256",sha(bytes));rows.add(row);
            }
            var codeRows=new JsonArray();
            for(String name:CODE_PATHS){
                var urls=Collections.list(ExternalPrivateContentProbe.class.getClassLoader().getResources(name));
                if(urls.size()!=1)throw new IllegalStateException("missing/shadowed code resource "+name+" "+urls);
                String url=urls.getFirst().toString();
                if(packaged&&url.contains("private-content-1.0.0-SNAPSHOT.jar"))throw new IllegalStateException("mod-owned data came from the content artifact "+url);
                byte[] bytes;try(var stream=urls.getFirst().openStream()){bytes=stream.readAllBytes();}
                var row=new JsonObject();row.addProperty("path",name);row.addProperty("url",url);row.addProperty("bytes",bytes.length);row.addProperty("sha256",sha(bytes));codeRows.add(row);
            }
            root.add("resources",rows);root.add("codeResources",codeRows);return root;
        }catch(Exception error){throw new IllegalStateException("private content input boundary verification failed",error);}
    }
    /** Pack mode: the private content mod is absent and every input comes from the content packs. */
    private static JsonObject packs(){
        try{
            if(ModList.get().getModFileById(ContentIdentity.contentMod())!=null)throw new IllegalStateException("content mod loaded beside the content packs");
            var root=new JsonObject();root.addProperty("packaged",false);root.addProperty("contentPacks",dev.capsulearena.content.ContentPacks.configuration());var rows=new JsonArray();
            for(String name:PATHS){
                if(!Collections.list(ExternalPrivateContentProbe.class.getClassLoader().getResources(name)).isEmpty())throw new IllegalStateException("class path also provides "+name);
                var row=new JsonObject();row.addProperty("path",name);
                if(name.endsWith(".mod")){
                    // Models come materialised; the row records the original's digest.
                    String below=name.substring(("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/").length());
                    var packed=dev.capsulearena.content.ModelInputs.fromPacks(below,below.substring(below.lastIndexOf('/')+1));
                    if(packed==null)throw new IllegalStateException("content packs provide no models");
                    row.addProperty("sha256",packed.sourceSha256());row.addProperty("materialized",true);rows.add(row);continue;
                }
                byte[] bytes;try(var stream=dev.capsulearena.content.PrivateContentStreams.open(name)){if(stream==null)throw new IllegalStateException("missing content pack resource "+name);bytes=stream.readAllBytes();}
                row.addProperty("bytes",bytes.length);row.addProperty("sha256",sha(bytes));rows.add(row);
            }
            root.add("resources",rows);return root;
        }catch(Exception error){throw new IllegalStateException("content pack input verification failed",error);}
    }
    /** Folder mode (step 3b): the private content mod is absent and every input comes from the folder. */
    private static JsonObject folder(){
        try{
            if(ModList.get().getModFileById(ContentIdentity.contentMod())!=null)throw new IllegalStateException("content mod loaded beside the original content folder");
            var root=new JsonObject();root.addProperty("packaged",false);root.addProperty("contentPath",dev.capsulearena.content.OriginalContentRoot.get().toString());var rows=new JsonArray();
            for(String name:PATHS){
                if(!Collections.list(ExternalPrivateContentProbe.class.getClassLoader().getResources(name)).isEmpty())throw new IllegalStateException("class path also provides "+name);
                byte[] bytes;try(var stream=dev.capsulearena.content.PrivateContentStreams.open(name)){if(stream==null)throw new IllegalStateException("missing folder content resource "+name);bytes=stream.readAllBytes();}
                var row=new JsonObject();row.addProperty("path",name);row.addProperty("bytes",bytes.length);row.addProperty("sha256",sha(bytes));rows.add(row);
            }
            root.add("resources",rows);return root;
        }catch(Exception error){throw new IllegalStateException("original content folder verification failed",error);}
    }
    public static void client(){
        if(!Boolean.getBoolean("capsulearena.tests.requireExternalContent"))return;
        try{
            var root=classloader();var resources=root.getAsJsonArray("resources");
            var code=ModList.get().getModFileById(dev.capsulearena.CapsuleArena.MODID).getFile().getFilePath().toRealPath();
            var selected=Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP)).resolve("build/libs/capsulearena-0.1.0.jar").toRealPath();
            if(!Files.isSameFile(code,selected))throw new IllegalStateException("private client code is not the selected raw JAR");
            root.addProperty("codeJarSha256",sha(Files.readAllBytes(code)));var classes=new JsonArray();
            for(Class<?> type:List.of(dev.capsulearena.combat.SourceReactionTimeline.class,
                    dev.combatcontent.kernel.ReactionTimeline.class,dev.combatcontent.protocol.ReactionDocument.class,
                    dev.combatcontent.bridge.ReactionDocuments.class))classes.add(classProof(code,type));
            root.add("loadedReactionClasses",classes);
            for(var value:resources){var row=value.getAsJsonObject();String name=row.get("path").getAsString();if(!name.startsWith("assets/"))continue;
                var parts=name.split("/",3);var resource=Minecraft.getInstance().getResourceManager().getResource(ResourceLocation.fromNamespaceAndPath(parts[1],parts[2])).orElseThrow();
                byte[] bytes;try(var stream=resource.open()){bytes=stream.readAllBytes();}
                if(!sha(bytes).equals(row.get("sha256").getAsString()))throw new IllegalStateException("resource-manager/classloader bytes differ "+name);
                row.addProperty("resourcePack",resource.sourcePackId());
            }
            root.addProperty("sessionId",System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));root.addProperty("passed",true);
            var path=Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP)).resolve((ContentIdentity.researchPrefix()+"status/external-content-client.json"));Files.createDirectories(path.getParent());Files.writeString(path,new GsonBuilder().setPrettyPrinting().create().toJson(root)+"\n");
        }catch(Exception error){throw new IllegalStateException("actual client private content verification failed",error);}
    }
    private static JsonObject classProof(Path code,Class<?> type)throws Exception{
        String name=type.getName().replace('.','/')+".class";byte[] expected=null;String member="";
        try(var zip=new java.util.zip.ZipFile(code.toFile())){
            var direct=zip.getEntry(name);if(direct!=null){expected=zip.getInputStream(direct).readAllBytes();member=name;}
            var entries=zip.entries();while(entries.hasMoreElements()){
                var entry=entries.nextElement();if(!entry.getName().startsWith("META-INF/jarjar/")||!entry.getName().endsWith(".jar"))continue;
                try(var nested=new java.util.zip.ZipInputStream(zip.getInputStream(entry))){
                    java.util.zip.ZipEntry child;while((child=nested.getNextEntry())!=null)if(child.getName().equals(name)){
                        if(expected!=null)throw new IllegalStateException("duplicate packaged class "+name);expected=nested.readAllBytes();member=entry.getName()+"!/"+name;
                    }
                }
            }
        }
        if(expected==null)throw new IllegalStateException("packaged reaction class absent "+name);
        byte[] actual;try(var stream=Objects.requireNonNull(type.getResourceAsStream("/"+name))){actual=stream.readAllBytes();}
        String origin=type.getProtectionDomain().getCodeSource().getLocation().toString();
        if(!Arrays.equals(expected,actual)||!origin.contains(".jar")||origin.contains("build/classes")||origin.contains("build/resources"))throw new IllegalStateException("reaction class source fallback "+name+" "+origin);
        var row=new JsonObject();row.addProperty("class",type.getName());row.addProperty("origin",origin);row.addProperty("packagedMember",member);row.addProperty("sha256",sha(actual));return row;
    }
    private static String sha(byte[] bytes)throws Exception{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));}
}
