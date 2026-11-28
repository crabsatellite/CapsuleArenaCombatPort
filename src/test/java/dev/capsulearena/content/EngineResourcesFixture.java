package dev.capsulearena.content;

import com.google.gson.JsonParser;

/** A neutral engine resources table for tests: every role, with fixture paths. */
public final class EngineResourcesFixture {
    public static final String JSON = """
            {"schemaVersion": 2,
             "sounds": {"acquired": "sounds/acquired.zsd", "funnelAcquired": "sounds/funnel.zsd",
                        "attackRefusalEmpty": "sounds/empty.zsd", "attackRefusalCooling": "sounds/cooling.zsd",
                        "unitDestroyed": "sounds/destroyed.zsd", "unitDestroyedAlternate": "sounds/destroyed-alt.zsd"},
             "effects": {"dive": "effects/dive.zfx", "boostForward": "effects/boost.zfx",
                         "specialBoostForward": "effects/special-forward.zfx", "specialBoostRight": "effects/special-right.zfx",
                         "specialBoostLeft": "effects/special-left.zfx", "customCritical": "effects/critical.zfx",
                         "unitDestruction": "effects/destruction.zfx", "mapDefeat": "effects/map-defeat.zfx",
                         "skillActivation": "effects/skill.zfx", "skillActivationAlternate": "effects/skill-alt.zfx",
                         "missileFallback": "effects/missile-fallback.zfx"},
             "models": {"standardFallbackMissile": "models/standard.mod", "splitHomingFallbackMissile": "models/split.mod"},
             "textures": {"gridHudAtlas": "textures/atlas.txr", "playerInfoAtlas": "textures/player.txr",
                          "radarAtlas": "textures/radar.txr", "miniMapAtlas": "textures/radar.txr",
                          "miniMapOverlay": "textures/overlay.txr", "expandedMiniMapAtlas": "textures/expanded.txr",
                          "sundryInfoAtlas": "textures/sundry.txr", "weaponSlotAtlas": "textures/weapons.txr",
                          "cursorAtlas": "textures/cursor.txr", "scopeCursorAtlas": "textures/scope.txr",
                          "cursorLabelAtlas": "textures/label.txr", "targetReticleAtlas": "textures/cursor.txr",
                          "unitHealthAtlas": "textures/health.txr"},
             "panels": {"respawnPanel": "panels/respawn.uir", "unitCatalogPanel": "panels/catalog.uir",
                        "roomSetupPanel": "panels/setup.uir", "roomLobbyPanel": "panels/lobby.uir"},
             "textureSizes": {"textures/atlas.txr": [512, 512], "textures/player.txr": [1024, 512],
                              "textures/radar.txr": [1024, 1024], "textures/overlay.txr": [256, 256],
                              "textures/expanded.txr": [1024, 512], "textures/sundry.txr": [1024, 512],
                              "textures/weapons.txr": [1024, 512], "textures/cursor.txr": [1024, 1024],
                              "textures/scope.txr": [1024, 512], "textures/label.txr": [1024, 1024],
                              "textures/health.txr": [1024, 1024]},
             "skillActivationAlternateRange": [100, 199]}
            """;
    public static final SourceEngineResources.Table TABLE =
            SourceEngineResources.parse(JsonParser.parseString(JSON).getAsJsonObject());

    /** The distribution's table as the local import generated it (content/runtime-supplement), for tests
     * that check it against the imported original content. */
    public static SourceEngineResources.Table imported() {
        try {
            var fragment = JsonParser.parseString(java.nio.file.Files.readString(java.nio.file.Path.of(
                    "content/runtime-supplement/engine-resources-table/tables.ctable.json"))).getAsJsonObject();
            return SourceEngineResources.parse(fragment.getAsJsonArray("rows").get(0).getAsJsonObject().getAsJsonObject("value"));
        } catch (java.io.IOException missing) {
            throw new IllegalStateException("import the runtime supplement (scripts/import_local_assets.ps1)", missing);
        }
    }

    /** Installs the imported table for code that reads the engine resources itself. */
    public static void installImported() {
        SourceEngineResources.install(imported());
    }

    private EngineResourcesFixture() {}
}
