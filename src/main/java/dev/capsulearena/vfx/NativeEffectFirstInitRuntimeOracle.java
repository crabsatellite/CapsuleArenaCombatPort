package dev.capsulearena.vfx;

import dev.capsulearena.content.ContentIdentity;
import net.minecraft.world.phys.Vec3;
import java.nio.file.Files;
import java.nio.file.Path;
import java.io.ByteArrayInputStream;
import java.util.List;

/** Production CEffect/emitters on literal resources in GameTest, not GL/visual parity. */
public final class NativeEffectFirstInitRuntimeOracle {
    private static final List<String> RESOURCES=List.of("0256","2688","0108","0089","0024","1808","2127","2616","2624");
    private NativeEffectFirstInitRuntimeOracle(){}
    /** Explicit logical-call boundary, including a suppressed later render.
     * Current BFD450 enters Init before reading timer+14 or checking lifetime;
     * Init's .001 TruthUpdate can therefore latch Mode1 before visible draw.
     * These are supplied POD fixtures, not original scene-scheduling/pixels. */
    public static int verifyLogicalInitBeforeSuppressedTraversal(){
        int cases=0;
        for(boolean hidden:new boolean[]{true,false}){
            var emitter=ArenaEmitterDef.builder().maxParticles(1).automaticInitialSpawning(false)
                    .initialParticlesPerSecond(1000).particlesPerSecond(0).lifetimeMin(100).lifetimeMax(100)
                    .autoReset(false).autoDestroy(false).respawnDeadParticles(false)
                    .textureName("fxrs\\0022.txr").build();
            var def=ArenaEffectDef.builder().sourcePath("explicit-logical-init-before-queue")
                    .addEmitter(emitter).trailerFlag39(1).build();
            Vec3 cachedParent=new Vec3(11,12,13),laterParent=new Vec3(21,22,23);
            var effect=new ArenaEffect(-2000-cases,-1,def,cachedParent);
            if(hidden)effect.setSourceChildRenderAdmission(false);
            else effect.setSourceOpacity(0);
            effect.advanceRenderFrame(.05f);
            require(effect.isSourceInitialized(),"logical Update must initialize before suppressed traversal hidden="+hidden);
            require(effect.getFirstTruthUpdateSnapshot()!=null
                    &&Float.floatToIntBits(effect.getFirstTruthUpdateSnapshot().seconds())==0x3A83126F,
                    "logical first Init lost exact .001 TruthUpdate");
            require(Math.abs(effect.getSourceLogicalLifetimeSeconds()-.05f)<1e-7,
                    "logical timer must advance AFTER Init resets +128");
            require(Math.abs(effect.getElapsedTime()-.001f)<1e-7,
                    "suppressed traversal performed ordinary render TruthUpdate");
            require(effect.activeParticleCount()==1,"logical .001 failed to create supplied live particle");
            require(!effect.wasSourceRenderQueueEntered()&&!effect.isRenderEnabled()
                    &&ArenaParticleDrawPlan.compile(List.of(effect)).batches().isEmpty(),
                    "hidden or zero-opacity first Init leaked a production draw submission");
            var first=effect.getFirstTruthUpdateSnapshot();
            effect.setPosition(laterParent);
            effect.setSourceChildRenderAdmission(true);effect.setSourceOpacity(1);
            effect.advanceRenderFrame(.01f);
            require(effect.getFirstTruthUpdateSnapshot()==first,"later visible frame replayed one-time Init");
            require(effect.getInterpolatedPosition(1).equals(cachedParent),
                    "Mode1 failed to retain first logical Init sample before later visible render");
            require(Math.abs(effect.getSourceLogicalLifetimeSeconds()-.06f)<1e-7,
                    "later logical timer was reset by delayed Init");
            require(effect.wasSourceRenderQueueEntered()&&effect.isRenderEnabled()
                    &&ArenaParticleDrawPlan.compile(List.of(effect)).totalNativeSubmissionParticles()==1,
                    "later admitted live particle never reached production draw plan");
            cases++;
        }
        return cases;
    }
    public static Result verify(Path root)throws Exception{
        int cases=0,emitters=0;
        for(String source:RESOURCES)for(int seed:List.of(1,7,0xdeadbeef)){
            var def=ZfxParser.parse(new ByteArrayInputStream(Files.readAllBytes(root.resolve(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/fxrs/")+source+".zfx"))),source+".zfx");
            var random=new SourceCrtRandom(seed);var reference=new SourceCrtRandom(seed);
            var effect=new ArenaEffect(-cases-1,-1,def,Vec3.ZERO,random);
            require(random.state()==seed&&!effect.isSourceInitialized(),"constructor consumed RNG/first init "+source);
            for(var em:effect.getEmitters())require(!em.isSourceInitialized()&&em.getSourceResetCount()==0,"emitter eager Reset "+source);
            var offset=reference.vector(def.sourceAutoResetEmitterOffsetRange);float countdown=reference.range(def.sourceAutoResetTimeRange[0],def.sourceAutoResetTimeRange[1]);
            effect.advanceSourceLogicalLifetime(3.5f);effect.tick(.01f);
            var trace=effect.getFirstTruthUpdateSnapshot();
            require(trace!=null&&effect.isSourceInitialized()&&Float.floatToIntBits(trace.seconds())==0x3A83126F,"missing literal first .001 "+source);
            require(effect.getSourceLogicalLifetimeSeconds()==0,"first native logical clock not reset "+source);
            require(trace.initialization().randomBefore()==seed&&trace.initialization().randomAfterRanges()==reference.state(),"effect-before-emitter range RNG order "+source);
            require(trace.initialization().offset().equals(offset)&&trace.initialization().countdown()==countdown,"effect first common ranges not consumed "+source);
            require(trace.emitters().size()==def.emitters.size(),"first-update emitter topology differs");
            for(var em:trace.emitters()){
                require(em.initialized()&&em.resets()==1&&Math.abs(em.elapsed()-.001f)<1e-8,"first emitter lazy Init/Reset/.001 differs "+source);
                if(!em.particleUpdateDeltas().isEmpty())require(Float.floatToIntBits(em.particleUpdateDeltas().getLast())==0x3A83126F,"first ordinary particle update is not .001 "+source);
                emitters++;
            }
            int after=random.state();float elapsed=effect.getElapsedTime();effect.initializeSourceControllerIfNeeded();
            require(random.state()==after&&effect.getElapsedTime()==elapsed&&effect.getFirstTruthUpdateSnapshot()==trace,"latched init replayed "+source);
            effect.resetSourceController();effect.initializeSourceControllerIfNeeded();require(effect.getFirstTruthUpdateSnapshot()==trace,"Reset cleared native init latch");
            effect.forcedRestoreSourceController();effect.initializeSourceControllerIfNeeded();require(effect.getFirstTruthUpdateSnapshot()==trace,"ForcedRestore cleared native init latch");cases++;
        }
        var definition=ArenaEffectDef.builder().sourcePath("explicit-hidden-first-init-fixture").build();
        var parked=new ArenaEffect(-1000,-1,definition,Vec3.ZERO);parked.setSourceModelParked(true);parked.tick(.05f);
        require(!parked.isSourceInitialized(),"parked model eagerly initialized child");parked.setSourceModelParked(false);parked.tick(.01f);require(parked.isSourceInitialized(),"unpark did not initialize child");
        var hidden=new ArenaEffect(-1001,-1,definition,Vec3.ZERO);hidden.setSourceChildRenderAdmission(false);hidden.advanceRenderFrame(.05f);
        require(hidden.isSourceInitialized()&&Math.abs(hidden.getElapsedTime()-.001f)<1e-7
                &&Math.abs(hidden.getSourceLogicalLifetimeSeconds()-.05f)<1e-7,
                "hidden child must Init .001 logically without ordinary render simulation");
        var hiddenInit=hidden.getFirstTruthUpdateSnapshot();
        hidden.setSourceChildRenderAdmission(true);hidden.advanceRenderFrame(.01f);
        require(hidden.getFirstTruthUpdateSnapshot()==hiddenInit&&Math.abs(hidden.getSourceLogicalLifetimeSeconds()-.06f)<1e-7,
                "later admitted child replayed Init or reset its logical timer");
        return new Result(cases,RESOURCES.size(),emitters,true,true);
    }
    private static void require(boolean value,String reason){if(!value)throw new IllegalStateException(reason);}
    /** Legacy receipt field means hidden ordinary-render deferred and parked
     * owner call deferred; hidden logical Init is explicitly NOT deferred. */
    public record Result(int cases,int literalResources,int firstUpdatedEmitters,boolean noResetReplay,boolean hiddenAndParkedDeferred){}
}
