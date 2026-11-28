package dev.capsulearena.showcase;

import net.minecraft.client.Minecraft;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import dev.capsulearena.battle.SourceAiMatchController;
import dev.capsulearena.battle.SourceRoomUnitBanks;
import dev.capsulearena.client.ClientSetup;
import dev.capsulearena.data.UnitRegistry;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.showcase.ArenaShowcaseDirector.Ctx;
import dev.capsulearena.showcase.ArenaShowcaseDirector.Scene;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static dev.capsulearena.showcase.ArenaShowcaseDirector.scene;
import static dev.capsulearena.showcase.ArenaShowcaseDirector.shoot;
import static dev.capsulearena.showcase.ArenaShowcaseDirector.spar;

/** Choreography for each promotional shot. Every action goes through the player's real inputs. */
final class ArenaShowcaseShots {
    private ArenaShowcaseShots() {}
    private static Minecraft mc() { return Minecraft.getInstance(); }
    private static double dist(Ctx c, String name) { var a = c.mech(); var b = c.e(name); return a == null || b == null ? 99 : a.distanceTo(b); }

    // ---------------------------------------------------------------- lineup (free camera, HUD hidden)
    static final String[] LINEUP = {"10001", "12001", "14004", "11063", "10072", "15003", "17029", "15018",
            "22055", "10043", "11067", "10054", "10049", "12016", "13001", "16005"};
    static List<Scene> lineup() {
        List<Scene> list = new ArrayList<>();
        // 1) Parade: a row of units, camera dollies along it at eye level.
        list.add(scene("parade", (p, level, floor, c) -> {
            c.centre(floor);
            var ids = new ArrayList<String>();
            for (var id : LINEUP) if (UnitRegistry.getUnit(id) != null) ids.add(id);
            for (int i = 0; i < ids.size(); i++) c.spawn(level, "u" + i, ids.get(i), -27 + i * 3.6, -18, 180);
            p.setGameMode(GameType.SPECTATOR);
            p.teleportTo(c.ax - 31, c.ay + 2, c.az - 25);
        }, (c, t) -> {
            double x = c.ax - 31 + t * 0.15;
            c.camera(x, c.ay + 2.3, c.az - 25, x + 2.0, c.ay + 1.2, c.az - 18);
            return t >= 420;
        }).hideGui().warm(40));
        // 2) Hero turntables: one unit at a time, slow orbit.
        String[] heroes = {"10001", "11063", "12001", "14004", "17029", "22055"};
        for (int h = 0; h < heroes.length; h++) {
            final String id = heroes[h]; final int k = h;
            list.add(scene("hero-" + id, (p, level, floor, c) -> {
                c.centre(floor);
                c.spawn(level, "hero", id, 0, 0, 200 - k * 25);
                p.setGameMode(GameType.SPECTATOR);
                p.teleportTo(c.ax + 5, c.ay + 2, c.az);
            }, (c, t) -> {
                double a = Math.toRadians(-60 + k * 35 + t * 0.55), r = 4.6 - t * 0.006;
                c.camera(c.ax + Math.sin(a) * r, c.ay + 1.6 + t * 0.004, c.az + Math.cos(a) * r, c.ax, c.ay + 1.45, c.az);
                return t >= 90;
            }).hideGui().warm(25));
        }
        return list;
    }

    // ---------------------------------------------------------------- movement
    static List<Scene> reactions() {
        return List.of(spar("burst", "10058", "20009", 18, (c,t) -> {
            c.aimThroughCamera("target", .75);
            if(t==12)c.slot(0);
            if(t==40)c.attack(true);
            if(t==100)c.attack(false);
            // The last 0003/0126 one-shots outlive the old7s capture boundary.
            // Preserve all attack inputs;only extend the natural quiet tail.
            return t>=180;
        }));
    }

    /** FB11 one-click control;the reported held case stays reactions() unchanged. */
    static List<Scene> beamCycle(){
        return List.of(spar("click","10058","20009",18,(c,t)->{
            c.aimThroughCamera("target",.75);
            if(t==12)c.slot(0);
            if(t==40)c.attack(true);if(t==43)c.attack(false);
            return t>=140;
        }));
    }

    static List<Scene> movement() {
        return List.of(movementScene("unit10001", -40),
                movementScene("unit10001-obstacle-control", -10));
    }

    /** Focused health-bar evidence: no target top-ups or artificial HP changes. */
    static List<Scene> health() {
        List<Scene> result=new ArrayList<>();
        for(String target:List.of("11063","10043")) {
            result.add(spar("remaining-"+target,"10001",target,target.equals("10043")?60:25,(c,t)->{
                c.aimThroughCamera("target",.75);
                if(t==12)c.slot(1);
                if(t==20)c.lock();
                if(t==45 || t==105)c.attack(true);
                if(t==47 || t==107)c.attack(false);
                return t>=180;
            }));
        }
        return result;
    }

