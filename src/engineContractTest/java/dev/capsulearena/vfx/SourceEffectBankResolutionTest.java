package dev.capsulearena.vfx;

import dev.capsulearena.content.ContentIdentity;

import dev.capsulearena.animation.obs.ObsDataStore;
import dev.capsulearena.client.MechVfx;
import dev.capsulearena.client.model.BakedArenaModel;
import dev.capsulearena.client.render.TextureResolver;
import dev.capsulearena.format.ZoaModParser;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Real engine-typed identity/cache contracts, without a Minecraft world, GPU or
 * audio device. Seeded definitions are synthetic; actual MOD bytes are pinned.
 * This is not evidence of resource-manager loading or rendered pixels. */
class SourceEffectBankResolutionTest {
    private static final String CURRENT=(ContentIdentity.root()+"/fxrs/0089.zfx");
    private static final String HISTORICAL=(ContentIdentity.root()+"/fxrs/tw20120113_0089.zfx");

    @Test void actualEffectResolutionSeparatesVersionedAndCurrentSprites() {
        assertEquals((ContentIdentity.namespace()+":textures/"+ContentIdentity.root()+"/tw20120113_0022.png"),
                TextureResolver.resolveEffect(HISTORICAL,"Txrs\\0022.txr").toString());
        assertEquals((ContentIdentity.namespace()+":textures/"+ContentIdentity.root()+"/0022.png"),
                TextureResolver.resolveEffect(CURRENT,"Txrs\\0022.txr").toString());
        assertEquals(TextureResolver.resolve("Txrs\\0022.txr"),
                TextureResolver.resolveEffect(CURRENT,"Txrs\\0022.txr"));
        assertNull(TextureResolver.resolveEffect(HISTORICAL,""));
        assertNull(TextureResolver.resolveEffect(HISTORICAL,null));
        assertNull(TextureResolver.resolveEffect(HISTORICAL,"not a resource name.txr"));
    }

    /** CEffect::LoadCommon (zoa_graphics 0x10035DC0) hands the literal 32-byte emitter
     * name to CParticleEmitterCommon::SetTexture; a named leaf is loaded like a numbered one. */
    @Test void namedEmitterTexturesResolveInTheirBankInResourceCase() {
        assertEquals((ContentIdentity.namespace()+":textures/"+ContentIdentity.root()+"/tw20120113_named_texture.png"),
                TextureResolver.resolveEffect(HISTORICAL,"Named_Texture.txr").toString());
        assertEquals((ContentIdentity.namespace()+":textures/"+ContentIdentity.root()+"/glow7a.png"),
                TextureResolver.resolveEffect(CURRENT,"glow7a.txr").toString());
    }

    @Test void reservedEffectPathCannotUseCurrentTextureAsAFallback() {
        assertThrows(IllegalArgumentException.class,()->TextureResolver.resolveEffect(
                (ContentIdentity.root()+"/fxrs/nested/tw20120113_0089.zfx"),"Txrs\\0022.txr"));
    }

    @Test void definitionCacheKeysAreIndependentEvenForTheSameNativePath() throws Exception {
        withDefinitions((manager,current,historical)->{
            assertSame(current,manager.getOrLoadEffectDefForModel("3173","Fxrs\\0089.zfx"));
            assertSame(historical,manager.getOrLoadEffectDefForModel("tw20120113_3173","Fxrs\\0089.zfx"));
            assertSame(current,manager.getOrLoadEffectDef(CURRENT));
            assertSame(historical,manager.getOrLoadEffectDef(HISTORICAL));
            assertNotEquals(current.sourcePath,historical.sourcePath);
        });
    }

