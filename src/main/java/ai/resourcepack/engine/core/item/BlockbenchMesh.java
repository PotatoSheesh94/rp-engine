package ai.resourcepack.engine.core.item;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Reads Blockbench mesh geometry without trying to coerce it into Minecraft's
 * cuboid-only block-model element format.
 *
 * <p>This is deliberately a geometry representation, not a renderer. A
 * renderer can consume the original vertex positions, face winding, per-corner
 * UVs, texture slot and outliner attachment without having to parse Blockbench
 * JSON a second time. In particular, a mesh face's UVs are keyed by vertex id,
 * not by face-corner index.
 */
public final class BlockbenchMesh {

    public record Vec3(double x, double y, double z) {
    }

    public record Uv(double u, double v) {
    }

    public record Face(List<String> vertices, Map<String, Uv> uvs, int texture) {
        public Face {
            vertices = List.copyOf(vertices);
            uvs = Collections.unmodifiableMap(new LinkedHashMap<>(uvs));
        }
    }

    public record Mesh(String uuid, String name, String groupUuid, String groupName,
                       Vec3 origin, Vec3 rotation, Map<String, Vec3> vertices, List<Face> faces) {
        public Mesh {
            vertices = Collections.unmodifiableMap(new LinkedHashMap<>(vertices));
            faces = List.copyOf(faces);
        }
    }

    private BlockbenchMesh() {
    }

    /** Returns every valid mesh element in source order. Cubes are untouched. */
    public static List<Mesh> read(JsonObject project) {
        if (project == null) {
            return List.of();
        }
        Map<String, Group> groups = groups(project);
        Map<String, String> groupOfElement = new LinkedHashMap<>();
        attach(array(project, "outliner"), null, groups, groupOfElement);

        JsonArray textures = array(project, "textures");
        List<Mesh> result = new ArrayList<>();
        for (JsonElement raw : array(project, "elements")) {
            if (raw == null || !raw.isJsonObject()) {
                continue;
            }
            JsonObject element = raw.getAsJsonObject();
            if (!"mesh".equals(string(element, "type"))) {
                continue;
            }
            Map<String, Vec3> vertices = vertices(element.get("vertices"));
            if (vertices.isEmpty()) {
                continue;
            }
            List<Face> faces = faces(element.get("faces"), vertices, textures);
            if (faces.isEmpty()) {
                continue;
            }
            String uuid = string(element, "uuid");
            String groupUuid = uuid == null ? null : groupOfElement.get(uuid);
            Group group = groupUuid == null ? null : groups.get(groupUuid);
            result.add(new Mesh(uuid, string(element, "name"), groupUuid,
                    group == null ? null : group.name,
                    vec3(element.get("origin")), vec3(element.get("rotation")),
                    vertices, faces));
        }
        return List.copyOf(result);
    }

    private record Group(String name) {
    }

    private static Map<String, Group> groups(JsonObject project) {
        Map<String, Group> result = new LinkedHashMap<>();
        for (JsonElement raw : array(project, "groups")) {
            if (raw != null && raw.isJsonObject()) {
                JsonObject group = raw.getAsJsonObject();
                String uuid = string(group, "uuid");
                if (uuid != null) {
                    result.put(uuid, new Group(string(group, "name")));
                }
            }
        }
        return result;
    }

    private static void attach(JsonArray nodes, String parent, Map<String, Group> groups,
                               Map<String, String> groupOfElement) {
        for (JsonElement raw : nodes) {
            if (raw == null) {
                continue;
            }
            if (raw.isJsonPrimitive()) {
                groupOfElement.put(raw.getAsString(), parent);
                continue;
            }
            if (!raw.isJsonObject()) {
                continue;
            }
            JsonObject node = raw.getAsJsonObject();
            String uuid = string(node, "uuid");
            String nextParent = uuid != null && groups.containsKey(uuid) ? uuid : parent;
            attach(array(node, "children"), nextParent, groups, groupOfElement);
        }
    }

