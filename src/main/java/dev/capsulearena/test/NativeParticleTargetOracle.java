package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Raw complete-current-EXE target-emitter birth rows; generator authenticates their provenance. */
public final class NativeParticleTargetOracle {
    private NativeParticleTargetOracle() {}

    public static List<String[]> rows(Path root) throws Exception {
        List<String[]> rows=new ArrayList<>();
        for(String cw:List.of("027f","037f")) {
            for(String line:Files.readAllLines(root.resolve(("build/native/"+ContentIdentity.researchPrefix()+"particle-target-")+cw+".stdout.csv")))
                if(line.startsWith("target,"))rows.add(line.split(","));
        }
        if(rows.size()!=198)throw new IllegalStateException("incomplete native target-emitter grid");
        return rows;
    }

    public static float f(String bits){return Float.intBitsToFloat((int)Long.parseLong(bits,16));}
}
