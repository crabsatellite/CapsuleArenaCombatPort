package dev.capsulearena.network;

/** Dedicated-server-safe receiver installed only by client setup. */
public final class CustomCriticalEffectClientBridge {
    private static java.util.function.Consumer<CustomCriticalEffectPayload> receiver = ignored -> { };
    private CustomCriticalEffectClientBridge() { }
    public static void install(java.util.function.Consumer<CustomCriticalEffectPayload> value) {
        receiver = java.util.Objects.requireNonNull(value);
    }
    public static void receive(CustomCriticalEffectPayload value) { receiver.accept(value); }
}
