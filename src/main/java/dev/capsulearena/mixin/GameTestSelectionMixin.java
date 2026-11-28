package dev.capsulearena.mixin;

import net.minecraft.gametest.framework.GameTestServer;
import net.minecraft.gametest.framework.TestFunction;
import dev.capsulearena.CapsuleArena;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashSet;

/** Explicit exact-name development subset; empty/unknown selections fail closed.
 * No property means the unchanged full release suite. Never changes test bodies. */
@Mixin(GameTestServer.class)
public abstract class GameTestSelectionMixin {
    @ModifyVariable(method = "create", at = @At("HEAD"), argsOnly = true)
    private static Collection<TestFunction> capsulearena$select(Collection<TestFunction> all) {
        String raw = System.getProperty("capsulearena.tests.include");
        if (raw == null) return all;
        if (!Boolean.getBoolean("capsulearena.tests.isolatedWorld"))
            throw new IllegalStateException("GameTest subset requires the isolated development world");
        var names = new LinkedHashSet<>(Arrays.asList(raw.split(",", -1)));
        if (names.contains("") || names.size() != raw.split(",", -1).length)
            throw new IllegalArgumentException("GameTest subset needs nonempty unique exact names");
        // Run in the requested name order. The registry order comes from reflection over the
        // holder's methods, which the JVM leaves unspecified; it changed when only the holder
        // class was renamed, which moved concurrent tests next to different neighbours.
        var byName = new java.util.LinkedHashMap<String, java.util.List<TestFunction>>();
        for (var test : all) if (names.contains(test.testName()))
            byName.computeIfAbsent(test.testName(), name -> new java.util.ArrayList<>()).add(test);
        var selected = names.stream().filter(byName::containsKey).flatMap(name -> byName.get(name).stream()).toList();
        var missing = new LinkedHashSet<>(names);
        selected.forEach(test -> missing.remove(test.testName()));
        if (!missing.isEmpty()) throw new IllegalArgumentException("Unknown GameTests: " + missing);
        CapsuleArena.LOGGER.info("[Arena GameTest subset] selected={} registered={} names={}",
                selected.size(), all.size(), selected.stream().map(TestFunction::testName).sorted().toList());
        return selected;
    }
}
