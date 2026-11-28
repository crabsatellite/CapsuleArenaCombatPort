package dev.capsulearena.client.camera;
/** Invokes the real Minecraft keyboard callback; no OS/window automation. */
public interface SourceKeyboardTestAccess {
    void capsulearena$dispatchKey(long window,int key,int scancode,int action,int modifiers);
}
