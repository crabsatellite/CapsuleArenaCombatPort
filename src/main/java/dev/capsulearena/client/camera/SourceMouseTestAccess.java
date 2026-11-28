package dev.capsulearena.client.camera;
/** Deterministic GameTest entry into the actual Minecraft mouse consumer, without OS automation. */
public interface SourceMouseTestAccess {
    void capsulearena$injectMouseMotion(double dx,double dy,double elapsedSeconds);
}
