package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;
import dev.capsulearena.combat.SourceSniperControl;
import java.nio.file.Files;
import java.nio.file.Path;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.zip.GZIPInputStream;
public final class NativeSniperInputOracle {
    private NativeSniperInputOracle() {}
    public static int verify(Path root) throws Exception {
        int count=0;
        try(var in=new BufferedReader(new InputStreamReader(new GZIPInputStream(Files.newInputStream(root.resolve((ContentIdentity.researchPrefix()+"map/native-camera/sniper-input.csv.gz"))))))) {
            String line;
            while((line=in.readLine())!=null) {
                String[] r=line.split(",");
                if(r[0].equals("key")) {
                    int state=SourceSniperControl.sampleKey(n(r,1),n(r,2)!=0);
                    eq(state,n(r,5),line);eq(state==2?1:0,n(r,6),line);eq(state==2||state==3?1:0,n(r,7),line);
                    eq(SourceSniperControl.eligibleEdge(state,n(r,3),n(r,4))?1:0,n(r,8),line);count++;
                } else if(r[0].equals("fsm")) {
                    var decision=n(r,1)==0?SourceSniperControl.scopedUpdate(n(r,2)!=0,n(r,3)!=0,n(r,4)!=0,n(r,5)!=0)
                        :SourceSniperControl.attackUpdate(n(r,4)!=0);
                    int next=switch(decision) {case EXIT->0x20;case FIRE->0x84;case RETURN_TO_SCOPE->0x70;default->-1;};
                    eq(next,n(r,7),line);eq(2,n(r,8),line);count++;
                }
            }
        }
        eq(168,count,"native sniper row coverage");return count;
    }
    private static int n(String[] r,int i) {return Integer.parseInt(r[i]);}
    private static void eq(int expected,int actual,String context) {
        if(expected!=actual)throw new IllegalStateException(context+" expected="+expected+" actual="+actual);
    }
}
