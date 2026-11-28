package dev.capsulearena.network;

public final class MapWarpClientBridge {
    private static java.util.function.Consumer<MapWarpPosePayload> receiver = ignored -> { };
    private MapWarpClientBridge() {}
    public static void install(java.util.function.Consumer<MapWarpPosePayload> value) { receiver = value; }
    public static void receive(MapWarpPosePayload value) { receiver.accept(value); }
}
