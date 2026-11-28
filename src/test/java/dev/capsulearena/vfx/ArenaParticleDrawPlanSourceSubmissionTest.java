package dev.capsulearena.vfx;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Pure production-admission metrics. Actual effect scale conversion,
 * GL submission and framebuffer pixels remain client-only evidence. */
class ArenaParticleDrawPlanSourceSubmissionTest {
    private static ArenaLiveParticle alive(float size,float alpha){
        var p=new ArenaLiveParticle();p.alive=true;p.sizeX=p.sizeY=p.sizeZ=size;p.colorA=alpha;return p;
    }
    @Test void literalTinyWorldDimensionsAtTheOldBoundaryStillSubmit(){
        var p=alive(2.0e-6f,1);var m=metrics(p);
        assertEquals(1,m.liveParticles());assertEquals(1.0e-6f,m.maximumHalfExtent());
        assertEquals(1,metrics(alive(2.5e-7f,1)).liveParticles());
    }
    @Test void zeroDimensionsDoNotSuppressAliveNativeCallback(){
        var m=metrics(alive(0,1));assertEquals(1,m.liveParticles());assertEquals(0,m.maximumHalfExtent());
    }
    @Test void alphaZeroAndAlphaRef255CannotBecomeCpuSubmissionGates(){
        var p=alive(1,0);assertEquals(1,metrics(p).liveParticles());assertEquals(0,metrics(p).maximumVertexAlpha());
        // Alpha test/ref are deliberately absent from native submission args.
        assertEquals(1,metrics(alive(1,1)).liveParticles());
        // Renderer-owned alphaRef255 remains a GPU state. A source contract
        // guards that it never re-enters this pure CPU admission plan.
        try{
            var source=java.nio.file.Files.readString(java.nio.file.Path.of("src/main/java/dev/capsulearena/vfx/ArenaParticleDrawPlan.java"));
            assertFalse(source.contains("alphaRef"));assertFalse(source.contains("alphaFloor"));
        }catch(java.io.IOException error){throw new AssertionError(error);}
    }
    @Test void nonFiniteWordsAreDiagnosedWithoutNormalizationOrHiddenDiscard(){
        var p=alive(Float.NaN,Float.POSITIVE_INFINITY);var m=metrics(p);
        assertEquals(1,m.liveParticles());assertEquals(1,m.nonFiniteSizeParticles());assertEquals(1,m.nonFiniteAlphaParticles());
        assertTrue(Float.isNaN(p.sizeX));assertEquals(Float.POSITIVE_INFINITY,p.colorA);
    }
    @Test void onlyDeadParticlesAreExcludedFromTheNativeMetrics(){
        var p=alive(1,1);p.alive=false;assertEquals(0,metrics(p).liveParticles());
    }
    private static ArenaParticleDrawPlan.SubmissionMetrics metrics(ArenaLiveParticle p){
        return ArenaParticleDrawPlan.nativeSubmissionMetrics(new ArenaLiveParticle[]{p},ArenaEmitterDef.EmitterType.SPRITE);
    }
}