    /** Issue3: do not pre-aim the missile at its independently locked actor.
     * The empty control has no enemy, so neither manual lock nor the current
     * production fallback can manufacture a valid target. */
    static List<Scene> homing() {
        return homing("10024",2);
    }
    static List<Scene> unit15017Homing(){
        return homing("15017",1);
    }
    /** Shared real-input evidence matrix,not a second flight implementation. */
    private static List<Scene> homing(String unit,int slot) {
        List<Scene> result=new ArrayList<>();
        for(String label:List.of("forward","off-axis","no-target")) {
            boolean empty=label.equals("no-target");
            result.add(scene(label,(p,level,floor,c)->{
                c.centre(floor);
                var owner=c.spawn(level,"me",unit,0,-20,0);
                c.data.put("homingWeapon",owner.getUnitDefinition().getCombatWeapon(slot).getSourceWeaponId());
                if(!empty)c.spawn(level,"target","11063",0,20,180);
                c.mount(p,owner);
            },(c,t)->{
                if(!empty)c.aim("target",.75,label.equals("off-axis")&&t>=45?25:0);
                if(t==12)c.slot(slot);
                if(t==30)c.lock();
                if(t==75)c.attack(true);
                if(t==78)c.attack(false);
                return t>=240;
            }));
        }
        return result;
    }

    /** Issue4: real weapon input and natural status expiry, never status insertion. */
    static List<Scene> ownerStealth() {
        List<Scene> result=new ArrayList<>();
        for(String label:List.of("unit17026-hit","unit17026-miss","linear-hit","unit17026-enemy")) {
            boolean miss=label.endsWith("miss"),enemy=label.endsWith("enemy");
            String unit=label.startsWith("linear")?"17041":"17026";
            result.add(scene(label,(p,level,floor,c)->{
                c.centre(floor);
                var owner=c.spawn(level,"me",unit,0,-4,0);
                if(!miss)c.spawn(level,"target","11063",0,4,180);
                c.mount(p,owner);
            },(c,t)->{
                if(!miss&&(!enemy||t<75))c.aim("target",.75,0);
                if(t==12)c.slot(2);
                if(t==25&&!miss)c.lock();
                if(t==45)c.attack(true);
                if(t==47)c.attack(false);
                if(!enemy) {
                    if(t==90)c.press(mc().options.keyLeft);
                    if(t==110)c.release(mc().options.keyLeft);
                    if(t==125)c.slot(1);
                    if(t==140)c.attack(true);
                    if(t==142)c.attack(false);
                } else if(t>=75) {
                    if(!c.data.containsKey("enemy-view"))c.data.put("enemy-view",
                            ArenaShowcaseDirector.server(mc(),(p,level)->{
                                p.stopRiding();p.setGameMode(GameType.SPECTATOR);
                                p.teleportTo(c.ax+6,c.ay+2,c.az-7);
                            }));
                    var view=(java.util.concurrent.CompletableFuture<?>)c.data.get("enemy-view");
                    if(!view.isDone())return false;
                    view.join();
                    if(mc().player.getVehicle()==null) {
                        var actor=c.e("me");
                        if(actor!=null)c.camera(c.ax+6,c.ay+2,c.az-7,
                                actor.getX(),actor.getY()+1.2,actor.getZ());
                    }
                }
                return t>=260;
            }));
        }
        return result;
    }

    private static Scene movementScene(String label, double startZ) {
        var o = mc().options;
        return scene(label, (p, level, floor, c) -> {
            c.centre(floor);
            // Sampled boost covers more ground than the old walk-only take.
            // Start on the open road; the paired control keeps the old start
            // so real building collision is not mistaken for missing thrust.
            c.mount(p, c.spawn(level, "me", "10001", 0, startZ, 0));
        }, (c, t) -> {
            if (t == 20) c.press(o.keyUp);
            if (t == 60) c.release(o.keyUp);
            c.dash(o.keyUp, t, 66); if (t == 112) c.release(o.keyUp);
            if (t == 125) c.tap(o.keyDrop);
            if (t == 145) c.tap(o.keyInventory);
            if (t == 165) c.press(o.keyJump);
            // The old take held only Space here, so it never requested the
            // airborne forward boost shown by this chapter's intent.
            c.dash(o.keyUp, t, 172);
            if (t == 205) { c.release(o.keyJump); c.release(o.keyUp); }
            if (t == 208) c.press(ClientSetup.DIVE_KEY);
            if (t == 218) c.release(ClientSetup.DIVE_KEY);
            if (t >= 235 && t < 300) c.spin(-14);
            c.dash(o.keyRight, t, 240); if (t == 280) c.release(o.keyRight);
            c.dash(o.keyLeft, t, 300); if (t == 335) c.release(o.keyLeft);
            return t >= 360;
        });
    }

