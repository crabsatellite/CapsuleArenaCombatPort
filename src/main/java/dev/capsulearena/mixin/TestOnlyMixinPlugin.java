package dev.capsulearena.mixin;

import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Set;

/**
 * Applies the test-only mixin config ({@code capsulearena.test.mixins.json}) only to a test
 * launch ({@code -Dcapsulearena.tests.enabled=true}). A player's game never receives these
 * mixins, so they cannot collide with another mod that hooks the same window, input or audio
 * call. The property is read as a literal: this plugin runs before game classes can load.
 */
public final class TestOnlyMixinPlugin implements IMixinConfigPlugin {
    static final String TESTS_ENABLED_PROP = "capsulearena.tests.enabled";

    @Override public void onLoad(String mixinPackage) { }
    @Override public String getRefMapperConfig() { return null; }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        return Boolean.getBoolean(TESTS_ENABLED_PROP);
    }

    @Override public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) { }
    @Override public List<String> getMixins() { return null; }
    @Override public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) { }
    @Override public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) { }
}
