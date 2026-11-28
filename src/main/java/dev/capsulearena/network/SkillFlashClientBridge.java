package dev.capsulearena.network;
public final class SkillFlashClientBridge {
    private static java.util.function.Consumer<SkillActivationFlashPayload> receiver=ignored->{};
    private SkillFlashClientBridge(){}
    public static void install(java.util.function.Consumer<SkillActivationFlashPayload> value){receiver=value;}
    public static void receive(SkillActivationFlashPayload value){receiver.accept(value);}
}
