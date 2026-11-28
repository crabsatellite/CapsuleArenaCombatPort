package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.*;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.battle.SourceBattleLifeRuntime;
import dev.capsulearena.battle.SourceLeaderMatchController;
import dev.capsulearena.client.hud.ArenaUnitHealthRenderer;
import dev.capsulearena.entity.UnitEntity;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Five actual GPU before/after captures in one world: full/damaged HP,
 * viewport changes and partially overlapping native displays.
 * Contact uses the production damage admission, not a UI setter.
 * Does not claim original pixels or physical-input firing (recorded separately). */
public final class ArenaUnitHealthClientTest implements ArenaUnitHealthRenderer.Observer {
    public static final String SCENARIO="runtime_render_unit_health";
    private static final ArenaUnitHealthClientTest OBSERVER=new ArenaUnitHealthClientTest();
    private static final int[][] SIZES={{1280,720,2},{1280,720,2},{1280,960,3},{1600,720,3},{1600,720,3}};
    private static final List<JsonObject> CAPTURES=new ArrayList<>(),ARTIFACTS=new ArrayList<>();
    private static SourceLeaderMatchController match;
    private static int ownerId,allyId,enemyId,largeId,stage,ticks,sample,failures,oldWidth,oldHeight,oldScale;
    private static float initialEnemyHp,damagedEnemyHp,oldYaw,oldPitch;
    private static boolean saved,requested,restoring,done,closed;
    private static Vec3 oldPosition;
    private static GameType oldType;
    private static CompletableFuture<Void> work;
    private static NativeImage before;
    private static Matrix4f projection;
    private static JsonObject frameContext;
    private static List<ArenaUnitHealthRenderer.Draw> frameDraws=List.of();
    private static Path output;
    private static long removalFence;
    private static long ownedRemovalObservedFence=-1;
    private static NativeImage atlas;
    private static Vec3 overlapPosition;
    // 6872DB..6872E5/687379: zero frame pivot. 678671: live fill
    // pivot (-44,-4), width 89*HP/max and height 15 inside a 136x32 frame.
    private static final double ALIGNMENT_EPSILON=0.0025;
    private static final double BILLBOARD_PLANE_EPSILON=0.000001;
    private ArenaUnitHealthClientTest() {}
    public static List<JsonObject> artifacts() { return List.copyOf(ARTIFACTS); }
    public static void resetForBatch() {
        match=null;stage=ticks=sample=failures=0;saved=requested=restoring=done=closed=false;work=null;
        CAPTURES.clear();ARTIFACTS.clear();frameDraws=List.of();ArenaUnitHealthRenderer.setObserver(null);
        ownedRemovalObservedFence=-1;
    }
    private static net.minecraft.server.level.ServerPlayer pilot() {
        var m=Minecraft.getInstance();return m.getSingleplayerServer().getPlayerList().getPlayer(m.player.getUUID());
    }
    private static CompletableFuture<Void> server(Runnable action) {
        var f=new CompletableFuture<Void>();Minecraft.getInstance().getSingleplayerServer().execute(()->{
            try { action.run();f.complete(null); } catch(Throwable t) { f.completeExceptionally(t); }
        });return f;
    }
    private static void require(boolean value,String message) { if(!value)throw new IllegalStateException(message); }
    private static UnitEntity entity(int id) { return (UnitEntity)Minecraft.getInstance().level.getEntity(id); }
    private static void next() { stage++;ticks=0;work=null; }
    private static void arrange() {
        var m=Minecraft.getInstance();var size=SIZES[sample];
        m.options.guiScale().set(size[2]);m.getWindow().setWindowed(size[0],size[1]);m.resizeDisplay();
        ArenaUnitHealthRenderer.setObserver(OBSERVER);requested=false;ticks=0;
    }
    private static boolean viewportReady() {
        var m=Minecraft.getInstance();var size=SIZES[sample];
        return m.getMainRenderTarget().width==size[0] && m.getMainRenderTarget().height==size[1]
                && m.getWindow().getWidth()==size[0] && m.getWindow().getHeight()==size[1]
                && m.options.guiScale().get()==size[2] && m.getWindow().getGuiScale()==size[2];
    }
    public static Integer tick() {
        if(done)return failures;var m=Minecraft.getInstance();
        try {
            if(++ticks>300)throw new IllegalStateException("HP display stage timeout "+stage);
            if(restoring) {
                if(work!=null && work.isDone()) { work.join();if(m.player.getVehicle()==null
                        && m.getWindow().getWidth()==oldWidth && m.getWindow().getHeight()==oldHeight
                        && m.options.guiScale().get()==oldScale)return finish(true); }
                return null;
            }
            switch(stage) {
                case 0 -> {
                    if(m.screen!=null || m.getOverlay()!=null)return null;
                    if(work==null) {
                        oldWidth=m.getWindow().getWidth();oldHeight=m.getWindow().getHeight();oldScale=m.options.guiScale().get();
                        output=root().resolve(("run/"+ContentIdentity.researchPrefix()+"tests/unit-health-")+UUID.randomUUID());Files.createDirectories(output);
                        work=server(()->{
                            var p=pilot();require(p.getVehicle()==null,"HP display clean pilot");
                            oldPosition=p.position();oldYaw=p.getYRot();oldPitch=p.getXRot();oldType=p.gameMode.getGameModeForPlayer();saved=true;
                            p.setGameMode(GameType.CREATIVE);p.setYRot(0);p.setXRot(0);
                            match=new SourceLeaderMatchController(p.serverLevel(),90,4,1);
                            var life=new SourceBattleLifeRuntime.UnitCarrier(3,65535,3,1001);
                            var owner=match.spawn(p.getUUID(),1,"10001",life,oldPosition,0);
                            var ally=match.spawn(UUID.randomUUID(),1,"10001",life,oldPosition.add(-12,0,45),180);
                            var enemy=match.spawn(UUID.randomUUID(),2,"11063",life,oldPosition.add(0,0,45),180);
                            var large=match.spawn(UUID.randomUUID(),2,"10043",life,oldPosition.add(18,0,70),180);
                            require(owner!=null&&ally!=null&&enemy!=null&&large!=null,"HP four source actors");
                            ownerId=owner.getId();allyId=ally.getId();enemyId=enemy.getId();largeId=large.getId();initialEnemyHp=enemy.getHealth();
                            for(var g:List.of(owner,ally,enemy,large)) { g.setNoAi(true);g.setNoGravity(true); }
                            require(p.startRiding(owner,true)&&match.start(),"HP natural mount/match");
                        });return null;
                    }
                    if(!work.isDone())return null;work.join();next();
                }
                case 1 -> {
                    if(!(m.player.getVehicle() instanceof UnitEntity) || entity(allyId)==null || entity(enemyId)==null || entity(largeId)==null)return null;
                    if(!entity(allyId).isAlliedTo(entity(ownerId)) || entity(enemyId).isAlliedTo(entity(ownerId)))return null;
                    if(ticks<70)return null;
                    arrange();next();
                }
                case 2 -> {
                    if(CAPTURES.size()<=sample) { if(ticks>=8 && viewportReady())requested=true;return null; }
                    require(CAPTURES.get(sample).get("passed").getAsBoolean(),"HP actual framebuffer failed sample "+sample);
                    if(sample==0) {
                        work=server(()->{
                            var enemy=(UnitEntity)pilot().serverLevel().getEntity(enemyId);
                            var owner=(UnitEntity)pilot().serverLevel().getEntity(ownerId);
                            enemy.getAttackFSM().getGuardSystem().restoreCapacity(0);
                            owner.applySourceProjectileHit(enemy,41002);damagedEnemyHp=enemy.getHealth();
                            require(damagedEnemyHp>0&&damagedEnemyHp<initialEnemyHp,"real contact did not reduce HP");
                        });stage=3;ticks=0;return null;
                    }
                    if(++sample<SIZES.length) {
                        arrange();
                        if(sample==4) {
                            var draws=ArenaUnitHealthRenderer.lastDraws();
                            var ad=draws.stream().filter(d->d.entityId()==enemyId&&d.quad().part().equals("frame")).findFirst().orElseThrow();
                            var bd=draws.stream().filter(d->d.entityId()==largeId&&d.quad().part().equals("frame")).findFirst().orElseThrow();
                            var a=ad.quad();var b=bd.quad();
                            var left=a.corners().get(0);var other=b.corners().get(0);var edge=a.corners().get(3);
                            var forward=m.gameRenderer.getMainCamera().getLookVector();
                            float offsetDifference=(bd.sourceDepth()-bd.modelOriginDepth())-(ad.sourceDepth()-ad.modelOriginDepth());
                            require(Math.abs(offsetDifference)>1,"overlap models need distinct native anchor offsets");
                            // Half the measured offset difference makes live model-origin
                            // and anchored-depth orders opposite. The fixture is recorded.
                            double depthSeparation=offsetDifference/80.0;
                            var shift=new Vec3(left.x()-other.x()+(edge.x()-left.x())*.5,
                                    left.y()-other.y()+(edge.y()-left.y())*.5,
                                    left.z()-other.z()+(edge.z()-left.z())*.5)
                                    .add(forward.x*depthSeparation,forward.y*depthSeparation,forward.z*depthSeparation);
                            // Explicit static UI fixture; not gameplay locomotion or a production offset.
                            overlapPosition=entity(largeId).position().add(shift);
                            work=server(()->{var g=(UnitEntity)pilot().serverLevel().getEntity(largeId);g.setPos(overlapPosition);});stage=6;
                        }
                        return null;
                    }
                    work=server(()->{
                        var enemy=(UnitEntity)pilot().serverLevel().getEntity(enemyId);
                        var owner=(UnitEntity)pilot().serverLevel().getEntity(ownerId);
                        // Explicit near-death fixture, then the actual source contact.
                        enemy.setHealth(.04f);owner.applySourceProjectileHit(enemy,41002);
                        require(!enemy.isAlive(),"source contact did not destroy HP target");
                    });stage=4;ticks=0;
                }
                case 3 -> {
                    if(!work.isDone())return null;work.join();
                    if(entity(enemyId)==null || Math.abs(entity(enemyId).getHealth()-damagedEnemyHp)>.001f)return null;
                    sample=1;arrange();stage=2;
                }
                case 4 -> {
                    if(!work.isDone())return null;work.join();
                    if(entity(enemyId)!=null && entity(enemyId).isAlive()&&!entity(enemyId).isSourceRespawning())return null;
                    if(ArenaUnitHealthRenderer.lastDraws().stream().anyMatch(d->d.entityId()==enemyId))return null;
                    ArenaUnitHealthRenderer.setObserver(null);work=server(()->match.close());removalFence=ArenaUnitHealthRenderer.completedPasses();stage=5;ticks=0;
                }
                case 5 -> {
                    if(!work.isDone())return null;work.join();
                    if(m.player.getVehicle()!=null || m.level.getEntity(ownerId)!=null || m.level.getEntity(allyId)!=null
                            || m.level.getEntity(enemyId)!=null || m.level.getEntity(largeId)!=null)return null;
                    if(ownedRemovalObservedFence<0){ownedRemovalObservedFence=ArenaUnitHealthRenderer.completedPasses();return null;}
                    if(ArenaUnitHealthRenderer.completedPasses()<=ownedRemovalObservedFence)return null;
                    require(ArenaUnitHealthRenderer.lastDraws().stream().noneMatch(d->
                            d.entityId()==ownerId||d.entityId()==allyId||d.entityId()==enemyId||d.entityId()==largeId),
                            "closed owned actors left HP render work");closed=true;cleanup();
                }
                case 6 -> {
                    if(!work.isDone())return null;work.join();
                    if(ticks<10 || !entity(largeId).position().closerThan(overlapPosition,.03))return null;
                    stage=2;ticks=0;
                }
            }
            return null;
        } catch(Throwable t) {
            failures++;CapsuleArena.LOGGER.error("[ArenaUnitHealthClientTest] stage={}",stage,t);
            if(restoring || (!saved && match==null))return finish(false);cleanup();return null;
        }
    }
    @Override public void beforeDraw(Matrix4f view,Matrix4f project,List<ArenaUnitHealthRenderer.Draw> draws) {
        if(!requested || before!=null)return;
        projection=new Matrix4f(project).mul(view);frameDraws=draws;
        frameContext=new JsonObject();frameContext.add("clipFromCameraRelativeWorld",new Gson().toJsonTree(projection.get(new float[16])));
        frameContext.add("cameraPosition",new Gson().toJsonTree(Minecraft.getInstance().gameRenderer.getMainCamera().getPosition()));
        frameContext.add("cameraForward",new Gson().toJsonTree(Minecraft.getInstance().gameRenderer.getMainCamera().getLookVector()));
        before=Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget());
    }
    private record Rect(ArenaUnitHealthRenderer.Draw draw,double x,double y,double width,double height) {}
    private record AlignmentCheck(boolean aligned,JsonArray witnesses) {}
    private static List<Rect> projected(int width,int height) {
        var result=new ArrayList<Rect>();
        for(var d:frameDraws) {
            var points=new ArrayList<Vector4f>();
            for(var p:d.quad().corners()) {
                var v=new Vector4f((float)p.x(),(float)p.y(),(float)p.z(),1).mul(projection);
                if(v.w<=0){points.clear();break;}v.div(v.w);points.add(v);
            }
            if(points.size()!=4)continue;
            double x=(points.get(0).x+1)*width/2.,y=(1-points.get(0).y)*height/2.;
            double w=(points.get(3).x-points.get(0).x)*width/2.,h=(points.get(0).y-points.get(1).y)*height/2.;
            require(w>0&&h>0,"HP native billboard is mirrored or degenerate");
            result.add(new Rect(d,x,y,w,h));
        }
        return result;
    }
    private static Vec3 vector(dev.capsulearena.hud.SourceUnitHealthDisplay.Point from,
                               dev.capsulearena.hud.SourceUnitHealthDisplay.Point to) {
        return new Vec3(to.x()-from.x(),to.y()-from.y(),to.z()-from.z());
    }
    private static double billboardPlaneError(Rect frame,Rect fill) {
        var fc=frame.draw.quad().corners();var origin=fc.get(0);
        Vec3 right=vector(origin,fc.get(3)),down=vector(origin,fc.get(1)),normal=right.cross(down);
        double normalLength=normal.length(),scale=Math.max(right.length(),down.length());
        if(normalLength<=1e-12||scale<=1e-12)return Double.POSITIVE_INFINITY;
        double error=0;
        for(var point:fill.draw.quad().corners()) {
            Vec3 offset=new Vec3(point.x()-origin.x(),point.y()-origin.y(),point.z()-origin.z());
            error=Math.max(error,Math.abs(offset.dot(normal))/normalLength/scale);
        }
        return error;
    }
    private static double parallelError(Vec3 expected,Vec3 actual) {
        double lengths=expected.length()*actual.length();
        if(lengths<=1e-12||expected.dot(actual)<=0)return Double.POSITIVE_INFINITY;
        return expected.cross(actual).length()/lengths;
    }
    private static double billboardAxisError(Rect frame,Rect fill) {
        var fc=frame.draw.quad().corners();var ic=fill.draw.quad().corners();
        return Math.max(parallelError(vector(fc.get(0),fc.get(3)),vector(ic.get(0),ic.get(3))),
                parallelError(vector(fc.get(0),fc.get(1)),vector(ic.get(0),ic.get(1))));
    }
    /** Independent source-constant oracle. Expected values come from the
     * original producer, not SourceUnitHealthDisplay.compile. */
    private static AlignmentCheck frameFillAlignment(List<Rect> rects) {
        boolean aligned=true;var witnesses=new JsonArray();
        for(int id:new int[]{allyId,enemyId,largeId}) {
            Rect frame=rects.stream().filter(r->r.draw.entityId()==id&&r.draw.quad().part().equals("frame")).findFirst().orElse(null);
            Rect fill=rects.stream().filter(r->r.draw.entityId()==id&&r.draw.quad().part().equals("fill")).findFirst().orElse(null);
            var witness=new JsonObject();witness.addProperty("entityId",id);
            witness.addProperty("framePresent",frame!=null);witness.addProperty("fillPresent",fill!=null);
            if(frame==null||fill==null) {
                witness.addProperty("aligned",false);aligned=false;witnesses.add(witness);continue;
            }
            double hpRatio=Math.max(0,Math.min(1,fill.draw.hp()/fill.draw.maxHp()));
            double actualLeft=(fill.x-frame.x)/frame.width,actualDown=(fill.y-frame.y)/frame.height;
            double actualWidth=fill.width/frame.width,actualHeight=fill.height/frame.height;
            double expectedLeft=44d/136d,expectedDown=4d/32d;
            double expectedWidth=89d/136d*hpRatio,expectedHeight=15d/32d;
            double planeError=billboardPlaneError(frame,fill),axisError=billboardAxisError(frame,fill);
            boolean finite=Double.isFinite(actualLeft)&&Double.isFinite(actualDown)
                    &&Double.isFinite(actualWidth)&&Double.isFinite(actualHeight);
            boolean inside=finite&&actualLeft>=-ALIGNMENT_EPSILON&&actualDown>=-ALIGNMENT_EPSILON
                    &&actualLeft+actualWidth<=1+ALIGNMENT_EPSILON
                    &&actualDown+actualHeight<=1+ALIGNMENT_EPSILON;
            boolean sameSnapshot=frame.draw.unitId().equals(fill.draw.unitId())
                    &&Math.abs(frame.draw.hp()-fill.draw.hp())<=.0001f
                    &&Math.abs(frame.draw.maxHp()-fill.draw.maxHp())<=.0001f;
            boolean itemAligned=finite&&inside&&sameSnapshot
                    &&Math.abs(actualLeft-expectedLeft)<=ALIGNMENT_EPSILON
                    &&Math.abs(actualDown-expectedDown)<=ALIGNMENT_EPSILON
                    &&Math.abs(actualWidth-expectedWidth)<=ALIGNMENT_EPSILON
                    &&Math.abs(actualHeight-expectedHeight)<=ALIGNMENT_EPSILON
                    &&planeError<=BILLBOARD_PLANE_EPSILON&&axisError<=BILLBOARD_PLANE_EPSILON;
            witness.addProperty("unitId",fill.draw.unitId());witness.addProperty("hpRatio",hpRatio);
            witness.addProperty("actualLeftInFrameWidths",actualLeft);witness.addProperty("expectedLeftInFrameWidths",expectedLeft);
            witness.addProperty("actualDownInFrameHeights",actualDown);witness.addProperty("expectedDownInFrameHeights",expectedDown);
            witness.addProperty("actualWidthInFrameWidths",actualWidth);witness.addProperty("expectedWidthInFrameWidths",expectedWidth);
            witness.addProperty("actualHeightInFrameHeights",actualHeight);witness.addProperty("expectedHeightInFrameHeights",expectedHeight);
            witness.addProperty("insideFrame",inside);witness.addProperty("sameHealthSnapshot",sameSnapshot);
            if(Double.isFinite(planeError))witness.addProperty("normalizedPlaneError",planeError);
            else witness.addProperty("normalizedPlaneError","non-finite");
            if(Double.isFinite(axisError))witness.addProperty("parallelAxisError",axisError);
            else witness.addProperty("parallelAxisError","non-finite");
            witness.addProperty("aligned",itemAligned);witnesses.add(witness);aligned&=itemAligned;
        }
        return new AlignmentCheck(aligned,witnesses);
    }
    /** Replay only the sampled source atlas blend for a pixel, not the game.
     * An omitted quad counterfactual distinguishes fill ink from the overlapping
     * frame. A missing fill cannot pass merely because the frame changed RGB. */
    private static double[] composite(int base,double x,double y,List<Rect> rects,Rect omitted) {
        double[] rgb={base&255,(base>>>8)&255,(base>>>16)&255};
        for(var r:rects) {
            if(r==omitted || x<r.x || y<r.y || x>=r.x+r.width || y>=r.y+r.height)continue;
            if(Math.min(Math.min(x-r.x,r.x+r.width-x),Math.min(y-r.y,r.y+r.height-y))<1)return null;
            var q=r.draw.quad();double u=(q.u0()+(x-r.x)/r.width*(q.u1()-q.u0()))*atlas.getWidth();
            double v=(q.v0()+(y-r.y)/r.height*(q.v1()-q.v0()))*atlas.getHeight();
            if(Math.abs(u-Math.rint(u))<.02||Math.abs(v-Math.rint(v))<.02)return null;
            int texel=atlas.getPixelRGBA(Math.floorMod((int)Math.floor(u),atlas.getWidth()),Math.floorMod((int)Math.floor(v),atlas.getHeight()));
            double a=((texel>>>24)&255)/255.*((q.argb()>>>24)&255)/255.;if(a<=8/255.)continue;
            int[] tint={(q.argb()>>>16)&255,(q.argb()>>>8)&255,q.argb()&255};
            for(int c=0;c<3;c++)rgb[c]=((texel>>>(c*8))&255)*tint[c]/255.*a+rgb[c]*(1-a);
        }
        return rgb;
    }
    private static Map<String,Integer> partContributions(NativeImage start,NativeImage after,List<Rect> rects)throws Exception {
        if(atlas==null)try(var in=Minecraft.getInstance().getResourceManager().open(
                net.minecraft.resources.ResourceLocation.parse(dev.capsulearena.hud.SourceUnitHealthDisplay.texture()))){atlas=NativeImage.read(in);}
        Map<String,Integer> result=new TreeMap<>();
        for(var r:rects) {
            int matched=0;
            for(int y=Math.max(0,(int)Math.ceil(r.y));y<Math.min(after.getHeight(),(int)Math.floor(r.y+r.height));y+=2)
                for(int x=Math.max(0,(int)Math.ceil(r.x));x<Math.min(after.getWidth(),(int)Math.floor(r.x+r.width));x+=2) {
                    int base=start.getPixelRGBA(x,y),actual=after.getPixelRGBA(x,y);
                    var full=composite(base,x+.5,y+.5,rects,null);var absent=composite(base,x+.5,y+.5,rects,r);
                    if(full==null||absent==null)continue;
                    double difference=0,error=0;
                    for(int c=0;c<3;c++){difference=Math.max(difference,Math.abs(full[c]-absent[c]));error=Math.max(error,Math.abs(full[c]-((actual>>>(8*c))&255)));}
                    if(difference>12&&error<=4)matched++;
                }
            result.put(r.draw.entityId()+"/"+r.draw.quad().part(),matched);
        }
        return result;
    }
    @Override public void afterDraw() {
        if(before==null)return;requested=false;var start=before;before=null;
        try(start;var after=Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())) {
            var rects=projected(after.getWidth(),after.getHeight());
            Map<String,Integer> contributions=partContributions(start,after,rects);
            var alignment=frameFillAlignment(rects);
            boolean pixels=true;for(int id:new int[]{allyId,enemyId,largeId})
                for(String part:List.of("frame","fill")) {
                    // Either part of the two overlapping enemy displays may
                    // legitimately be covered. Samples 0..3 require every part;
                    // this control instead requires the order-sensitive actual
                    // intersection witness below, not a minimum exposed border.
                    if(sample==4 && id!=allyId)continue;
                    pixels&=contributions.getOrDefault(id+"/"+part,0)>=8;
                }
            var fill=frameDraws.stream().filter(d->d.entityId()==enemyId&&d.quad().part().equals("fill")).findFirst().orElseThrow();
            float ratio=(fill.quad().u1()-fill.quad().u0())*1024/89;
            boolean hp=Math.abs(ratio-fill.hp()/fill.maxHp())<.0001f && (sample==0?fill.hp()==initialEnemyHp:fill.hp()==damagedEnemyHp);
            boolean ordered=true;for(int i=1;i<frameDraws.size();i++)ordered&=frameDraws.get(i-1).sourceDepth()>=frameDraws.get(i).sourceDepth();
            boolean overlap=sample!=4,depthOrderInverted=sample!=4;int orderSensitivePixels=0;
            var orderWitness=new JsonArray();
            if(sample==4) {
                var a=rects.stream().filter(r->r.draw.entityId()==enemyId&&r.draw.quad().part().equals("frame")).findFirst().orElseThrow();
                var b=rects.stream().filter(r->r.draw.entityId()==largeId&&r.draw.quad().part().equals("frame")).findFirst().orElseThrow();
                overlap=Math.min(a.x+a.width,b.x+b.width)-Math.max(a.x,b.x)>4
                        && Math.min(a.y+a.height,b.y+b.height)-Math.max(a.y,b.y)>4;
                depthOrderInverted=(a.draw.sourceDepth()-b.draw.sourceDepth())
                        *(a.draw.modelOriginDepth()-b.draw.modelOriginDepth())<0;
                var wrongOrder=new ArrayList<Rect>(rects);
                wrongOrder.sort(Comparator.comparingDouble((Rect r)->r.draw.modelOriginDepth()
                        -(r.draw.quad().part().equals("fill")?1:0)).reversed());
                for(int y=Math.max(0,(int)Math.ceil(Math.max(a.y,b.y)));y<Math.min(after.getHeight(),(int)Math.floor(Math.min(a.y+a.height,b.y+b.height)));y++)
                    for(int x=Math.max(0,(int)Math.ceil(Math.max(a.x,b.x)));x<Math.min(after.getWidth(),(int)Math.floor(Math.min(a.x+a.width,b.x+b.width)));x++) {
                        int base=start.getPixelRGBA(x,y),actual=after.getPixelRGBA(x,y);
                        var correct=composite(base,x+.5,y+.5,rects,null);var wrong=composite(base,x+.5,y+.5,wrongOrder,null);
                        if(correct==null||wrong==null)continue;double delta=0,error=0,wrongError=0;
                        for(int c=0;c<3;c++){delta=Math.max(delta,Math.abs(correct[c]-wrong[c]));error=Math.max(error,Math.abs(correct[c]-((actual>>>(c*8))&255)));wrongError=Math.max(wrongError,Math.abs(wrong[c]-((actual>>>(c*8))&255)));}
                        if(delta>12 && error<=4 && wrongError>8) {
                            orderSensitivePixels++;
                            if(orderWitness.size()<12){var p=new JsonObject();p.addProperty("x",x);p.addProperty("y",y);p.addProperty("actualAbgr",actual);p.add("anchoredExpectedRgb",new Gson().toJsonTree(correct));p.add("modelOriginWrongRgb",new Gson().toJsonTree(wrong));orderWitness.add(p);}
                        }
                    }
            }
            boolean viewport=viewportReady()&&after.getWidth()==SIZES[sample][0]&&after.getHeight()==SIZES[sample][1];
            var pilot = Minecraft.getInstance().player;
            boolean pilotView = pilot != null && pilot.getVehicle() != null && pilot.getVehicle().getId() == ownerId;
            boolean ownerBarSubmitted = frameDraws.stream().anyMatch(draw -> draw.entityId() == ownerId);
            boolean passed=pixels&&hp&&alignment.aligned&&viewport&&ordered&&overlap&&depthOrderInverted
                    &&pilotView&&!ownerBarSubmitted&&(sample!=4||orderSensitivePixels>=8);
            var r=new JsonObject();r.addProperty("sample",sample);r.addProperty("passed",passed);r.addProperty("width",after.getWidth());r.addProperty("height",after.getHeight());
            r.addProperty("sourceFrameFillAligned",alignment.aligned);r.add("alignmentWitnesses",alignment.witnesses);
            r.addProperty("pilotView", pilotView);
            r.addProperty("ownerBarSubmitted", ownerBarSubmitted);
            r.addProperty("alignmentMetric","projected fill/frame ratios from source constants 44/136 left, 4/32 down, (89/136)*HP/max width, 15/32 height; inside one parallel coplanar billboard");
            r.addProperty("requestedViewportApplied",viewport);r.addProperty("nativeQueueOrdered",ordered);r.addProperty("overlapControl",sample==4);r.addProperty("requiredOverlapPresent",overlap);
            r.addProperty("liveOriginVsAnchorOrderInverted",depthOrderInverted);r.addProperty("orderSensitiveIntersectionMatches",orderSensitivePixels);r.add("orderWitnessPixels",orderWitness);
            r.addProperty("pixelMetric","part-omission RGB delta>12 and complete source atlas composite error<=4; not bounding-box change counts");
            r.addProperty("guiScale",Minecraft.getInstance().getWindow().getGuiScale());r.addProperty("liveHpRatio",ratio);
            r.add("frameContext",frameContext);
            r.add("contributions",new Gson().toJsonTree(contributions));r.add("actualDraws",new Gson().toJsonTree(frameDraws));
            var a=output.resolve(sample+"-before.png");var b=output.resolve(sample+"-after.png");start.writeToFile(a);after.writeToFile(b);r.add("before",artifact(a));r.add("after",artifact(b));
            CAPTURES.add(r);CapsuleArena.LOGGER.info("[ArenaUnitHealthClientTest] sample={} passed={} ratio={} aligned={} viewport={} order={} overlap={} pixels={}",sample,passed,ratio,alignment.aligned,viewport,ordered,overlap,contributions);
        } catch(Throwable t) { var r=new JsonObject();r.addProperty("passed",false);r.addProperty("error",t.toString());CAPTURES.add(r); }
    }
    public static void cleanup() {
        ArenaUnitHealthRenderer.setObserver(null);requested=false;if(before!=null) { before.close();before=null; }
        if(atlas!=null){atlas.close();atlas=null;}
        if(restoring || (!saved && match==null))return;restoring=true;ticks=0;var m=Minecraft.getInstance();
        m.options.guiScale().set(oldScale);m.getWindow().setWindowed(oldWidth,oldHeight);m.resizeDisplay();
        work=server(()->{var p=pilot();if(match!=null)match.close();if(saved){p.stopRiding();p.setGameMode(oldType);p.teleportTo(oldPosition.x,oldPosition.y,oldPosition.z);p.setYRot(oldYaw);p.setXRot(oldPitch);}});
    }
    private static Path root() { return Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,".")).toAbsolutePath(); }
    private static JsonObject artifact(Path p)throws Exception {
        var r=new JsonObject();r.addProperty("path",root().relativize(p).toString().replace('\\','/'));
        r.addProperty("sha256",HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(p))));return r;
    }
    private static int finish(boolean clean) {
        if(!clean)failures++;
        try {
            var r=new JsonObject();r.addProperty("scenario",SCENARIO);r.addProperty("passed",failures==0&&clean&&closed&&CAPTURES.size()==5);
            r.addProperty("cleanupPassed",clean);r.addProperty("displayRestored",clean);r.addProperty("closedWorldQueueEmpty",closed);
            r.addProperty("originalPixelParity",false);r.addProperty("realInputFiring",false);r.addProperty("initialHp",initialEnemyHp);r.addProperty("contactDamagedHp",damagedEnemyHp);
            r.add("captures",new Gson().toJsonTree(CAPTURES));var file=output.resolve("unit-health.json");
            Files.writeString(file,new GsonBuilder().setPrettyPrinting().create().toJson(r)+"\n",StandardCharsets.UTF_8);ARTIFACTS.add(artifact(file));
            for(var capture:CAPTURES)for(String key:List.of("before","after"))if(capture.has(key))ARTIFACTS.add(capture.getAsJsonObject(key));
        } catch(Exception e) { failures++;CapsuleArena.LOGGER.error("[ArenaUnitHealthClientTest] receipt",e); }
        done=true;return failures;
    }
}
