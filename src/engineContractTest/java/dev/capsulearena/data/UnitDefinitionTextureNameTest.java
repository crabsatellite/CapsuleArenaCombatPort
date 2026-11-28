package dev.capsulearena.data;

import dev.capsulearena.content.ContentIdentity;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A unit document lists the material-table texture leaves of its model. Numeric
 * ids and lower-case named leaves are texture resources; entries that are not
 * resource names (for example a bone name like "Toe0Nub") are skipped.
 */
class UnitDefinitionTextureNameTest {
    private static UnitDefinition unit(String textures) {
        return UnitDefinition.fromJson("probe", "{\"name\":\"Probe\",\"model\":\"0001\",\"textures\":" + textures + "}");
    }

    @Test void numericTextureListsAreUnchanged() {
        var def = unit("[\"0487\",\"0488\"]");
        assertNotNull(def);
        assertArrayEquals(new String[]{"0487", "0488"}, def.getTextureIds());
        assertEquals((ContentIdentity.namespace()+":textures/"+ContentIdentity.root()+"/0487.png"), def.getTextureLocation().toString());
    }

    @Test void namedTextureLeavesAreKeptAndBoneNamesAreSkipped() {
        var def = unit("[\"Toe0Nub\",\"skin7\",\"0487\",\"Bip01 Pelvis\"]");
        assertNotNull(def);
        assertArrayEquals(new String[]{"skin7", "0487"}, def.getTextureIds());
        assertEquals((ContentIdentity.namespace()+":textures/"+ContentIdentity.root()+"/skin7.png"), def.getTextureLocation().toString());
        assertEquals((ContentIdentity.namespace()+":textures/"+ContentIdentity.root()+"/skin7.png"), def.getRuntimeResource("texture.primary").toString());
    }
}
