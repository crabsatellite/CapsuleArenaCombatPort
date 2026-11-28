package dev.capsulearena.client.camera;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SourceSpecialCameraRegistryTest {
    @Test
    void completeAttributedCameraCorpusLoadsFailClosed() {
        var root = SourceSpecialCameraRegistry.root();
        assertEquals(593, root.weaponCount());
        assertEquals(19534, root.callCount());
        assertEquals(19534, root.literalCallCount());
        assertEquals(0, root.unresolvedArgumentCallCount());
        assertEquals(569, root.controlFlowTemplateCount());
        assertEquals(101, root.apiSequenceTemplateCount());
        assertEquals(19247, root.directSetterSignatureCallCount());
        assertEquals(287, root.luaTinkerNormalizedSignatureCallCount());
        assertEquals(19534, root.typedConsumerCallCount());
        assertEquals(0, root.luaOverloadBindingReverseRequiredCallCount());
        assertEquals(593, root.controlFlowProgramCount());
        assertEquals(51747, root.controlFlowBasicBlockCount());
        assertEquals(18550, root.controlFlowBranchBlockCount());
        assertEquals(19534, root.controlFlowCameraCallAssignmentCount());
        assertEquals(16, root.controlFlowOpcodes().size());
        assertTrue(root.controlFlowOpcodes().containsAll(java.util.List.of(
                "CALL", "JMP", "EQ", "SELF", "SETTABLE")));
        assertEquals("source-corpus-camera-runtime-consumed-current-client-original-differential-open",
                root.runtimeStatus());
        var profile = SourceSpecialCameraRegistry.profile(43005);
        assertNotNull(profile);
        assertTrue(profile.roles().values().stream()
                .flatMap(role -> role.calls().stream())
                .anyMatch(call -> call.api().equals("SetAssailantLookAtRotate")
                        && call.arguments().isEmpty()));
    }

    @Test
    void absentWeaponDoesNotAcquireAPrototypeCamera() {
        assertNull(SourceSpecialCameraRegistry.profile(-1));
    }

    @Test void ballRetainsItsExactBranchGraphAndEveryCameraPcIsAssigned() {
        var role = SourceSpecialCameraRegistry.profile(43028).roles().get("ranged");
        assertEquals(428, role.controlFlow().instructionCount());
        assertEquals(78, role.controlFlow().basicBlockCount());
        assertEquals(27, role.controlFlow().branchBlockCount());
        assertEquals(18, role.controlFlow().cameraCallAssignmentCount());
    }
}
