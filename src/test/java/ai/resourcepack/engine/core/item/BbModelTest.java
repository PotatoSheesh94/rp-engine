package ai.resourcepack.engine.core.item;

import ai.resourcepack.engine.api.BuildReport;
import ai.resourcepack.engine.api.ContentSource;
import ai.resourcepack.engine.api.Diagnostic;
import ai.resourcepack.engine.api.LoadReport;
import ai.resourcepack.engine.core.content.ContentFolderLoader;
import ai.resourcepack.engine.core.pack.PackBuilder;
import ai.resourcepack.engine.core.registry.ContentRegistryImpl;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Reading a Blockbench save file, so nobody has to remember to export. */
class BbModelTest {

    /** A one-pixel PNG, embedded the way Blockbench embeds one. */
    private static final String PNG_BASE64 =
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk"
                    + "+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==";

    private static String project(String extra) {
        return "{"
                + "\"resolution\": {\"width\": 32, \"height\": 32},"
                + "\"textures\": [{\"name\": \"skin\", \"uuid\": \"tex-1\","
                + " \"source\": \"data:image/png;base64," + PNG_BASE64 + "\"}],"
                + "\"elements\": [{"
                + "  \"name\": \"body\", \"uuid\": \"cube-1\", \"from\": [4, 0, 4], \"to\": [12, 16, 12],"
                + "  \"rotation\": [0, 30, 0], \"origin\": [8, 8, 8],"
                + "  \"faces\": {\"north\": {\"uv\": [0, 0, 16, 32], \"texture\": 0},"
                + "              \"up\": {\"uv\": [0, 0, 8, 8], \"texture\": \"tex-1\", \"rotation\": 90},"
                + "              \"down\": {\"uv\": [0, 0, 8, 8], \"texture\": null}}"
                + "}]"
                + extra
                + "}";
    }

    private static String meshProject(boolean includeCube) {
        String cube = includeCube
                ? "{\"name\":\"body\",\"uuid\":\"cube-1\",\"from\":[4,0,4],\"to\":[12,8,12],\"faces\":{}},"
                : "";
        return "{"
                + "\"resolution\":{\"width\":16,\"height\":16},"
                + "\"textures\":[{\"name\":\"skin\",\"uuid\":\"tex-1\","
                + "\"source\":\"data:image/png;base64," + PNG_BASE64 + "\"}],"
                + "\"groups\":[{\"uuid\":\"bone-1\",\"name\":\"body\",\"origin\":[8,8,8]}],"
                + "\"outliner\":[{\"uuid\":\"bone-1\",\"children\":["
                + (includeCube ? "\"cube-1\", " : "")
                + "\"mesh-1\"]}],"
                + "\"elements\":[" + cube
                + "{\"type\":\"mesh\",\"name\":\"mailbox_body\",\"uuid\":\"mesh-1\","
                + "\"origin\":[0,0,0],\"rotation\":[0,0,0],"
                + "\"vertices\":{\"a\":[0,0,0],\"b\":[0,4,0],\"c\":[0,0,4]},"
                + "\"faces\":{\"face\":{\"vertices\":[\"a\",\"b\",\"c\"],"
                + "\"uv\":{\"a\":[0,0],\"b\":[16,0],\"c\":[0,16]},\"texture\":0}}}"
                + "]}";
    }

    @TempDir
    Path root;

    private Path content;
    private Path out;

    @BeforeEach
    void setUp() throws IOException {
        content = root.resolve("content");
        out = root.resolve("out");
        Files.createDirectories(content);
        write("mypack/pack.yml", "{}\n");
    }

    private void write(String path, String text) throws IOException {
        Path file = content.resolve(path);
        Files.createDirectories(file.getParent());
        Files.writeString(file, text, StandardCharsets.UTF_8);
    }

    private LoadReport load() {
        return new ContentFolderLoader(new ContentRegistryImpl()).load(content, ContentSource.AUTHORED);
    }

    private Map<String, byte[]> zip() throws IOException {
        BuildReport report = new PackBuilder().with(new ItemAssets()).build(content, out, load());
        Map<String, byte[]> entries = new LinkedHashMap<>();
        try (InputStream in = Files.newInputStream(report.pack("main").orElseThrow().file());
             ZipInputStream zin = new ZipInputStream(in)) {
            ZipEntry entry;
            while ((entry = zin.getNextEntry()) != null) {
                entries.put(entry.getName(), zin.readAllBytes());
            }
        }
        return entries;
    }

