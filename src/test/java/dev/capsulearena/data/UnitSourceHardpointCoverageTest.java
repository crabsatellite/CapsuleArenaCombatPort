package dev.capsulearena.data;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UnitSourceHardpointCoverageTest {
    private static final Path ROOT = Path.of("").toAbsolutePath();
    @Test
    void generatedHardpointAuditKeepsResolvedRuntimeAndReverseQueueSeparate()
            throws IOException {
        JsonObject audit = JsonParser.parseString(Files.readString(ROOT.resolve(
                (ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"source-hardpoint-coverage.json")))).getAsJsonObject();
        JsonObject summary = audit.getAsJsonObject("summary");
        int enabled = summary.get("enabledWeaponSlotCount").getAsInt();
        int allResolved = summary.get("allSourceNodesResolvedSlotCount").getAsInt();
        int partial = summary.get("partialSourceNodesResolvedSlotCount").getAsInt();
        int blank = summary.get("blankSourceNodeSlotCount").getAsInt();
        int unresolved = summary.get("unresolvedSourceNodeSlotCount").getAsInt();
        assertEquals(enabled, allResolved + partial + blank + unresolved);
        assertEquals(enabled,
                summary.get("classifiedSourceNodeSlotCount").getAsInt());
        assertEquals(0,
                summary.get("unclassifiedSourceNodeSlotCount").getAsInt());
        assertTrue(allResolved > 0, "audit must retain runtime-usable source hardpoints");
        assertTrue(blank + unresolved > 0,
                "known reverse-required hardpoints must not disappear into a fallback");
        assertEquals(summary.get("missingLiteralNodeTokenCount").getAsInt(),
                audit.getAsJsonArray("missingLiteralNodeTokens").size());
        assertEquals(5726,
                summary.get("generatedRuntimeNodeCount").getAsInt());
        assertEquals(5726,
                summary.get("generatedRuntimeExactResolvedNodeCount").getAsInt());
        assertEquals(0,
                summary.get("generatedRuntimeUnresolvedNodeCount").getAsInt());
        int projectileRequired = summary.get(
                "projectileHardpointRequiredSlotCount").getAsInt();
        int projectileResolved = summary.get(
                "projectileHardpointResolvedSlotCount").getAsInt();
        int projectileBlank = summary.get(
                "projectileHardpointBlankCarrierSlotCount").getAsInt();
        int projectileMissing = summary.get(
                "projectileHardpointMissingFromModelSlotCount").getAsInt();
        assertEquals(projectileRequired,
                projectileResolved + projectileBlank + projectileMissing);
        assertEquals(projectileRequired,
                summary.get("projectileOriginResolvedSlotCount").getAsInt());
        assertEquals(12,
                summary.get("projectileSourceCombatOriginFallbackSlotCount").getAsInt());
        assertEquals(12,
                summary.get("literalMissingOrBlankProjectileFallbackSlotCount").getAsInt());
        assertTrue(summary.get("literalMismatchRuntimeRecoveredSlotCount").getAsInt() > 0,
                "OBS release nodes must remain distinguished from exact GDT-node matches");
        assertTrue(summary.get("literalMismatchNonProjectileActionOwnedSlotCount").getAsInt() > 0,
                "non-projectile node mismatches must not masquerade as muzzle gaps");
        assertEquals(0,
                summary.get("projectileOriginUnresolvedSlotCount").getAsInt());
        assertEquals(3082,
                summary.get("projectileGeneratedRuntimeNodeCount").getAsInt());

        JsonObject originAudit = JsonParser.parseString(Files.readString(ROOT.resolve(
                (ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"source-node-position-runtime.json")))).getAsJsonObject();
        assertEquals("literal-hash-pinned-current-client-node-lookup-and-missing-node-"
                        + "combat-origin-original-common-max-y-live-c88-runtime-consumed",
                originAudit.get("claimStatus").getAsString());
        assertEquals(1654,originAudit.getAsJsonObject("sourceCombatOrigin").get("originalNumericalModelCount").getAsInt());
        assertTrue(originAudit.getAsJsonObject("sourceCombatOrigin").get("modelMaximumY").getAsString().contains("not maxY-minY"));
        assertEquals(12, originAudit.getAsJsonObject("currentCorpus")
                .get("sourceCombatOriginFallbackSlotCount").getAsInt());

        String entitySource = Files.readString(ROOT.resolve(
                "src/main/java/dev/capsulearena/entity/UnitEntity.java"));
        assertTrue(entitySource.contains("return combatOrigin();"));
        assertTrue(entitySource.contains("SourceCombatOriginRuntime.minecraftYOffset"));
        assertTrue(entitySource.contains("unitScaleRaw25B()"));
        assertTrue(entitySource.contains("getSourceSpeedMultiplier()"));
        assertTrue(!entitySource.contains("return getEyePosition();"),
                "a missing source hardpoint must never silently fall back to the head");
    }
}
