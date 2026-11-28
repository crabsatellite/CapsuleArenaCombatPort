package dev.capsulearena.combat;

import dev.capsulearena.content.ContentIdentity;
import dev.capsulearena.testsupport.OriginalNames;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;
import dev.capsulearena.combat.SourceRangedScriptSession.*;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.zip.GZIPInputStream;

class SourceRangedScriptSessionTest {
    static final Vector POS=new Vector(110,220,330),RIGHT=new Vector(1,0,0),UP=new Vector(0,1,0),DIR=new Vector(0,0,1);
    static final Scene SCENE=new Scene() {
        public Orientation camera(){return new Orientation(POS,RIGHT,UP,DIR);}
        public Orientation actorAim(){return new Orientation(new Vector(10,20,30),RIGHT,UP,DIR);}
        public Ray attackRay(){return new Ray(POS,DIR);}
        public Vector nodePosition(String name){return new Vector(12,24,36);}
        public Vector nodeDirection(String name){return DIR;}
    };
    @Test void alternatingTwinIsNotTwoBarrelsPerMessageAndResetsOnlyOnAdmission() {
        var session=new SourceRangedScriptSession();
        var a=session.invoke(OriginalNames.rangedScriptFunction(10006,41008),SCENE);
        var b=session.invoke(OriginalNames.rangedScriptFunction(10006,41008),SCENE);
        var c=session.invoke(OriginalNames.rangedScriptFunction(10006,41008),SCENE);
        assertEquals(1,a.requests().size());assertEquals(1,b.requests().size());assertTrue(c.requests().isEmpty());
        assertEquals("bazooka_01",a.requests().getFirst().node());assertEquals("bazooka_02",b.requests().getFirst().node());
        assertEquals(new Vector(90,220,330),a.requests().getFirst().ray().position());
        assertEquals(new Vector(130,220,330),b.requests().getFirst().ray().position());
        assertEquals(DIR,a.requests().getFirst().ray().direction());assertEquals(DIR,b.requests().getFirst().ray().direction());
        assertEquals(3,session.combo());session.beginAction();assertEquals(0,session.combo());
        assertEquals("bazooka_01",session.invoke(OriginalNames.rangedScriptFunction(10006,41008),SCENE).requests().getFirst().node());
    }
    /** GetNodeUp (0x6C9EE0) reads the same node matrix row as GetNodeDir, so the unit 11005 script's
     * ten spread beams (normalize(up - 0.3 dir)) leave along their nodes' direction. */
    @Test void unit11005SpreadBeamsFollowTheirNodesDirection() {
        Vector outward=new Vector(1,0,0);
        Scene scene=new Scene() {
            public Orientation camera(){return SCENE.camera();}
            public Orientation actorAim(){return SCENE.camera();}
            public Ray attackRay(){return SCENE.attackRay();}
            public Vector nodePosition(String name){return SCENE.nodePosition(name);}
            public Vector nodeDirection(String name){return outward;}
        };
        var plan=new SourceRangedScriptSession().invoke(OriginalNames.rangedScriptFunction(11005,42053),scene);
        assertEquals(12,plan.requests().size());
        long spread=plan.requests().stream().filter(r->Math.abs(r.ray().direction().x()-1)<1e-6
                && Math.abs(r.ray().direction().y())<1e-6 && Math.abs(r.ray().direction().z())<1e-6).count();
        assertEquals(10,spread,"ten beams leave along their nodes' direction");
    }
    @Test void unit10007MakesTwoFreshTranslatedRaysWithoutMutatingCamera() {
        var plan=new SourceRangedScriptSession().invoke(OriginalNames.rangedScriptFunction(10007,40018),SCENE);
        assertEquals(2,plan.requests().size());
        assertEquals("MissileAttackProc",plan.requests().getFirst().api());
        assertEquals(new Vector(90,220,330),plan.requests().get(0).ray().position());
        assertEquals(new Vector(130,220,330),plan.requests().get(1).ray().position());
        assertEquals(DIR,plan.requests().get(0).ray().direction());assertEquals(DIR,plan.requests().get(1).ray().direction());
        assertEquals(0,plan.comboAfter());assertEquals(1.0,((Number)plan.returnValue()).doubleValue());
        assertEquals(2,new SourceRangedScriptSession().invoke(OriginalNames.rangedScriptFunction(10007,40018),SCENE).requests().size());
    }
    @Test void all213ProgramsMatchOfficialLua1704InvocationsWithDistinctFactoryKinds() throws Exception {
        assertEquals(213,SourceRangedScriptPrograms.all().size());assertEquals(272,SourceRangedScriptPrograms.slots().size());
        assertEquals(112,SourceRangedScriptPrograms.all().values().stream().filter(p->p.directFactoryOnly()).count());
        String resource=("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/runtime/oracles/ranged_lua50_programs.csv.gz");
        try(var stream=getClass().getClassLoader().getResourceAsStream(resource)) {
            assertNotNull(stream);var reader=new BufferedReader(new InputStreamReader(new GZIPInputStream(stream),StandardCharsets.UTF_8));
            String line=reader.readLine();int invocations=0;
            for(String function:new java.util.TreeSet<>(SourceRangedScriptPrograms.all().keySet()))for(int mode=0;mode<2;mode++) {
                boolean remote=mode==1;
                Scene scene=new Scene() {
                    public Orientation camera(){return SCENE.camera();}
                    public Orientation actorAim(){return remote?SCENE.actorAim():SCENE.camera();}
                    public Ray attackRay(){return SCENE.attackRay();}
                    public Vector nodePosition(String name){return SCENE.nodePosition(name);}
                    public Vector nodeDirection(String name){return SCENE.nodeDirection(name);}
                };
                var session=new SourceRangedScriptSession();
                for(int step=0;step<4;step++) {
                    var plan=assertDoesNotThrow(()->session.invoke(function,scene),function);int request=0;
                    while(line!=null && line.startsWith("factory,")) {
                        String[] row=line.split(",",-1);assertEquals(function,row[1]);assertEquals(mode,Integer.parseInt(row[2]));assertEquals(step,Integer.parseInt(row[3]));
                        assertEquals(request,Integer.parseInt(row[4]));assertTrue(request<plan.requests().size(),function);
                        var r=plan.requests().get(request++);assertEquals(row[5],r.api(),function);assertEquals(row[6],r.node(),function);
                        assertTrue(SourceRangedScriptPrograms.get(function).calls().stream().anyMatch(c->c.pc()==r.pc() && c.api().equals(r.api())),function);
                        if(r.api().equals("CreateFang")){assertNull(r.ray());assertEquals("nil",row[7]);}
                        else {assertVector(row,7,r.ray().position(),function);assertVector(row,10,r.ray().direction(),function);}
                        line=reader.readLine();
                    }
                    assertEquals(plan.requests().size(),request,function);assertNotNull(line);
                    String[] result=line.split(",",-1);assertEquals("result",result[0]);assertEquals(function,result[1]);
                    assertEquals(mode,Integer.parseInt(result[2]));assertEquals(step,Integer.parseInt(result[3]));assertEquals(request,Integer.parseInt(result[4]));
                    assertEquals(plan.comboAfter(),Integer.parseInt(result[5]),function);assertTrue(plan.returned(),function);
                    if(result[6].equals("number"))assertEquals(Double.parseDouble(result[7]),((Number)plan.returnValue()).doubleValue(),function);
                    else {assertEquals("nil",result[6]);assertNull(plan.returnValue(),function);}
                    line=reader.readLine();invocations++;
                }
            }
            assertEquals(1704,invocations);assertEquals("complete,cases=426,invocations=1704",line);assertNull(reader.readLine());
        }
    }
    private static void assertVector(String[] row,int index,Vector value,String context) {
        float[] xyz={value.x(),value.y(),value.z()};
        for(int i=0;i<3;i++)assertEquals(Float.intBitsToFloat((int)Long.parseLong(row[index+i],16)),xyz[i],1e-5,context);
    }
    @Test void int32SourceCounterWrapAndUnit11012BranchCountAreLiteral() {
        var session=new SourceRangedScriptSession();
        for(int i=1;i<=3;i++) {
            var r=session.invoke(OriginalNames.rangedScriptFunction(11012,40062),SCENE).requests();
            assertEquals(1,r.size());assertEquals("RangedAttackProc",r.getFirst().api());
            assertEquals("machine gun_0"+i,r.getFirst().node());
        }
        assertTrue(session.invoke(OriginalNames.rangedScriptFunction(11012,40062),SCENE).requests().isEmpty());
        session.restoreCombo(Integer.MAX_VALUE);session.invoke(OriginalNames.rangedScriptFunction(11012,40062),SCENE);
        assertEquals(Integer.MIN_VALUE,session.combo());
    }
    /** A bank with weapons in slots 0..3, ranged types and bullets per slot. */
    record Bank(int selectedSlot,int normalWeaponCount,int[] weapons,int[] types,int[] ammo,
                boolean selectionStateBypass,boolean hurtMeleePlaying,int unitId) implements WeaponBank {
        public int weaponId(int slot){return slot<weapons.length?weapons[slot]:0;}
        public int rangedType(int slot){return slot<types.length?types[slot]:0;}
        public int bullets(int slot){return slot<ammo.length?ammo[slot]:0;}
    }
    static Bank bank(int[] types,int[] ammo,boolean bypass,boolean hurt,int unit) {
        return new Bank(1,3,new int[]{101,102,103,104},types,ammo,bypass,hurt,unit);
    }
    @Test void changeWeaponGatesOnlyRemoteTargetsOnBulletsAndHurtMelee() {
        // 6B5EA0 is true only for +0x6A 4/6/7: an ordinary missile slot switches even when empty.
        assertEquals(2,SourceRangedScriptSession.changeWeapon(bank(new int[]{2,3,2,2},new int[]{0,0,0,0},false,true,1),1,2.0));
        assertEquals(1,SourceRangedScriptSession.changeWeapon(bank(new int[]{2,3,4,2},new int[]{5,5,0,5},false,false,1),1,2.0));
        assertEquals(2,SourceRangedScriptSession.changeWeapon(bank(new int[]{2,3,4,2},new int[]{5,5,0,5},true,false,1),1,2.0));
        assertEquals(2,SourceRangedScriptSession.changeWeapon(bank(new int[]{2,3,6,2},new int[]{5,5,1,5},false,false,1),1,2.0));
        assertEquals(1,SourceRangedScriptSession.changeWeapon(bank(new int[]{2,3,7,2},new int[]{5,5,1,5},false,true,1),1,2.0));
        assertEquals(2,SourceRangedScriptSession.changeWeapon(bank(new int[]{2,3,7,2},new int[]{5,5,1,5},false,true,0x4E36),1,2.0));
        assertEquals(2,SourceRangedScriptSession.changeWeapon(bank(new int[]{2,3,7,2},new int[]{5,5,1,5},false,true,0x4E37),1,2.0));
    }
    @Test void changeWeaponAcceptsNormalSlotsBelowTheCountOrTheSpecialSlotAndKeepsOnFailedLookup() {
        var types=new int[]{2,3,2,2};var ammo=new int[]{1,1,1,1};
        assertEquals(1,SourceRangedScriptSession.changeWeapon(bank(types,ammo,false,false,1),1,1.0)); // same slot
        assertEquals(0,SourceRangedScriptSession.changeWeapon(bank(types,ammo,false,false,1),1,0.9)); // A98240 truncates
        assertEquals(3,SourceRangedScriptSession.changeWeapon(bank(types,ammo,false,false,1),1,3.0));
        assertEquals(1,SourceRangedScriptSession.changeWeapon(new Bank(1,2,new int[]{101,102,103,104},types,ammo,false,false,1),1,2.0));
        assertEquals(1,SourceRangedScriptSession.changeWeapon(new Bank(1,3,new int[]{0,102,103,104},types,ammo,false,false,1),1,0.0));
        assertEquals(1,SourceRangedScriptSession.changeWeapon(bank(types,ammo,false,false,1),1,7.0));
        assertThrows(IllegalStateException.class,()->SourceRangedScriptSession.changeWeapon(bank(types,ammo,false,false,1),1,-1.0));
        assertThrows(IllegalStateException.class,()->SourceRangedScriptSession.changeWeapon(bank(types,ammo,false,false,1),1,4.0));
    }
    @Test void hostProgramsNeverSwitchWeaponsOrMixSinks() {
        assertEquals(0,SourceRangedScriptPrograms.all().values().stream().filter(SourceRangedScriptPrograms.Program::mixedFactory).count());
        // The node-bank requirement leaves every original route as it was.
        for(var program:SourceRangedScriptPrograms.all().values())
            assertEquals(program.directFactoryOnly()||program.fangFactoryOnly()||program.multiFactoryOnly(),program.dispatchable());
        assertTrue(SourceRangedScriptPrograms.all().values().stream().flatMap(p->p.calls().stream())
                .noneMatch(c->c.api().equals("ChangeWeapon")||c.api().equals("SetTraceEffect")));
        var plan=new SourceRangedScriptSession().invoke(OriginalNames.rangedScriptFunction(10007,40018),SCENE);
        assertEquals(-1,plan.finalSelectedSlot());
        assertTrue(plan.requests().stream().allMatch(r->r.selectedSlot()==-1&&r.traceEffect().isEmpty()));
    }
    private static long abc(int op,int a,int b,int c){return (op&0x3fL)|((long)(c&0x1ff)<<6)|((long)(b&0x1ff)<<15)|((long)(a&0xff)<<24);}
    /** self:AddCurCombo(); self:Unregistered(); self:AddCurCombo(); return */
    @Test void anUnregisteredMethodEndsTheScriptAsALuaErrorKeepingWhatItAlreadyDid() {
        var constants=java.util.List.<com.google.gson.JsonElement>of(new com.google.gson.JsonPrimitive("AddCurCombo"),
                new com.google.gson.JsonPrimitive("TriggerSomethingUnregistered"));
        var program=new SourceRangedScriptPrograms.Program("test.scp","0".repeat(64),constants,
                java.util.List.of(abc(11,1,0,250),abc(25,1,2,1),abc(11,1,0,251),abc(25,1,2,1),
                        abc(11,1,0,250),abc(25,1,2,1),abc(27,0,1,0)),
                1,3,java.util.List.of(),java.util.List.of(),java.util.List.of());
        var session=new SourceRangedScriptSession();
        var plan=session.invoke(program,"test",SCENE);
        assertEquals(1,session.combo());assertEquals(1,plan.comboAfter());
        assertFalse(plan.returned());assertEquals(0.0,((Number)plan.returnValue()).doubleValue());
        assertTrue(plan.luaError().contains("TriggerSomethingUnregistered"),plan.luaError());
        assertTrue(SourceRangedScriptSession.NATIVE_ACTOR_METHODS.contains("ChangeWeapon"));
        assertEquals(57,SourceRangedScriptSession.NATIVE_ACTOR_METHODS.size());
    }
    @Test void missingProgramRefusesRatherThanInventingOneFactory() {
        var session=new SourceRangedScriptSession();session.restoreCombo(7);
        assertThrows(IllegalArgumentException.class,()->session.invoke("missing-native-function",SCENE));
        assertEquals(7,session.combo());
    }
}