    private static String text(Map<String, byte[]> entries, String path) {
        return new String(entries.get(path), StandardCharsets.UTF_8);
    }

    // ---- conversion ----------------------------------------------------

    @Test
    void convertsCubesAndTheirFaces() {
        JsonObject model = BbModel.convert(project("").getBytes(StandardCharsets.UTF_8), "mypack", "golem")
                .orElseThrow().model();

        JsonObject element = model.getAsJsonArray("elements").get(0).getAsJsonObject();
        assertEquals("[4.0,0.0,4.0]", element.get("from").toString());
        assertEquals("body", element.get("name").getAsString());
        assertTrue(element.getAsJsonObject("faces").has("north"));
        assertTrue(element.getAsJsonObject("faces").has("up"));
    }

    @Test
    void uvsAreScaledOutOfTheProjectsResolution() {
        JsonObject model = BbModel.convert(project("").getBytes(StandardCharsets.UTF_8), "mypack", "golem")
                .orElseThrow().model();

        // Blockbench UVs are in texture-resolution space (32 here) and
        // Minecraft wants 0-16, so 16 across a 32-wide texture is 8.
        JsonObject north = model.getAsJsonArray("elements").get(0).getAsJsonObject()
                .getAsJsonObject("faces").getAsJsonObject("north");
        assertEquals("[0.0,0.0,8.0,16.0]", north.get("uv").toString());
    }

    @Test
    void aFaceWithNoTextureIsDropped() {
        JsonObject model = BbModel.convert(project("").getBytes(StandardCharsets.UTF_8), "mypack", "golem")
                .orElseThrow().model();

        assertFalse(model.getAsJsonArray("elements").get(0).getAsJsonObject()
                .getAsJsonObject("faces").has("down"));
    }

    @Test
    void aFaceCanNameItsTextureByIndexOrByUuid() {
        JsonObject faces = BbModel.convert(project("").getBytes(StandardCharsets.UTF_8), "mypack", "golem")
                .orElseThrow().model()
                .getAsJsonArray("elements").get(0).getAsJsonObject().getAsJsonObject("faces");

        assertEquals("#0", faces.getAsJsonObject("north").get("texture").getAsString());
        assertEquals("#0", faces.getAsJsonObject("up").get("texture").getAsString());
    }

    @Test
    void aFaceRotationSurvivesOnlyIfTheGameAllowsIt() {
        JsonObject faces = BbModel.convert(project("").getBytes(StandardCharsets.UTF_8), "mypack", "golem")
                .orElseThrow().model()
                .getAsJsonArray("elements").get(0).getAsJsonObject().getAsJsonObject("faces");

        assertEquals(90, faces.getAsJsonObject("up").get("rotation").getAsInt());
        assertFalse(faces.getAsJsonObject("north").has("rotation"));
    }

    @Test
    void rotationIsSnappedToOneAxisAndOneOfFiveAngles() {
        JsonObject rotation = BbModel.convert(project("").getBytes(StandardCharsets.UTF_8), "mypack", "golem")
                .orElseThrow().model()
                .getAsJsonArray("elements").get(0).getAsJsonObject().getAsJsonObject("rotation");

        // 30 degrees on y is not something Minecraft can express; 22.5 is the
        // nearest it has. That loses information and there is nowhere to put
        // it — the format simply cannot say the rest.
        assertEquals("y", rotation.get("axis").getAsString());
        assertEquals(22.5f, rotation.get("angle").getAsFloat());
    }

    @Test
    void anEmbeddedTextureComesOutAsAPng() {
        BbModel.Converted converted = BbModel.convert(
                project("").getBytes(StandardCharsets.UTF_8), "mypack", "golem").orElseThrow();

        byte[] png = converted.textures().get("golem");
        assertArrayEqualsPrefix(Base64.getDecoder().decode(PNG_BASE64), png);
        assertEquals("mypack:item/golem",
                converted.model().getAsJsonObject("textures").get("0").getAsString());
        assertEquals("mypack:item/golem",
                converted.model().getAsJsonObject("textures").get("particle").getAsString());
    }

    private static void assertArrayEqualsPrefix(byte[] expected, byte[] actual) {
        assertTrue(actual != null && actual.length == expected.length, "texture did not come out");
        for (int i = 0; i < expected.length; i++) {
            assertEquals(expected[i], actual[i], "byte " + i);
        }
    }

