package dev.capsulearena.data;

import dev.capsulearena.content.ContentIdentity;
import dev.capsulearena.testsupport.OriginalNames;

import dev.capsulearena.client.model.BakedArenaModel;
import dev.capsulearena.format.ZoaModParser;
import org.junit.jupiter.api.Test;
import dev.capsulearena.testdata.HistoricalAssetFixtures;
import static org.junit.jupiter.api.Assertions.*;

class SourceAssetNamespaceTest {
    @Test void currentModelAndNamedAnimationKeepTheirExistingIdentity() {
        assertFalse(SourceAssetNamespace.historicalModel("3173"));
        assertEquals("18159",SourceAssetNamespace.animationKey("3173","anrs\\18159.ani"));
        assertEquals("4f41c48fa64f85099b0dc3e047010f1a1181e768a0e8c2c7dafc990aa45d0d02",OriginalNames.sha256(SourceAssetNamespace.animationKey(OriginalNames.modelId(11127),"anrs\\"+OriginalNames.weaponAnimation(11127,29404,"range_fire")+".ani")),"unit 11127 named ANI key");
        assertEquals("0445",SourceAssetNamespace.textureKey("3177","0445"));
    }
    @Test void explicitHistoricalModelsKeepDependentAnimationsAndTexturesInTheirBank() {
        for(String id:new String[]{"2824","3173","3174","3177"}) {
            String model="tw20120113_"+id;
            assertTrue(SourceAssetNamespace.historicalModel(model));
            assertEquals("tw20120113_18159",SourceAssetNamespace.animationKey(model,"ANRS\\18159.ANI"));
            assertEquals("animations/tw20120113_18159.ani",SourceAssetNamespace.animationPath(model,"anrs/18159.ani"));
            assertEquals("tw20120113_0445",SourceAssetNamespace.textureKey(model,"0445"));
        }
    }
    @Test void unknownReservedModelIsNotAdmittedByItsPrefix() {
        assertThrows(IllegalArgumentException.class,()->SourceAssetNamespace.historicalModel("tw20120113_2987"));
        assertThrows(IllegalArgumentException.class,()->SourceAssetNamespace.historicalModel("tw20120113_../3173"));
    }
    @Test void recoveredFxMeshesUseTheSameVersionedMaterialDomain() {
        for(String model:new String[]{"0398","1093","1106","1201","2840","2859","3171"})
            assertEquals("tw20120113_0767",SourceAssetNamespace.textureKey("tw20120113_"+model,"0767"));
    }
    @Test void modelOwnedEffectsKeepTheLiteralSourceSeparateFromTheRuntimeKey() {
        String nativePath="Fxrs\\0089.zfx";
        assertEquals((ContentIdentity.root()+"/fxrs/tw20120113_0089.zfx"),
                SourceAssetNamespace.effectPath("tw20120113_3173",nativePath));
        assertEquals("Fxrs\\0089.zfx",nativePath);
        assertEquals((ContentIdentity.root()+"/fxrs/0089.zfx"),SourceAssetNamespace.effectPath("3173",nativePath));
        for(String path:new String[]{"0089.zfx","other/0089.zfx","fxrs/../0089.zfx","fxrs/a/0089.zfx"})
            assertThrows(IllegalArgumentException.class,()->SourceAssetNamespace.effectPath("tw20120113_3173",path));
    }
    @Test void effectOwnedMeshesCannotLoadTheCurrentSameBasenameOrUnrecoveredMesh() {
        for(String model:new String[]{"0398","1093","1106","1201","2840","2859","3171"}) {
            assertEquals("tw20120113_"+model+".mod",SourceAssetNamespace.effectMeshFilename(
                    (ContentIdentity.root()+"/fxrs/tw20120113_0089.zfx"),model+".mod"));
            assertEquals(model+".mod",SourceAssetNamespace.effectMeshFilename((ContentIdentity.root()+"/fxrs/0089.zfx"),model+".mod"));
        }
        assertThrows(IllegalArgumentException.class,()->SourceAssetNamespace.effectMeshFilename(
                (ContentIdentity.root()+"/fxrs/tw20120113_0089.zfx"),"2987.mod"));
        assertThrows(IllegalArgumentException.class,()->SourceAssetNamespace.effectMeshFilename(
                (ContentIdentity.root()+"/fxrs/tw20120113_0089.zfx"),"mdrs/0398.mod"));
    }
    @Test void emitterTexturesUseDefinitionIdentityRatherThanTheCurrentEntityForm() {
        assertEquals("tw20120113_0022",SourceAssetNamespace.effectTextureKey((ContentIdentity.root()+"/fxrs/tw20120113_0089.zfx"),"0022"));
        assertEquals("0022",SourceAssetNamespace.effectTextureKey((ContentIdentity.root()+"/fxrs/0089.zfx"),"0022"));
        assertNull(SourceAssetNamespace.effectTextureKey((ContentIdentity.root()+"/fxrs/tw20120113_0089.zfx"),null));
        assertThrows(IllegalArgumentException.class,()->SourceAssetNamespace.effectTextureKey(
                (ContentIdentity.root()+"/fxrs/tw20120113_0089.zfx"),"../0022"));
    }
    @Test void malformedHistoricalEffectIdentityIsRejectedNotCollapsedToCurrent() {
        for(String path:new String[]{(ContentIdentity.root()+"/fxrs/bank/tw20120113_0089.zfx"),(ContentIdentity.root()+"/fxrs/tw20120113_../0089.zfx"),
                (ContentIdentity.root()+"/fxrs/tw20120113_0089"), "other/tw20120113_0089.zfx"}) {
            assertThrows(IllegalArgumentException.class,()->SourceAssetNamespace.effectTextureKey(path,"0022"));
            assertThrows(IllegalArgumentException.class,()->SourceAssetNamespace.effectMeshFilename(path,"0398.mod"));
        }
    }
    @Test void literalAniRootAndMaterialIdentifiersAreNotGuessedFromBasenames() {
        for(String path:new String[]{"elsewhere/18159.ani","18159.ani","anrs/../18159.ani","anrs/a/b.ani"})
            assertThrows(IllegalArgumentException.class,()->SourceAssetNamespace.animationKey("tw20120113_3173",path));
        assertThrows(IllegalArgumentException.class,()->SourceAssetNamespace.textureKey("3173","../0445"));
        assertThrows(IllegalArgumentException.class,()->SourceAssetNamespace.textureKey("3173","name #5.bmp"));
        assertNull(SourceAssetNamespace.textureKey("tw20120113_3173",null));
    }
    @Test void namedMaterialTexturesKeepTheirLeafInTheResourceCase() {
        assertEquals("skin7",SourceAssetNamespace.textureKey("body","skin7"));
        assertEquals("skino2",SourceAssetNamespace.textureKey("body","skinO2"));
        assertEquals("tw20120113_skino2",SourceAssetNamespace.textureKey("tw20120113_3173","skinO2"));
    }
    @Test void currentExternalOverridesRetainTheirExactOriginalRoot() {
        assertEquals("3173",SourceAssetNamespace.externalOverrideKey(ContentIdentity.namespace(),(ContentIdentity.root()+"/models/3173.mod"),(ContentIdentity.root()+"/models/"),".mod"));
        assertEquals("4f41c48fa64f85099b0dc3e047010f1a1181e768a0e8c2c7dafc990aa45d0d02",OriginalNames.sha256(SourceAssetNamespace.externalOverrideKey(ContentIdentity.namespace(),(ContentIdentity.root()+"/animations/"+OriginalNames.weaponAnimation(11127,29404,"range_fire")+".ani"),(ContentIdentity.root()+"/animations/"),".ani")),"unit 11127 named ANI override key");
        assertEquals("0445",SourceAssetNamespace.externalOverrideKey(ContentIdentity.namespace(),("textures/"+ContentIdentity.root()+"/0445.png"),("textures/"+ContentIdentity.root()+"/"),".png"));
    }
    @Test void historicalForeignOrNestedResourcesCannotFallBackToCurrentExternalFiles() {
        for(String path:new String[]{(ContentIdentity.root()+"/models/tw20120113_3173.mod"),(ContentIdentity.root()+"/models/bank/3173.mod"),"elsewhere/3173.mod"})
            assertNull(SourceAssetNamespace.externalOverrideKey(ContentIdentity.namespace(),path,(ContentIdentity.root()+"/models/"),".mod"));
        assertNull(SourceAssetNamespace.externalOverrideKey("foreign",(ContentIdentity.root()+"/models/3173.mod"),(ContentIdentity.root()+"/models/"),".mod"));
        assertNull(SourceAssetNamespace.externalOverrideKey(ContentIdentity.namespace(),(ContentIdentity.root()+"/animations/tw20120113_0494.ani"),(ContentIdentity.root()+"/animations/"),".ani"));
        assertNull(SourceAssetNamespace.externalOverrideKey(ContentIdentity.namespace(),("textures/"+ContentIdentity.root()+"/tw20120113_0445.png"),("textures/"+ContentIdentity.root()+"/"),".png"));
    }
    @Test void recoveredGeometryBakesScopedTextureKeysWithoutRewritingNativeMaterialStrings()throws Exception {
        for(String id:new String[]{"2824","3173","3174","3177"}) {
            byte[] bytes=HistoricalAssetFixtures.read("mdrs/"+id+".mod");
            var parsed=ZoaModParser.parse(bytes,"tw20120113_"+id+".mod");
            var nativePaths=parsed.getMaterials().stream().map(m->m.texturePath()).toList();
            var baked=new BakedArenaModel(parsed);
            assertEquals("tw20120113_"+id,baked.getSourceAssetModelKey());
            int textures=0;
            for(var bone:baked.getMeshBones())for(var group:bone.meshGroups)if(group.textureId!=null) {
                assertTrue(group.textureId.startsWith("tw20120113_"));textures++;
            }
            assertTrue(textures>0,id+" actual recovered geometry has material references");
            assertEquals(nativePaths,parsed.getMaterials().stream().map(m->m.texturePath()).toList());
        }
    }
}
