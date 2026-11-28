package dev.capsulearena.combat;

/** Evidence state for a source fact, adaptation, behavior template, or runtime consumer. */
public enum CombatEvidenceStatus {
    LITERAL_VERIFIED,
    SEMANTIC_DERIVED,
    REVERSE_ENGINEERING_REQUIRED,
    ADAPTATION_REQUIRED,
    RUNTIME_VERIFIED;

    public boolean mayShipAsParity() {
        return this == RUNTIME_VERIFIED;
    }
}