    // ---------------------------------------------------------------- beam rifle & vulcan
    static List<Scene> beam() {
        var o = mc().options;
        return List.of(spar("unit10001-vs-unit11063", "10001", "11063", 18, (c, t) -> {
            c.aim("target", 0.55, 0);
            c.topUp(t, "target");
            if (t == 10) c.lock();
            if (t == 14) c.slot(1);
            for (int s : new int[]{34, 58, 82}) { if (t == s) c.attack(true); if (t == s + 3) c.attack(false); }
            if (t == 110) c.slot(2);
            if (t == 125) c.attack(true);
            if (t == 165) c.attack(false);
            if (t == 175) c.slot(1);
            c.dash(o.keyRight, t, 185);
            if (t == 205) { c.attack(true); }
            if (t == 208) c.attack(false);
            if (t == 228) c.release(o.keyRight);
            c.dash(o.keyLeft, t, 235);
            if (t == 250) c.attack(true);
            if (t == 253) c.attack(false);
            if (t == 272) c.release(o.keyLeft);
            return t >= 300;
        }));
    }

    /** Issue9 before/after observation: same real mounted Vulcan input,one
     * complete click versus a two-second hold. No animation/timer/ammo writes. */
    static List<Scene> vulcanCycle(){
        var result=new ArrayList<Scene>();
        for(String label:List.of("click","held","moving"))result.add(spar(label,"10001","11063",label.equals("moving")?26:18,(c,t)->{
            c.aimThroughCamera("target",.75);
            if(t==12)c.slot(2);if(t==25)c.lock();
            if(label.equals("moving")&&t==25)c.press(mc().options.keyUp);
            if(t==40)c.attack(true);if(t==(label.equals("click")?43:80))c.attack(false);
            if(label.equals("moving")&&t==80)c.release(mc().options.keyUp);
            return t>=140;
        }));
        return result;
    }

    // ---------------------------------------------------------------- arsenal: one take per delivery family
    static List<Scene> arsenal() {
        List<Scene> list = new ArrayList<>();
        Object[][] cases = {
                {"linear", "10010", 2, 14.0, 3}, {"scripted-missile", "10006", 1, 16.0, 3},
                {"homing-missile", "10024", 2, 16.0, 3}, {"physical-gatling", "10011", 2, 14.0, 36}, {"sniper-beam", "10002", 1, 22.0, 3},
                {"sniper-physical", "10002", 2, 22.0, 3}, {"status-shot", "12003", 2, 14.0, 3}, {"thrown-melee", "17026", 2, 8.0, 3}};
        for (var k : cases)
            list.add(spar((String) k[0], (String) k[1], "11063", (double) k[3], wide(shoot((int) k[2], (int) k[4], 2, 46, 130))));
        return list;
    }

    // ---------------------------------------------------------------- saber combo, MCA re-entry, look-away swing
    static List<Scene> saber() {
        var o = mc().options;
        return List.of(spar("combo", "10001", "11063", 9, (c, t) -> {
            c.topUp(t, "target");
            if (t < 230 || t > 300) c.aim("target", 0.5, 0);
            if (t == 8) c.lock();
            if (t == 12) c.slot(0);
            for (int s : new int[]{30, 46, 62, 78}) { if (t == s) c.attack(true); if (t == s + 4) c.attack(false); }
            // MCA: sheathe (key 2) after contact, side-step + turn, draw (key 1) and slash again.
            if (t == 120) c.slot(1);
            if (t == 126) c.press(o.keyRight);
            if (t == 136) c.release(o.keyRight);
            if (t == 138) c.slot(0);
            if (t == 146) c.attack(true); if (t == 150) c.attack(false);
            if (t == 168) c.slot(1);
            if (t == 174) c.press(o.keyLeft);
            if (t == 184) c.release(o.keyLeft);
            if (t == 186) c.slot(0);
            if (t == 194) c.attack(true); if (t == 198) c.attack(false);
            // Look away, then whip the blade around with a large real mouse turn (direct swing).
            if (t >= 215 && t < 235) c.aim("target", 0.35, 170);
            if (t == 238) c.attack(true);
            if (t == 242) c.attack(false);
            if (t >= 240 && t < 252) c.aim("target", 0.9, 0);
            return t >= 320;
        }));
    }

    /** Same real inputs, filmed from the showcase side camera so shooter, projectile path and target share one frame. */
    private static ArenaShowcaseDirector.Script wide(ArenaShowcaseDirector.Script s) {
        return (c, t) -> { if (t == 0) c.broadcast("me", "target", 1, 2.4); return s.run(c, t); };
    }