    @Test
    void anAnimationThatMovesNothingIsDropped() {
        String withAnimations = project(",\"animations\": [{\"name\": \"walk\", \"length\": 1.0}]");

        JsonObject model = BbModel.convert(withAnimations.getBytes(StandardCharsets.UTF_8), "mypack", "golem")
                .orElseThrow().model();

        // It has a name and a length and not one keyframe. Shipping it would
        // put an animation in the pack that no part of the model can play,
        // and a rig is built from whether any keyframe exists at all.
        assertFalse(model.has("animations"));
    }

    @Test
    void convertsMeshOnlyProjectsIntoTexturedFreeRotationElements() {
        BbModel.Converted converted = BbModel.convert(
                meshProject(false).getBytes(StandardCharsets.UTF_8), "mypack", "golem").orElseThrow();
        JsonObject model = converted.model();

        assertEquals(1, model.getAsJsonArray("elements").size());
        JsonObject element = model.getAsJsonArray("elements").get(0).getAsJsonObject();
        assertTrue(element.has("free_rotation"));
        assertTrue(element.getAsJsonObject("faces").has("north"));
        assertTrue(element.getAsJsonObject("faces").has("south"));
        assertEquals("mypack:item/golem_mesh_0",
                model.getAsJsonObject("textures").get("mesh_0").getAsString());
        assertTrue(converted.textures().containsKey("golem_mesh_0"));
        assertEquals("[0]", model.getAsJsonArray("groups").get(0).getAsJsonObject()
                .get("children").toString());
        assertTrue(ai.resourcepack.engine.core.model.ModelRigs.compute("mypack:golem", model).isPresent(),
                "a non-axis-aligned mesh plane must enter the existing item-display rig");
    }

    @Test
    void modernMeshModelsCarryNativeRotationAndUsableItemDisplayTransforms() {
        JsonObject model = BbModel.convert(meshProject(false).getBytes(StandardCharsets.UTF_8),
                "mypack", "mailbox", true).orElseThrow().model();
        JsonObject element = model.getAsJsonArray("elements").get(0).getAsJsonObject();
        JsonObject rotation = element.getAsJsonObject("rotation");
        assertNotNull(rotation);
        assertTrue(rotation.has("x"));
        assertTrue(rotation.has("y"));
        assertTrue(rotation.has("z"));
        assertEquals(element.get("free_rotation").getAsJsonObject().get("origin").toString(),
                rotation.get("origin").toString());

        JsonObject display = model.getAsJsonObject("display");
        assertNotNull(display);
        assertEquals(0.4f, display.getAsJsonObject("firstperson_righthand")
                .getAsJsonArray("scale").get(0).getAsFloat(), 1.0e-6f);
        assertEquals(0.375f, display.getAsJsonObject("thirdperson_righthand")
                .getAsJsonArray("scale").get(0).getAsFloat(), 1.0e-6f);
        assertTrue(display.has("gui"));
        assertTrue(display.has("ground"));
    }

    @Test
    void mixedCubeAndMeshProjectsKeepBothGeometryTypesInTheirBone() {
        JsonObject model = BbModel.convert(
                meshProject(true).getBytes(StandardCharsets.UTF_8), "mypack", "golem").orElseThrow().model();

        assertEquals(2, model.getAsJsonArray("elements").size());
        assertEquals("[0,1]", model.getAsJsonArray("groups").get(0).getAsJsonObject()
                .get("children").toString());
        assertTrue(model.getAsJsonArray("elements").get(1).getAsJsonObject().has("free_rotation"));
    }

    @Test
    void meshElementsRemainAttachedToTheirAnimatedOutlinerBone() {
        String animated = meshProject(false).replace("\"outliner\":",
                "\"animations\":[{\"name\":\"turn\",\"length\":1,\"loop\":\"loop\","
                        + "\"animators\":{\"bone-1\":{\"keyframes\":["
                        + "{\"channel\":\"rotation\",\"time\":0,\"data_points\":[{\"x\":0,\"y\":0,\"z\":0}]},"
                        + "{\"channel\":\"rotation\",\"time\":1,\"data_points\":[{\"x\":0,\"y\":90,\"z\":0}]}]}}}],"
                        + "\"outliner\":");
        JsonObject model = BbModel.convert(animated.getBytes(StandardCharsets.UTF_8), "mypack", "golem")
                .orElseThrow().model();
        var rig = ai.resourcepack.engine.core.model.ModelRigs.compute("mypack:golem", model).orElseThrow();
        var meshPart = rig.parts().stream().filter(part -> part.elements().contains(0)).findFirst().orElseThrow();

        assertTrue(meshPart.program().stream().anyMatch(step -> "g:0".equals(step.target())),
                "the mesh's generated element index must remain attached to its source bone");
    }

