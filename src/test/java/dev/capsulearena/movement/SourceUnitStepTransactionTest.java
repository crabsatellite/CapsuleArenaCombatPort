package dev.capsulearena.movement;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SourceUnitStepTransactionTest {
    private static SourceJumpStartRoot.Position p(float x,float y,float z){return new SourceJumpStartRoot.Position(x,y,z);}
    @Test void threeInterleavedControllerPassesUseOneRootAndOneHostDelta(){
        var tx=new SourceUnitStepTransaction();tx.begin(7,p(100,200,300));
        for(int step=1;step<=3;step++)for(var phase:SourceUnitStepTransaction.Phase.values()){
            int index=step;
            tx.run(step,phase,root->{
                var before=root.position();
                switch(phase){
                    case MODEL->root.write(p(before.x()+1,before.y(),before.z()));
                    case MOVE->root.write(p(before.x()+2,before.y(),before.z()));
                    case ATTACK->{assertEquals(100+index*3,before.x());root.write(p(before.x(),before.y()+4,before.z()));}
                    case JUMP->{assertEquals(200+index*5-1,before.y());root.write(p(before.x(),before.y()+1,before.z()));}
                    case CONTACT->root.write(p(before.x(),before.y(),before.z()+6));
                    case TERRAIN->assertEquals(300+index*6,before.z());
                    default->{}
                }
            });
        }
        var c=tx.commit();assertEquals(21,c.trace().size());assertEquals(9/40.0,c.dx());
        assertEquals(15/40.0,c.dy());assertEquals(18/40.0,c.dz());
        assertThrows(IllegalStateException.class,tx::commit);
    }
    @Test void missingRepeatedOrReentrantPhasesCannotMasqueradeAsACompleteTick(){
        for(int variant=0;variant<3;variant++){
            var tx=new SourceUnitStepTransaction();tx.begin(7,p(0,0,0));
            if(variant==0)assertThrows(IllegalStateException.class,tx::commit);
            else if(variant==1)assertThrows(IllegalStateException.class,()->tx.run(1,SourceUnitStepTransaction.Phase.MOVE,r->{}));
            else assertThrows(IllegalStateException.class,()->tx.run(1,SourceUnitStepTransaction.Phase.MODEL,r->{
                try{tx.run(1,SourceUnitStepTransaction.Phase.MODEL,x->{});}catch(IllegalStateException ignored){}
            }));
            assertFalse(tx.valid());assertThrows(IllegalStateException.class,tx::commit);
            assertThrows(IllegalStateException.class,()->tx.begin(8,p(0,0,0)));
        }
    }
    @Test void realStartKernelConsumesMoveAndAttackRootBeforeContactAndTerrain(){
        var tx=new SourceUnitStepTransaction();tx.begin(7,p(0,100,0));
        var jump=new SourceJumpGaugeRuntime(new SourceJumpGaugeRuntime.RawFields(0,0,0,0,null,0,1,1,17,3),null);
        var ae0=new SourceJumpStartRoot.AttackAe0(7);
        var in=SourceJumpStartRoot.Input.known(0,false,null,null,null,0,0,1,.2f,ae0);
        for(int step=1;step<=3;step++)for(var phase:SourceUnitStepTransaction.Phase.values()){
            int index=step;
            tx.run(step,phase,root->{
                switch(phase){
                    case MOVE->root.write(p(root.position().x()+40,root.position().y(),0));
                    case ATTACK->root.write(p(root.position().x(),root.position().y()+2,0));
                    case JUMP->jump.updateStart(tx.sourceUpdate(),raw->raw.ac(),root,in,(x,z)->{assertEquals(index*40,x);return 0;});
                    case CONTACT->assertEquals(100+index*5,root.position().y());
                    default->{}
                }
            });
        }
        var c=tx.commit();assertEquals(3,c.dx());assertEquals(15/40.0,c.dy());
        assertNull(jump.rawFields().b8());assertEquals(7,ae0.value());
    }
    @Test void consecutiveMinecraftTicksKeepOneMonotonicJumpEpoch(){
        var tx=new SourceUnitStepTransaction();var jump=new SourceJumpGaugeRuntime(
                new SourceJumpGaugeRuntime.RawFields(0,0,0,0,null,0,1,1,17,1),null);
        var in=SourceJumpStartRoot.Input.known(0,false,null,null,null,0,0,1,.2f,new SourceJumpStartRoot.AttackAe0(7));
        var position=p(0,100,0);
        for(int tick=7;tick<=8;tick++){
            tx.begin(tick,position);
            for(int step=1;step<=3;step++)for(var phase:SourceUnitStepTransaction.Phase.values())
                tx.run(step,phase,root->{if(phase==SourceUnitStepTransaction.Phase.JUMP)
                    jump.updateStart(tx.sourceUpdate(),raw->raw.ac(),root,in,(x,z)->0);});
            var c=tx.commit();position=c.terminal();
            assertEquals((tick-7)*3+1,c.trace().getFirst().sourceUpdate());
            assertEquals((tick-6)*3,c.trace().getLast().sourceUpdate());
        }
        assertEquals(106,position.y());assertTrue(jump.valid());
    }
    @Test void escapedRootCannotWriteBetweenPhasesOrBetweenLastPhaseAndCommit(){
        for(boolean afterLast:new boolean[]{false,true}){
            var tx=new SourceUnitStepTransaction();tx.begin(7,p(0,0,0));SourceJumpStartRoot.Root[] leaked={null};
            if(afterLast){
                for(int step=1;step<=3;step++)for(var phase:SourceUnitStepTransaction.Phase.values())tx.run(step,phase,r->leaked[0]=r);
            }else tx.run(1,SourceUnitStepTransaction.Phase.MODEL,r->leaked[0]=r);
            leaked[0].write(p(5,5,5));
            if(afterLast)assertThrows(IllegalStateException.class,tx::commit);
            else assertThrows(IllegalStateException.class,()->tx.run(1,SourceUnitStepTransaction.Phase.MOVE,r->fail()));
            assertFalse(tx.valid());assertThrows(IllegalStateException.class,tx::commit);
        }
    }
}
