package dev.capsulearena.test;
import net.minecraft.client.Minecraft;
import dev.capsulearena.client.ClientSetup;
import dev.capsulearena.client.camera.SourceKeyboardTestAccess;
import org.lwjgl.glfw.GLFW;
/** Actual keyPress callback, including source edge hook and vanilla key mapping. */
public final class ArenaKeyboardFixture {
    private ArenaKeyboardFixture() {}
    public static void key(int key,int action) {
        var mc=Minecraft.getInstance();
        ((SourceKeyboardTestAccess)(Object)mc.keyboardHandler).capsulearena$dispatchKey(mc.getWindow().getWindow(),key,0,action,0);
    }
    public static void scope(boolean down) {key(ClientSetup.SNIPER_SCOPE_KEY.getKey().getValue(),down?GLFW.GLFW_PRESS:GLFW.GLFW_RELEASE);}
    public static void tapScope() {scope(true);scope(false);}
    public static void tapSlot(int slot) {
        int key=Minecraft.getInstance().options.keyHotbarSlots[slot].getKey().getValue();
        key(key,GLFW.GLFW_PRESS);key(key,GLFW.GLFW_RELEASE);
    }
}