    @Test void preparedParkedModelOwnsItsBankAndHistoricalStoreMismatchIsRejected() throws Exception {
        // These are actual recovered body bytes, already used by the ordinary
        // bake fixtures. The test has no sibling/build-directory dependency.
        byte[] bytes;
        try(var input=getClass().getResourceAsStream("/source/historical-asset-bank/mdrs/3173.mod")) {
            assertNotNull(input);bytes=input.readAllBytes();
        }
        String manifestText;
        try(var input=getClass().getResourceAsStream("/source/historical-asset-bank/manifest.json")) {
            assertNotNull(input);
            manifestText=new String(input.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8).replace("\r\n","\n");
        }
        assertEquals("d9b8ed711e3aedace428d0b82ce2e488e284fcbba0b7e0da56d75ddd4aae6c59",
                HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(
                        manifestText.getBytes(java.nio.charset.StandardCharsets.UTF_8))));
        var manifest=new com.google.gson.Gson().fromJson(manifestText,com.google.gson.JsonObject.class);
        assertEquals(manifest.getAsJsonObject("files").getAsJsonObject("mdrs/3173.mod").get("sha256").getAsString(),
                HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)));
        var currentGeometry=ZoaModParser.parse(bytes,"3173.mod");
        var historicalGeometry=ZoaModParser.parse(bytes,"tw20120113_3173.mod");
        var currentStore=ObsDataStore.parse(bytes,currentGeometry.getKudizOffset());
        var historicalStore=ObsDataStore.parse(bytes,historicalGeometry.getKudizOffset());
        var currentModel=new BakedArenaModel(currentGeometry,currentStore);
        var historicalModel=new BakedArenaModel(historicalGeometry,historicalStore);
        int entityId=-2101713;
        Field tablesField=MechVfx.class.getDeclaredField("loadedEffectTables");tablesField.setAccessible(true);
        @SuppressWarnings("unchecked") var tables=(Map<Integer,Map<String,Object>>)tablesField.get(null);
        assertFalse(tables.containsKey(entityId));
        Class<?> tableClass=Class.forName("dev.capsulearena.client.MechVfx$LoadedEffectTable");
        Constructor<?> constructor=tableClass.getDeclaredConstructor(BakedArenaModel.class,Map.class);
        constructor.setAccessible(true);
        tables.put(entityId,Map.of("current-owner",constructor.newInstance(currentModel,new HashMap<>()),
                "parked-owner",constructor.newInstance(historicalModel,new HashMap<>())));
        try {
            withDefinitions((manager,current,historical)->{
                assertSame(current,MechVfx.loadObsEffectDefinition(entityId,"current-owner",currentStore,"Fxrs\\0089.zfx"));
                assertSame(historical,MechVfx.loadObsEffectDefinition(entityId,"parked-owner",historicalStore,"Fxrs\\0089.zfx"));
                assertSame(current,MechVfx.loadObsEffectDefinition(entityId,"current-owner",ObsDataStore.empty(),"Fxrs\\0089.zfx"));
                assertSame(current,MechVfx.loadObsEffectDefinition(entityId,"unprepared-current",currentStore,"Fxrs\\0089.zfx"));
                assertThrows(IllegalStateException.class,()->MechVfx.loadObsEffectDefinition(
                        entityId,"parked-owner",ObsDataStore.empty(),"Fxrs\\0089.zfx"));
            });
        } finally {tables.remove(entityId);}
    }

    @FunctionalInterface private interface Check {
        void run(ArenaEffectManager manager,ArenaEffectDef current,ArenaEffectDef historical) throws Exception;
    }
    private static void withDefinitions(Check check) throws Exception {
        var manager=ArenaEffectManager.getInstance();
        Field field=ArenaEffectManager.class.getDeclaredField("effectDefsByPath");field.setAccessible(true);
        @SuppressWarnings("unchecked") var cache=(Map<String,ArenaEffectDef>)field.get(manager);
        var savedCurrent=cache.get(CURRENT);var savedHistorical=cache.get(HISTORICAL);
        var current=ArenaEffectDef.builder().sourcePath(CURRENT).build();
        var historical=ArenaEffectDef.builder().sourcePath(HISTORICAL).build();
        cache.put(CURRENT,current);cache.put(HISTORICAL,historical);
        try {check.run(manager,current,historical);}
        finally {
            if(savedCurrent==null)cache.remove(CURRENT);else cache.put(CURRENT,savedCurrent);
            if(savedHistorical==null)cache.remove(HISTORICAL);else cache.put(HISTORICAL,savedHistorical);
        }
    }
}
