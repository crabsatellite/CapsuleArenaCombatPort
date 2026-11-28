package dev.capsulearena.network;

/** Dedicated-server-safe receiver; client setup installs the vehicle adapter. */
public final class OwnerAxisMotionClientBridge {
    private static java.util.function.Consumer<OwnerAxisMotionPayload> receiver = ignored -> {};
    private OwnerAxisMotionClientBridge() {}
    public static void install(java.util.function.Consumer<OwnerAxisMotionPayload> value) {
        receiver = java.util.Objects.requireNonNull(value);
    }
    public static void receive(OwnerAxisMotionPayload value) { receiver.accept(value); }
}
