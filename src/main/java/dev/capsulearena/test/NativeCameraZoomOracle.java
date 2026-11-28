package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import dev.capsulearena.client.camera.SourceOrbitCamera;
import java.nio.file.Files;
import java.nio.file.Path;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.zip.GZIPInputStream;

/** Per-update comparisons to the original PE's camera vtable functions. */
public final class NativeCameraZoomOracle {
    private NativeCameraZoomOracle() {}
    public static int verify(Path root) throws Exception {
        SourceOrbitCamera camera=null;int rows=0;
        try(var in=new BufferedReader(new InputStreamReader(new GZIPInputStream(
                Files.newInputStream(root.resolve((ContentIdentity.researchPrefix()+"map/native-camera/zoom.csv.gz"))))))) {
            String line;
            while((line=in.readLine())!=null) {
                if(!line.startsWith("zoom,"))continue;
                String[] r=line.split(",");int step=Integer.parseInt(r[3]),event=Integer.parseInt(r[4]);
                if(step==0)camera=new SourceOrbitCamera(new SourceOrbitCamera.Profile(230,-230,115),1);
                if(camera==null)throw new IllegalStateException("zoom fixture did not initialize");
                if(event==1)camera.enterSniper(value(r[5]));
                if(event==2)camera.leaveSniper();
                // event3 changes native unit+D18 but must not change the camera target.
                camera.update(false);
                exact(r[6],camera.snapshot().fov(),"fov "+r[1]+"/"+r[2]+"/"+step);
                exact(r[7],camera.targetFov(),"target "+step);
                rows++;
            }
        }
        if(rows!=1536)throw new IllegalStateException("native zoom grid incomplete: "+rows);
        return rows;
    }
    private static float value(String hex) {return Float.intBitsToFloat(Integer.parseUnsignedInt(hex,16));}
    private static void exact(String hex,float value,String label) {
        if(Integer.parseUnsignedInt(hex,16)!=Float.floatToRawIntBits(value))
            throw new IllegalStateException(label+" native="+hex+" port="+Integer.toHexString(Float.floatToRawIntBits(value)));
    }
}