    @Test
    void realMailboxFixtureImportsAllMeshesBonesAndPlayableAnimations() throws IOException {
        byte[] source;
        try (var input = getClass().getResourceAsStream("/fixtures/blue-low-poly-mail-box.bbmodel")) {
            assertNotNull(input);
            source = input.readAllBytes();
        }
        JsonObject project = com.google.gson.JsonParser.parseString(
                new String(source, StandardCharsets.UTF_8)).getAsJsonObject();
        List<BlockbenchMesh.Mesh> meshes = BlockbenchMesh.read(project);
        assertEquals(3, meshes.size(), "the fixture has body, door and handle meshes");
        int triangleCount = meshes.stream().mapToInt(mesh -> BlockbenchMesh.triangulate(mesh).size()).sum();
        assertEquals(4, project.getAsJsonArray("animations").size());

        BbModel.Converted converted = BbModel.convert(source, "mypack", "mailbox").orElseThrow();
        JsonObject model = converted.model();
        int planeCount = model.getAsJsonArray("elements").size();
        assertTrue(planeCount > 0);
        assertTrue(planeCount < triangleCount,
                "coplanar mesh triangles should be combined into shared display planes");
        assertEquals(4, model.getAsJsonArray("animations").size(),
                "the valid empty standby animation must remain available as the rig's resting loop");
        JsonObject standby = null;
        for (var raw : model.getAsJsonArray("animations")) {
            JsonObject animation = raw.getAsJsonObject();
            if ("animation.standby".equals(animation.get("name").getAsString())) {
                standby = animation;
                break;
            }
        }
        assertNotNull(standby, "the mailbox's standby animation must survive conversion");
        assertTrue(standby.get("loop").getAsBoolean());
        assertEquals("loop", standby.getAsJsonArray("triggers").get(0)
                .getAsJsonObject().get("type").getAsString());
        assertEquals(2, standby.getAsJsonObject("animators").size(),
                "empty animators still identify the two valid mailbox bones");
        assertTrue(converted.textures().size() > 1, "the original texture and baked plane textures are exported");

        java.util.Set<Integer> groupedElements = new java.util.HashSet<>();
        for (var group : model.getAsJsonArray("groups")) {
            for (var child : group.getAsJsonObject().getAsJsonArray("children")) {
                groupedElements.add(child.getAsInt());
            }
        }
        assertEquals(planeCount, groupedElements.size(),
                "every generated plane must remain attached to its source outliner bone");
        var rig = ai.resourcepack.engine.core.model.ModelRigs.compute("mypack:mailbox", model).orElseThrow();
        assertNotNull(rig, "the mailbox's mesh planes and keyframes must enter the display rig");
        JsonObject close = null;
        for (var raw : rig.animations()) {
            JsonObject animation = raw.getAsJsonObject();
            if ("animation.close".equals(animation.get("name").getAsString())) {
                close = animation;
                break;
            }
        }
        assertNotNull(close);
        assertEquals("once", close.get("mode").getAsString(),
                "the conventional storage close animation must play once by default");
    }

    @Test
    void realMailboxFixtureWritesMeshTexturesAndDisplayPartModels() throws IOException {
        byte[] source;
        try (var input = getClass().getResourceAsStream("/fixtures/blue-low-poly-mail-box.bbmodel")) {
            assertNotNull(input);
            source = input.readAllBytes();
        }
        write("mypack/assets/models/mailbox.bbmodel", new String(source, StandardCharsets.UTF_8));
        write("mypack/items/mailbox.yml", "mailbox:\n  material: PAPER\n  model: mailbox\n");

        Map<String, byte[]> entries = zip();
        assertTrue(entries.containsKey("assets/mypack/models/item/mailbox.json"));
        assertTrue(entries.containsKey("assets/mypack/textures/item/mailbox.png"));
        assertTrue(entries.keySet().stream().anyMatch(path ->
                path.matches("assets/mypack/textures/item/mailbox_mesh_[0-9]+\\.png")));
        assertTrue(entries.keySet().stream().anyMatch(path ->
                path.matches("assets/mypack/models/item/mailbox__part[0-9]+\\.json")));
        assertTrue(entries.keySet().stream().anyMatch(path ->
                path.matches("assets/mypack/items/mailbox__part[0-9]+\\.json")));
    }

