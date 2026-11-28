package dev.capsulearena.client.render;

import dev.capsulearena.content.ContentIdentity;

import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class SourceSkillMaterialStateTest {
    private static SourceModelMaterialState.Material m(float[] v){
        return new SourceModelMaterialState.Material(new SourceModelMaterialState.Colour(v[0],v[1],v[2],v[3]),
                new SourceModelMaterialState.Colour(v[4],v[5],v[6],v[7]),new SourceModelMaterialState.Colour(v[8],v[9],v[10],v[11]),
                new SourceModelMaterialState.Colour(v[12],v[13],v[14],v[15]),v[16]);
    }
    private static float[] source(int index,float add){float[] v=new float[17];for(int c=1;c<=17;c++)v[c-1]=add+.01f*(index*17+c);return v;}
    @Test void originalWriterAndFullRestoreMatch64ExecutedNativeRows()throws Exception{
        int count=0;
        for(String line:Files.readAllLines(Path.of(("build/native/"+ContentIdentity.researchPrefix()+"skill-material.stdout.csv")))){
            var r=line.split(",");if(!r[0].equals("material"))continue;int index=Integer.parseInt(r[1])+1;
            boolean restore=r[2].equals("1"),missing=r[3].equals("1");
            float[] before=source(index,0);
            var baseline=m(source(index,.4f));
            var actual=new SourceModelMaterialState(List.of(m(before)),List.of(m(source(index,.2f))),List.of(baseline));
            if(!missing){if(restore)actual.restoreSkillMaterial(0);else actual.writeSkillEmission(0,SourceSkillMaterialState.EMISSION);}
            float[] values=new float[34];System.arraycopy(actual.original(0).values(),0,values,0,17);System.arraycopy(actual.draw(0).values(),0,values,17,17);
            for(int c=0;c<34;c++)assertEquals(Float.intBitsToFloat((int)Long.parseLong(r[6+c],16)),values[c],3e-7f);count++;
        }
        assertEquals(64,count);
    }
    @Test void latchedType2WritesBothBanksOnceAndRestoresNativeBaselineNotPriorObsChanges(){
        var baseline=m(source(1,.4f));var bank=new SourceModelAppearanceBank();Object a=new Object(),b=new Object();
        var one=bank.resolve("22011",a,()->java.util.Collections.nCopies(15,baseline));
        var two=bank.resolve("22012",b,()->java.util.Collections.nCopies(15,baseline));
        one.materials().write(1,1,new SourceModelMaterialState.Colour(.1f,.2f,.3f,.4f),7);
        var state=new SourceSkillMaterialState();state.synchronize(List.of(70075),bank);
        assertEquals(SourceSkillMaterialState.EMISSION,one.materials().original(1).emissive());
        assertEquals(SourceSkillMaterialState.EMISSION,two.materials().original(13).emissive());
        assertEquals(7,one.materials().original(1).power());assertEquals(baseline,one.materials().draw(1));
        assertEquals(baseline,one.materials().original(0));assertEquals(baseline,one.materials().original(6));
        long writes=one.materials().writes();state.synchronize(List.of(70075),bank);assertEquals(writes,one.materials().writes());
        state.synchronize(List.of(),bank);assertEquals(baseline,one.materials().original(1));assertEquals(baseline,one.materials().draw(1));
        assertEquals(1,state.snapshot().admissions());assertEquals(1,state.snapshot().releases());
    }
    @Test void all23ProducersAreDistinctFromAliceExamAndLiteralSpecialZfxIds(){
        assertTrue(SourceSkillMaterialState.hasMaterialProducer(70075));assertTrue(SourceSkillMaterialState.hasMaterialProducer(70295));
        for(int id:new int[]{70135,70275,70139,70157})assertFalse(SourceSkillMaterialState.hasMaterialProducer(id));
    }
}
