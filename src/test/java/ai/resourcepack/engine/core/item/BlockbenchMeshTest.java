package ai.resourcepack.engine.core.item;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class BlockbenchMeshTest {
    @Test
    void readsMeshVerticesFacesUvAndNestedOutlinerTransforms() {
        String source = """
                {
                  "textures": [{"uuid":"tex-a"}],
                  "groups": [
                    {"uuid":"root","name":"root","origin":[0,0,0],"rotation":[0,0,0]},
                    {"uuid":"bone-door","name":"door","origin":[0,3,-4],"rotation":[0,0,0]}
                  ],
                  "outliner": [{"uuid":"root","children":[{"uuid":"bone-door","children":["mesh-door"]}]}],
                  "elements": [{
                    "type":"mesh","uuid":"mesh-door","name":"door","origin":[0,3,-4],"rotation":[0,0,0],
                    "vertices":{"a":[0,0,0],"b":[1,0,0],"c":[1,1,0],"d":[0,1,0]},
                    "faces":{"face-a":{"vertices":["a","b","c","d"],
                      "uv":{"a":[0,0],"b":[16,0],"c":[16,16],"d":[0,16]},"texture":"tex-a"}}
                  }]
                }
                """;
        List<BlockbenchMesh.Mesh> meshes = BlockbenchMesh.read(JsonParser.parseString(source).getAsJsonObject());
        assertEquals(1, meshes.size());
        BlockbenchMesh.Mesh mesh = meshes.get(0);
        assertEquals("mesh-door", mesh.uuid());
        assertEquals("door", mesh.groupName());
        assertEquals("bone-door", mesh.groupUuid());
        assertEquals(2, mesh.groupPath().size());
        assertEquals("root", mesh.groupPath().get(0).name());
        assertEquals("door", mesh.groupPath().get(1).name());
        assertEquals("root", mesh.groupPath().get(1).parentUuid());
        assertEquals(new BlockbenchMesh.Vec3(0,3,-4), mesh.groupPath().get(1).origin());
        assertEquals(new BlockbenchMesh.Vec3(0,3,-4), mesh.origin());
        assertEquals(4, mesh.vertices().size());
        assertEquals(1, mesh.faces().size());
        BlockbenchMesh.Face face = mesh.faces().get(0);
        assertEquals(List.of("a","b","c","d"), face.vertices());
        assertEquals(new BlockbenchMesh.Uv(16,16), face.uvs().get("c"));
        assertEquals(0, face.texture());
    }

    @Test
    void readsLegacyInlineOutlinerGroupTransforms() {
        String source = """
                {"outliner":[{"name":"legacy-bone","uuid":"legacy-group","origin":[1,0,0],
                  "rotation":[0,0,90],"children":["mesh-a"]}],
                 "elements":[{"type":"mesh","uuid":"mesh-a","origin":[0,0,0],"rotation":[0,0,0],
                   "vertices":{"a":[2,0,0],"b":[3,0,0],"c":[2,1,0]},
                   "faces":{"f":{"vertices":["a","b","c"],
                     "uv":{"a":[0,0],"b":[1,0],"c":[0,1]}}}}]}
                """;
        BlockbenchMesh.Mesh mesh = BlockbenchMesh.read(JsonParser.parseString(source).getAsJsonObject()).get(0);

        assertEquals(1, mesh.groupPath().size());
        assertEquals("legacy-bone", mesh.groupPath().get(0).name());
        BlockbenchMesh.Vec3 transformed = BlockbenchMesh.transformedVertices(mesh).get("a");
        assertEquals(1.0, transformed.x(), 1.0e-9);
        assertEquals(1.0, transformed.y(), 1.0e-9);
        assertEquals(0.0, transformed.z(), 1.0e-9);
    }

    @Test
    void resolvesMeshAndNestedGroupTransformsFromInnerToOuter() {
        String source = """
                {"groups":[
                  {"uuid":"root","name":"root","origin":[0,0,0],"rotation":[0,0,90]},
                  {"uuid":"inner","name":"inner","origin":[1,0,0],"rotation":[0,0,90]}],
                 "outliner":[{"uuid":"root","children":[{"uuid":"inner","children":["mesh-a"]}]}],
                 "elements":[{"type":"mesh","uuid":"mesh-a","origin":[1,0,0],"rotation":[0,0,90],
                   "vertices":{"v":[1,0,0],"v2":[2,0,0],"v3":[1,1,0]},
                   "faces":{"f":{"vertices":["v","v2","v3"],"uv":{"v":[0,0],"v2":[1,0],"v3":[0,1]}}}}]}
                """;
        BlockbenchMesh.Mesh mesh = BlockbenchMesh.read(JsonParser.parseString(source).getAsJsonObject()).get(0);
        BlockbenchMesh.Vec3 transformed = BlockbenchMesh.transformedVertices(mesh).get("v");
        assertEquals(0.0, transformed.x(), 1.0e-9);
        assertEquals(0.0, transformed.y(), 1.0e-9);
        assertEquals(0.0, transformed.z(), 1.0e-9);
    }

    @Test
    void transformedTriangulationAppliesMeshAndGroupRotationsToCorners() {
        String source = """
                {"groups":[
                  {"uuid":"root","name":"root","origin":[0,0,0],"rotation":[0,0,90]},
                  {"uuid":"inner","name":"inner","origin":[1,0,0],"rotation":[0,0,90]}],
                 "outliner":[{"uuid":"root","children":[{"uuid":"inner","children":["mesh-a"]}]}],
                 "elements":[{"type":"mesh","uuid":"mesh-a","origin":[1,0,0],"rotation":[0,0,90],
                   "vertices":{"v":[1,0,0],"v2":[2,0,0],"v3":[1,1,0]},
                   "faces":{"f":{"vertices":["v","v2","v3"],
                     "uv":{"v":[0,0],"v2":[1,0],"v3":[0,1]}}}}]}
                """;
        BlockbenchMesh.Mesh mesh = BlockbenchMesh.read(JsonParser.parseString(source).getAsJsonObject()).get(0);
        BlockbenchMesh.Triangle triangle = BlockbenchMesh.triangulateTransformed(mesh).get(0);
        assertEquals(0.0, triangle.a().position().x(), 1.0e-9);
        assertEquals(0.0, triangle.a().position().y(), 1.0e-9);
        assertEquals(0.0, triangle.a().position().z(), 1.0e-9);
        assertEquals(0.0, triangle.b().position().x(), 1.0e-9);
        assertEquals(-1.0, triangle.b().position().y(), 1.0e-9);
        assertEquals(1.0, triangle.c().position().x(), 1.0e-9);
        assertEquals(0.0, triangle.c().position().y(), 1.0e-9);
        assertEquals(new BlockbenchMesh.Uv(1, 0), triangle.b().uv());
        assertEquals("mesh-a", triangle.meshUuid());
    }

    @Test
    void acceptsTrianglesAndKeepsFacesWithMoreThanFourCorners() {
        String source = """
                {"elements":[{"type":"mesh","vertices":{
                  "a":[0,0,0],"b":[1,0,0],"c":[1,1,0],"d":[0,1,0],"e":[0.5,2,0]},
                  "faces":{"triangle":{"vertices":["a","b","c"],"uv":{},"texture":-1},
                    "pentagon":{"vertices":["a","b","c","d","e"],"uv":{},"texture":-1}}}]}
                """;
        List<BlockbenchMesh.Mesh> meshes = BlockbenchMesh.read(JsonParser.parseString(source).getAsJsonObject());
        assertEquals(1, meshes.size());
        assertEquals(2, meshes.get(0).faces().size());
        assertEquals(5, meshes.get(0).faces().get(1).vertices().size());
    }

    @Test
    void fanTriangulationPreservesPolygonWindingUvsAndTextureSlot() {
        String source = """
                {"textures":[{"uuid":"tex-a"}],
                 "elements":[{"type":"mesh","uuid":"mesh-a","vertices":{
                   "a":[0,0,0],"b":[2,0,0],"c":[2,2,0],"d":[1,3,0],"e":[0,2,0]},
                   "faces":{"poly":{"vertices":["a","b","c","d","e"],
                     "uv":{"a":[0,0],"b":[16,0],"c":[16,16],"d":[8,24],"e":[0,16]},
                     "texture":"tex-a"}}}]}
                """;
        BlockbenchMesh.Mesh mesh = BlockbenchMesh.read(JsonParser.parseString(source).getAsJsonObject()).get(0);
        List<BlockbenchMesh.Triangle> triangles = BlockbenchMesh.fanTriangulate(mesh);
        assertEquals(3, triangles.size());
        assertEquals("a", triangles.get(0).a().vertex());
        assertEquals("b", triangles.get(0).b().vertex());
        assertEquals("c", triangles.get(0).c().vertex());
        assertEquals("a", triangles.get(2).a().vertex());
        assertEquals("d", triangles.get(2).b().vertex());
        assertEquals("e", triangles.get(2).c().vertex());
        assertEquals(new BlockbenchMesh.Uv(8,24), triangles.get(2).b().uv());
        assertEquals(0, triangles.get(1).texture());
        assertEquals("mesh-a", triangles.get(0).meshUuid());
    }

    @Test
    void triangulatesConcavePolygonWithoutChangingCornerAttributes() {
        String source = """
                {"textures":[{"uuid":"tex-a"}],
                 "elements":[{"type":"mesh","uuid":"concave","vertices":{
                   "a":[0,0,0],"b":[3,0,0],"c":[3,3,0],"d":[1.5,1,0],"e":[0,3,0]},
                   "faces":{"f":{"vertices":["a","b","c","d","e"],
                     "uv":{"a":[0,0],"b":[30,0],"c":[30,30],"d":[15,10],"e":[0,30]},
                     "texture":"tex-a"}}}]}
                """;
        BlockbenchMesh.Mesh mesh = BlockbenchMesh.read(JsonParser.parseString(source).getAsJsonObject()).get(0);
        List<BlockbenchMesh.Triangle> triangles = BlockbenchMesh.triangulate(mesh);
        assertEquals(3, triangles.size());
        for (BlockbenchMesh.Triangle triangle : triangles) {
            assertEquals("concave", triangle.meshUuid());
            assertEquals(0, triangle.texture());
            assertNotNull(triangle.a().uv());
            assertNotNull(triangle.b().uv());
            assertNotNull(triangle.c().uv());
            assertEquals(1, Math.signum(
                    (triangle.b().position().x() - triangle.a().position().x())
                    * (triangle.c().position().y() - triangle.a().position().y())
                    - (triangle.b().position().y() - triangle.a().position().y())
                    * (triangle.c().position().x() - triangle.a().position().x())));
        }
    }

    @Test
    void ignoresMalformedFacesWithoutDiscardingOtherValidFaces() {
        String source = """
                {"elements":[{"type":"mesh","vertices":{"a":[0,0,0],"b":[1,0,0],"c":[0,1,0]},
                  "faces":{"good":{"vertices":["a","b","c"],"uv":{}},
                    "bad":{"vertices":["a","missing","c"],"uv":{}}}}]}
                """;
        List<BlockbenchMesh.Mesh> meshes = BlockbenchMesh.read(JsonParser.parseString(source).getAsJsonObject());
        assertEquals(1, meshes.size());
        assertEquals(1, meshes.get(0).faces().size());
        assertNotNull(meshes.get(0).vertices().get("a"));
    }
}