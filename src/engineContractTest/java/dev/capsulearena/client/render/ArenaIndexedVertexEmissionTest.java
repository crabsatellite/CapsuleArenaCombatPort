package dev.capsulearena.client.render;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Actual Minecraft PoseStack/VertexConsumer types,without starting a game. */
final class ArenaIndexedVertexEmissionTest {
    private static float[] affine(float x,float y,float z) {
        return new float[]{x,0,0,0,0,y,0,0,0,0,z,0,0,0,0,1};
    }
    private static final class RecordingConsumer implements com.mojang.blaze3d.vertex.VertexConsumer {
        final java.util.List<String> calls=new java.util.ArrayList<>();
        final java.util.List<Integer> bits=new java.util.ArrayList<>();
        Runnable nested;int vertices,normals;
        void values(float... values){for(float value:values)bits.add(Float.floatToRawIntBits(value));}
        @Override public com.mojang.blaze3d.vertex.VertexConsumer addVertex(float x,float y,float z){
            calls.add("vertex");values(x,y,z);vertices++;
            if(nested!=null){var action=nested;nested=null;action.run();}
            // A distinct fluent consumer per vertex must still receive NORMAL.
            return new com.mojang.blaze3d.vertex.VertexConsumer(){
                public com.mojang.blaze3d.vertex.VertexConsumer addVertex(float a,float b,float c){throw new AssertionError("cached consumer");}
                public com.mojang.blaze3d.vertex.VertexConsumer setColor(int a,int b,int c,int d){calls.add("color");bits.add(a);bits.add(b);bits.add(c);bits.add(d);return this;}
                public com.mojang.blaze3d.vertex.VertexConsumer setUv(float a,float b){calls.add("uv");values(a,b);return this;}
                public com.mojang.blaze3d.vertex.VertexConsumer setUv1(int a,int b){calls.add("overlay");bits.add(a);bits.add(b);return this;}
                public com.mojang.blaze3d.vertex.VertexConsumer setUv2(int a,int b){calls.add("light");bits.add(a);bits.add(b);return this;}
                public com.mojang.blaze3d.vertex.VertexConsumer setNormal(float a,float b,float c){calls.add("normal");values(a,b,c);normals++;return this;}
            };
        }
        public com.mojang.blaze3d.vertex.VertexConsumer setColor(int a,int b,int c,int d){throw new AssertionError("wrong root consumer");}
        public com.mojang.blaze3d.vertex.VertexConsumer setUv(float a,float b){throw new AssertionError("wrong root consumer");}
        public com.mojang.blaze3d.vertex.VertexConsumer setUv1(int a,int b){throw new AssertionError("wrong root consumer");}
        public com.mojang.blaze3d.vertex.VertexConsumer setUv2(int a,int b){throw new AssertionError("wrong root consumer");}
        public com.mojang.blaze3d.vertex.VertexConsumer setNormal(float a,float b,float c){throw new AssertionError("wrong root consumer");}
    }
    private static dev.capsulearena.client.model.BakedArenaModel.BakedMeshGroup indexedGroup(){
        return new dev.capsulearena.client.model.BakedArenaModel.BakedMeshGroup(
                new float[]{0,0,0, 1,0,0, 0,1,0, 1,1,1, Float.NaN,0,0},
                new float[]{0,0,0, .6f,.8f,0, 0,0,1, 1,1,1},
                new float[]{0,0, 1,0, 0,1, 1,1},new short[]{0,1,2,2,1,3},2,0xff123456,false,null);
    }
    private static RecordingConsumer uncached(com.mojang.blaze3d.vertex.PoseStack.Pose pose,
            dev.capsulearena.client.model.BakedArenaModel.BakedMeshGroup group,float[] world){
        var output=new RecordingConsumer();
        for(int face=0;face<group.faceCount;face++)for(int corner:new int[]{0,1,2,2}){
            int index=group.indices[face*3+corner]&0xffff;
            ArenaVertexEmitter.emitVertex(output,pose,group,index,
                    world[0],world[1],world[2],world[4],world[5],world[6],world[8],world[9],world[10],world[12],world[13],world[14],
                    0x12,0x34,0x56,0xff,0x00e000f0,0x00030004);
        }
        return output;
    }
    private static void optimized(RecordingConsumer output,com.mojang.blaze3d.vertex.PoseStack.Pose pose,
            dev.capsulearena.client.model.BakedArenaModel.BakedMeshGroup group,float[] world){
        ArenaVertexEmitter.emitGroup(output,pose,group,world,0xff123456,0x00e000f0,0x00030004);
    }
    @Test void indexedGroupCacheMatchesUncachedEveryDefinedAttributeAndCallRawBits(){
        var wide=indexedGroup();
        var positions=new float[65536*3];var normals=new float[positions.length];var uvs=new float[65536*2];
        positions[65535*3]=7;normals[65535*3+1]=1;uvs[65535*2]=.7f;
        var maximum=new dev.capsulearena.client.model.BakedArenaModel.BakedMeshGroup(positions,normals,uvs,new short[]{0,-1,0},1,0xff123456,false,null);
        for(var group:new dev.capsulearena.client.model.BakedArenaModel.BakedMeshGroup[]{wide,maximum})
        for(float[] world:new float[][]{affine(1,1,1),affine(-2,3,4),affine(1,0,1),
                {1,1,0,0,0,1,0,0,0,0,2,0,12,-3,8,1}}){
            for(boolean nonuniform:new boolean[]{false,true}){
                var stack=new com.mojang.blaze3d.vertex.PoseStack();
                stack.mulPose(new org.joml.Quaternionf().rotationXYZ(.2f,-.5f,.8f));
                if(nonuniform)stack.scale(.2f,.7f,-1.4f);
                var expected=uncached(stack.last(),group,world);var actual=new RecordingConsumer();
                optimized(actual,stack.last(),group,world);
                assertEquals(group.faceCount*4,actual.vertices);assertEquals(group.faceCount*4,actual.normals);
                assertEquals(expected.calls,actual.calls);assertEquals(expected.bits,actual.bits);
            }
        }
    }
    @Test void nestedConsumerEmissionCannotOverwriteTheOuterGroupCache(){
        var outer=indexedGroup();var inner=indexedGroup();
        var pose=new com.mojang.blaze3d.vertex.PoseStack();pose.scale(.3f,.7f,1.4f);
        var world=affine(1,2,3);var innerWorld=affine(-7,4,.5f);
        var expected=uncached(pose.last(),outer,world);var nested=new RecordingConsumer();
        var actual=new RecordingConsumer();actual.nested=()->optimized(nested,pose.last(),inner,innerWorld);
        optimized(actual,pose.last(),outer,world);
        assertEquals(expected.calls,actual.calls);assertEquals(expected.bits,actual.bits);
        var expectedNested=uncached(pose.last(),inner,innerWorld);
        assertEquals(expectedNested.bits,nested.bits);assertEquals(8,nested.normals);
        // A following call with different transforms must not reuse old stamps.
        var following=new RecordingConsumer();optimized(following,pose.last(),outer,innerWorld);
        assertEquals(expectedNested.bits,following.bits);
    }
}
