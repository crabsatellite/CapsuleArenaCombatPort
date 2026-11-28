package dev.capsulearena.tools.convert;

import com.google.gson.*;
import dev.combatcontent.protocol.*;
import dev.capsulearena.format.*;
import java.io.*;
import java.nio.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Optional offline source decoder. Exports selected curves, not an inferred rig/hierarchy or clock. */
public final class AniCurveImporter {
    public static final int MAX_SOURCE_BYTES = 32 * 1024 * 1024;
    private static final Gson JSON = new GsonBuilder().setPrettyPrinting().create();
    public record Converted(AnimationDocument document, ZoaAniFile source, int retainedRotationlessKeys) { }
    private record Input(Path file,String hash,ContentId resource,ContentId clip,ContentId rig,int rate) { }
    private record RigInput(AnimationRigDocument metadata,byte[] proof) { }
    private AniCurveImporter() { }

    public static Converted convert(byte[] bytes,String filename,ContentId clip,ContentId rig,int rate) {
        validateExtent(bytes);
        var source=ZoaAniParser.parse(bytes,filename);var tracks=new ArrayList<IntervalPoseTrack>();int retained=0;
        for(var bone:source.getBones()) {
            String node="node_"+bone.getIndex();
            if(bone.getRotKeys().isEmpty()) {
                tracks.add(IntervalPoseTrack.affine(node,floats(bone.getRestLocalTM())));
                retained+=bone.getScaleKeys().size()+bone.getPosKeys().size();
            } else tracks.add(IntervalPoseTrack.rawSqt(node,spans(bone.getScaleKeys()),spans(bone.getRotKeys()),spans(bone.getPosKeys())));
        }
        var document=new AnimationDocument(clip,rig,rate,source.getNumFrames(),List.of(),List.of(),tracks);
        if(document.encode().length>16*1024*1024)throw new IllegalArgumentException("animation document byte budget");
        return new Converted(document,source,retained);
    }
    private static List<Float> floats(float[] values){var out=new ArrayList<Float>(values.length);for(float value:values)out.add(value);return out;}
    private static List<IntervalPoseTrack.Span> spans(List<ZoaAniFile.AniKeyframe> keys){return keys.stream().map(k->new IntervalPoseTrack.Span(k.startFrame(),k.endFrame(),floats(k.values()))).toList();}

