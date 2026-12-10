package ai.resourcepack.engine.core.item;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Reads Blockbench mesh geometry without coercing it into cuboid-only model elements. */
public final class BlockbenchMesh {
    public record Vec3(double x, double y, double z) {}
    public record Uv(double u, double v) {}
    public record Group(String uuid, String name, String parentUuid, Vec3 origin, Vec3 rotation) {}
    /** A resolved face corner ready for a renderer-independent geometry encoder. */
    public record Corner(String vertex, Vec3 position, Uv uv) {}

    /** One triangle produced from a convex polygon, retaining source winding and texture slot. */
    public record Triangle(String meshUuid, String groupUuid, int texture,
                           Corner a, Corner b, Corner c) {}

    public record Face(List<String> vertices, Map<String, Uv> uvs, int texture) {
        public Face {
            vertices = List.copyOf(vertices);
            uvs = Collections.unmodifiableMap(new LinkedHashMap<>(uvs));
        }
    }
    public record Mesh(String uuid, String name, String groupUuid, String groupName,
                       List<Group> groupPath, Vec3 origin, Vec3 rotation,
                       Map<String, Vec3> vertices, List<Face> faces) {
        public Mesh {
            groupPath = List.copyOf(groupPath);
            vertices = Collections.unmodifiableMap(new LinkedHashMap<>(vertices));
            faces = List.copyOf(faces);
        }
    }

    private BlockbenchMesh() {}

    /**
     * Triangulates Blockbench polygons into renderer-independent triangles.
     * Ear clipping handles simple concave polygons as well as convex ones.
     * Corner order, winding, UVs, texture slot, and source identity survive.
     * Degenerate or self-intersecting faces are skipped rather than emitting
     * geometry that can explode in a client renderer.
     */
    public static List<Triangle> triangulate(Mesh mesh) {
        if (mesh == null) return List.of();
        List<Triangle> result = new ArrayList<>();
        for (Face face : mesh.faces()) {
            List<Corner> corners = new ArrayList<>();
            for (String vertex : face.vertices()) {
                Corner resolved = corner(mesh, face, vertex);
                if (resolved == null) {
                    corners.clear();
                    break;
                }
                corners.add(resolved);
            }
            if (corners.size() < 3) continue;
            List<Integer> polygon = triangulateFace(corners);
            for (int i = 0; i + 2 < polygon.size(); i += 3) {
                result.add(new Triangle(mesh.uuid(), mesh.groupUuid(), face.texture(),
                        corners.get(polygon.get(i)), corners.get(polygon.get(i + 1)),
                        corners.get(polygon.get(i + 2))));
            }
        }
        return List.copyOf(result);
    }

    /** Compatibility helper for callers that know their faces are convex. */
    public static List<Triangle> fanTriangulate(Mesh mesh) {
        if (mesh == null) return List.of();
        List<Triangle> result = new ArrayList<>();
        for (Face face : mesh.faces()) {
            if (face.vertices().size() < 3) continue;
            Corner first = corner(mesh, face, face.vertices().get(0));
            if (first == null) continue;
            for (int i = 1; i + 1 < face.vertices().size(); i++) {
                Corner second = corner(mesh, face, face.vertices().get(i));
                Corner third = corner(mesh, face, face.vertices().get(i + 1));
                if (second != null && third != null) {
                    result.add(new Triangle(mesh.uuid(), mesh.groupUuid(), face.texture(),
                            first, second, third));
                }
            }
        }
        return List.copyOf(result);
    }

