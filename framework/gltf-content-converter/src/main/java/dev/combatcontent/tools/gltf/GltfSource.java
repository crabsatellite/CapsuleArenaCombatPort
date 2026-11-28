package dev.combatcontent.tools.gltf;

import com.google.gson.*;
import dev.combatcontent.protocol.*;
import java.io.*;
import java.net.URI;
import java.nio.*;
import java.nio.file.*;
import java.util.*;
import static dev.combatcontent.tools.gltf.Json.*;

/** Selected, immutable local inputs. No network, executable loader, path fallback or source writes. */
final class GltfSource {
    static final int MAX_FILE=64*1024*1024,MAX_INPUT=128*1024*1024;
    final JsonObject root;final Path directory;final Map<String,String> hashes=new TreeMap<>();
    private final Map<Path,byte[]> files=new HashMap<>();private final Map<Integer,byte[]> buffers=new HashMap<>();private final byte[] binary;private long used;
    GltfSource(Path path)throws IOException{
        path=path.toRealPath();directory=path.getParent();byte[] bytes=file(path);byte[] json;
        if(bytes.length>=12&&ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).getInt()==0x46546c67){
            var b=ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);b.getInt();if(b.getInt()!=2||Integer.toUnsignedLong(b.getInt())!=bytes.length)throw bad("GLB header/version/length");
            byte[] parsed=null,bin=null;int chunk=0;while(b.hasRemaining()){if(b.remaining()<8)throw bad("truncated GLB chunk");int size=b.getInt(),type=b.getInt();if(size<0||size%4!=0||size>b.remaining())throw bad("GLB chunk extent/alignment");byte[] data=new byte[size];b.get(data);if(chunk++==0&&type==0x4e4f534a)parsed=data;else if(chunk==2&&type==0x004e4942)bin=data;else throw bad("unsupported GLB chunk/order");}if(parsed==null)throw bad("GLB JSON absent");json=parsed;binary=bin;
        }else{json=bytes;binary=null;}
        root=ContentJson.object(json);var asset=obj(root.get("asset"));if(!str(asset.get("version")).equals("2.0")||asset.has("minVersion")&&!str(asset.get("minVersion")).equals("2.0"))throw bad("glTF2.0 profile required");
        for(var ext:array(root,"extensionsRequired"))if(!str(ext).equals("KHR_materials_unlit"))throw bad("unsupported required glTF extension: "+str(ext));
    }
    byte[] file(Path path)throws IOException{
        path=path.toRealPath();if(!path.startsWith(directory)||!Files.isRegularFile(path)||Files.size(path)>MAX_FILE)throw bad("local source path/budget");var old=files.get(path);if(old!=null)return old;
        byte[] bytes=Files.readAllBytes(path);if((used+=bytes.length)>MAX_INPUT)throw bad("aggregate source byte budget");files.put(path,bytes);hashes.put(directory.relativize(path).toString().replace('\\','/'),FolderPack.sha256(bytes));return bytes;
    }
    byte[] uri(String uri)throws IOException{
        if(uri.startsWith("data:")){int at=uri.indexOf(',');if(at<0||!uri.substring(0,at).endsWith(";base64")||uri.length()>MAX_FILE*2L)throw bad("bounded base64 data URI required");var type=uri.substring(5,at-7);if(!Set.of("application/octet-stream","application/gltf-buffer","image/png").contains(type))throw bad("unsupported data URI MIME");byte[] data;try{data=Base64.getDecoder().decode(uri.substring(at+1));}catch(IllegalArgumentException e){throw bad("invalid source base64");}if(data.length>MAX_FILE)throw bad("source data URI byte budget");return data;}
        URI selected;try{selected=URI.create(uri);}catch(IllegalArgumentException e){throw bad("invalid local URI");}if(selected.isAbsolute()||selected.getAuthority()!=null||selected.getQuery()!=null||selected.getFragment()!=null)throw bad("only local relative URIs supported");String name=selected.getPath();if(name==null||name.isEmpty()||name.indexOf('\\')>=0||name.indexOf(':')>=0||name.startsWith("/")||Arrays.asList(name.split("/")).contains(".."))throw bad("relative URI escape");return file(directory.resolve(name));
    }
    byte[] buffer(int index)throws IOException{
        var found=buffers.get(index);if(found!=null)return found;var declaration=at(array(root,"buffers"),index);noExtensions(declaration);int length=integer(declaration.get("byteLength"));if(length<1||length>MAX_FILE)throw bad("source buffer budget");byte[] bytes=declaration.has("uri")?uri(str(declaration.get("uri"))):index==0?binary:null;if(bytes==null||bytes.length<length||!declaration.has("uri")&&bytes.length>length+3)throw bad("buffer extent/BIN padding");if(declaration.has("uri")&&bytes.length!=length)throw bad("external buffer length differs");found=Arrays.copyOf(bytes,length);buffers.put(index,found);return found;
    }
    byte[] view(int index)throws IOException{var v=at(array(root,"bufferViews"),index);noExtensions(v);var data=buffer(integer(v.get("buffer")));int offset=integer(v,"byteOffset",0),size=integer(v.get("byteLength"));if(offset<0||size<1||(long)offset+size>data.length)throw bad("buffer view extent");return Arrays.copyOfRange(data,offset,offset+size);}
    double[][] accessor(int index,String type,Set<Integer> allowed,boolean integers)throws IOException{
        var a=at(array(root,"accessors"),index);noExtensions(a);if(a.has("sparse"))throw bad("sparse accessor is not yet supported");if(!str(a.get("type")).equals(type))throw bad("accessor type differs: "+type);int component=integer(a.get("componentType"));if(!allowed.contains(component))throw bad("accessor component type unsupported");boolean normalized=bool(a,"normalized",false);if(integers&&normalized||component==5126&&normalized)throw bad("invalid accessor normalization");
        int width=switch(type){case "SCALAR"->1;case "VEC2"->2;case "VEC3"->3;case "VEC4"->4;case "MAT4"->16;default->throw bad("accessor width unsupported");};int bytes=switch(component){case 5120,5121->1;case 5122,5123->2;case 5125,5126->4;default->throw bad("accessor component unsupported");};int count=integer(a.get("count"));if(count<1||count>300_000)throw bad("accessor count budget");
        var v=at(array(root,"bufferViews"),integer(a.get("bufferView")));noExtensions(v);byte[] source=buffer(integer(v.get("buffer")));int base=integer(v,"byteOffset",0),length=integer(v.get("byteLength")),offset=integer(a,"byteOffset",0),stride=integer(v,"byteStride",bytes*width);
        if(base<0||length<1||offset<0||stride<bytes*width||stride>252||stride%bytes!=0||(base+offset)%bytes!=0||offset%bytes!=0||(long)base+length>source.length||(long)offset+(long)(count-1)*stride+bytes*width>length)throw bad("accessor range/alignment/stride");
        var b=ByteBuffer.wrap(source).order(ByteOrder.LITTLE_ENDIAN);var result=new double[count][width];for(int i=0;i<count;i++)for(int j=0;j<width;j++){int pos=base+offset+i*stride+j*bytes;double n=switch(component){case 5120->b.get(pos);case 5121->Byte.toUnsignedInt(b.get(pos));case 5122->b.getShort(pos);case 5123->Short.toUnsignedInt(b.getShort(pos));case 5125->Integer.toUnsignedLong(b.getInt(pos));default->b.getFloat(pos);};if(normalized)n=switch(component){case 5120->Math.max(n/127,-1);case 5121->n/255;case 5122->Math.max(n/32767,-1);case 5123->n/65535;default->throw bad("unsupported normalized scalar");};if(!Double.isFinite(n))throw bad("nonfinite accessor value");result[i][j]=n;}return result;
    }
    void verifyUnchanged()throws IOException{for(var e:files.entrySet())if(!Arrays.equals(e.getValue(),Files.readAllBytes(e.getKey())))throw bad("selected source changed during conversion: "+e.getKey().getFileName());}
}
