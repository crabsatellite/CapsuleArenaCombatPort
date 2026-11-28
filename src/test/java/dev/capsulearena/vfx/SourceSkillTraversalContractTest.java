package dev.capsulearena.vfx;
import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;
class SourceSkillTraversalContractTest {
    @Test void childHideTraversalGateIsAfterLogicalLifetimeAndBeforeTruthUpdate() throws Exception {
        var text=Files.readString(Path.of("src/main/java/dev/capsulearena/vfx/ArenaEffect.java"));
        var frame=text.split("public void advanceRenderFrame\\(float deltaSeconds\\)")[1].split("/\\*\\* Matrix-latch")[0];
        assertTrue(frame.indexOf("advanceSourceLogicalLifetime")<frame.indexOf("if(!sourceChildRenderAdmitted)return"));
        assertTrue(frame.indexOf("if(!sourceChildRenderAdmitted)return")<frame.indexOf("SourceEffectRenderClock.advance"));
    }
}