    @Test
    void somethingWithNoCubesIsNotAModel() {
        // A mesh has no from/to and cannot be a block-model element at all.
        String meshOnly = "{\"elements\": [{\"type\": \"mesh\", \"name\": \"blob\"}]}";

        assertTrue(BbModel.convert(meshOnly.getBytes(StandardCharsets.UTF_8), "mypack", "x").isEmpty());
        assertTrue(BbModel.convert("not json".getBytes(StandardCharsets.UTF_8), "mypack", "x").isEmpty());
        assertTrue(BbModel.convert(null, "mypack", "x").isEmpty());
    }

    // ---- building ------------------------------------------------------

    @Test
    void anItemCanNameABlockbenchProjectDirectly() throws IOException {
        write("mypack/items/a.yml", "golem:\n  material: PAPER\n  model: golem\n");
        write("mypack/assets/models/golem.bbmodel", project(""));

        Map<String, byte[]> entries = zip();

        assertTrue(text(entries, "assets/mypack/models/item/golem.json").contains("\"elements\""));
        assertTrue(entries.containsKey("assets/mypack/textures/item/golem.png"),
                "the art rides inside the project file");
    }

    @Test
    void theProjectFileItselfNeverShips() throws IOException {
        write("mypack/items/a.yml", "golem:\n  material: PAPER\n  model: golem\n");
        write("mypack/assets/models/golem.bbmodel", project(""));

        assertFalse(zip().containsKey("assets/mypack/models/golem.bbmodel"));
    }

    @Test
    void aProjectIsPreferredToAnExportedModel() throws IOException {
        write("mypack/items/a.yml", "golem:\n  material: PAPER\n  model: golem\n");
        write("mypack/assets/models/golem.bbmodel", project(""));
        write("mypack/assets/models/golem.json", "{\"textures\":{\"0\":\"item/old\"},\"elements\":[]}");

        // The project is the source of truth; an export beside it is a stale
        // copy of the same thing more often than it is a deliberate override.
        assertTrue(text(zip(), "assets/mypack/models/item/golem.json").contains("mypack:item/golem"));
    }

    @Test
    void anExportedModelStillWorks() throws IOException {
        write("mypack/items/a.yml", "sword:\n  material: PAPER\n  model: sword\n");
        write("mypack/assets/models/sword.json",
                "{\"textures\":{\"0\":\"item/sword\"},\"elements\":[]}");
        write("mypack/assets/textures/item/sword.png", "PNG");

        assertTrue(text(zip(), "assets/mypack/models/item/sword.json").contains("mypack:item/sword"));
    }

    @Test
    void aMissingModelNamesBothPlacesItCouldBe() throws IOException {
        write("mypack/items/a.yml", "golem:\n  material: PAPER\n  model: golem\n");

        BuildReport report = new PackBuilder().with(new ItemAssets()).build(content, out, load());

        String message = report.diagnostics(Diagnostic.Severity.ERROR).get(0).message();
        assertTrue(message.contains(".bbmodel"), message);
        assertTrue(message.contains(".json"), message);
    }

    @Test
    void aBbmodelBuildIsReproducible() throws IOException {
        write("mypack/items/a.yml", "golem:\n  material: PAPER\n  model: golem\n");
        write("mypack/assets/models/golem.bbmodel", project(""));

        BuildReport first = new PackBuilder().with(new ItemAssets()).build(content, out, load());
        BuildReport second = new PackBuilder().with(new ItemAssets()).build(content, out, load());

        assertEquals(first.pack("main").orElseThrow().sha1(), second.pack("main").orElseThrow().sha1());
    }

    // ---- bones and animations ------------------------------------------
    // Blockbench's Java EXPORT writes neither, so the save file is the only
    // place a hand-authored animation exists at all. Everything here is what
    // Studio's own .bbmodel reader produces, because one animator plays both.

    private static String withRig(String animators) {
        return project(","
                + "\"outliner\": [{\"name\": \"arm\", \"uuid\": \"bone-1\","
                + " \"origin\": [8, 12, 8], \"children\": [\"cube-1\"]}],"
                + "\"animations\": [{\"name\": \"wave\", \"length\": 1.5, \"loop\": \"loop\","
                + " \"animators\": {" + animators + "}}]");
    }

    private static final String WAVE =
            "\"bone-1\": {\"keyframes\": ["
                    + "{\"channel\": \"rotation\", \"time\": 0.5, \"data_points\": [{\"x\": 0, \"y\": 90, \"z\": 0}]},"
                    + "{\"channel\": \"rotation\", \"time\": 0, \"data_points\": [{\"x\": 0, \"y\": 0, \"z\": 0}],"
                    + " \"interpolation\": \"catmullrom\"}]}";