    // ---------------------------------------------------------------- remote weapons
    static List<Scene> remote() {
        return List.of(
                spar("unit14004-funnels", "14004", "11063", 16, (c, t) -> {
                    // Source funnel requests require an acquired render-camera ray;
                    // a fixed tick click had only filmed the parked Global_Script models.
                    c.aimThroughCamera("target", .75);
                    c.topUp(t, "target");
                    if (t == 12) c.slot(2);
                    int stop = (int) c.data.getOrDefault("attackStop", -1);
                    if (t == stop) c.attack(false);
                    int next = (int) c.data.getOrDefault("nextDeploy", 30);
                    var owner = c.mech();
                    if (owner != null && t >= next && owner.getWeaponSlot() == 2
                            && owner.getSyncedWeaponHudAmmoCurrent(2) > 0
                            && owner.getSyncedAttackFsmState() == dev.capsulearena.combat.AttackState.IDLE
                            && dev.capsulearena.client.hud.ArenaWeaponCursorRenderer.lastAcquired()
                            && dev.capsulearena.client.MechVfx.getWeaponSnapshot(owner, 2) != null) {
                        c.attack(true); c.data.put("attackStop", t + 3); c.data.put("nextDeploy", t + 22);
                    }
                    return t >= 200;
                }),
                spar("unit14026-fangs", "14026", "11063", 14, wide(shoot(2, 3, 1, 60, 220))),
                spar("unit22093-fangs", "22093", "11063", 14, wide(shoot(2, 3, 1, 60, 200))),
                spar("unit10043-split", "10043", "11063", 20, wide(shoot(0, 3, 2, 60, 170))),
                spar("unit15017-named-missile", "15017", "11063", 16, wide(shoot(1, 3, 2, 50, 150))),
                spar("unit17025-chain", "17025", "11063", 14, wide(shoot(1, 3, 2, 50, 150))));
    }

