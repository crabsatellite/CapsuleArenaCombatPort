package dev.capsulearena.mixin;
import com.mojang.blaze3d.vertex.VertexBuffer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
/** Read-only test observation after ShaderInstance.apply and before glDrawElements. */
@Mixin(value=VertexBuffer.class,remap=false)
public abstract class WorldSamplerDrawTestMixin {
    @Inject(method="draw",at=@At("HEAD"))
    private void capsulearena$observeActualParticleSampler(CallbackInfo ci){
        if(Boolean.getBoolean("capsulearena.tests.enabled")){
            dev.capsulearena.test.ArenaWorldSamplerClientTest.observeActualDraw();
            dev.capsulearena.test.ArenaParticleColourClientTest.observeActualDraw();
        }
    }
}
