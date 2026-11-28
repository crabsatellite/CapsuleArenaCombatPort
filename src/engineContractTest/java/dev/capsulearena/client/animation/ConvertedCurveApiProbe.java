package dev.capsulearena.client.animation;

import com.google.gson.*;
import dev.capsulearena.data.SourceAssetIdentity;
import dev.capsulearena.format.ZoaAniParser;
import java.nio.file.*;
import java.io.*;
import java.security.*;
import java.util.*;

/** Full selected source curves through the actual old-data/converted-data owning APIs, no copied math. */
public final class ConvertedCurveApiProbe {
    public static void main(String[] args)throws Exception {
        boolean rigMode=args.length>2&&args[2].equals("rig");
        Path root=Path.of(args[0]),recipe=root.resolve(args.length>3?args[3]:rigMode?"build/framework-p03i/rig-recipe.json":"build/framework-p03h/curve-recipe.json"),pack=root.resolve(args.length>4?args[4]:rigMode?"build/framework-p03i/rig-pack":"build/framework-p03h/curve-pack");
        SourceAniCurveInputs.ByteResources resources=location->{Path path=pack.resolve("assets/"+location.replace(':','/'));return Files.isRegularFile(path)?Optional.of(Files.newInputStream(path)):Optional.empty();};
        var session=new SourceAniCurveInputs.Session();
        var inputs=JsonParser.parseString(Files.readString(recipe)).getAsJsonObject().getAsJsonArray("inputs");
        var before=MessageDigest.getInstance("SHA-256");var after=MessageDigest.getInstance("SHA-256");var evidence=new JsonArray();int samples=0,keyed=0;
        SourceAniCurveInputs.clear();
        try(var a=new DataOutputStream(new DigestOutputStream(OutputStream.nullOutputStream(),before));var b=new DataOutputStream(new DigestOutputStream(OutputStream.nullOutputStream(),after))){
            for(var item:inputs){var row=item.getAsJsonObject();Path path=Path.of(row.get("input").getAsString());byte[] bytes=Files.readAllBytes(path);
                var identity=SourceAssetIdentity.parsedBytes(row.get("sourceResource").getAsString(),bytes,1);
                if(!identity.sha256().equals(row.get("sha256").getAsString()))throw new AssertionError("source drift");
                var parsed=ZoaAniParser.parse(bytes,path.getFileName().toString());long decoderBefore=ZoaAniParser.decoderCallsOnThisThread();
                var selected=rigMode?session.selectRig(resources,identity,bytes,path.getFileName().toString()):session.select(resources,identity,parsed);
                long decoderCalls=ZoaAniParser.decoderCallsOnThisThread()-decoderBefore;
                if(rigMode&&(decoderCalls!=0||selected==null||selected.provenance().originalDecoded()||selected.provenance().metadata()==null))throw new AssertionError("complete typed selector decoded original data");
                if(selected==null)throw new AssertionError("actual external curve input missing");
                var original=new AnimationClip(parsed,identity);var converted=new AnimationClip(selected.data(),identity,selected.provenance());
                if(!original.loadedAssetIdentity().equals(converted.loadedAssetIdentity())||converted.curveInput()==null)throw new AssertionError("source/converted provenance lost");
                keyed+=selected.provenance().keyedNodes();
                if(rigMode)for(int node=0;node<parsed.getBoneCount();node++){
                    if(!original.getBoneNames()[node].equals(converted.getBoneNames()[node])||original.getParentIndex()[node]!=converted.getParentIndex()[node])throw new AssertionError("rig names/order/diagnostic parents differ");
                    a.writeUTF(original.getBoneNames()[node]);b.writeUTF(converted.getBoneNames()[node]);a.writeInt(original.getParentIndex()[node]);b.writeInt(converted.getParentIndex()[node]);
                    check(original.getRestLocalTM(node),converted.getRestLocalTM(node),a,b);check(original.getRestWorldTM(node),converted.getRestWorldTM(node),a,b);check(original.getInvRestWorldTM(node),converted.getInvRestWorldTM(node),a,b);check(original.getCorrection(node),converted.getCorrection(node),a,b);
                }
                for(int node=0;node<parsed.getBoneCount();node++)for(int quarter=0;quarter<=parsed.getNumFrames()*4;quarter++){
                    float at=quarter/4f;check(original.sampleSQT(node,at).toMatrix(),converted.sampleSQT(node,at).toMatrix(),a,b);
                    check(original.getBakedLocalTM(node,quarter/4),converted.getBakedLocalTM(node,quarter/4),a,b);samples++;
                }
                var record=new Gson().toJsonTree(selected.provenance().withDecoderCalls(decoderCalls)).getAsJsonObject();record.addProperty("nodes",parsed.getBoneCount());record.addProperty("lastFrame",parsed.getNumFrames());evidence.add(record);
            }
        }
        SourceAniCurveInputs.clear();String left=HexFormat.of().formatHex(before.digest()),right=HexFormat.of().formatHex(after.digest());if(!left.equals(right))throw new AssertionError("owning API digests differ");
        var result=new JsonObject();result.addProperty("passed",true);result.addProperty("sourceFiles",inputs.size());result.addProperty("keyedNodes",keyed);result.addProperty("quarterFrameSamples",samples);result.addProperty("localPoseMatrices",samples*2);
        result.addProperty("rigMetadataCompared",rigMode);result.addProperty("selectedRawDecoderCalls",rigMode?0:-1);result.addProperty("beforeDataSha256",left);result.addProperty("convertedDataSha256",right);result.add("inputs",evidence);result.addProperty("scope","actual host original-data vs validated external-curve-data APIs; no client/native game/complete rig import claim");
        Path output=root.resolve(args.length>1?args[1]:"build/framework-p03h/converted-api-equality.json").toAbsolutePath().normalize();
        if(!output.startsWith(root.resolve("build").toAbsolutePath().normalize()))throw new IllegalArgumentException("owned probe output required");
        Files.writeString(output,new GsonBuilder().setPrettyPrinting().create().toJson(result)+"\n",StandardOpenOption.CREATE_NEW);
        System.out.println("CONVERTED_CURVE_APIS files="+inputs.size()+" keyedNodes="+keyed+" samples="+samples+" sha256="+left);
    }
    private static void check(float[] original,float[] converted,DataOutputStream a,DataOutputStream b)throws IOException{
        if(original.length!=converted.length)throw new AssertionError("pose width");
        for(int i=0;i<original.length;i++){int x=Float.floatToRawIntBits(original[i]),y=Float.floatToRawIntBits(converted[i]);if(x!=y)throw new AssertionError("pose coefficient "+i+": "+Integer.toHexString(x)+" != "+Integer.toHexString(y));a.writeInt(x);b.writeInt(y);}
    }
}
