package dev.capsulearena.tools.convert;

import dev.capsulearena.format.SourceAniLayout;
import dev.capsulearena.format.ZoaAniFile;
import dev.combatcontent.protocol.*;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** The engine form of a new unit's clip: the generic clip sampled at the engine's 30 frames per second over
 * every node of the engine model, in the original clip layout, so the clip exporter's exact round trip applies.
 * One key per frame on animated nodes (the engine interpolates between frames); one held key elsewhere. */
final class UnitClipBuilder {
    static final int FRAMES_PER_SECOND=30;
    private UnitClipBuilder(){}

    /** Samples {@code clip} from {@code from} to {@code to} seconds. */
    static byte[] build(AnimationDocument clip,ModelDocument model,UnitModelBuilder.Built built,float scale,String filename,double from,double to){
        if(!clip.tracks().isEmpty()||!clip.intervalTracks().isEmpty())throw new IllegalArgumentException("unit clips take component tracks: "+clip.id());
        if(from<0||to>clip.sampleDuration()+1e-6||to<=from)throw new IllegalArgumentException("clip range outside "+clip.id());
        int last=(int)Math.round((to-from)*FRAMES_PER_SECOND);
        if(last<1||last>255)throw new IllegalArgumentException("engine clip length is 2..256 frames: "+clip.id()+" "+(last+1));
        var tracks=new HashMap<String,ComponentPoseTrack>();for(var t:clip.components())tracks.put(t.node(),t);
        var nodes=built.nodes();var bones=new ArrayList<ZoaAniFile.AniBone>(nodes.size());var names=new byte[256*nodes.size()];
        for(int i=0;i<nodes.size();i++){
            String name=nodes.get(i).id();byte[] cell=name.getBytes(StandardCharsets.UTF_16LE);System.arraycopy(cell,0,names,i*256,cell.length);
            float[] local=UnitModelBuilder.convert(UnitModelBuilder.floats(nodes.get(i).localMatrix()),scale);float[] rest=UnitModelBuilder.decompose(local);
            float[] restScale={rest[0],rest[1],rest[2]},restQuat={rest[3],rest[4],rest[5],rest[6]},restPos={rest[7],rest[8],rest[9]};
            var track=tracks.get(name);var s=new ArrayList<ZoaAniFile.AniKeyframe>();var r=new ArrayList<ZoaAniFile.AniKeyframe>();var p=new ArrayList<ZoaAniFile.AniKeyframe>();
            if(track==null){s.add(new ZoaAniFile.AniKeyframe(0,last,restScale));r.add(new ZoaAniFile.AniKeyframe(0,last,restQuat));p.add(new ZoaAniFile.AniKeyframe(0,last,restPos));}
            else for(int f=0;f<=last;f++){
                double time=Math.min(to,from+(double)f/FRAMES_PER_SECOND);var sqt=track.sampleSqt(time);
                // Mirror X: scale unchanged, quaternion (x,-y,-z,w), translation (-x,y,z) times the unit scale.
                s.add(new ZoaAniFile.AniKeyframe(f,f,new float[]{sqt.get(0),sqt.get(1),sqt.get(2)}));
                r.add(new ZoaAniFile.AniKeyframe(f,f,new float[]{sqt.get(3),-sqt.get(4),-sqt.get(5),sqt.get(6)}));
                p.add(new ZoaAniFile.AniKeyframe(f,f,new float[]{-sqt.get(7)*scale,sqt.get(8)*scale,sqt.get(9)*scale}));
            }
            bones.add(new ZoaAniFile.AniBone(i,name,local,built.restWorld().get(name),restScale,restQuat,restPos,s,r,p));
        }
        // Original clip header: ZOA\0, version 3, last frame index, zero bytes, name-table length (2,998 of 3,000 originals).
        var header=ByteBuffer.allocate(13).order(ByteOrder.LITTLE_ENDIAN);header.put((byte)'Z').put((byte)'O').put((byte)'A').put((byte)0).put((byte)3).put((byte)last).put((byte)0).put((byte)0).putInt(names.length).put((byte)0);
        return SourceAniLayout.encode(new ZoaAniFile(3,last,List.copyOf(bones),filename),header.array(),names);
    }
}
