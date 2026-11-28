package dev.capsulearena.format;

import dev.capsulearena.content.ContentIdentity;
import dev.capsulearena.testsupport.OriginalNames;
import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;

class ZoaNodePropertiesTest {
    @Test void inventoryLiteralShieldAndGlobalMaterialNodes() throws Exception {
        for(String id:new String[]{"3043","3128",OriginalNames.modelId(11126),"4062","3999"}) {
            byte[] b=Files.readAllBytes(Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/models/")+id+".mod"));
            var model=ZoaModParser.parse(b,id);
            for(var node:model.getBones())if(node.hasMesh()&&
                    (node.getName().startsWith("SLD_")||node.getSourceProperties()!=0))
                System.out.printf("sourceNodeProperties,%s,%s,%08X,%08X%n",id,node.getName(),node.getSourceProperties(),node.getSourceTextureFactor());
            assertFalse(model.getBones().isEmpty());
        }
    }
}
