package dev.capsulearena.combat;

/** Current CUnit setup/message2/dtor; separate from OBS Sound3D defaults. */
public final class SourceUnitSoundPolicy {
    public static final int NORMAL_FIELD = 0xE50, ALTERNATE_FIELD = 0xE54;
    /** Engine resource sounds {@code unitDestroyed} and {@code unitDestroyedAlternate}. */
    public static String normalPath() { return dev.capsulearena.content.SourceEngineResources.get().sound("unitDestroyed"); }
    public static String alternatePath() { return dev.capsulearena.content.SourceEngineResources.get().sound("unitDestroyedAlternate"); }
    public static final float NEAR_RAW = 2000, FAR_RAW = 3000;
    private SourceUnitSoundPolicy() { }
    public record Selection(int fieldOffset, String path) { }
    public static Selection resolve(int messageFlag, boolean nativeType10) {
        return resolve(dev.capsulearena.content.SourceEngineResources.get(), messageFlag, nativeType10);
    }
    public static Selection resolve(dev.capsulearena.content.SourceEngineResources.Table resources, int messageFlag, boolean nativeType10) {
        if (messageFlag < 0 || messageFlag > 255) throw new IllegalArgumentException("invalid source death byte");
        if (messageFlag == 0) return new Selection(NORMAL_FIELD, resources.sound("unitDestroyed"));
        return nativeType10 ? null : new Selection(ALTERNATE_FIELD, resources.sound("unitDestroyedAlternate"));
    }
}
