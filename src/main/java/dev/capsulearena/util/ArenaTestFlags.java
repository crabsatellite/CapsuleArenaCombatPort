package dev.capsulearena.util;

import dev.capsulearena.test.ArenaScenarioTests;

/**
 * Cached runtime test/diagnostic flags. Avoids per-frame System.getProperty and
 * Boolean.getBoolean hashtable lookups on render and physics hot paths.
 */
public final class ArenaTestFlags {
    public static final boolean ENABLED = Boolean.getBoolean("capsulearena.tests.enabled");
    private static volatile boolean perfBenchmarkActive;
    private static volatile String activeScenarios =
            ENABLED ? System.getProperty(ArenaScenarioTests.SCENARIOS_PROP, "").trim() : "";

    private ArenaTestFlags() {}

    public static boolean isPerfBenchmarkActive() {
        return perfBenchmarkActive;
    }

    public static void setPerfBenchmarkActive(boolean active) {
        perfBenchmarkActive = active;
    }

    /** Production diagnostics capture flag; suppressed while measuring true FPS in perf benchmarks. */
    public static boolean captureDiagnostics() {
        return ENABLED && !perfBenchmarkActive;
    }

    public static String activeScenarios() {
        if (!ENABLED) return "";
        return activeScenarios;
    }

    public static void setActiveScenarios(String scenarios) {
        activeScenarios = scenarios == null ? "" : scenarios.trim();
    }

    public static boolean hasScenario(String id) {
        return ENABLED && activeScenarios.contains(id);
    }
}
