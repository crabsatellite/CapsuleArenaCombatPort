package dev.capsulearena.mixin;
import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.Minecraft;
import dev.capsulearena.client.camera.ArenaSniperKeyInput;
import dev.capsulearena.client.camera.SourceKeyboardTestAccess;
import dev.capsulearena.combat.SourceSniperControl;
import dev.capsulearena.entity.UnitEntity;
import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
@Mixin(KeyboardHandler.class)
public abstract class KeyboardHandlerMixin implements SourceKeyboardTestAccess {
    private boolean capsulearena$injectedKey;
    private String capsulearena$testClipboard = "";
    @Inject(method="setClipboard",at=@At("HEAD"),cancellable=true)
    private void capsulearena$isolatedClipboardWrite(String text,CallbackInfo ci) {
        if(dev.capsulearena.test.UnattendedClientTestMode.enabled()) {
            capsulearena$testClipboard=text;ci.cancel();
        }
    }
    @Inject(method="getClipboard",at=@At("HEAD"),cancellable=true)
    private void capsulearena$isolatedClipboardRead(CallbackInfoReturnable<String> ci) {
        if(dev.capsulearena.test.UnattendedClientTestMode.enabled())ci.setReturnValue(capsulearena$testClipboard);
    }
    @Invoker("keyPress") protected abstract void capsulearena$invokeKey(long window,int key,int scan,int action,int modifiers);
    @Override public void capsulearena$dispatchKey(long window,int key,int scan,int action,int modifiers) {
        boolean previous = capsulearena$injectedKey;
        capsulearena$injectedKey = true;
        try { capsulearena$invokeKey(window,key,scan,action,modifiers); }
        finally { capsulearena$injectedKey = previous; }
    }
    @Inject(method="charTyped",at=@At("HEAD"),cancellable=true)
    private void capsulearena$noDesktopText(long window,int codepoint,int modifiers,CallbackInfo ci) {
        if(dev.capsulearena.test.UnattendedClientTestMode.enabled())ci.cancel();
    }
    @Inject(method="keyPress",at=@At("HEAD"),cancellable=true)
    private void capsulearena$sourceKey(long window,int key,int scan,int action,int modifiers,CallbackInfo ci) {
        if(dev.capsulearena.test.UnattendedClientTestMode.enabled() && !capsulearena$injectedKey) {ci.cancel();return;}
        var mc=Minecraft.getInstance();if(window!=mc.getWindow().getWindow())return;
        if(dev.capsulearena.client.ArenaGridClient.key(key,scan,action)){ci.cancel();return;}
        if(dev.capsulearena.client.ArenaTagClient.key(key,scan,action)){ci.cancel();return;}
        ArenaSniperKeyInput.key(key,scan,action);
        if(mc.player==null || mc.screen!=null || !(mc.player.getVehicle() instanceof UnitEntity g)) {
            dev.capsulearena.client.input.SourcePilotKeyTransitions.clear();
            return;
        }
        dev.capsulearena.client.input.SourcePilotKeyTransitions.recordKey(mc, key, scan, action);
        if(action==GLFW.GLFW_RELEASE)return;
        for(int slot=0;slot<4;slot++)if(mc.options.keyHotbarSlots[slot].matches(key,scan)
                && (action==GLFW.GLFW_REPEAT || SourceSniperControl.blocksWeaponSelection(g.getSyncedAttackFsmState()))) {
            ci.cancel();return;
        }
    }
}