    private static JsonObject rigged(String animators) {
        return BbModel.convert(withRig(animators).getBytes(StandardCharsets.UTF_8), "mypack", "golem")
                .orElseThrow().model();
    }

    @Test
    void theOutlinerBecomesAFlatBoneList() {
        JsonObject bone = rigged(WAVE).getAsJsonArray("groups").get(0).getAsJsonObject();

        assertEquals("arm", bone.get("name").getAsString());
        assertEquals("[8.0,12.0,8.0]", bone.get("origin").toString());
        // Cube uuids resolve to indices into the element list, which is what
        // an animator names them by.
        assertEquals("[0]", bone.get("children").toString());
    }

    @Test
    void everyBoneNamesItsParentSoTheRigStaysATree() {
        String nested = project(","
                + "\"outliner\": [{\"name\": \"torso\", \"uuid\": \"bone-0\", \"origin\": [8, 12, 8],"
                + " \"children\": [{\"name\": \"arm\", \"uuid\": \"bone-1\", \"origin\": [8, 6, 8],"
                + " \"children\": [\"cube-1\"]}]}],"
                + "\"animations\": [{\"name\": \"wave\", \"length\": 1, \"loop\": \"loop\","
                + " \"animators\": {" + WAVE + "}}]");
        JsonObject model = BbModel.convert(nested.getBytes(StandardCharsets.UTF_8), "mypack", "golem")
                .orElseThrow().model();

        var groups = model.getAsJsonArray("groups");
        assertEquals(2, groups.size(), "a bone holding only other bones is still a bone");
        assertEquals("torso", groups.get(0).getAsJsonObject().get("name").getAsString());
        assertEquals(-1, groups.get(0).getAsJsonObject().get("parent").getAsInt(), "the root");
        assertEquals(0, groups.get(1).getAsJsonObject().get("parent").getAsInt(),
                "the arm hangs off the torso");
        // The container holds no cubes of its own and is in the list anyway.
        // It used to be dropped, so animating the body moved nothing at all.
        assertEquals(0, groups.get(0).getAsJsonObject().getAsJsonArray("children").size());
        assertEquals("[0]", groups.get(1).getAsJsonObject().get("children").toString());
    }

    @Test
    void aBlockbench5ProjectKeepsItsBonesInTheGroupsList() {
        // 5.0 writes the outliner as bare {uuid, children} references and the
        // bone data in `groups`. Read only the outliner and every bone, and so
        // every animation, was lost: the mob came in as one still lump.
        String five = project(","
                + "\"groups\": [{\"uuid\": \"bone-0\", \"name\": \"torso\", \"origin\": [8, 12, 8]},"
                + " {\"uuid\": \"bone-1\", \"name\": \"arm\", \"origin\": [8, 6, 8]}],"
                + "\"outliner\": [{\"uuid\": \"bone-0\", \"children\": ["
                + " {\"uuid\": \"bone-1\", \"children\": [\"cube-1\"]}]}],"
                + "\"animations\": [{\"name\": \"wave\", \"length\": 1, \"loop\": \"loop\","
                + " \"animators\": {" + WAVE + "}}]");
        JsonObject model = BbModel.convert(five.getBytes(StandardCharsets.UTF_8), "mypack", "golem")
                .orElseThrow().model();

        var groups = model.getAsJsonArray("groups");
        assertEquals(2, groups.size());
        assertEquals("torso", groups.get(0).getAsJsonObject().get("name").getAsString());
        assertEquals("arm", groups.get(1).getAsJsonObject().get("name").getAsString());
        assertEquals("[8.0,6.0,8.0]", groups.get(1).getAsJsonObject().get("origin").toString());
        assertEquals(0, groups.get(1).getAsJsonObject().get("parent").getAsInt());
        assertEquals("[0]", groups.get(1).getAsJsonObject().get("children").toString());
        assertTrue(model.getAsJsonArray("animations").get(0).getAsJsonObject()
                .getAsJsonObject("animators").has("g:1"));
    }

