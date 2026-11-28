package dev.capsulearena.combat;

import dev.capsulearena.content.ContentIdentity;

import dev.capsulearena.format.ZoaModParser;
import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import static org.junit.jupiter.api.Assertions.*;

/** Static source asset inventory only, not an original/MC ray execution receipt. */
final class SourceFunnelRayAnchorCoverageTest {
    @Test void everyPackagedNormalActorModelHasAnExplicitNamedOrAbsentAnchorDisposition()throws Exception {
        var models=new HashSet<String>();int named=0,absent=0;
        for(var profile:SourceFunnelActorProfile.all().values())for(int slot=0;slot<6;slot++)models.add(profile.modelPathForFunnelId(slot));
        for(String model:models){
            String normalized=model.replace('\\','/');String filename=normalized.substring(normalized.lastIndexOf('/')+1);
            var parsed=ZoaModParser.parse(Files.readAllBytes(Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/models"),filename)),filename);
            var nodes=parsed.getBones().stream().filter(b->b.getName().equals("FUNNEL")).toList();
            if(nodes.isEmpty())absent++;else {
                named++;for(var node:nodes){var tm=node.getWorldTM();assertEquals(16,tm.length);
                    System.out.println("FUNNEL_RAY_ANCHOR model="+filename+" node="+node.getIndex()+" parent="+node.getParentId()+" loadedXYZ="+tm[12]+","+tm[13]+","+tm[14]);}
            }
        }
        assertFalse(models.isEmpty());assertEquals(models.size(),named+absent);
        System.out.println("FUNNEL_RAY_ANCHOR_INVENTORY models="+models.size()+" named="+named+" nativeAbsentFallback="+absent+" runtimeAndAnimatedNodeTransform=OPEN");
    }
}
