package dev.capsulearena.combat;

/** 6B1270 ordinary bone-list branch: 7 is secondary;8 alternates within EACH
 * point's list, not across messages. Moving dispatch at 6A7B30 ignores these flags. */
public final class SourceAttackMemberPolicy {
    private SourceAttackMemberPolicy() { }
    public static boolean secondary(int message, int memberIndex, boolean movingDelivery) {
        if (message != 1 && message != 7 && message != 8 || memberIndex < 0)
            throw new IllegalArgumentException("invalid native attack member");
        return !movingDelivery && (message == 7 || message == 8 && (memberIndex & 1) != 0);
    }
}
