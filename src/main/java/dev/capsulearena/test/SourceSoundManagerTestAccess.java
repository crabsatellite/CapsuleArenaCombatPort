package dev.capsulearena.test;

import net.minecraft.client.sounds.SoundEngine;
import net.minecraft.client.sounds.WeighedSoundEvents;
import net.minecraft.resources.ResourceLocation;
import java.util.Map;

/** Scenario-owned registry overrides are restored by identity, never written to asset files. */
public interface SourceSoundManagerTestAccess {
    Map<ResourceLocation, WeighedSoundEvents> capsulearena$registry();
    SoundEngine capsulearena$engine();
}
