package dev.capsulearena.vfx;

/** Authenticated D3D MIN/MAG/MIP LINEAR2 translated to GL; no global texture policy. */
public final class SourceWorldParticleSamplerPolicy {
    private SourceWorldParticleSamplerPolicy(){}
    public static int minFilter(boolean uploadedMipChain){return uploadedMipChain?0x2703:0x2601;}
    public static int magFilter(){return 0x2601;}
}