    private static Map<String, Vec3> vertices(JsonElement raw) {
        Map<String, Vec3> result = new LinkedHashMap<>();
        if (raw == null || !raw.isJsonObject()) {
            return result;
        }
        for (Map.Entry<String, JsonElement> entry : raw.getAsJsonObject().entrySet()) {
            Vec3 point = vec3(entry.getValue());
            if (point != null) {
                result.put(entry.getKey(), point);
            }
        }
        return result;
    }

    private static List<Face> faces(JsonElement raw, Map<String, Vec3> vertices, JsonArray textures) {
        List<Face> result = new ArrayList<>();
        if (raw == null || !raw.isJsonObject()) {
            return result;
        }
        for (Map.Entry<String, JsonElement> entry : raw.getAsJsonObject().entrySet()) {
            if (!entry.getValue().isJsonObject()) {
                continue;
            }
            JsonObject face = entry.getValue().getAsJsonObject();
            JsonArray corners = array(face, "vertices");
            if (corners.size() < 3) {
                continue;
            }
            List<String> ids = new ArrayList<>();
            boolean valid = true;
            for (JsonElement corner : corners) {
                if (!corner.isJsonPrimitive()) {
                    valid = false;
                    break;
                }
                String id = corner.getAsString();
                if (!vertices.containsKey(id)) {
                    valid = false;
                    break;
                }
                ids.add(id);
            }
            if (!valid) {
                continue;
            }
            Map<String, Uv> uvs = new LinkedHashMap<>();
            JsonElement uvElement = face.get("uv");
            if (uvElement != null && uvElement.isJsonObject()) {
                for (String id : ids) {
                    JsonElement pair = uvElement.getAsJsonObject().get(id);
                    Uv uv = uv(pair);
                    if (uv != null) {
                        uvs.put(id, uv);
                    }
                }
            }
            result.add(new Face(ids, uvs, texture(face.get("texture"), textures)));
        }
        return result;
    }

    private static int texture(JsonElement reference, JsonArray textures) {
        if (reference == null || reference.isJsonNull()) {
            return -1;
        }
        if (reference.isJsonPrimitive() && reference.getAsJsonPrimitive().isNumber()) {
            int slot = reference.getAsInt();
            return slot >= 0 && slot < textures.size() ? slot : -1;
        }
        if (reference.isJsonPrimitive()) {
            String id = reference.getAsString();
            for (int i = 0; i < textures.size(); i++) {
                JsonElement raw = textures.get(i);
                if (raw != null && raw.isJsonObject()) {
                    JsonObject texture = raw.getAsJsonObject();
                    if (id.equals(string(texture, "uuid")) || id.equals(string(texture, "id"))) {
                        return i;
                    }
                }
            }
        }
        return -1;
    }

    private static Uv uv(JsonElement raw) {
        if (raw == null || !raw.isJsonArray() || raw.getAsJsonArray().size() < 2) {
            return null;
        }
        try {
            return new Uv(raw.getAsJsonArray().get(0).getAsDouble(),
                    raw.getAsJsonArray().get(1).getAsDouble());
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private static Vec3 vec3(JsonElement raw) {
        if (raw == null || !raw.isJsonArray() || raw.getAsJsonArray().size() < 3) {
            return null;
        }
        try {
            JsonArray values = raw.getAsJsonArray();
            return new Vec3(values.get(0).getAsDouble(), values.get(1).getAsDouble(),
                    values.get(2).getAsDouble());
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private static JsonArray array(JsonObject object, String key) {
        return object == null ? new JsonArray() : array(object.get(key));
    }

    private static JsonArray array(JsonElement raw) {
        return raw != null && raw.isJsonArray() ? raw.getAsJsonArray() : new JsonArray();
    }

    private static String string(JsonObject object, String key) {
        JsonElement value = object == null ? null : object.get(key);
        return value != null && value.isJsonPrimitive() ? value.getAsString() : null;
    }
}