    @Test
    void aBoneWithNoKeyframesOfItsOwnRidesItsAnimatedParent() {
        // Generated creatures hang a jaw off a head, a foot off a leg, and an
        // animation often keys only the parent. The child must move with it,
        // not be merged into the still remainder. Studio's ModelEngine export
        // wrote every bone at the outliner root until 0.2.51, which is exactly
        // the shape where this cannot hold: the nesting IS the inheritance.
        String nodTorso = "\"bone-0\": {\"keyframes\": ["
                + "{\"channel\": \"rotation\", \"time\": 0, \"data_points\": [{\"x\": 0, \"y\": 0, \"z\": 0}]},"
                + "{\"channel\": \"rotation\", \"time\": 1, \"data_points\": [{\"x\": 20, \"y\": 0, \"z\": 0}]}]}";
        String five = project(","
                + "\"groups\": [{\"uuid\": \"bone-0\", \"name\": \"torso\", \"origin\": [8, 12, 8]},"
                + " {\"uuid\": \"bone-1\", \"name\": \"arm\", \"origin\": [8, 6, 8]}],"
                + "\"outliner\": [{\"uuid\": \"bone-0\", \"children\": ["
                + " {\"uuid\": \"bone-1\", \"children\": [\"cube-1\"]}]}],"
                + "\"animations\": [{\"name\": \"nod\", \"length\": 1, \"loop\": \"loop\","
                + " \"animators\": {" + nodTorso + "}}]");
        JsonObject model = BbModel.convert(five.getBytes(StandardCharsets.UTF_8), "mypack", "golem")
                .orElseThrow().model();

        var rig = ai.resourcepack.engine.core.model.ModelRigs.compute("golem", model).orElseThrow();
        var part = rig.parts().stream().filter(p -> p.elements().contains(0)).findFirst().orElseThrow();
        assertEquals(1, part.program().size(), "the arm's cube is carried by the torso it hangs off");
        assertEquals("g:0", part.program().get(0).target());
    }

    @Test
    void aModelEngineHitboxBoneIsMeasuredNotDrawn() {
        // Model Engine's `hitbox` bone is a volume, usually textured with
        // nothing; drawn, it was a ghostly box round the whole mob.
        String withHitbox = "{\"resolution\": {\"width\": 16, \"height\": 16},"
                + "\"elements\": ["
                + " {\"name\": \"body\", \"uuid\": \"c1\", \"from\": [4, 0, 4], \"to\": [12, 8, 12], \"faces\": {}},"
                + " {\"name\": \"hitbox\", \"uuid\": \"c2\", \"from\": [0, 0, 0], \"to\": [16, 16, 16], \"faces\": {}}],"
                + "\"groups\": [{\"uuid\": \"g1\", \"name\": \"body\", \"origin\": [8, 0, 8]},"
                + " {\"uuid\": \"g2\", \"name\": \"hitbox\", \"origin\": [8, 8, 8]}],"
                + "\"outliner\": [{\"uuid\": \"g1\", \"children\": [\"c1\"]},"
                + " {\"uuid\": \"g2\", \"children\": [\"c2\"]}]}";
        JsonObject model = BbModel.convert(withHitbox.getBytes(StandardCharsets.UTF_8), "mypack", "golem")
                .orElseThrow().model();

        assertEquals(1, model.getAsJsonArray("elements").size());
        assertEquals("[4.0,0.0,4.0]", model.getAsJsonArray("elements").get(0).getAsJsonObject().get("from").toString());
    }

    @Test
    void animatorsAreRekeyedFromUuidsToBoneIndices() {
        // The load-bearing one. Blockbench keys an animator by the bone's
        // uuid; everything downstream looks up "g:<index>", and a uuid there
        // resolves to nothing at all — so the model would ship with
        // animations that silently animate no part of it.
        JsonObject animation = rigged(WAVE).getAsJsonArray("animations").get(0).getAsJsonObject();

        assertTrue(animation.getAsJsonObject("animators").has("g:0"));
        assertFalse(animation.getAsJsonObject("animators").has("bone-1"));
    }

    @Test
    void keyframesAreSortedAndCarryTheirInterpolation() {
        JsonObject animators = rigged(WAVE).getAsJsonArray("animations").get(0)
                .getAsJsonObject().getAsJsonObject("animators");
        var frames = animators.getAsJsonObject("g:0").getAsJsonArray("rotation");

        assertEquals(0.0, frames.get(0).getAsJsonObject().get("time").getAsDouble(), 0.0001,
                "written out of order, read in order");
        assertEquals("smooth", frames.get(0).getAsJsonObject().get("interpolation").getAsString());
        assertEquals("[0.0,90.0,0.0]", frames.get(1).getAsJsonObject().get("value").toString());
        // Linear is the sampler's default, so writing it would put a
        // redundant field on the majority of keyframes.
        assertFalse(frames.get(1).getAsJsonObject().has("interpolation"));
    }