    /** The existing parser owns decoding. This bounded extent check rejects ignored tails/truncation. */
    private static void validateExtent(byte[] bytes) {
        if(bytes.length<13||bytes.length>MAX_SOURCE_BYTES||bytes[0]!='Z'||bytes[1]!='O'||bytes[2]!='A'||bytes[3]!=0||bytes[4]!=3||Byte.toUnsignedInt(bytes[5])==0)
            throw new IllegalArgumentException("supported ANI v3/nonzero terminal frame required");
        var b=ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);int names=b.getInt(8);
        if(names<=0||names%256!=0||names/256>4096)throw new IllegalArgumentException("bounded ANI node table required");
        long offset=13L+names,totalKeys=0;
        for(int i=0;i<names/256;i++) {
            if(offset+180>bytes.length)throw new IllegalArgumentException("truncated ANI node");
            int s=b.getInt((int)offset+168),r=b.getInt((int)offset+172),p=b.getInt((int)offset+176);
            if(s<0||r<0||p<0||s>2000||r>2000||p>2000)throw new IllegalArgumentException("ANI curve count budget");
            totalKeys+=(long)s+r+p;
            if(totalKeys>100_000)throw new IllegalArgumentException("total ANI curve budget before allocation");
            offset+=180L+16L*s+20L*r+16L*p;
            if(offset>bytes.length)throw new IllegalArgumentException("truncated ANI curves");
        }
        if(offset!=bytes.length)throw new IllegalArgumentException("unconverted ANI tail; no silent truncation");
    }
    public static int run(String[] args,PrintStream out)throws IOException {return run(args,out,false);}
    public static int runRigs(String[] args,PrintStream out)throws IOException {return run(args,out,true);}
    private static int run(String[] args,PrintStream out,boolean rigs)throws IOException {
        if(args.length!=2)throw new IllegalArgumentException("--animation-curves <recipe.json> <NEW-output-directory>");
        Path recipe=Path.of(args[0]).toRealPath(),output=Path.of(args[1]).toAbsolutePath().normalize();
        if(Files.exists(output,LinkOption.NOFOLLOW_LINKS))throw new FileAlreadyExistsException(output.toString());
        byte[] recipeBytes=read(recipe,4*1024*1024);var root=JsonParser.parseString(new String(recipeBytes,StandardCharsets.UTF_8)).getAsJsonObject();
        fields(root,"schemaVersion","licenseDeclaration","inputs");if(root.get("schemaVersion").getAsBigDecimal().intValueExact()!=1)throw new IllegalArgumentException("animation recipe version");
        String license=root.get("licenseDeclaration").getAsString();if(license.isBlank()||license.length()>2048)throw new IllegalArgumentException("rights declaration required");
        var rows=root.getAsJsonArray("inputs");if(rows.isEmpty()||rows.size()>256)throw new IllegalArgumentException("animation recipe count budget");
        var inputs=new ArrayList<Input>();var sources=new HashSet<ContentId>();var clips=new HashSet<ContentId>();
        for(var item:rows) {
            var row=item.getAsJsonObject();fields(row,"input","sha256","sourceResource","clip","rig","ticksPerSecond");
            var input=new Input(recipe.getParent().resolve(row.get("input").getAsString()).toRealPath(),row.get("sha256").getAsString(),
                    new ContentId(row.get("sourceResource").getAsString()),new ContentId(row.get("clip").getAsString()),new ContentId(row.get("rig").getAsString()),row.get("ticksPerSecond").getAsBigDecimal().intValueExact());
            if(input.rate!=30)throw new IllegalArgumentException("private curve binding requires the existing 30Hz frame domain");
            if(!input.hash.matches("[0-9a-f]{64}")||!sources.add(input.resource)||!clips.add(input.clip))throw new IllegalArgumentException("duplicate identity or invalid source hash");
            var prepared=qualified(input);if(rigs)rig(input,prepared);inputs.add(input);
        }
        Files.createDirectory(output);var mappings=new JsonArray();var reports=new JsonArray();
        for(var input:inputs) {
            var converted=qualified(input);byte[] encoded=converted.document.encode();String hash=FolderPack.sha256(encoded),path="animations/curves/"+hash+".canim.json";
            Path target=output.resolve("assets/combatcontent/"+path);Files.createDirectories(target.getParent());Files.write(target,encoded,StandardOpenOption.CREATE_NEW);
            var mapping=new JsonObject();mapping.addProperty("sourceResource",input.resource.value());mapping.addProperty("sourceSha256",input.hash);
            mapping.addProperty("clipResource","combatcontent:"+path);mapping.addProperty("clipSha256",hash);mapping.addProperty("clip",input.clip.value());mapping.addProperty("rig",input.rig.value());mappings.add(mapping);
            if(rigs){var full=rig(input,converted);byte[] metadata=full.metadata.encode();String metadataHash=FolderPack.sha256(metadata),metadataPath="animation-rigs/"+metadataHash+".crig.json";
                write(output.resolve("assets/combatcontent/"+metadataPath),metadata);String proofHash=FolderPack.sha256(full.proof),proofPath="animation-layout-proofs/"+proofHash+".json";write(output.resolve(("assets/"+ToolContentIdentity.namespace()+"/")+proofPath),full.proof);
                mapping.addProperty("metadataResource","combatcontent:"+metadataPath);mapping.addProperty("metadataSha256",metadataHash);mapping.addProperty("proofResource",(ToolContentIdentity.namespace()+":")+proofPath);mapping.addProperty("proofSha256",proofHash);}
            var report=mapping.deepCopy();report.addProperty("input",input.file.toString());report.addProperty("lastFrame",converted.source.getNumFrames());report.addProperty("nodes",converted.source.getBoneCount());
            report.addProperty("keyedNodes",converted.source.getBones().stream().filter(b->!b.getRotKeys().isEmpty()).count());report.addProperty("retainedRotationlessKeys",converted.retainedRotationlessKeys);
            report.addProperty("originalMetadataStillRequired",!rigs);report.addProperty("originalReferenceBytesStillRequired",true);report.addProperty("selectedLoaderRequiresOriginalDecoder",!rigs);report.addProperty("fullAniImport",false);var names=new JsonArray();
            for(var bone:converted.source.getBones()){var name=new JsonObject();name.addProperty("node","node_"+bone.getIndex());name.addProperty("sourceName",bone.getName());names.add(name);}report.add("privateSourceNodes",names);reports.add(report);
        }
        var manifest=new JsonObject();manifest.addProperty("schemaVersion",rigs?2:1);manifest.add("mappings",mappings);
        Path bindings=output.resolve(("assets/"+ToolContentIdentity.namespace()+"/animation-curve-inputs.json"));Files.createDirectories(bindings.getParent());Files.writeString(bindings,JSON.toJson(manifest)+"\n",StandardOpenOption.CREATE_NEW);
        var report=new JsonObject();report.addProperty("schemaVersion",1);report.addProperty("licenseDeclaration",license);report.addProperty("recipeSha256",FolderPack.sha256(recipeBytes));report.add("inputs",reports);
        report.addProperty("scope",rigs?"all ANI data materialized from neutral rig/curves and private alias/layout proof; source reference bytes remain for equality/hash validation; other consumers/models/hierarchy not migrated":"rotation-keyed SQT curves externalized; original ANI names/rest/affines/rotationless transition channels and host model hierarchy remain required");
        Files.writeString(output.resolve("conversion-report.json"),JSON.toJson(report)+"\n",StandardOpenOption.CREATE_NEW);
        var metadata=new JsonObject();var pack=new JsonObject();pack.addProperty("pack_format",34);pack.addProperty("description","External interval curve inputs");metadata.add("pack",pack);
        Files.writeString(output.resolve("pack.mcmeta"),JSON.toJson(metadata)+"\n",StandardOpenOption.CREATE_NEW);
        out.println("External interval curve inputs="+inputs.size()+"; originalMetadataStillRequired="+!rigs+"; referenceBytesStillRequired=true; fullAniImport=false");return 0;
    }
    private static RigInput rig(Input input,Converted converted)throws IOException{
        byte[] original=read(input.file,MAX_SOURCE_BYTES);if(!FolderPack.sha256(original).equals(input.hash))throw new IOException("qualified source proof input changed");
        var metadata=SourceAniRigProjection.metadata(converted.source,converted.document);byte[] proof=SourceAniRigProjection.proof(original);
        var projected=SourceAniRigProjection.materialize(metadata,converted.document,proof,input.file.getFileName().toString());
        if(!Arrays.equals(original,projected.sourceProjection()))throw new IllegalArgumentException("complete source metadata projection differs");
        if(metadata.encode().length>16*1024*1024)throw new IllegalArgumentException("rig document byte budget");return new RigInput(metadata,proof);
    }
    private static void write(Path path,byte[] bytes)throws IOException{Files.createDirectories(path.getParent());if(Files.exists(path)){if(!Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS)||!Arrays.equals(Files.readAllBytes(path),bytes))throw new IOException("content-addressed shared animation input differs");return;}Files.write(path,bytes,StandardOpenOption.CREATE_NEW);}
    private static Converted qualified(Input input)throws IOException{byte[] bytes=read(input.file,MAX_SOURCE_BYTES);if(!FolderPack.sha256(bytes).equals(input.hash))throw new IOException("qualified ANI hash differs");return convert(bytes,input.file.getFileName().toString(),input.clip,input.rig,input.rate);}
    private static byte[] read(Path path,int max)throws IOException{if(!Files.isRegularFile(path))throw new IOException("regular input required");try(var stream=Files.newInputStream(path)){byte[] bytes=stream.readNBytes(max+1);if(bytes.length>max)throw new IOException("input byte budget");return bytes;}}
    private static void fields(JsonObject row,String...expected){if(!row.keySet().equals(Set.of(expected)))throw new IllegalArgumentException("animation recipe fields");}
}
