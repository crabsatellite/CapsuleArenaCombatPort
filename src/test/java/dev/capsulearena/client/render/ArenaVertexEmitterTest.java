package dev.capsulearena.client.render;

import dev.capsulearena.content.ContentIdentity;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.*;

final class ArenaVertexEmitterTest {
    private static float[] affine(float x,float y,float z) {
        return new float[]{x,0,0,0,0,y,0,0,0,0,z,0,0,0,0,1};
    }
    private static float[] normal(float[] matrix,float x,float y,float z) {
        var out=new float[3];ArenaVertexEmitter.sourceNormalTransform(matrix).transform(x,y,z,out);return out;
    }
    @Test void nonuniformSourceScaleUsesInverseTransposeAndUnitNormals() {
        var n=normal(affine(2,1,1),1,1,0);
        assertEquals(1/Math.sqrt(5),n[0],1e-6);
        assertEquals(2/Math.sqrt(5),n[1],1e-6);
        assertEquals(0,-2*n[0]+n[1],1e-6,"normal stays perpendicular to the transformed tangent");
        assertEquals(1,n[0]*n[0]+n[1]*n[1]+n[2]*n[2],1e-6);
    }
    @Test void negativeDeterminantDoesNotFlipTheCofactorOrientation() {
        assertArrayEquals(new float[]{-1,0,0},normal(affine(-2,3,4),1,0,0),1e-6f);
        assertArrayEquals(new float[]{0,1,0},normal(affine(-2,3,4),0,1,0),1e-6f);
    }
    @Test void zeroAndSingularCasesStayFiniteWithoutInventingAnUpNormal() {
        assertArrayEquals(new float[]{0,0,0},normal(affine(1,1,1),0,0,0));
        assertTrue(ArenaVertexEmitter.sourceNormalTransform(affine(1,0,1)).singular());
        assertArrayEquals(new float[]{0,0,0},normal(affine(1,0,1),1,1,1));
    }
    @Test void uniformScaleMagnitudeCannotLeakIntoPackedVertexNormals() {
        for(float scale:new float[]{.0001f, .2f,1,12,10000}) {
            var n=normal(affine(scale,scale,scale),.6f,.8f,0);
            assertArrayEquals(new float[]{.6f,.8f,0},n,1e-6f);
        }
    }
    @Test void sourceRowVectorShearAndRotationKeepTheirOwnNormalConvention() {
        float[] shear={1,1,0,0,0,1,0,0,0,0,2,0,12,-3,8,1};
        assertArrayEquals(new float[]{-(float)Math.sqrt(.5),(float)Math.sqrt(.5),0},normal(shear,0,1,0),1e-6f);
        float[] rotation={0,1,0,0,-1,0,0,0,0,0,1,0,0,0,0,1};
        assertArrayEquals(new float[]{0,1,0},normal(rotation,1,0,0),1e-6f);
        shear[0]=Float.NaN;
        assertThrows(IllegalArgumentException.class,()->normal(shear,0,1,0));
    }

    @Test void literalPackagedMeshNormalsKeepTheirTransformedTangentOrthogonality() throws Exception {
        var root=java.nio.file.Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()));
        var models=new java.util.TreeSet<String>();
        try(var paths=java.nio.file.Files.list(root.resolve("units"))) {
            for(var path:paths.filter(p->p.toString().endsWith(".json")).toList())
                models.add(com.google.gson.JsonParser.parseString(java.nio.file.Files.readString(path))
                        .getAsJsonObject().get("model").getAsString());
        }
        int samples=0,directionDifferences=0,lengthDifferences=0,singularGroups=0;
        var examples=new java.util.ArrayList<String>();
        for(String model:models) {
            var baked=new dev.capsulearena.client.model.BakedArenaModel(dev.capsulearena.format.ZoaModParser.parse(
                    java.nio.file.Files.readAllBytes(root.resolve("models/"+model+".mod")),model));
            for(var bone:baked.getMeshBones()) for(var group:bone.meshGroups) {
                var matrix=bone.restWorldTM;var transform=ArenaVertexEmitter.sourceNormalTransform(matrix);
                if(transform.singular()){singularGroups++;continue;}
                var result=new float[3];
                for(int vertex=0;vertex<Math.min(32,group.normals.length/3);vertex++) {
                    float nx=group.normals[vertex*3],ny=group.normals[vertex*3+1],nz=group.normals[vertex*3+2];
                    double originalLength=Math.sqrt((double)nx*nx+(double)ny*ny+(double)nz*nz);
                    if(originalLength==0)continue;
                    transform.transform(nx,ny,nz,result);
                    double tx=ny,ty=-nx,tz=0;
                    if(tx==0&&ty==0){tx=0;ty=nz;tz=-ny;}
                    double wx=tx*matrix[0]+ty*matrix[4]+tz*matrix[8];
                    double wy=tx*matrix[1]+ty*matrix[5]+tz*matrix[9];
                    double wz=tx*matrix[2]+ty*matrix[6]+tz*matrix[10];
                    double tangentLength=Math.sqrt(wx*wx+wy*wy+wz*wz);
                    assertEquals(0,result[0]*wx+result[1]*wy+result[2]*wz,
                            2e-5*Math.max(1,tangentLength),model+"/"+bone.name);
                    assertEquals(1,(double)result[0]*result[0]+(double)result[1]*result[1]+(double)result[2]*result[2],2e-5);
                    double ox=nx*matrix[0]+ny*matrix[4]+nz*matrix[8];
                    double oy=nx*matrix[1]+ny*matrix[5]+nz*matrix[9];
                    double oz=nx*matrix[2]+ny*matrix[6]+nz*matrix[10];
                    double oldLength=Math.sqrt(ox*ox+oy*oy+oz*oz);
                    if(Math.abs(oldLength-1)>1e-4)lengthDifferences++;
                    if(oldLength>0&&Math.abs(1-(ox*result[0]+oy*result[1]+oz*result[2])/oldLength)>1e-5) {
                        directionDifferences++;
                        if(examples.size()<6)examples.add(model+"/"+bone.name+"/"+vertex);
                    }
                    samples++;
                }
            }
        }
        assertTrue(samples>0);assertTrue(directionDifferences>0,"literal corpus must expose actual direction errors");
        System.out.println("SOURCE_NORMAL_CORPUS models="+models.size()+" samples="+samples+
                " wrongDirections="+directionDifferences+" nonUnit="+lengthDifferences+" singularGroups="+singularGroups+" examples="+examples);
    }
    @Test
    void sourceModelOpacityMultipliesMaterialAlpha() {
        assertEquals(204, ArenaVertexEmitter.multipliedAlpha(0xFFFFFFFF, 0.8f));
        assertEquals(26, ArenaVertexEmitter.multipliedAlpha(0xFFFFFFFF, 0.1f));
        assertEquals(0, ArenaVertexEmitter.multipliedAlpha(0xFFFFFFFF, 0.0f));
        assertEquals(128, ArenaVertexEmitter.multipliedAlpha(0x8000FF00, 1.0f));
        assertEquals(0,ArenaVertexEmitter.multipliedAlpha(0x0000FF00,1f));
    }

}
