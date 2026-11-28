package dev.capsulearena.network;

/** Dedicated-server-safe receiver installed only by client setup. */
public final class UnitDestructionClientBridge {
    private static java.util.function.Consumer<UnitDestructionPayload> receiver = ignored -> { };
    private UnitDestructionClientBridge() { }
    public static void install(java.util.function.Consumer<UnitDestructionPayload> value) {
        receiver = java.util.Objects.requireNonNull(value);
    }
    public static void receive(UnitDestructionPayload value) { receiver.accept(value); }
}
