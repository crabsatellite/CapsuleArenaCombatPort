package dev.capsulearena.animation.obs;

import java.io.*;
import java.security.*;
import java.util.*;

/** Stable identity of the existing consuming API schema, characterized before externalization: the SHA-256 of
 * the API stream {@link #write} gives. {@link #bytes} keeps that stream and {@link #restore} rebuilds a store
 * from it, so a saved store is its own identity's pre-image. */
public final class SourceObsApiIdentity {
 private SourceObsApiIdentity(){}
 static void word(DataOutputStream out,float value)throws Exception{out.writeInt(Float.floatToRawIntBits(value));}
 static void event(DataOutputStream out,AnimEventDef e)throws Exception{out.writeInt(e.resourceIndex);out.writeInt(e.rawEventType);for(float v:new float[]{e.paramX,e.paramY,e.paramZ,e.paramW})word(out,v);for(float v:e.extraFloats)word(out,v);out.writeInt(e.reserved);out.writeUTF(e.boneName);}
 public static String fingerprint(ObsDataStore s)throws Exception{
  var md=MessageDigest.getInstance("SHA-256");try(var out=new DataOutputStream(new DigestOutputStream(OutputStream.nullOutputStream(),md))){write(out,s);}return HexFormat.of().formatHex(md.digest());
 }
 public static byte[] bytes(ObsDataStore s)throws Exception{var bytes=new ByteArrayOutputStream();try(var out=new DataOutputStream(bytes)){write(out,s);}return bytes.toByteArray();}
 /** The store {@link #bytes} was given, built through the same {@code fromInputs} constructors as a presentation
  * projection; every input the stream holds is read back and nothing else is. */
 public static ObsDataStore restore(byte[] bytes)throws IOException{
  try{return restore(java.nio.ByteBuffer.wrap(bytes));}catch(java.nio.BufferUnderflowException|IndexOutOfBoundsException e){throw new IOException("saved presentation truncated",e);}
 }
 private static ObsDataStore restore(java.nio.ByteBuffer in)throws IOException{
  int materialCount=in.getInt();var materials=new ArrayList<dev.capsulearena.format.ZoaMaterial>();for(int n=in.getInt(),i=0;i<n;i++){int index=in.getInt();float[][] colors=new float[4][4];for(float[] vs:colors)for(int j=0;j<4;j++)vs[j]=word(in);materials.add(new dev.capsulearena.format.ZoaMaterial(index,colors[0],colors[1],colors[2],colors[3],word(in),utf(in)));}
  var stages=new ArrayList<List<String>>();for(int n=in.getInt(),i=0;i<n;i++){var stage=new ArrayList<String>();for(int m=in.getInt(),j=0;j<m;j++)stage.add(utf(in));stages.add(stage);}
  var aggregate=new ArrayList<String>();for(int n=in.getInt(),i=0;i<n;i++)aggregate.add(utf(in));
  var resources=new ArrayList<ObsResourceTable.Resource>();for(int n=in.getInt(),i=0;i<n;i++)resources.add(resource(in));
  var actions=new LinkedHashMap<String,ObsAnimationData>();var localBindings=new LinkedHashMap<String,List<Integer>>();
  for(int n=in.getInt(),i=0;i<n;i++){
   String key=utf(in),name=utf(in),path=utf(in);int frameCount=in.getInt();var paths=new ArrayList<String>();var indices=new ArrayList<Integer>();
   for(int m=in.getInt(),j=0;j<m;j++){paths.add(utf(in));if(in.get()==0){indices.add(-1);continue;}var r=resource(in);if(r.index()<0||r.index()>=resources.size()||!resources.get(r.index()).equals(r))throw new IOException("saved presentation resource binding");indices.add(r.index());}
   var events=new TreeMap<Integer,List<AnimEventDef>>();
   for(int m=in.getInt(),j=0;j<m;j++){int frame=in.getInt();var list=new ArrayList<AnimEventDef>();for(int k=in.getInt(),e=0;e<k;e++){int slot=in.getInt(),raw=in.getInt();float[] parameters=new float[8];for(int p=0;p<8;p++)parameters[p]=word(in);list.add(AnimEventDef.fromInputs(slot,raw,parameters,in.getInt(),utf(in)));}if(events.put(frame,list)!=null)throw new IOException("saved presentation event frame");}
   if(actions.put(key,new ObsAnimationData(name,path,frameCount,events,paths))!=null)throw new IOException("saved presentation action");localBindings.put(name,indices);
  }
  boolean complete=in.get()!=0;var common=new ArrayList<ObsDataStore.CommonAction>();
  for(int n=in.getInt(),i=0;i<n;i++){int ordinal=in.getInt();String action=utf(in),filename=utf(in);var controls=new ArrayList<ObsDataStore.RawSelfControl>();for(int m=in.getInt(),j=0;j<m;j++)controls.add(new ObsDataStore.RawSelfControl(in.getInt(),in.getInt(),in.getInt(),word(in)));common.add(new ObsDataStore.CommonAction(ordinal,action,filename,controls));}
  var boundaries=new ArrayList<ObsDataStore.CommonEntryBoundary>();for(int n=in.getInt(),i=0;i<n;i++)boundaries.add(new ObsDataStore.CommonEntryBoundary(in.getInt(),utf(in),in.getInt(),in.getInt(),in.get()!=0));
  if(in.hasRemaining())throw new IOException("saved presentation trailing bytes");
  return ObsDataStore.fromInputs(aggregate,actions,materialCount,materials,stages,ObsResourceTable.fromInputs(resources,localBindings),common,complete,boundaries);
 }
 private static float word(java.nio.ByteBuffer in)throws IOException{return Float.intBitsToFloat(in.getInt());}
 /** {@link DataOutputStream#writeUTF} text: ASCII directly, anything else through {@link DataInputStream#readUTF}. */
 private static String utf(java.nio.ByteBuffer in)throws IOException{
  int length=Short.toUnsignedInt(in.getShort()),at=in.position();if(length>in.remaining())throw new IOException("saved presentation text truncated");byte[] a=in.array();
  boolean ascii=true;for(int i=at;i<at+length&&ascii;i++)ascii=a[i]>0;
  String text=ascii?new String(a,at,length,java.nio.charset.StandardCharsets.ISO_8859_1):DataInputStream.readUTF(new DataInputStream(new ByteArrayInputStream(a,at-2,length+2)));
  in.position(at+length);return text;
 }
 private static ObsResourceTable.Resource resource(java.nio.ByteBuffer in)throws IOException{return new ObsResourceTable.Resource(in.getInt(),in.getInt(),utf(in),in.get()!=0);}
 static void write(DataOutputStream out,ObsDataStore s)throws Exception{
   out.writeInt(s.getMaterialCount());out.writeInt(s.getMaterialOverrides().size());for(var m:s.getMaterialOverrides()){out.writeInt(m.index());for(float[] vs:List.of(m.diffuse(),m.ambient(),m.specular(),m.emissive()))for(float v:vs)word(out,v);word(out,m.specularPower());out.writeUTF(m.texturePath());}out.writeInt(s.getMaterialTextureStages().size());for(var stages:s.getMaterialTextureStages()){out.writeInt(stages.size());for(String p:stages)out.writeUTF(p);}
   out.writeInt(s.getResourceTable().size());for(String p:s.getResourceTable())out.writeUTF(p);out.writeInt(s.getSourceResources().resources().size());for(var r:s.getSourceResources().resources()){out.writeInt(r.index());out.writeInt(r.type());out.writeUTF(r.path());out.writeBoolean(r.global());}
   out.writeInt(s.getAnimations().size());for(var a:s.getAnimations().entrySet()){out.writeUTF(a.getKey());var d=a.getValue();out.writeUTF(d.getAnimationName());out.writeUTF(d.getAnimationPath());out.writeInt(d.getFrameCount());out.writeInt(d.getResourceTable().size());for(int i=0;i<d.getResourceTable().size();i++){out.writeUTF(d.getResourceTable().get(i));var r=s.getSourceResource(d,i);out.writeBoolean(r!=null);if(r!=null){out.writeInt(r.index());out.writeInt(r.type());out.writeUTF(r.path());out.writeBoolean(r.global());}}
    out.writeInt(d.getEvents().size());for(var group:d.getEvents().entrySet()){out.writeInt(group.getKey());out.writeInt(group.getValue().size());for(var e:group.getValue())event(out,e);}
   }
   out.writeBoolean(s.hasCompleteCommonActionTable());out.writeInt(s.getCommonActions().size());for(var a:s.getCommonActions()){out.writeInt(a.ordinal());out.writeUTF(a.action());out.writeUTF(a.filename());out.writeInt(a.selfControls().size());for(var c:a.selfControls()){out.writeInt(c.frame());out.writeInt(c.ordinal());out.writeInt(c.type());word(out,c.value());}}
   out.writeInt(s.getCommonEntryBoundaries().size());for(var b:s.getCommonEntryBoundaries()){out.writeInt(b.ordinal());out.writeUTF(b.action());out.writeInt(b.declaredEnd());out.writeInt(b.decodedEnd());out.writeBoolean(b.globalSeek());}
 }
}
