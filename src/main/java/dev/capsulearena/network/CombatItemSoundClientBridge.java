package dev.capsulearena.network;

public final class CombatItemSoundClientBridge {
    private static java.util.function.Consumer<CombatItemActivationSoundPayload> receiver = ignored -> { };
    private CombatItemSoundClientBridge() { }
    public static void install(java.util.function.Consumer<CombatItemActivationSoundPayload> value) { receiver = value; }
    public static void receive(CombatItemActivationSoundPayload value) { receiver.accept(value); }
}