    @Test
    void aLoopingAnimationLoopsAndAOneShotWaitsToBeClicked() {
        JsonObject looping = rigged(WAVE).getAsJsonArray("animations").get(0).getAsJsonObject();
        assertTrue(looping.get("loop").getAsBoolean());
        assertEquals("loop", looping.getAsJsonArray("triggers").get(0)
                .getAsJsonObject().get("type").getAsString());

        String once = withRig(WAVE).replace("\"loop\": \"loop\"", "\"loop\": \"once\"");
        JsonObject oneShot = BbModel.convert(once.getBytes(StandardCharsets.UTF_8), "mypack", "golem")
                .orElseThrow().model().getAsJsonArray("animations").get(0).getAsJsonObject();
        assertFalse(oneShot.get("loop").getAsBoolean());
        assertEquals("right_click", oneShot.getAsJsonArray("triggers").get(0)
                .getAsJsonObject().get("type").getAsString());
    }

    @Test
    void anAnimatorOnNothingIsSkippedRatherThanMiskeyed() {
        // A bone holding no cubes is not in the list, so its animator has no
        // index. Dropping it is right; letting it fall on whichever bone came
        // next would animate the wrong limb.
        JsonObject model = rigged("\"ghost-bone\": {\"keyframes\": [{\"channel\": \"rotation\","
                + " \"time\": 0, \"data_points\": [{\"x\": 0, \"y\": 45, \"z\": 0}]}]}");

        assertFalse(model.has("animations"), "an animation that animates nothing is not one");
    }

    @Test
    void aMolangExpressionCostsOneAxisRatherThanTheModel() {
        // Blockbench writes these fields as strings as often as numbers,
        // because they accept an expression. One this cannot evaluate is zero.
        JsonObject model = rigged("\"bone-1\": {\"keyframes\": [{\"channel\": \"rotation\","
                + " \"time\": 0, \"data_points\": [{\"x\": \"math.sin(q.anim_time)\", \"y\": \"45\", \"z\": 0}]}]}");

        var value = model.getAsJsonArray("animations").get(0).getAsJsonObject()
                .getAsJsonObject("animators").getAsJsonObject("g:0")
                .getAsJsonArray("rotation").get(0).getAsJsonObject().getAsJsonArray("value");
        assertEquals(0.0, value.get(0).getAsDouble(), 0.0001);
        assertEquals(45.0, value.get(1).getAsDouble(), 0.0001, "a numeric string is still a number");
    }

    @Test
    void aStillModelGetsNeitherKey() {
        JsonObject model = BbModel.convert(project("").getBytes(StandardCharsets.UTF_8), "mypack", "golem")
                .orElseThrow().model();

        assertFalse(model.has("groups"));
        assertFalse(model.has("animations"));
    }

    @Test
    void aMeshOnlyBlockbenchProjectWritesItsRigPartAssets() throws IOException {
        write("mypack/assets/models/golem.bbmodel", meshProject(false));
        write("mypack/items/statues.yml", "golem:\n  material: PAPER\n  model: golem\n");

        Map<String, byte[]> entries = zip();

        assertTrue(entries.containsKey("assets/mypack/models/item/golem.json"));
        assertTrue(entries.containsKey("assets/mypack/textures/item/golem_mesh_0.png"));
        assertTrue(entries.containsKey("assets/mypack/models/item/golem__part0.json"));
        assertTrue(entries.containsKey("assets/mypack/items/golem__part0.json"));
        String partModel = text(entries, "assets/mypack/models/item/golem__part0.json");
        assertFalse(partModel.contains("free_rotation"),
                "the client receives ordinary model elements, not the server-only rig extension");
        assertTrue(partModel.contains("mesh_0"), "the part keeps its generated mesh texture reference");
    }

    @Test
    void anAnimatedModelShipsOneItemModelPerMovingPart() throws IOException {
        // The end of it: a .bbmodel with keyframes has to leave sub-models in
        // the zip, because a placed rig is one display per part and each of
        // them needs something to render.
        write("mypack/assets/models/golem.bbmodel", withRig(WAVE));
        write("mypack/items/statues.yml", "golem:\n  material: PAPER\n  model: golem\n");
        Map<String, byte[]> entries = zip();

        assertTrue(entries.containsKey("assets/mypack/models/item/golem__part0.json"));
        assertTrue(entries.containsKey("assets/mypack/items/golem__part0.json"));
        assertTrue(text(entries, "assets/mypack/items/golem__part0.json")
                .contains("mypack:item/golem__part0"));
        // And the whole model stays: it is what the item looks like in a hand
        // or a chest. Only what is PUT DOWN is split.
        assertTrue(entries.containsKey("assets/mypack/models/item/golem.json"));
    }
}