    private static List<Integer> triangulateFace(List<Corner> corners) {
        int count = corners.size();
        double nx = 0, ny = 0, nz = 0;
        for (int i = 0; i < count; i++) {
            Vec3 a = corners.get(i).position();
            Vec3 b = corners.get((i + 1) % count).position();
            nx += (a.y() - b.y()) * (a.z() + b.z());
            ny += (a.z() - b.z()) * (a.x() + b.x());
            nz += (a.x() - b.x()) * (a.y() + b.y());
        }
        int drop = Math.abs(nx) >= Math.abs(ny) && Math.abs(nx) >= Math.abs(nz) ? 0
                : Math.abs(ny) >= Math.abs(nz) ? 1 : 2;
        if (Math.max(Math.abs(nx), Math.max(Math.abs(ny), Math.abs(nz))) < 1.0e-10) {
            return List.of();
        }
        double[][] points = new double[count][2];
        for (int i = 0; i < count; i++) {
            Vec3 p = corners.get(i).position();
            points[i] = drop == 0 ? new double[]{p.y(), p.z()}
                    : drop == 1 ? new double[]{p.x(), p.z()} : new double[]{p.x(), p.y()};
        }
        double area = 0;
        for (int i = 0; i < count; i++) {
            double[] a = points[i], b = points[(i + 1) % count];
            area += a[0] * b[1] - b[0] * a[1];
        }
        if (Math.abs(area) < 1.0e-10) return List.of();
        double orientation = Math.signum(area);
        List<Integer> remaining = new ArrayList<>();
        for (int i = 0; i < count; i++) remaining.add(i);
        List<Integer> triangles = new ArrayList<>((count - 2) * 3);
        int guard = count * count;
        while (remaining.size() > 3 && guard-- > 0) {
            boolean clipped = false;
            for (int i = 0; i < remaining.size(); i++) {
                int prev = remaining.get((i + remaining.size() - 1) % remaining.size());
                int curr = remaining.get(i);
                int next = remaining.get((i + 1) % remaining.size());
                if (cross(points[prev], points[curr], points[next]) * orientation <= 1.0e-10) {
                    continue;
                }
                boolean contains = false;
                for (int candidate : remaining) {
                    if (candidate == prev || candidate == curr || candidate == next) continue;
                    if (insideTriangle(points[candidate], points[prev], points[curr], points[next],
                            orientation)) {
                        contains = true;
                        break;
                    }
                }
                if (contains) continue;
                triangles.add(prev);
                triangles.add(curr);
                triangles.add(next);
                remaining.remove(i);
                clipped = true;
                break;
            }
            if (!clipped) return List.of();
        }
        if (remaining.size() == 3) {
            triangles.add(remaining.get(0));
            triangles.add(remaining.get(1));
            triangles.add(remaining.get(2));
        }
        return List.copyOf(triangles);
    }

    private static double cross(double[] a, double[] b, double[] c) {
        return (b[0] - a[0]) * (c[1] - a[1]) - (b[1] - a[1]) * (c[0] - a[0]);
    }

    private static boolean insideTriangle(double[] p, double[] a, double[] b, double[] c,
                                          double orientation) {
        double ab = cross(a, b, p) * orientation;
        double bc = cross(b, c, p) * orientation;
        double ca = cross(c, a, p) * orientation;
        return ab >= -1.0e-10 && bc >= -1.0e-10 && ca >= -1.0e-10;
    }

    private static Corner corner(Mesh mesh, Face face, String vertex) {
        Vec3 position = mesh.vertices().get(vertex);
        return position == null ? null : new Corner(vertex, position, face.uvs().get(vertex));
    }

    /** Returns every valid mesh element in source order. Cubes are untouched. */
    public static List<Mesh> read(JsonObject project) {
        if (project == null) return List.of();
        Map<String, Group> groups = groups(project);
        Map<String, String> groupOfElement = new LinkedHashMap<>();
        attach(array(project, "outliner"), null, groups, groupOfElement);
        JsonArray textures = array(project, "textures");
        List<Mesh> result = new ArrayList<>();
        for (JsonElement raw : array(project, "elements")) {
            if (raw == null || !raw.isJsonObject()) continue;
            JsonObject element = raw.getAsJsonObject();
            if (!"mesh".equals(string(element, "type"))) continue;
            Map<String, Vec3> vertices = vertices(element.get("vertices"));
            if (vertices.isEmpty()) continue;
            List<Face> faces = faces(element.get("faces"), vertices, textures);
            if (faces.isEmpty()) continue;
            String uuid = string(element, "uuid");
            String groupUuid = uuid == null ? null : groupOfElement.get(uuid);
            Group group = groupUuid == null ? null : groups.get(groupUuid);
            result.add(new Mesh(uuid, string(element, "name"), groupUuid,
                    group == null ? null : group.name(), groupPath(groupUuid, groups),
                    vec3(element.get("origin")), vec3(element.get("rotation")), vertices, faces));
        }
        return List.copyOf(result);
    }

    private static List<Group> groupPath(String leaf, Map<String, Group> groups) {
        List<Group> reversed = new ArrayList<>();
        java.util.Set<String> visited = new java.util.HashSet<>();
        String current = leaf;
        while (current != null && visited.add(current)) {
            Group group = groups.get(current);
            if (group == null) break;
            reversed.add(group);
            current = group.parentUuid();
        }
        Collections.reverse(reversed);
        return List.copyOf(reversed);
    }

