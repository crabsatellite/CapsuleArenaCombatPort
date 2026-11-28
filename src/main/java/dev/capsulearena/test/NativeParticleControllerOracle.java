package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;
import java.nio.file.*;import java.util.*;
/** Raw current-EXE inactive/auto-reset/ForcedRestore rows. */
public final class NativeParticleControllerOracle{
 private NativeParticleControllerOracle(){}
 public static List<String[]> rows(Path root)throws Exception{List<String[]> out=new ArrayList<>();for(String cw:List.of("027f","037f"))for(String line:Files.readAllLines(root.resolve(("build/native/"+ContentIdentity.researchPrefix()+"particle-controller-")+cw+".stdout.csv")))if(line.startsWith("controller,"))out.add(line.split(","));if(out.size()!=12288)throw new IllegalStateException("incomplete native controller grid");return out;}
 public static float f(String bits){return Float.intBitsToFloat((int)Long.parseLong(bits,16));}
}