    /** Focused sound evidence. Owner uses the unchanged trailer's normal input
     * script; the incoming/observer controls use a real server NPC attack. */
    static List<Scene> funnelAudio(String role){
        if(role.equals("owner")){
            Scene original=remote().getFirst();
            return List.of(scene("owner-six",original.setup,(c,t)->{
                if(t<=200)original.script.run(c,t);
                if(t==210&&ArenaShowcaseRecorder.shot()!=null){
                    var payload=ArenaShowcaseRecorder.lastFunnelInitialization();
                    if(payload==null)throw new IllegalStateException("No actual initialization payload to replay");
                    ArenaShowcaseRecorder.observeFunnelReplay(payload);
                    c.data.put("replay",ArenaShowcaseDirector.server(mc(),(p,level)->
                            net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(p,payload)));
                }
                if(c.data.get("replay") instanceof java.util.concurrent.CompletableFuture<?> replay){
                    if(!replay.isDone())return false;replay.join();
                }
                return t>=260;
            }));
        }
        if(role.equals("reject"))return List.of(scene("no-target",(p,level,floor,c)->{
            c.centre(floor);c.mount(p,c.spawn(level,"me","14004",0,-6,0));
        },(c,t)->{
            if(t==12)c.slot(2);if(t==45)c.attack(true);if(t==48)c.attack(false);
            return t>=120;
        }));
        if(!role.equals("target")&&!role.equals("observer"))throw new IllegalArgumentException(role);
        return List.of(scene(role+"-view",(p,level,floor,c)->{
            c.centre(floor);
            var owner=c.spawn(level,"owner","14004",0,-8,0);owner.setNoAi(true);owner.setWeaponSlot(2);
            var target=c.spawn(level,"target","10001",0,8,180);target.setNoAi(true);
            owner.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES,target.getEyePosition());
            if(role.equals("target"))c.mount(p,target);
            else c.mount(p,c.spawn(level,"me","10001",8,0,0));
        },(c,t)->{
            if(role.equals("target"))c.aimThroughCamera("owner",.75);
            else c.camera(c.ax+12,c.ay+4,c.az-11,c.ax,c.ay+1.3,c.az);
            if(t==50)c.data.put("npc-attack",ArenaShowcaseDirector.server(mc(),(p,level)->{
                var owner=(UnitEntity)level.getEntity(c.ids.get("owner"));
                if(owner==null)throw new IllegalStateException("Missing native NPC owner");
                owner.getAttackFSM().tryAttack(2);
            }));
            if(c.data.get("npc-attack") instanceof java.util.concurrent.CompletableFuture<?> attack){
                if(!attack.isDone())return false;attack.join();
            }
            return t>=180;
        }));
    }

    /** Same real funnel input,then a controlled camera-only occlusion. No actor,
     * geometry,Play/Stop,clock,damage or random-state mutation. */
    static List<Scene> funnelTailOcclusion(){
        Scene original=remote().getFirst();
        return List.of(scene("away-return",original.setup,(c,t)->{
            var mc=mc();var owner=c.mech();
            var actor=owner==null?null:mc.level.getEntitiesOfClass(dev.capsulearena.entity.ArenaProjectileEntity.class,
                    owner.getBoundingBox().inflate(80),a->a.getOwner()==owner&&a.getSourceWeaponId()==42072&&!a.isImpactOnly()).stream().findFirst().orElse(null);
            if(!c.data.containsKey("tailAway")){
                if(actor==null)original.script.run(c,t);
                else {
                    c.attack(false);c.aimThroughCamera("target",.75);
                    if(dev.capsulearena.vfx.ArenaSwordLightRuntime.inspectTrails(actor.getId()).stream().anyMatch(p->p.maximumAlphaByte()>0&&p.renderable())){
                        c.data.put("tailAway",t+4);c.data.put("tailActor",actor.getId());
                    }
                }
                if(t>180)throw new IllegalStateException("No actual live tail before camera occlusion");
                return false;
            }
            int away=(int)c.data.get("tailAway");c.attack(false);
            int actorId=(int)c.data.get("tailActor");
            if(t==away-1)ArenaShowcaseRecorder.observeFunnelTailCamera("before-away",actorId);
            if(t==away)ArenaShowcaseRecorder.observeFunnelTailCamera("away",actorId);
            if(t==away+25)ArenaShowcaseRecorder.observeFunnelTailCamera("return",actorId);
            if(t==away+50)ArenaShowcaseRecorder.observeFunnelTailCamera("returned",actorId);
            if(t<away)c.aimThroughCamera("target",.75);
            else if(t<away+25)c.camera(c.ax,c.ay+4,c.az-11,c.ax,c.ay+4,c.az-80);
            else c.camera(c.ax,c.ay+4,c.az-11,c.ax,c.ay+1.3,c.az+8);
            return t>=away+55;
        }));
    }

    /** Issue7 evidence only. Keep the actual mounted launch camera until every
     * source member has been born,then use the explicit rail (BROADCAST is
     * intentionally ignored while mounted). Never redirect an in-flight
     * launch ray,change a node/birth/target,or manufacture random separation. */
    static List<Scene> fangPlacement(){
        var result=new ArrayList<Scene>();
        for(int index:new int[]{1,2}){
            var original=remote().get(index);
            int expected=index==1?3:2;int weapon=index==1?42957:45419;
            result.add(scene(index==1?"unit14026":"unit22093",original.setup,(c,t)->{
                @SuppressWarnings("unchecked")
                var seen=(java.util.Set<java.util.UUID>)c.data.computeIfAbsent("fangBirths",unused->new java.util.HashSet<java.util.UUID>());
                var owner=c.mech();
                if(owner!=null)for(var entity:mc().level.entitiesForRendering())
                    if(entity instanceof dev.capsulearena.entity.ArenaProjectileEntity actor&&actor.getOwner()==owner
                            &&actor.getSourceWeaponId()==weapon&&!actor.isImpactOnly())seen.add(actor.getUUID());
                if(!c.data.containsKey("sideStart")){
                    original.script.run(c,t);
                    if(seen.size()==expected){c.attack(false);c.data.put("sideStart",t+2);}
                    if(t>150)throw new IllegalStateException("Expected exact source CFang member births,got "+seen.size()+"/"+expected);
                }else{
                    c.attack(false);c.topUp(t,"target");
                    int start=(int)c.data.get("sideStart");
                    if(t>=start)c.camera(c.ax+11,c.ay+6,c.az-9,c.ax,c.ay+1.3,c.az);
                    return t>=start+135;
                }
                return false;
            }));
        }
        return result;
    }

    // ---------------------------------------------------------------- transform
    static List<Scene> transform() {
        var o = mc().options;
        return List.of(scene("unit24011", (p, level, floor, c) -> {
            c.centre(floor);
            // Current0237 unit 24011/24012 pair3173/3177. Legacy12027 was a semantic
            // 11126/11127-body/3177 recovery and mixed that MS body with unit 24012's MA visuals.
            c.mount(p, c.spawn(level, "me", "24011", -18, -18, -45));
        }, (c, t) -> {
            if (t == 25) c.tap(ClientSetup.TRANSFORM_KEY);
            c.dash(o.keyUp, t, 70);
            if (t >= 100 && t < 140) c.spin(2.5);
            if (t == 150) c.release(o.keyUp);
            if (t == 165) c.tap(ClientSetup.TRANSFORM_KEY);
            if (t >= 190 && t < 230) c.spin(-6);
            return t >= 250;
        }));
    }

    // ---------------------------------------------------------------- special attacks and rush
    private static Scene special(String label, String unit, double distance, int end) {
        return special(label,unit,distance,end,false);
    }
    private static Scene special(String label, String unit, double distance, int end,boolean terminalSideView) {
        return spar(label, unit, "11063", distance, (c, t) -> {
            if(!terminalSideView||!c.data.containsKey("terminalRailStart"))c.aim("target", 0.5, 0);
            if (t == 1) c.fullSp();
            if (t == 10) c.lock();
            if (t == 25) c.slot(3);
            if (t == 45) c.attack(true);
            if (t == 49) c.attack(false);
            // Evidence-only framing after the real default Rush has committed
            // its inherited heading. No new aim/input/action/pose setter.
            if(terminalSideView&&c.mech()!=null&&c.e("target")!=null){
                if(!c.data.containsKey("terminalRailStart")&&c.mech().getSyncedAttackFsmState()==dev.capsulearena.combat.AttackState.SPECIAL_RUSH_COMBO){
                    c.data.put("terminalRailStart",t);
                    c.data.put("terminalRailOrigin",mc().gameRenderer.getMainCamera().getPosition());
                }
                if(c.data.get("terminalRailStart") instanceof Integer start){
                    Vec3 origin=(Vec3)c.data.get("terminalRailOrigin");
                    Vec3 eye=origin.lerp(new Vec3(c.ax+12,c.ay+4,c.az+3),Math.min(1.0,(t-start)/16.0));
                    Vec3 look=c.e("target").position().add(0,.8,0);
                    c.camera(eye.x,eye.y,eye.z,look.x,look.y,look.z);
                }
            }
            return t >= end;
        });
    }
    // ---------------------------------------------------------------- built-in units
    /** The four built-in units on the parked target, with the same real inputs as the other shots: the melee combo,
     * the rifle and the third weapon (funnel salvo, or KUROHANE's held rapid fire) from the side camera, then the
     * special through its own cinematic camera. Needs the built-in unit packs loaded. */
    static List<Scene> builtinUnits() {
        List<Scene> list = new ArrayList<>();
        for (String unit : new String[]{"90001", "90002", "90003", "90004"}) {
            list.add(spar(unit + "-melee", unit, "11063", 8, wide((c, t) -> {
                c.topUp(t, "target");
                c.aim("target", 0.5, 0);
                if (t == 8) c.lock();
                if (t == 12) c.slot(0);
                for (int s : new int[]{30, 46, 62}) { if (t == s) c.attack(true); if (t == s + 4) c.attack(false); }
                return t >= 120;
            })));
            list.add(spar(unit + "-rifle", unit, "11063", 14, wide(shoot(1, 3, 2, 30, 110))));
            list.add(spar(unit + "-third", unit, "11063", 14, wide(unit.equals("90004") ? shoot(2, 36, 1, 46, 120) : shoot(2, 3, 1, 46, 200))));
            list.add(special(unit + "-special", unit, unit.equals("90001") ? 9 : 16, 280));
        }
        return list;
    }

    static List<Scene> specials() {
        return List.of(
                special("unit10001-special", "10001", 9, 260),
                special("hyper-hammer", "10020", 9, 260),
                special("unit10002-ranged", "10002", 16, 260),
                // Keep original input/action;0067/0069 need the post-combat quiet tail.
                special("unit15001-map", "15001", 20, 360),
                special("unit16005-scripted-map", "16005", 18, 280),
                special("unit16001-cinematic", "16001", 10, 260),
                special("unit17029-rush", "17029", 10, 240),
                // Validation-only additional current source carrier. Existing
                // trailer plans select explicit shots and remain unchanged.
                special("unit25011-rush", "25011", 10, 240),
                // Same attack input; retain the natural0067/0009 audio tails.
                special("unit15018-rush", "15018", 10, 360),
                // Same actors/real press45-release49; expose the victim's
                // complete terminal fall instead of hiding it behind the pilot.
                special("unit15018-rush-terminal", "15018", 10, 360,true),
                // Default-loadout control: acquire a side target, then turn
                // through real mouse input before dispatch. No target lies in
                // the70.35-block corridor (-45..25.35). The plaza's building
                // at z36 obstructed the old -35 start's last0.6block.
                scene("unit15018-rush-clear",(p,level,floor,c)->{
                    c.centre(floor);
                    var owner=c.spawn(level,"me","15018",0,-45,0);
                    c.spawn(level,"target","11063",10,-45,180);
                    c.mount(p,owner);
                },(c,t)->{
                    if(t<16)c.aim("target",.5,0);else c.turn(0,0,.8);
                    if(t==1)c.fullSp();if(t==10)c.lock();if(t==25)c.slot(3);
                    if(t==45)c.attack(true);if(t==49)c.attack(false);
                    return t>=260;
                }),
                special("unit22055-rush", "22055", 10, 240));
    }

    // ---------------------------------------------------------------- AI match duel / battle
    private static String nearestEnemy(Ctx c, String... names) {
        String best = null; double bd = 1e9;
        for (var n : names) {
            if (!(c.e(n) instanceof UnitEntity g) || !g.isAlive()) continue;
            double d = dist(c, n); if (d < bd) { bd = d; best = n; }
        }
        return best;
    }

    /** A scripted "human" pilot loop: ranged strafe, close in, saber combo with MCA, evade. */
    private static void pilot(Ctx c, int t, String target, int specialAt) {
        var o = mc().options;
        if (target == null) return;
        double d = dist(c, target);
        int u = t % 220;
        boolean tricks = u >= 186 && u < 200;
        if (!tricks) c.aim(target, 0.5, 0);
        if (u == 0) { c.slot(1); c.lock(); }
        if (u >= 12 && u < 70 && u % 16 == 12) c.attack(true);
        if (u >= 12 && u < 70 && u % 16 == 15) c.attack(false);
        c.dash(o.keyRight, u, 10); if (u == 40) c.release(o.keyRight);
        c.dash(o.keyLeft, u, 42); if (u == 70) c.release(o.keyLeft);
        if (u == 72) c.slot(0);
        c.dash(o.keyUp, u, 74);
        if (u > 77 && u < 112 && d < 5.5) c.release(o.keyUp);
        if (u == 112) c.release(o.keyUp);
        for (int s : new int[]{114, 128, 142}) { if (u == s) c.attack(true); if (u == s + 4) c.attack(false); }
        if (u == 152) c.slot(1);            // sheathe (MCA)
        if (u == 154) c.press(o.keyRight);
        if (u == 162) { c.release(o.keyRight); c.slot(0); }
        if (u == 168) c.attack(true); if (u == 172) c.attack(false);
        if (u == 180) c.tap(o.keyDrop);
        if (u == 186) c.press(o.keyJump);
        if (u == 200) c.release(o.keyJump);
        c.dash(o.keyDown, u, 203); if (u == 218) c.release(o.keyDown);
        if (t == specialAt) c.fullSp();
        if (t >= specialAt + 20 && c.data.get("special") == null && d < 10 && u < 70) {
            c.slot(3); c.data.put("special", t);
        }
        if (c.data.get("special") instanceof Integer s && t == s + 18) c.attack(true);
        if (c.data.get("special") instanceof Integer s && t == s + 22) { c.attack(false); }
    }

    static List<Scene> duel() {
        return List.of(scene("unit10001-vs-unit11063", (p, level, floor, c) -> {
            c.centre(floor);
            var m = new SourceAiMatchController(level, 240, 2); c.match = m;
            var me = m.spawn(p.getUUID(), 1, "10001", SourceRoomUnitBanks.forms(10001, 11), new Vec3(c.ax, c.ay, c.az - 12), 0f);
            var bot = m.spawnPracticeBot(UUID.randomUUID(), 2, "11063", SourceRoomUnitBanks.forms(11063, 11), new Vec3(c.ax, c.ay, c.az + 12), 180f);
            if (me == null || bot == null) throw new IllegalStateException("AI match seats denied");
            c.register("me", me); c.register("bot", bot);
            c.mount(p, me);
            if (!m.start()) throw new IllegalStateException("AI match start denied");
        }, (c, t) -> {
            if (t < 1150) c.topUp(t, "me", "bot");
            pilot(c, t, c.e("bot") instanceof UnitEntity g && g.isAlive() ? "bot" : null, 760);
            return t >= 1300;
        }).warm(40));
    }

    static List<Scene> battle() {
        return List.of(scene("2v2", (p, level, floor, c) -> {
            c.centre(floor);
            var m = new SourceAiMatchController(level, 240, 4); c.match = m;
            var me = m.spawn(p.getUUID(), 1, "10001", SourceRoomUnitBanks.forms(10001, 11), new Vec3(c.ax - 3, c.ay, c.az - 14), 0f);
            var ally = m.spawnPracticeBot(UUID.randomUUID(), 1, "12001", SourceRoomUnitBanks.forms(12001, 11), new Vec3(c.ax + 4, c.ay, c.az - 14), 0f);
            var e1 = m.spawnPracticeBot(UUID.randomUUID(), 2, "11063", SourceRoomUnitBanks.forms(11063, 11), new Vec3(c.ax - 4, c.ay, c.az + 14), 180f);
            var e2 = m.spawnPracticeBot(UUID.randomUUID(), 2, "14004", SourceRoomUnitBanks.forms(14004, 11), new Vec3(c.ax + 4, c.ay, c.az + 14), 180f);
            if (me == null || ally == null || e1 == null || e2 == null) throw new IllegalStateException("AI match seats denied");
            c.register("me", me); c.register("ally", ally); c.register("e1", e1); c.register("e2", e2);
            c.mount(p, me);
            if (!m.start()) throw new IllegalStateException("AI match start denied");
        }, (c, t) -> {
            c.topUp(t, "me", "ally", "e1", "e2");
            pilot(c, t, nearestEnemy(c, "e1", "e2"), 600);
            return t >= 1000;
        }).warm(40));
    }

    /** Continuous fights, not a montage of isolated weapon clicks. Cuts in the
     * review recipe occur between entire takes, never mid-attack. No refill,
     * direct damage, forced idle or artificial cooldown changes in the take. */
    static List<Scene> continuous() {
        var player=scene("player-duel",(p,level,floor,c)->{
            c.centre(floor);var match=new SourceAiMatchController(level,240,2);c.match=match;
            match.enablePracticeSpecials();
            var me=match.spawn(p.getUUID(),1,"10001",SourceRoomUnitBanks.forms(10001,11),new Vec3(c.ax,c.ay,c.az-10),0);
            var enemy=match.spawnPracticeBot(UUID.randomUUID(),2,"11063",SourceRoomUnitBanks.forms(11063,11),new Vec3(c.ax,c.ay,c.az+10),180);
            if(me==null||enemy==null)throw new IllegalStateException("continuous duel admission failed");
            c.register("me",me);c.register("enemy",enemy);c.mount(p,me);
            // Starting fixture only; later SP is earned by normal contact.
            me.setSourceSpForTest(30000);enemy.setSourceSpForTest(30000);
            // Do not let bots consume the opening skill during resource warm-up.
        },(c,t)->{
            if(!c.startContinuousMatch())return false;
            if(t<1260)adaptivePilot(c,t,"enemy");
            return c.finishContinuous(t);
        }).warm(40);
        var spectator=scene("spectator-2v2",(p,level,floor,c)->{
            c.centre(floor);var match=new SourceAiMatchController(level,240,4);c.match=match;
            match.enablePracticeSpecials();
            String[] names={"a","b","x","y"},units={"17025","10001","11063","14004"};
            for(int i=0;i<4;i++) {
                int team=i<2?1:2;float heading=i<2?0:180;
                var actor=match.spawnPracticeBot(UUID.randomUUID(),team,units[i],SourceRoomUnitBanks.forms(Integer.parseInt(units[i]),11),
                        new Vec3(c.ax+(i%2==0?-4:4),c.ay,c.az+(i<2?-12:12)),heading);
                if(actor==null)throw new IllegalStateException("continuous 2v2 admission failed");
                c.register(names[i],actor);actor.setSourceSpForTest(30000);
            }
            p.setGameMode(GameType.SPECTATOR);p.teleportTo(c.ax+20,c.ay+8,c.az-20);
            // Establish the exact final camera before recording phase2 can
            // render its first frame. Match start remains later/asynchronous.
            c.camera(c.ax+16,c.ay+8,c.az,c.ax,c.ay+1.4,c.az);
        },(c,t)->{
            // One locked observer shot for the whole fight. Do not track an
            // actor, orbit, zoom, or cut away during an attack or respawn.
            // This override never replaces a mounted player's aiming ray.
            c.camera(c.ax+16,c.ay+8,c.az,c.ax,c.ay+1.4,c.az);
            if(!c.startContinuousMatch())return false;
            return c.finishContinuous(t);
        }).hideGui().warm(40);
        return List.of(player,spectator);
    }

    /** State-aware original keys. Selection waits for idle; input stays held
     * through the authored attack/continuation instead of a fixed tick cut. */
    private static void adaptivePilot(Ctx c,int tick,String targetName) {
        var g=c.mech();var target=c.e(targetName);var o=mc().options;
        if(g==null||target==null||!g.isAlive()) {c.attack(false);return;}
        c.aimThroughCamera(targetName,.8);
        if(g.getLockedTargetId()<0&&tick%20==0)c.lock();
        var state=g.getSyncedAttackFsmState();
        if(dev.capsulearena.combat.AttackFSM.isSpecialState(state)
                ||state==dev.capsulearena.combat.AttackState.HURT_FLINCH
                ||state==dev.capsulearena.combat.AttackState.KNOCKDOWN
                ||state==dev.capsulearena.combat.AttackState.SPECIAL_HURT) {
            c.attack(false);c.release(o.keyUp);c.release(o.keyDown);c.release(o.keyLeft);c.release(o.keyRight);return;
        }
        if(state==dev.capsulearena.combat.AttackState.IDLE) {
            int slot=1;
            double contact=g.getBbWidth()+target.getBbWidth();
            if(g.distanceTo(target)<=contact)slot=0;
            if(g.getSyncedWeaponHudAmmoCurrent(1)<=0&&g.getSyncedWeaponHudAmmoMax(1)>0)slot=2;
            var special=g.getAttackFSM().getWeaponSlot(3);
            if(g.getSourceSp()>=dev.capsulearena.combat.SourceSpSystem.SPECIAL_REQUIRED_SP
                    &&special!=null&&special.isEnabled()
                    &&special.getSpecialAttackFamily()!=dev.capsulearena.combat.SpecialAttackFamily.NONE
                    &&g.distanceTo(target)<=g.getSourceEffectiveWeaponRange(special))slot=3;
            if(g.getWeaponSlot()!=slot){c.attack(false);c.slot(slot);return;}
        }
        c.attack(true);
        if(g.getWeaponSlot()==0) {
            c.release(o.keyLeft);c.release(o.keyRight);c.release(o.keyDown);
            if(g.distanceTo(target)>g.getBbWidth()+target.getBbWidth())c.press(o.keyUp);else c.release(o.keyUp);
        } else if(g.getWeaponSlot()!=3) {
            c.release(o.keyUp);c.release(o.keyDown);
            if((tick/80)%2==0){c.release(o.keyLeft);c.press(o.keyRight);}else{c.release(o.keyRight);c.press(o.keyLeft);}
        } else {c.release(o.keyUp);c.release(o.keyLeft);c.release(o.keyRight);}
    }
}