    private static Map<String, Group> groups(JsonObject project) {
        Map<String, JsonObject> source = new LinkedHashMap<>();
        for (JsonElement raw : array(project, "groups")) {
            if (raw == null || !raw.isJsonObject()) continue;
            JsonObject group = raw.getAsJsonObject();
            String uuid = string(group, "uuid");
            if (uuid != null) source.put(uuid, group);
        }
        Map<String, String> parents = new LinkedHashMap<>();
        collectGroups(array(project, "outliner"), null, source, parents);
        Map<String, Group> result = new LinkedHashMap<>();
        for (Map.Entry<String, JsonObject> entry : source.entrySet()) {
            JsonObject group = entry.getValue();
            result.put(entry.getKey(), new Group(entry.getKey(), string(group, "name"),
                    parents.get(entry.getKey()), vec3(group.get("origin")), vec3(group.get("rotation"))));
        }
        return result;
    }

    private static void collectGroups(JsonArray nodes, String parent, Map<String, JsonObject> groups,
                                      Map<String, String> parents) {
        for (JsonElement raw : nodes) {
            if (raw == null || !raw.isJsonObject()) continue;
            JsonObject node = raw.getAsJsonObject();
            String uuid = string(node, "uuid");
            boolean isGroup = uuid != null && groups.containsKey(uuid);
            String nextParent = isGroup ? uuid : parent;
            if (isGroup) parents.put(uuid, parent);
            collectGroups(array(node, "children"), nextParent, groups, parents);
        }
    }

    private static void attach(JsonArray nodes, String parent, Map<String, Group> groups,
                               Map<String, String> groupOfElement) {
        for (JsonElement raw : nodes) {
            if (raw == null) continue;
            if (raw.isJsonPrimitive()) {
                groupOfElement.put(raw.getAsString(), parent);
                continue;
            }
            if (!raw.isJsonObject()) continue;
            JsonObject node = raw.getAsJsonObject();
            String uuid = string(node, "uuid");
            String nextParent = uuid != null && groups.containsKey(uuid) ? uuid : parent;
            attach(array(node, "children"), nextParent, groups, groupOfElement);
        }
    }

    private static Map<String, Vec3> vertices(JsonElement raw) {
        Map<String, Vec3> result = new LinkedHashMap<>();
        if (raw == null || !raw.isJsonObject()) return result;
        for (Map.Entry<String, JsonElement> entry : raw.getAsJsonObject().entrySet()) {
            Vec3 point = vec3(entry.getValue());
            if (point != null) result.put(entry.getKey(), point);
        }
        return result;
    }

    private static List<Face> faces(JsonElement raw, Map<String, Vec3> vertices, JsonArray textures) {
        List<Face> result = new ArrayList<>();
        if (raw == null || !raw.isJsonObject()) return result;
        for (Map.Entry<String, JsonElement> entry : raw.getAsJsonObject().entrySet()) {
            if (!entry.getValue().isJsonObject()) continue;
            JsonObject face = entry.getValue().getAsJsonObject();
            JsonArray corners = array(face, "vertices");
            if (corners.size() < 3) continue;
            List<String> ids = new ArrayList<>();
            boolean valid = true;
            for (JsonElement corner : corners) {
                if (!corner.isJsonPrimitive()) { valid = false; break; }
                String id = corner.getAsString();
                if (!vertices.containsKey(id)) { valid = false; break; }
                ids.add(id);
            }
            if (!valid) continue;
            Map<String, Uv> uvs = new LinkedHashMap<>();
            JsonElement uvElement = face.get("uv");
            if (uvElement != null && uvElement.isJsonObject()) {
                for (String id : ids) {
                    Uv uv = uv(uvElement.getAsJsonObject().get(id));
                    if (uv != null) uvs.put(id, uv);
                }
            }
            result.add(new Face(ids, uvs, texture(face.get("texture"), textures)));
        }
        return result;
    }

    private static int texture(JsonElement reference, JsonArray textures) {
        if (reference == null || reference.isJsonNull()) return -1;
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
                    if (id.equals(string(texture, "uuid")) || id.equals(string(texture, "id"))) return i;
                }
            }
        }
        return -1;
    }

    private static Uv uv(JsonElement raw) {
        if (raw == null || !raw.isJsonArray() || raw.getAsJsonArray().size() < 2) return null;
        try {
            return new Uv(raw.getAsJsonArray().get(0).getAsDouble(), raw.getAsJsonArray().get(1).getAsDouble());
        } catch (RuntimeException ignored) { return null; }
    }

    private static Vec3 vec3(JsonElement raw) {
        if (raw == null || !raw.isJsonArray() || raw.getAsJsonArray().size() < 3) return null;
        try {
            JsonArray values = raw.getAsJsonArray();
            return new Vec3(values.get(0).getAsDouble(), values.get(1).getAsDouble(),
                    values.get(2).getAsDouble());
        } catch (RuntimeException ignored) { return null; }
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