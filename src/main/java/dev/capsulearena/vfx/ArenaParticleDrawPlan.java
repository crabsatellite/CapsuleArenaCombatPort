package dev.capsulearena.vfx;

import dev.capsulearena.client.render.TextureResolver;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;

/**
 * Headless draw-eligibility plan shared by GameTest and the GL renderer.
 * A green particle-birth test cannot hide a later texture/visibility skip:
 * only batches emitted here are eligible to reach {@link ArenaEffectRenderer}.
 */
public record ArenaParticleDrawPlan(List<Batch> batches, List<Skipped> skipped) {
    public ArenaParticleDrawPlan {
        batches = Collections.unmodifiableList(new ArrayList<>(batches));
        skipped = Collections.unmodifiableList(new ArrayList<>(skipped));
    }

    public static ArenaParticleDrawPlan compile(Collection<ArenaEffect> effects) {
        List<Batch> batches = new ArrayList<>();
        List<Skipped> skipped = new ArrayList<>();
        for (ArenaEffect effect : effects) {
            if (!effect.isRenderEnabled()) {
                skipped.add(new Skipped(effect.effectId, -1, "effect-render-disabled"));
                continue;
            }
            List<ArenaEmitter> emitters = effect.getEmitters();
            for (int emitterIndex = 0; emitterIndex < emitters.size(); emitterIndex++) {
                ArenaEmitter emitter = emitters.get(emitterIndex);
                // TruthUpdate already certifies that this non-respawning pool
                // is inactive and empty. Retain its handle/reset protocol and
                // the exact skipped record, but do not walk thousands of dead
                // slots every render frame. An initial-delay/reset pool is not
                // inactive and continues through the full eligibility path.
                if (emitter.isSourceInactive() && emitter.getActiveCount() == 0) {
                    skipped.add(new Skipped(effect.effectId, emitterIndex, "zero-live-particles"));
                    continue;
                }
                var metrics=nativeSubmissionMetrics(emitter.getParticles(),emitter.def.emitterType);
                int liveParticles=metrics.liveParticles();
                if (liveParticles == 0) {
                    skipped.add(new Skipped(
                            effect.effectId, emitterIndex, "zero-live-particles"));
                    continue;
                }
                String textureId = TextureResolver.extractTextureId(
                        emitter.def.textureName);
                String meshModel = normalizedModelName(emitter.def.meshModelName);
                if (emitter.def.emitterType == ArenaEmitterDef.EmitterType.SPRITE
                        && textureId == null) {
                    skipped.add(new Skipped(
                            effect.effectId, emitterIndex, "sprite-texture-unresolved"));
                    continue;
                }
                if (emitter.def.emitterType == ArenaEmitterDef.EmitterType.MESH
                        && meshModel.isBlank()) {
                    skipped.add(new Skipped(
                            effect.effectId, emitterIndex, "mesh-model-unresolved"));
                    continue;
                }
                batches.add(new Batch(
                        effect, emitter, emitterIndex, emitter.def.emitterType,
                        textureId != null ? textureId : "", meshModel,
                        liveParticles, liveParticles,
                        metrics.maximumHalfExtent(), metrics.maximumVertexAlpha(),
                        metrics.nonFiniteSizeParticles(), metrics.nonFiniteAlphaParticles()));
            }
        }
        return new ArenaParticleDrawPlan(batches, skipped);
    }
    /** Pure source-alive admission used by the production plan. Extent/alpha
     * do not determine submissions; GPU raster/pixel evidence is separate. */
    public static SubmissionMetrics nativeSubmissionMetrics(ArenaLiveParticle[] particles,ArenaEmitterDef.EmitterType type){
        int live=0,badSize=0,badAlpha=0;float extent=0,alpha=0;
        for(var particle:particles){
            if(!particle.alive)continue;live++;
            if(hasFiniteSize(particle))extent=Math.max(extent,maximumHalfExtent(particle,type));else badSize++;
            if(Float.isFinite(particle.colorA))alpha=Math.max(alpha,Math.clamp(particle.colorA,0f,1f));else badAlpha++;
        }
        return new SubmissionMetrics(live,extent,alpha,badSize,badAlpha);
    }
    public record SubmissionMetrics(int liveParticles,float maximumHalfExtent,float maximumVertexAlpha,
            int nonFiniteSizeParticles,int nonFiniteAlphaParticles){}

    public int totalLiveParticles() {
        return batches.stream().mapToInt(Batch::liveParticleCount).sum();
    }

    /**
     * Number of alive particles eligible for native-style callback submission.
     * <p>
     * {@code SOURCE_ALIVE_PARTICLE_SUBMISSION}: current original client's FillVertexBuffer
     * increments its generated count from the alive bit and leaves size/alpha to
     * vertex generation and GPU state.
     * <p>
     * This legacy method name does not mean that a particle covers a framebuffer
     * pixel. Current original client fills/submits every alive particle; size and alpha
     * are vertex/GPU state and remain diagnostics rather than CPU rejection
     * criteria.
     */
    public int totalDrawableParticles() {
        return batches.stream().mapToInt(Batch::drawableParticleCount).sum();
    }

    /** Explicitly named alias for {@link #totalDrawableParticles()}. */
    public int totalNativeSubmissionParticles() {
        return totalDrawableParticles();
    }

    private static boolean hasFiniteSize(ArenaLiveParticle particle) {
        return Float.isFinite(particle.sizeX)
                && Float.isFinite(particle.sizeY)
                && Float.isFinite(particle.sizeZ);
    }

    private static float maximumHalfExtent(
            ArenaLiveParticle particle, ArenaEmitterDef.EmitterType emitterType) {
        float fullExtent = emitterType == ArenaEmitterDef.EmitterType.MESH
                ? Math.max(Math.abs(particle.sizeX),
                        Math.max(Math.abs(particle.sizeY), Math.abs(particle.sizeZ)))
                : Math.max(Math.abs(particle.sizeX), Math.abs(particle.sizeY));
        return fullExtent * 0.5f;
    }

    private static String normalizedModelName(String sourceName) {
        if (sourceName == null || sourceName.isBlank()) return "";
        String normalized = sourceName.replace('\\', '/').toLowerCase(java.util.Locale.ROOT);
        String filename = normalized.substring(normalized.lastIndexOf('/') + 1);
        return filename.endsWith(".mod") ? filename : "";
    }

    public record Batch(
            ArenaEffect effect,
            ArenaEmitter emitter,
            int emitterIndex,
            ArenaEmitterDef.EmitterType emitterType,
            String textureId,
            String meshModel,
            int liveParticleCount,
            int drawableParticleCount,
            float maximumHalfExtent,
            float maximumVertexAlpha,
            int nonFiniteSizeParticleCount,
            int nonFiniteAlphaParticleCount) {

        /**
         * Current-EXE callback submission count. It is not evidence that the
         * submitted geometry survives alpha test or covers a framebuffer pixel.
         */
        public int nativeSubmissionParticleCount() {
            return drawableParticleCount;
        }
    }

    public record Skipped(int effectId, int emitterIndex, String reason) {}
}
