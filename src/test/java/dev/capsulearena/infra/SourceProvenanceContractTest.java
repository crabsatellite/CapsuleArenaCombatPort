package dev.capsulearena.infra;

import dev.capsulearena.content.ContentIdentity;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertTrue;

class SourceProvenanceContractTest {
    private static final Path ROOT = Path.of("").toAbsolutePath();

    @Test
    void combatSourceMapSeparatesVerifiedFactsFromOpenAdaptation() throws IOException {
        String sourceMap = Files.readString(ROOT.resolve((ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"combat-source-map.json")));

        assertTrue(sourceMap.contains("\"literal-verified\""));
        assertTrue(sourceMap.contains("\"semantic-derived\""));
        assertTrue(sourceMap.contains("\"reverse-engineering-required\""));
        assertTrue(sourceMap.contains("\"runtime-verified\""));
        assertTrue(sourceMap.contains("\"sourceUnitCount\": 756"));
        assertTrue(sourceMap.contains("\"sourceWeaponCount\": 2799"));
        assertTrue(sourceMap.contains("\"serverSourceUnitCount\": 1071"));
        assertTrue(sourceMap.contains("\"serverSourceWeaponCount\": 8231"));
        assertTrue(sourceMap.contains("\"missingWeaponRefCount\": 0"));
        assertTrue(sourceMap.contains("\"directedEdgeCount\": 276"));
        assertTrue(sourceMap.contains("\"bidirectionalPairCount\": 129"));
        assertTrue(sourceMap.contains("\"oneWayEdgeCount\": 18"));
        assertTrue(sourceMap.contains("\"allEdgesChangeWeaponSet\": true"));
        assertTrue(sourceMap.contains("\"packagedUnitCount\": 753"));
        assertTrue(sourceMap.contains("\"currentClientPlayableCandidateCount\": 747"));
        assertTrue(sourceMap.contains("\"internalQaRowCount\": 6"));
        assertTrue(sourceMap.contains("\"unresolvedPlayerActionCarrierCount\": 3"));
        assertTrue(sourceMap.contains("\"currentClientUnpackagedPlayableCandidateCount\": 0"));
        assertTrue(sourceMap.contains("\"currentClientShared0209DistinctIdentityCount\": 25"));
        assertTrue(sourceMap.contains("\"currentClientShared0209UnresolvedIdentityCount\": 0"));
        assertTrue(sourceMap.contains("\"currentClientAcceptedModelCarrierRecoveryCount\": 25"));
        assertTrue(sourceMap.contains("data-plane-candidate-visual-carrier-unresolved"));
        assertTrue(sourceMap.contains("do not count as visual parity"));
    }

    @Test
    void generatedUnitKeepsSourceCombatDistinctFromRuntimeAdapter() throws IOException {
        String unit = Files.readString(ROOT.resolve(
                ("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/units/10001.json")));

        assertTrue(unit.contains("\"runtimeAdapter\""));
        assertTrue(unit.contains("\"status\": \"adaptation-open\""));
        assertTrue(unit.contains("\"sourceCombat\""));
        assertTrue(unit.contains("\"hpRaw\": 12000"));
        assertTrue(unit.contains("\"weaponRefs\""));
        assertTrue(unit.contains("41001"));
        assertTrue(unit.contains("43001"));
    }

    @Test
    void systemMapCarriesExplicitOpenWorkLedger() throws IOException {
        String systemMap = Files.readString(ROOT.resolve("framework/system-map.json"));
        assertTrue(systemMap.contains("\"gaps\""));
        assertTrue(systemMap.contains("reverse-engineering-required"));
        assertTrue(systemMap.contains("adaptation-required"));
    }
}
