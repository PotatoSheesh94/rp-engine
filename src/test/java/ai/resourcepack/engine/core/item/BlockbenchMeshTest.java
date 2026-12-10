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