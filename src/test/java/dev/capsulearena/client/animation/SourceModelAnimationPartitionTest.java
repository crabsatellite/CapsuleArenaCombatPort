package dev.capsulearena.client.animation;

import dev.capsulearena.content.ContentIdentity;

import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class SourceModelAnimationPartitionTest {
    @Test void rawRecordFlagAndProvenanceAreRetainedForEveryPackagedForm()throws Exception {
        var path=Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/runtime/animation_partitions.json"));
        var profiles=com.google.gson.JsonParser.parseString(Files.readString(path)).getAsJsonObject().getAsJsonObject("profiles");
        int current=0,historical=0,one=0,zero=0;
        for(var entry:profiles.entrySet()){
            var expected=entry.getValue().getAsJsonObject();var actual=SourceModelAnimationPartition.definitionForUnit(entry.getKey());
            assertEquals(entry.getKey(),actual.unit());assertEquals(expected.get("sourceFlag").getAsInt(),actual.sourceFlag());
            assertEquals(expected.get("sourceNames").getAsString(),actual.sourceNames());
            assertEquals(expected.get("sourceTable").getAsString(),actual.sourceTable());
            assertEquals(expected.get("recordSha256").getAsString(),actual.recordSha256());
            assertEquals(actual.sourceFlag()==1,actual.rawPartitionFlagIsOne());
            if(actual.sourceTable().equals("0237"))current++;else historical++;
            if(actual.sourceFlag()==1)one++;else if(actual.sourceFlag()==0)zero++;else fail("unobserved corpus flag");
        }
        assertEquals(1111,profiles.size());assertEquals(1072,current);assertEquals(39,historical);
        assertEquals(988,one);assertEquals(123,zero);
        assertThrows(IllegalArgumentException.class,()->SourceModelAnimationPartition.definitionForUnit("missing"));
    }
    @Test void missingRootsDoNotTurnTheRawUnitRecordFlagOff(){
        var definition=SourceModelAnimationPartition.definitionForUnit("10001");
        assertTrue(definition.rawPartitionFlagIsOne());
        assertFalse(SourceModelAnimationPartition.forUnit("10001",List.of(new SourceModelAnimationPartition.Node("unrelated",-1))).enabled());
        assertEquals(1,definition.sourceFlag());
        var supplied=new SourceModelAnimationPartition.Definition("1",1,"malformed","0237","0".repeat(64),false,List.of(),"");
        assertTrue(supplied.rawPartitionFlagIsOne(),"malformed FC2 does not change FC1");
        assertThrows(UnsupportedOperationException.class,()->definition.roots().add("invented"));
    }
    @Test void fullOriginalInitializerCollectorGraphGridMatchesLiteralNodeFlags()throws Exception {
        int count=0;for(String line:Files.readAllLines(Path.of(("build/native/"+ContentIdentity.researchPrefix()+"animation-partition.stdout.csv")))){
            if(!line.startsWith("partition,"))continue;var r=line.split(",");int graph=Integer.parseInt(r[1]),missing=Integer.parseInt(r[2]);
            int[] parents={-1,0,0,1,3,2,5,-1};if(graph==1){parents[4]=1;parents[3]=7;parents[7]=1;}if(graph==2){parents[1]=-1;parents[2]=1;parents[3]=1;parents[4]=3;parents[5]=3;parents[6]=5;}
            String[] names={"Bipcore","Bip03A","Bip03","Arm","Finger","Leg","Toe","Helper"};
            if(missing>0)names[missing-1]="Missing";var nodes=new java.util.ArrayList<SourceModelAnimationPartition.Node>();
            for(int i=0;i<8;i++)nodes.add(new SourceModelAnimationPartition.Node(names[i],parents[i]));
            var result=SourceModelAnimationPartition.resolve(nodes,"Bipcore","Bip03A","Bip03",r[3].equals("1"),"");
            assertEquals(r[5].equals("1"),result.enabled());assertEquals(Integer.parseInt(r[6]),result.core());
            assertEquals(Integer.parseInt(r[7]),result.upper());assertEquals(Integer.parseInt(r[8]),result.lower());
            if(result.enabled())for(int i=0;i<8;i++)assertEquals(r[11].charAt(i)=='1',result.primary(i),line+" node="+i);
            count++;
        }assertEquals(24,count);
    }
    @Test void nodeRoleComesFromSourceGraphNotAnEnglishAnatomicalKeyword(){
        var nodes=List.of(new SourceModelAnimationPartition.Node("C",-1),new SourceModelAnimationPartition.Node("U",0),
                new SourceModelAnimationPartition.Node("L",0),new SourceModelAnimationPartition.Node("hip",1),
                new SourceModelAnimationPartition.Node("hand",3));
        var m=SourceModelAnimationPartition.resolve(nodes,"C","U","L",false,"");
        assertTrue(m.primary(1));assertTrue(m.primary(3));assertFalse(m.primary(4),"native leaf retains default bit even though its name says hand");
        assertFalse(SourceModelAnimationPartition.resolve(nodes,"c","U","L",false,"").enabled());
    }
}
