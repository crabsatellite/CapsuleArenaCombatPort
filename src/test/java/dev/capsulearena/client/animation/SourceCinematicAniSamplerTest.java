package dev.capsulearena.client.animation;

import dev.capsulearena.content.ContentIdentity;

import dev.capsulearena.format.ZoaAniFile;
import dev.capsulearena.format.ZoaAniParser;
import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** Current original sampler numeric evidence; no CModel/window/scene/pixel claim. */
class SourceCinematicAniSamplerTest {
    private static final Path ASSETS=Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/animations"));
    private static float value(String bits){return Float.intBitsToFloat((int)Long.parseUnsignedLong(bits,16));}
    private static List<String[]> samples()throws Exception{
        var lines=Files.readAllLines(Path.of("build/native/cinematic-ani-sampler.stdout.csv"));
        assertEquals("integrity,unchangedC24520C23D70=1",lines.get(lines.size()-2));
        assertEquals("complete,calls=3568",lines.getLast());
        return lines.stream().filter(s->s.startsWith("sample,")).map(s->s.split(",")).toList();
    }
    @Test void selectedNineLiteralAniMatricesMatchOriginalKeySampler()throws Exception{
        Map<String,AnimationClip> clips=new HashMap<>();Map<String,SkeletonPose> poses=new HashMap<>();
        int rows=0,mismatches=0;float maximum=0;List<String> first=new ArrayList<>();
        for(var row:samples()){
            if(row[1].equals("control"))continue;assertEquals(33,row.length);
            AnimationClip clip=clips.get(row[1]);if(clip==null){clip=new AnimationClip(ZoaAniParser.parse(Files.readAllBytes(ASSETS.resolve(row[1]+".ani")),row[1]+".ani"));clips.put(row[1],clip);}
            var pose=poses.computeIfAbsent(row[1],name->new SkeletonPose(clips.get(name).getBoneCount()));
            int node=Integer.parseInt(row[2]);float frame=value(row[3]);pose.computeFromClip(clip,frame);var actual=pose.getLocalTM(node);
            float error=0;for(int k=0;k<16;k++)error=Math.max(error,Math.abs(actual[k]-value(row[17+k])));
            maximum=Math.max(maximum,error);if(error>2e-4f){mismatches++;if(first.size()<12)first.add(row[1]+"/"+clip.getBoneNames()[node]+"@"+frame+" error="+error);}
            rows++;
        }
        System.out.println("CINEMATIC_ANI_SAMPLER rows="+rows+" mismatches="+mismatches+" maxMatrix="+maximum+" first="+first);
        assertEquals(3564,rows);assertEquals(9,clips.size());assertEquals(0,mismatches,String.join("; ",first));
    }
    private static AnimationClip control(int id){
        float[] scale={2,3,4},q={0,0,0,1},position={7,8,9};var local=AnimationSampler.composeSQT(scale,q,position);
        List<ZoaAniFile.AniKeyframe> scales=(id&2)==0?List.of():List.of(new ZoaAniFile.AniKeyframe(0,20,scale));
        List<ZoaAniFile.AniKeyframe> rotations=(id&1)==0?List.of():List.of(new ZoaAniFile.AniKeyframe(0,20,q));
        List<ZoaAniFile.AniKeyframe> positions=(id&2)==0?List.of():List.of(new ZoaAniFile.AniKeyframe(0,20,position));
        return new AnimationClip(new ZoaAniFile(3,20,List.of(new ZoaAniFile.AniBone(0,"source-control",local,local,scale,q,position,scales,rotations,positions)),"source-control"));
    }
    @Test void originalRotationGateAndEmptyChannelDefaultsDoNotBorrowRestSqt()throws Exception{
        int controls=0;
        for(var row:samples()){
            if(!row[1].equals("control"))continue;
            int id=Integer.parseInt(row[2]);var clip=control(id);var pose=new SkeletonPose(1);pose.computeFromClip(clip,value(row[3]));
            float[] expected=new float[16];for(int k=0;k<16;k++)expected[k]=value(row[17+k]);
            assertArrayEquals(expected,pose.getLocalTM(0),0,"original sampler control="+id);
            // Empty rotation gate copies only LocalTM; SQT output buffers are not written.
            if((id&1)==0)for(int k=0;k<10;k++)assertEquals(-997,value(row[7+k]),0);
            else{var s=clip.sampleSQT(0,value(row[3]));float[] actual={s.sx,s.sy,s.sz,s.qx,s.qy,s.qz,s.qw,s.tx,s.ty,s.tz};for(int k=0;k<10;k++)assertEquals(value(row[7+k]),actual[k],0,"source empty-key fallback control="+id+" component="+k);}
            controls++;
        }
        assertEquals(4,controls);
    }
    @Test void exactSubframeAndInclusiveEndpointMatchOriginalSamplerWithoutEpsilonSnapping()throws Exception{
        int rows=0;
        for(var line:Files.readAllLines(Path.of("build/native/ani-interval.stdout.csv"))){
            if(!line.startsWith("interval,"))continue;var row=line.split(",");assertEquals(19,row.length);
            int overlap=Integer.parseInt(row[1]);float frame=value(row[2]);float[] one={1,1,1},q={0,0,0,1},zero={0,0,0};
            var identity=AnimationSampler.identityCopy();var bone=new ZoaAniFile.AniBone(0,"literal-interval",identity,identity,one,q,zero,
                    List.of(new ZoaAniFile.AniKeyframe(0,20,one)),List.of(new ZoaAniFile.AniKeyframe(0,20,q)),
                    List.of(new ZoaAniFile.AniKeyframe(0,overlap==1?1:0,zero),new ZoaAniFile.AniKeyframe(1,20,new float[]{16,32,48})));
            var clip=new AnimationClip(new ZoaAniFile(3,20,List.of(bone),"literal-interval"));var pose=new SkeletonPose(1);pose.computeFromClip(clip,frame);
            float[] expected=new float[16];for(int k=0;k<16;k++)expected[k]=value(row[3+k]);
            assertArrayEquals(expected,pose.getLocalTM(0),0,"native inclusive interval overlap="+overlap+" frame="+frame);rows++;
        }
        assertEquals(8,rows);
    }
}
