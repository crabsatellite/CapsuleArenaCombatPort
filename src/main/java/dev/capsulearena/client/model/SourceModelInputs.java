package dev.capsulearena.client.model;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.*;
import dev.combatcontent.protocol.*;
import dev.capsulearena.client.animation.SourceAniCurveInputs.ByteResources;
import dev.capsulearena.data.SourceAssetIdentity;
import dev.capsulearena.format.*;
import dev.capsulearena.animation.obs.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** One isolated visual model-input session; raw, rig-only and complete profiles never write together. */
public final class SourceModelInputs {
    public record ProgramProvenance(SourceAssetIdentity program,SourceAssetIdentity binding,String programId,String sourceApiSha256,boolean originalObsDecoded,long decoderCallsDuringLoad) { }
    public record Provenance(SourceAssetIdentity original,SourceAssetIdentity rig,String rigId,String modelId,int nodes,
                             boolean originalGeometryDecoded,SourceAssetIdentity geometry,SourceAssetIdentity binding,
                             String sourcePrefixSha256,long decoderCallsDuringLoad,ProgramProvenance program) { }
    public record Selection(ZoaModFile data,Provenance provenance) { }
    public record Decoded(ZoaModFile data,SourceAssetIdentity original,Provenance provenance,long decoderCalls,ObsDataStore obs,long obsDecoderCalls) { }
    private record Mapping(String sourceHash,String resource,String hash,ContentId rig,ContentId model,
                           String geometry,String geometryHash,String binding,String bindingHash,
                           String program,String programHash,String programBinding,String programBindingHash,ContentId programId) { }
    private static final String INDEX=(ContentIdentity.namespace()+":model-rig-inputs.json");
    private static final Session CLIENT=new Session();
    private SourceModelInputs() { }
    public static void clear(){CLIENT.clear();}
    public static Decoded decode(ByteResources resources,String logical,byte[] bytes,String filename,long generation)throws IOException{return CLIENT.decode(resources,logical,bytes,filename,generation);}
    public static final class Session {
        private Map<String,Mapping> mappings;private ByteResources provider;private long generation=-1;
        public void clear(){mappings=null;provider=null;generation=-1;}
        public Decoded decode(ByteResources resources,String logical,byte[] bytes,String filename,long generation)throws IOException{
            long before=ZoaModParser.decoderCallsOnThisThread(),obsBefore=ObsDataStore.decoderCallsOnThisThread();var original=SourceAssetIdentity.loadedBytes(logical,bytes,generation);var m=index(resources,generation).get(logical);Selection selected=null;ZoaModFile data;
            if(m!=null&&m.geometry!=null){
                source(m,original);byte[] rigBytes=qualified(resources,m.resource,m.hash,4*1024*1024),meshBytes=qualified(resources,m.geometry,m.geometryHash,MeshDataDocument.MAX_BYTES),bindingBytes=qualified(resources,m.binding,m.bindingHash,8*1024*1024);
                var rig=ModelRigDocument.decode(rigBytes);if(!rig.id().equals(m.rig)||!rig.model().equals(m.model))throw new IllegalArgumentException("selected complete model rig identity differs");var geometry=MeshDataDocument.decode(meshBytes);var materialized=SourceModelGeometryProjection.materialize(rig,geometry,bindingBytes,filename);SourceModelGeometryProjection.requirePrefix(bytes,materialized.sourcePrefix());
                data=materialized.data();selected=new Selection(data,new Provenance(original,SourceAssetIdentity.loadedBytes(m.resource,rigBytes,generation),rig.id().value(),rig.model().value(),rig.nodes().size(),false,SourceAssetIdentity.loadedBytes(m.geometry,meshBytes,generation),SourceAssetIdentity.loadedBytes(m.binding,bindingBytes,generation),FolderPack.sha256(materialized.sourcePrefix()),0,null));
            }else{data=ZoaModParser.parse(bytes,filename);selected=select(resources,original,data);if(selected!=null)data=selected.data();}
            long calls=ZoaModParser.decoderCallsOnThisThread()-before;if(selected!=null&&!selected.provenance().originalGeometryDecoded()&&calls!=0)throw new IllegalStateException("complete model input called raw geometry decoder");
            ObsDataStore obs;ProgramProvenance program=null;
            if(m!=null&&m.program!=null){
                byte[] programBytes=qualified(resources,m.program,m.programHash,16*1024*1024),bindingBytes=qualified(resources,m.programBinding,m.programBindingHash,8*1024*1024);var doc=PresentationProgramDocument.decode(programBytes);if(!doc.id().equals(m.programId)||!doc.model().equals(m.model))throw new IllegalArgumentException("selected presentation identity differs");obs=SourcePresentationProjection.materialize(doc,bindingBytes);long obsCalls=ObsDataStore.decoderCallsOnThisThread()-obsBefore;if(obsCalls!=0)throw new IllegalStateException("typed presentation called OBS decoder");program=new ProgramProvenance(SourceAssetIdentity.loadedBytes(m.program,programBytes,generation),SourceAssetIdentity.loadedBytes(m.programBinding,bindingBytes,generation),doc.id().value(),SourcePresentationProjection.identity(obs),false,obsCalls);
            }else obs=ObsDataStore.parse(bytes,data.getKudizOffset());
            long obsCalls=ObsDataStore.decoderCallsOnThisThread()-obsBefore;Provenance p=selected==null?null:selected.provenance();if(p!=null)p=new Provenance(p.original(),p.rig(),p.rigId(),p.modelId(),p.nodes(),p.originalGeometryDecoded(),p.geometry(),p.binding(),p.sourcePrefixSha256(),calls,program);return new Decoded(data,original,p,calls,obs,obsCalls);
        }
        /** Older rig-only profile remains an exact binding to independently parsed source geometry. */
        public Selection select(ByteResources resources,SourceAssetIdentity original,ZoaModFile parsed)throws IOException{
            var m=index(resources,original.generation()).get(original.resource());if(m==null)return null;if(m.geometry!=null)throw new IllegalStateException("complete model profile must use decoder selection first");source(m,original);
            byte[] bytes=qualified(resources,m.resource,m.hash,4*1024*1024);var doc=ModelRigDocument.decode(bytes);if(!doc.id().equals(m.rig)||!doc.model().equals(m.model))throw new IllegalArgumentException("model rig selected identity differs");
            return new Selection(SourceModelRigProjection.materialize(parsed,doc),new Provenance(original,SourceAssetIdentity.loadedBytes(m.resource,bytes,original.generation()),doc.id().value(),doc.model().value(),doc.nodes().size(),true,null,null,null,-1,null));
        }
        private Map<String,Mapping> index(ByteResources resources,long nextGeneration)throws IOException{
            if(mappings!=null&&provider==resources&&generation==nextGeneration)return mappings;var candidate=new LinkedHashMap<String,Mapping>();boolean exists;try(var in=resources.openOptional(INDEX).orElse(null)){exists=in!=null;}
            if(exists){var root=JsonParser.parseString(new String(read(resources,INDEX,1024*1024),StandardCharsets.UTF_8)).getAsJsonObject();fields(root,"schemaVersion","mappings");int version=root.get("schemaVersion").getAsBigDecimal().intValueExact();if(version!=1&&version!=2&&version!=3)throw new IllegalArgumentException("model input index version");var rows=root.getAsJsonArray("mappings");if(rows.size()>4096)throw new IllegalArgumentException("model input mapping budget");
                for(var element:rows){var row=element.getAsJsonObject();if(version==1)fields(row,"sourceResource","sourceSha256","rigResource","rigSha256","rig","model");else if(version==2)fields(row,"sourceResource","sourceSha256","rigResource","rigSha256","rig","model","geometryResource","geometrySha256","bindingResource","bindingSha256");else fields(row,"sourceResource","sourceSha256","rigResource","rigSha256","rig","model","geometryResource","geometrySha256","bindingResource","bindingSha256","programResource","programSha256","programBindingResource","programBindingSha256","programId");
                    String key=resource(row,"sourceResource");var m=new Mapping(row.get("sourceSha256").getAsString(),resource(row,"rigResource"),row.get("rigSha256").getAsString(),new ContentId(row.get("rig").getAsString()),new ContentId(row.get("model").getAsString()),version>=2?resource(row,"geometryResource"):null,version>=2?row.get("geometrySha256").getAsString():null,version>=2?resource(row,"bindingResource"):null,version>=2?row.get("bindingSha256").getAsString():null,version==3?resource(row,"programResource"):null,version==3?row.get("programSha256").getAsString():null,version==3?resource(row,"programBindingResource"):null,version==3?row.get("programBindingSha256").getAsString():null,version==3?new ContentId(row.get("programId").getAsString()):null);
                    if(!hash(m.sourceHash)||!hash(m.hash)||version>=2&&(!hash(m.geometryHash)||!hash(m.bindingHash))||version==3&&(!hash(m.programHash)||!hash(m.programBindingHash))||candidate.putIfAbsent(key,m)!=null)throw new IllegalArgumentException("model input hash/duplicate source");}
            }mappings=Map.copyOf(candidate);provider=resources;generation=nextGeneration;return mappings;
        }
    }
    private static void source(Mapping m,SourceAssetIdentity original){if(!m.sourceHash.equals(original.sha256()))throw new IllegalArgumentException("model original reference hash differs");}
    private static String resource(JsonObject row,String key){return new ContentId(row.get(key).getAsString()).value();}
    private static boolean hash(String s){return s!=null&&s.matches("[0-9a-f]{64}");}
    private static void fields(JsonObject value,String...names){if(!value.keySet().equals(Set.of(names)))throw new IllegalArgumentException("model input index fields");}
    private static byte[] qualified(ByteResources resources,String path,String hash,int max)throws IOException{byte[] bytes=read(resources,path,max);if(!FolderPack.sha256(bytes).equals(hash))throw new IllegalArgumentException("model input member hash differs");return bytes;}
    private static byte[] read(ByteResources resources,String path,int max)throws IOException{try(var in=resources.open(path)){byte[] bytes=in.readNBytes(max+1);if(bytes.length>max)throw new IOException("model input byte budget");return bytes;}}
}
