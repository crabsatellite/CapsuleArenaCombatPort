package dev.capsulearena.network;
import java.util.function.Consumer;
/** Dedicated-server-safe client receiver. */
public final class RoomClientBridge {
    private static Consumer<RoomSnapshotPayload> receiver=ignored -> {};
    public static void install(Consumer<RoomSnapshotPayload> value) {receiver=java.util.Objects.requireNonNull(value);}
    public static void receive(RoomSnapshotPayload value) {receiver.accept(value);}
    private RoomClientBridge() {}
}
