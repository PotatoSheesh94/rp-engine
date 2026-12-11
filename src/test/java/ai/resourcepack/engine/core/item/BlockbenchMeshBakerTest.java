package ai.resourcepack.engine.core.item;

import com.google.gson.JsonParser;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BlockbenchMeshBakerTest {

    @Test
    void planeRotationMapsItsLocalAxesOntoTheSourceTriangle() throws Exception {
        String project = """
                {"elements":[{"type":"mesh","uuid":"mesh-a","origin":[0,0,0],
                  "vertices":{"a":[0,0,0],"b":[0,4,0],"c":[0,0,4]},
                  "faces":{"f":{"vertices":["a","b","c"],
                    "uv":{"a":[0,0],"b":[16,0],"c":[0,16]}}}}]}
                """;
        var meshes = BlockbenchMesh.read(JsonParser.parseString(project).getAsJsonObject());
        BufferedImage source = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
        source.setRGB(0, 0, 0xffffffff);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ImageIO.write(source, "png", bytes);

        BlockbenchMeshBaker.Result baked = BlockbenchMeshBaker.bake(
                meshes, Map.of(-1, bytes.toByteArray()), Map.of(), 16, 16,
                "test", "mesh", 0, true);
        assertEquals(1, baked.elements().size());
        var element = baked.elements().get(0);
        var vanillaRotation = element.getAsJsonObject("rotation");
        assertEquals(90.0, vanillaRotation.get("x").getAsDouble(), 1.0e-5);
        assertEquals(90.0, vanillaRotation.get("y").getAsDouble(), 1.0e-5);
        assertEquals(0.0, vanillaRotation.get("z").getAsDouble(), 1.0e-5);
        assertEquals(element.get("from").toString(), vanillaRotation.get("origin").toString());
        var angles = element.getAsJsonObject("free_rotation").getAsJsonArray("angles");
        Matrix4f rotation = new Matrix4f().rotateXYZ(
                (float) Math.toRadians(angles.get(0).getAsDouble()),
                (float) Math.toRadians(angles.get(1).getAsDouble()),
                (float) Math.toRadians(angles.get(2).getAsDouble()));

        Vector3f localX = rotation.transformDirection(new Vector3f(1, 0, 0));
        Vector3f localY = rotation.transformDirection(new Vector3f(0, 1, 0));
        Vector3f localZ = rotation.transformDirection(new Vector3f(0, 0, 1));
        assertEquals(0f, localX.x, 1.0e-5f);
        assertEquals(1f, localX.y, 1.0e-5f);
        assertEquals(0f, localX.z, 1.0e-5f);
        assertEquals(0f, localY.x, 1.0e-5f);
        assertEquals(0f, localY.y, 1.0e-5f);
        assertEquals(1f, localY.z, 1.0e-5f);
        assertEquals(1f, localZ.x, 1.0e-5f);
        assertEquals(0f, localZ.y, 1.0e-5f);
        assertEquals(0f, localZ.z, 1.0e-5f);
    }

    @Test
    void samplesMeshUvsUsingTheTextureUvDimensionsNotProjectResolution() throws Exception {
        String project = """
                {"textures":[{"uuid":"tex-0"}],
                 "elements":[{"type":"mesh","uuid":"mesh-a","origin":[0,0,0],
                  "vertices":{"a":[0,0,0],"b":[4,0,0],"c":[0,4,0]},
                  "faces":{"f":{"vertices":["a","b","c"],
                    "uv":{"a":[0,0],"b":[64,0],"c":[0,64]},"texture":0}}}]}
                """;
        var meshes = BlockbenchMesh.read(JsonParser.parseString(project).getAsJsonObject());
        BufferedImage source = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < source.getHeight(); y++) {
            for (int x = 0; x < source.getWidth(); x++) {
                source.setRGB(x, y, 0xff000000 | (x << 16) | (y << 8));
            }
        }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ImageIO.write(source, "png", bytes);

        BlockbenchMeshBaker.Result baked = BlockbenchMeshBaker.bake(
                meshes, Map.of(0, bytes.toByteArray()),
                Map.of(0, new BlockbenchMeshBaker.UvSize(64, 64)),
                16, 16, "test", "uv", 0);
        BufferedImage result = ImageIO.read(new java.io.ByteArrayInputStream(
                baked.images().get("uv_mesh_0")));

        assertEquals(64, result.getWidth(),
                "a 64-texel UV span across four model pixels must retain its source texel density");
        assertEquals(64, result.getHeight());
        assertEquals(source.getRGB(40, 8), result.getRGB(40, 55),
                "the generated plane must sample the corresponding source texel, not stretch the UV region");
    }

    @Test
    void preservesLowTexelDensityWhenSmallUvIslandCoversLargeGeometry() throws Exception {
        String project = """
                {"textures":[{"uuid":"tex-0"}],
                 "elements":[{"type":"mesh","uuid":"mesh-a","origin":[0,0,0],
                  "vertices":{"a":[0,0,0],"b":[10,0,0],"c":[10,10,0],"d":[0,10,0]},
                  "faces":{"quad":{"vertices":["a","b","c","d"],
                    "uv":{"a":[0,0],"b":[4,0],"c":[4,4],"d":[0,4]},"texture":0}}}]}
                """;
        var meshes = BlockbenchMesh.read(JsonParser.parseString(project).getAsJsonObject());
        BufferedImage source = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < source.getHeight(); y++) {
            for (int x = 0; x < source.getWidth(); x++) {
                source.setRGB(x, y, 0xff000000 | (x << 16) | (y << 8));
            }
        }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ImageIO.write(source, "png", bytes);

        BlockbenchMeshBaker.Result baked = BlockbenchMeshBaker.bake(
                meshes, Map.of(0, bytes.toByteArray()),
                Map.of(0, new BlockbenchMeshBaker.UvSize(64, 64)),
                16, 16, "test", "sparse_uv", 0);
        BufferedImage result = ImageIO.read(new java.io.ByteArrayInputStream(
                baked.images().get("sparse_uv_mesh_0")));

        assertEquals(4, result.getWidth(),
                "four source texels mapped across ten model pixels must stay four texels wide");
        assertEquals(4, result.getHeight(),
                "the generated texture must preserve the source UV density instead of enlarging the island");
    }

    @Test
    void combinesCoplanarTrianglesIntoOneDisplayPlane() throws Exception {
        String project = """
                {"elements":[{"type":"mesh","uuid":"mesh-a","origin":[0,0,0],
                  "vertices":{"a":[0,0,0],"b":[4,0,0],"c":[4,4,0],"d":[0,4,0]},
                  "faces":{"quad":{"vertices":["a","b","c","d"],
                    "uv":{"a":[0,0],"b":[16,0],"c":[16,16],"d":[0,16]}}}}]}
                """;
        var meshes = BlockbenchMesh.read(JsonParser.parseString(project).getAsJsonObject());
        BufferedImage source = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
        source.setRGB(0, 0, 0xffabcdef);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ImageIO.write(source, "png", bytes);

        BlockbenchMeshBaker.Result baked = BlockbenchMeshBaker.bake(
                meshes, Map.of(-1, bytes.toByteArray()), Map.of(), 16, 16,
                "test", "quad", 0);

        assertEquals(2, BlockbenchMesh.triangulate(meshes.get(0)).size());
        assertEquals(1, baked.elements().size(), "both triangles share one plane and one display part");
        BufferedImage texture = ImageIO.read(new java.io.ByteArrayInputStream(
                baked.images().get("quad_mesh_0")));
        assertTrue((texture.getRGB(0, 0) >>> 24) != 0);
        assertTrue((texture.getRGB(texture.getWidth() - 1, texture.getHeight() - 1) >>> 24) != 0);
    }

    @Test
    void triangleTextureKeepsTransparentPixelsOutsideTheMeshFace() throws Exception {
        String project = """
                {"elements":[{"type":"mesh","uuid":"mesh-a","origin":[0,0,0],
                  "vertices":{"a":[0,0,0],"b":[4,0,0],"c":[0,4,0]},
                  "faces":{"f":{"vertices":["a","b","c"],
                    "uv":{"a":[0,0],"b":[16,0],"c":[0,16]}}}}]}
                """;
        var meshes = BlockbenchMesh.read(JsonParser.parseString(project).getAsJsonObject());
        BufferedImage source = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
        source.setRGB(0, 0, 0xffabcdef);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ImageIO.write(source, "png", bytes);

        BlockbenchMeshBaker.Result baked = BlockbenchMeshBaker.bake(
                meshes, Map.of(-1, bytes.toByteArray()), Map.of(), 16, 16,
                "test", "mesh", 0);
        byte[] png = baked.images().get("mesh_mesh_0");
        assertNotNull(png);
        BufferedImage result = ImageIO.read(new java.io.ByteArrayInputStream(png));
        assertNotNull(result);
        assertTrue((result.getRGB(0, 3) >>> 24) != 0, "a pixel inside the triangle remains visible");
        assertEquals(0, result.getRGB(3, 0) >>> 24, "pixels outside the triangle stay transparent");
    }
}
