package dev.capsulearena.client.animation;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.JsonParser;
import dev.capsulearena.client.model.BakedArenaModel;
import dev.capsulearena.format.ZoaAniParser;
import dev.capsulearena.format.ZoaModParser;
import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class SourcePartitionedPoseTest {
    private static final Path ROOT=Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()));
    private static AnimationClip clip(String id)throws Exception{return new AnimationClip(ZoaAniParser.parse(Files.readAllBytes(ROOT.resolve("animations/"+id+".ani")),id+".ani"));}
    @Test void eachActualModelNodeTakesItsOwnNamedTrackFromTheNativeSelectedSlot()throws Exception {
        var data=JsonParser.parseString(Files.readString(ROOT.resolve("units/10058.json"))).getAsJsonObject();
        var model=new BakedArenaModel(ZoaModParser.parse(Files.readAllBytes(ROOT.resolve("models/"+data.get("model").getAsString()+".mod")),"V2"));
        var upper=clip("22424");String path=data.getAsJsonObject("runtimeResources").getAsJsonObject("animations").get("run_right").getAsString();
        var lower=clip(path.substring(path.lastIndexOf('/')+1).replace(".ani",""));
        var primary=new SkeletonPose(upper.getBoneCount());primary.computeFromClip(upper,17.5f);
        var secondary=new SkeletonPose(lower.getBoneCount());secondary.computeFromClip(lower,4.25f);
        var mask=SourceModelAnimationPartition.forUnit("10058",model.getAllBones().stream().map(b->new SourceModelAnimationPartition.Node(b.name,b.parentIdx)).toList());
        assertTrue(mask.enabled());var binding=new AnimationBinding(upper,model);
        binding.applyPartitionToModel(primary,lower,secondary,mask,null,null,1,null,1);
        int a=0,b=0,opposedIndices=0;var locals=binding.copyCurrentLocalPose();
        for(int i=0;i<model.getAllBones().size();i++){
            var bone=model.getAllBones().get(i);var selected=mask.primary(i)?upper:lower;var pose=mask.primary(i)?primary:secondary;
            int index=-1;var names=selected.getBoneNames();for(int n=0;n<names.length;n++)if(names[n].equals(bone.name)){index=n;break;}
            assertArrayEquals(index<0?bone.restLocalTM:pose.getLocalTM(index),locals[i],0,"source node="+i+" "+bone.name);
            if(mask.primary(i))a++;else b++;
            if(!mask.primary(i)&&upper.getSourceBoneIndexExact(bone.name)!=index&&index>=0)opposedIndices++;
        }
        assertTrue(a>0&&b>0&&opposedIndices>0,"fixture must exercise different track order, not only identical idle arrays");
    }
    @Test void independentLowerClockKeepsRunningWhilePrimaryIsStoppedAndSwitchesWithoutSeekingPrimary()throws Exception {
        var upper=clip("22424");var lower=clip("26382");var a=new AnimationState();var b=new AnimationState();
        a.play(upper,false,1);b.play(lower,true,1);a.update(3);float before=a.getCurrentFrame();a.setSpeed(0);
        b.update(2);a.update(2);assertEquals(before,a.getCurrentFrame());assertTrue(b.getCurrentFrame()>0);
        b.play(clip("22425"),true,1);b.update(1);assertEquals(before,a.getCurrentFrame());
    }
    @Test void sourceCaseExactSecondaryLookupCannotBorrowAnUppercaseTrack()throws Exception {
        var lower=clip("0769");var names=List.of(lower.getBoneNames());
        for(String name:names)assertTrue(lower.getSourceBoneIndexExact(name)>=0);
        assertEquals(-1,lower.getSourceBoneIndexExact("missing source track"));
    }
}
