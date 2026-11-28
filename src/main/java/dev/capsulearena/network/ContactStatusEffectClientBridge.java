package dev.capsulearena.network;

import java.util.function.Consumer;

public final class ContactStatusEffectClientBridge {
    private static Consumer<ContactStatusEffectPayload> receiver = ignored -> {};

    private ContactStatusEffectClientBridge() {}

    public static void install(Consumer<ContactStatusEffectPayload> value) { receiver = value; }
    public static void receive(ContactStatusEffectPayload value) { receiver.accept(value); }
}
