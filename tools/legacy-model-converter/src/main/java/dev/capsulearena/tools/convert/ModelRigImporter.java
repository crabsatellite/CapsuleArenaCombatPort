package dev.capsulearena.tools.convert;

import com.google.gson.*;
import dev.combatcontent.protocol.*;
import dev.capsulearena.format.*;
import dev.capsulearena.animation.obs.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Optional offline conversion; existing decoders qualify typed rig/mesh/presentation inputs. */
public final class ModelRigImporter {
    private record Input(Path path,String hash,ContentId source,ContentId rig,ContentId model) { }
    private record Prepared(ModelRigDocument rig,MeshDataDocument geometry,byte[] binding,PresentationProgramDocument program,byte[] programBinding) { }
    private ModelRigImporter() { }
    public static ModelRigDocument convert(byte[] bytes,String filename,ContentId rig,ContentId model){
        if(bytes.length>64*1024*1024)throw new IllegalArgumentException("model input byte budget");
        return SourceModelRigProjection.document(ZoaModParser.parse(bytes,filename),rig,model);
    }
    public static int run(String[] args,PrintStream out)throws IOException{return run(args,out,false,false);}
    public static int runModels(String[] args,PrintStream out)throws IOException{return run(args,out,true,false);}
    public static int runPrograms(String[] args,PrintStream out)throws IOException{return run(args,out,true,true);}
    private static int run(String[] args,PrintStream out,boolean complete,boolean presentation)throws IOException{
        if(args.length!=2)throw new IllegalArgumentException("--model-rigs <recipe.json> <NEW-output-directory>");
        Path recipe=Path.of(args[0]).toRealPath(),output=Path.of(args[1]).toAbsolutePath().normalize();if(Files.exists(output,LinkOption.NOFOLLOW_LINKS))throw new FileAlreadyExistsException(output.toString());
        var root=JsonParser.parseString(new String(read(recipe,4*1024*1024),java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();fields(root,"schemaVersion","licenseDeclaration","inputs");
        if(root.get("schemaVersion").getAsBigDecimal().intValueExact()!=1)throw new IllegalArgumentException("model rig recipe version");String license=root.get("licenseDeclaration").getAsString();if(license.isBlank()||license.length()>2048)throw new IllegalArgumentException("rights declaration required");
        var rows=root.getAsJsonArray("inputs");if(rows.isEmpty()||rows.size()>4096)throw new IllegalArgumentException("model rig recipe count budget");var inputs=new ArrayList<Input>();var sources=new HashSet<ContentId>();var rigs=new HashMap<ContentId,String>();var models=new HashMap<ContentId,String>();
        for(var item:rows){var row=item.getAsJsonObject();fields(row,"input","sha256","sourceResource","rig","model");var input=new Input(recipe.getParent().resolve(row.get("input").getAsString()).toRealPath(),row.get("sha256").getAsString(),new ContentId(row.get("sourceResource").getAsString()),new ContentId(row.get("rig").getAsString()),new ContentId(row.get("model").getAsString()));
            if(!input.hash.matches("[0-9a-f]{64}")||!sources.add(input.source))throw new IllegalArgumentException("model rig source/hash duplicate");var prepared=qualified(input,complete,presentation);var digest=FolderPack.sha256(prepared.rig.encode());if(complete){var meshHash=FolderPack.sha256(prepared.geometry.encode());var prior=models.putIfAbsent(input.model,meshHash);if(prior!=null&&!prior.equals(meshHash))throw new IllegalArgumentException("shared geometry identity differs");}var previous=rigs.putIfAbsent(input.rig,digest);if(previous!=null&&!previous.equals(digest))throw new IllegalArgumentException("shared model rig identity has differing content");inputs.add(input);}
        Files.createDirectory(output);var mappings=new JsonArray();var report=new JsonObject();report.addProperty("licenseDeclaration",license);report.addProperty("sourceFiles",inputs.size());report.addProperty("originalGeometryMaterialObsStillRequired",!complete);report.addProperty("originalGeometryDecoderStillRequired",!complete);report.addProperty("originalObsAndReferenceBytesStillRequired",!presentation);report.addProperty("originalObsDecoderStillRequired",!presentation);report.addProperty("originalReferenceBytesStillRequired",true);report.addProperty("obsValidation","conversion-time consuming-API equivalence; runtime snapshot integrity/certificate");report.addProperty("fullModelImport",false);
        for(var input:inputs){var prepared=qualified(input,complete,presentation);byte[] bytes=prepared.rig.encode();String hash=FolderPack.sha256(bytes),resource="combatcontent:model-rigs/"+hash+".cmrig.json";Path target=output.resolve("assets/"+resource.replace(':','/'));Files.createDirectories(target.getParent());if(Files.exists(target)){if(!Files.isRegularFile(target,LinkOption.NOFOLLOW_LINKS)||!Arrays.equals(Files.readAllBytes(target),bytes))throw new IOException("shared model rig input differs");}else Files.write(target,bytes,StandardOpenOption.CREATE_NEW);
            var row=new JsonObject();row.addProperty("sourceResource",input.source.value());row.addProperty("sourceSha256",input.hash);row.addProperty("rigResource",resource);row.addProperty("rigSha256",hash);row.addProperty("rig",input.rig.value());row.addProperty("model",input.model.value());if(complete){member(output,row,"geometry","combatcontent:mesh-data/",".ccmd",prepared.geometry.encode());member(output,row,"binding",(ToolContentIdentity.namespace()+":model-layout-bindings/"),".json",prepared.binding);}if(presentation){member(output,row,"program","combatcontent:presentation-programs/",".cprogram.json",prepared.program.encode());member(output,row,"programBinding",(ToolContentIdentity.namespace()+":presentation-bindings/"),".json",prepared.programBinding);row.addProperty("programId",prepared.program.id().value());}mappings.add(row);}
        var index=new JsonObject();index.addProperty("schemaVersion",presentation?3:complete?2:1);index.add("mappings",mappings);var json=new GsonBuilder().setPrettyPrinting().create();Path path=output.resolve(("assets/"+ToolContentIdentity.namespace()+"/model-rig-inputs.json"));Files.createDirectories(path.getParent());Files.writeString(path,json.toJson(index)+"\n",StandardOpenOption.CREATE_NEW);Files.writeString(output.resolve("conversion-report.json"),json.toJson(report)+"\n",StandardOpenOption.CREATE_NEW);
        Files.writeString(output.resolve("pack.mcmeta"),"{\"pack\":{\"pack_format\":34,\"description\":\"Explicit model rig inputs\"}}\n",StandardOpenOption.CREATE_NEW);out.println("MODEL_INPUTS sources="+inputs.size()+" originalGeometryDecoderStillRequired="+!complete);return 0;
    }
    private static Prepared qualified(Input input,boolean complete,boolean presentation)throws IOException{
        byte[] bytes=read(input.path,64*1024*1024);if(!FolderPack.sha256(bytes).equals(input.hash))throw new IOException("qualified model hash differs");var parsed=ZoaModParser.parse(bytes,input.path.getFileName().toString());Prepared result;
        if(complete){var p=SourceModelGeometryProjection.inputs(bytes,parsed,input.rig,input.model);result=new Prepared(p.rig(),p.geometry(),p.binding(),null,null);if(p.binding().length>8*1024*1024)throw new IOException("model binding budget");}else result=new Prepared(SourceModelRigProjection.document(parsed,input.rig,input.model),null,null,null,null);
        if(presentation){var obs=ObsDataStore.parse(bytes,parsed.getKudizOffset());var typed=SourcePresentationProjection.capture(obs,new ContentId("imported:presentation/"+input.hash.substring(0,20)),input.model);result=new Prepared(result.rig,result.geometry,result.binding,typed.program(),typed.binding());}
        if(result.rig.encode().length>4*1024*1024)throw new IOException("model rig document byte budget");return result;
    }
    private static void member(Path output,JsonObject row,String field,String prefix,String suffix,byte[] bytes)throws IOException{
        String hash=FolderPack.sha256(bytes),resource=prefix+hash+suffix;Path path=output.resolve("assets/"+resource.replace(':','/'));Files.createDirectories(path.getParent());if(Files.exists(path)){if(!Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS)||!Arrays.equals(Files.readAllBytes(path),bytes))throw new IOException("shared model input differs");}else Files.write(path,bytes,StandardOpenOption.CREATE_NEW);row.addProperty(field+"Resource",resource);row.addProperty(field+"Sha256",hash);
    }
    private static byte[] read(Path p,int max)throws IOException{if(!Files.isRegularFile(p))throw new IOException("regular source required");try(var in=Files.newInputStream(p)){byte[] bytes=in.readNBytes(max+1);if(bytes.length>max)throw new IOException("model rig input byte budget");return bytes;}}
    private static void fields(JsonObject root,String...names){if(!root.keySet().equals(Set.of(names)))throw new IllegalArgumentException("model rig recipe fields");}
}
