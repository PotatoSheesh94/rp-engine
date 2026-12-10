package ai.resourcepack.engine.core.item;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Converts Blockbench mesh triangles into textured, freely-rotated plane
 * elements. Each plane is a vanilla item-model carrier; its texture contains
 * an alpha mask and the source face's UV-resampled pixels. RPEngine's existing
 * item-display rig applies the full 3D orientation at render time.
 *
 * <p>This preserves mesh geometry without asking authors to remodel it as
 * cubes and avoids a client shader dependency. The trade-off is display count:
 * each triangle that needs a free rotation becomes a display part. A future
 * native mesh renderer can replace this carrier without changing the parser.
 */
final class BlockbenchMeshBaker {
    private static final double EPSILON = 1.0e-8;
    private static final double PLANE_DEPTH = 0.01;
    private static final int MAX_TEXTURE_EDGE = 512;

    record Result(List<JsonObject> elements, Map<String, byte[]> images,
                  Map<String, String> textureReferences, Map<String, List<Integer>> indicesByMesh) {
        Result {
            elements = List.copyOf(elements);
            images = Collections.unmodifiableMap(new LinkedHashMap<>(images));
            textureReferences = Collections.unmodifiableMap(new LinkedHashMap<>(textureReferences));
            Map<String, List<Integer>> copied = new LinkedHashMap<>();
            indicesByMesh.forEach((key, value) -> copied.put(key, List.copyOf(value)));
            indicesByMesh = Collections.unmodifiableMap(copied);
        }
    }

    private record Plane(BlockbenchMesh.Vec3 origin, double width, double height,
                         double thirdX, double[] angles) {}

    private BlockbenchMeshBaker() {}

    static Result bake(List<BlockbenchMesh.Mesh> meshes, Map<Integer, byte[]> sourceImages,
                       int resolutionWidth, int resolutionHeight, String namespace,
                       String name, int firstElementIndex) {
        List<JsonObject> elements = new ArrayList<>();
        Map<String, byte[]> images = new LinkedHashMap<>();
        Map<String, String> references = new LinkedHashMap<>();
        Map<String, List<Integer>> indices = new LinkedHashMap<>();
        Map<Integer, BufferedImage> decoded = new LinkedHashMap<>();
        int resWidth = Math.max(1, resolutionWidth);
        int resHeight = Math.max(1, resolutionHeight);
        int sequence = 0;

        for (BlockbenchMesh.Mesh mesh : meshes) {
            for (BlockbenchMesh.Triangle triangle : BlockbenchMesh.triangulateTransformed(mesh)) {
                Plane plane = plane(triangle);
                if (plane == null) continue;
                BufferedImage source = sourceImage(triangle.texture(), sourceImages, decoded);
                byte[] png = png(rasterize(triangle, plane, source, resWidth, resHeight));
                if (png == null) continue;

                String file = name + "_mesh_" + sequence;
                String key = "mesh_" + sequence;
                String uuid = (mesh.uuid() == null ? "rpengine_mesh" : mesh.uuid())
                        + "_triangle_" + sequence;
                images.put(file, png);
                references.put(key, namespace + ":item/" + file);

                JsonObject element = new JsonObject();
                element.addProperty("name", mesh.name() == null ? "mesh" : mesh.name());
                element.addProperty("uuid", uuid);
                element.add("from", vector(plane.origin()));
                element.add("to", vector(new BlockbenchMesh.Vec3(
                        plane.origin().x() + plane.width(),
                        plane.origin().y() + plane.height(),
                        plane.origin().z() + PLANE_DEPTH)));
                JsonObject freeRotation = new JsonObject();
                freeRotation.add("origin", vector(plane.origin()));
                freeRotation.add("angles", vector(plane.angles()));
                element.add("free_rotation", freeRotation);
                JsonObject faces = new JsonObject();
                faces.add("north", face(key));
                faces.add("south", face(key));
                element.add("faces", faces);
                elements.add(element);

                if (mesh.uuid() != null) {
                    indices.computeIfAbsent(mesh.uuid(), ignored -> new ArrayList<>())
                            .add(firstElementIndex + elements.size() - 1);
                }
                sequence++;
            }
        }
        return new Result(elements, images, references, indices);
    }

    private static JsonObject face(String texture) {
        JsonObject face = new JsonObject();
        JsonArray uv = new JsonArray();
        uv.add(0); uv.add(0); uv.add(16); uv.add(16);
        face.add("uv", uv);
        face.addProperty("texture", "#" + texture);
        return face;
    }

    private static Plane plane(BlockbenchMesh.Triangle triangle) {
        BlockbenchMesh.Vec3 a = triangle.a().position();
        BlockbenchMesh.Vec3 b = triangle.b().position();
        BlockbenchMesh.Vec3 c = triangle.c().position();
        BlockbenchMesh.Vec3 ab = subtract(b, a);
        double width = length(ab);
        if (width < EPSILON) return null;
        BlockbenchMesh.Vec3 x = scale(ab, 1.0 / width);
        BlockbenchMesh.Vec3 ac = subtract(c, a);
        double thirdX = dot(ac, x);
        BlockbenchMesh.Vec3 perpendicular = subtract(ac, scale(x, thirdX));
        double height = length(perpendicular);
        if (height < EPSILON) return null;
        BlockbenchMesh.Vec3 y = scale(perpendicular, 1.0 / height);
        BlockbenchMesh.Vec3 z = normalize(cross(x, y));
        if (z == null) return null;
        return new Plane(a, width, height, thirdX, euler(x, y, z));
    }

    /**
     * Decomposes the basis into Rx * Ry * Rz. JOML's rotateXYZ post-multiplies
     * the axis rotations, so its vector transform applies Z, then Y, then X.
     */
    private static double[] euler(BlockbenchMesh.Vec3 x, BlockbenchMesh.Vec3 y,
                                  BlockbenchMesh.Vec3 z) {
        double m00 = x.x(), m01 = y.x(), m02 = z.x();
        double m10 = x.y(), m11 = y.y(), m12 = z.y();
        double m22 = z.z();
        double sy = Math.max(-1.0, Math.min(1.0, m02));
        double ry = Math.asin(sy);
        double cy = Math.cos(ry);
        double rx;
        double rz;
        if (Math.abs(cy) > 1.0e-7) {
            rx = Math.atan2(-m12, m22);
            rz = Math.atan2(-m01, m00);
        } else {
            rx = Math.atan2(Math.copySign(1.0, sy) * m10, m11);
            rz = 0.0;
        }
        return new double[]{Math.toDegrees(rx), Math.toDegrees(ry), Math.toDegrees(rz)};
    }

    private static BufferedImage rasterize(BlockbenchMesh.Triangle triangle, Plane plane,
                                           BufferedImage source, int resolutionWidth, int resolutionHeight) {
        double density = Math.max(1.0, Math.max(source.getWidth() / (double) resolutionWidth,
                source.getHeight() / (double) resolutionHeight));
        int width = Math.max(1, Math.min(MAX_TEXTURE_EDGE, (int) Math.ceil(plane.width() * density)));
        int height = Math.max(1, Math.min(MAX_TEXTURE_EDGE, (int) Math.ceil(plane.height() * density)));
        BufferedImage output = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        BlockbenchMesh.Uv uvA = uv(triangle.a().uv(), 0, 0);
        BlockbenchMesh.Uv uvB = uv(triangle.b().uv(), resolutionWidth, 0);
        BlockbenchMesh.Uv uvC = uv(triangle.c().uv(), 0, resolutionHeight);

        for (int py = 0; py < height; py++) {
            double localY = plane.height() * (1.0 - (py + 0.5) / height);
            double wc = localY / plane.height();
            for (int px = 0; px < width; px++) {
                double localX = plane.width() * (px + 0.5) / width;
                double wb = (localX - wc * plane.thirdX()) / plane.width();
                double wa = 1.0 - wb - wc;
                if (wa < -1.0e-6 || wb < -1.0e-6 || wc < -1.0e-6) continue;
                double u = wa * uvA.u() + wb * uvB.u() + wc * uvC.u();
                double v = wa * uvA.v() + wb * uvB.v() + wc * uvC.v();
                int sx = clamp((int) Math.floor(u * source.getWidth() / resolutionWidth),
                        0, source.getWidth() - 1);
                int sy = clamp((int) Math.floor(v * source.getHeight() / resolutionHeight),
                        0, source.getHeight() - 1);
                output.setRGB(px, py, source.getRGB(sx, sy));
            }
        }
        return output;
    }

    private static BlockbenchMesh.Uv uv(BlockbenchMesh.Uv value, double fallbackU, double fallbackV) {
        return value == null ? new BlockbenchMesh.Uv(fallbackU, fallbackV) : value;
    }

    private static BufferedImage sourceImage(int texture, Map<Integer, byte[]> sourceImages,
                                             Map<Integer, BufferedImage> decoded) {
        if (decoded.containsKey(texture)) return decoded.get(texture);
        BufferedImage image = null;
        byte[] bytes = sourceImages.get(texture);
        if (bytes != null) {
            try {
                image = ImageIO.read(new ByteArrayInputStream(bytes));
            } catch (IOException ignored) {
                // A broken embedded image falls back to a visible white face.
            }
        }
        if (image == null) {
            image = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
            image.setRGB(0, 0, 0xffffffff);
        }
        decoded.put(texture, image);
        return image;
    }

    private static byte[] png(BufferedImage image) {
        try {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            return ImageIO.write(image, "png", output) ? output.toByteArray() : null;
        } catch (IOException ignored) {
            return null;
        }
    }

    private static JsonArray vector(BlockbenchMesh.Vec3 point) {
        JsonArray out = new JsonArray();
        out.add(point.x()); out.add(point.y()); out.add(point.z());
        return out;
    }

    private static JsonArray vector(double[] point) {
        JsonArray out = new JsonArray();
        for (double value : point) out.add(value);
        return out;
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static BlockbenchMesh.Vec3 subtract(BlockbenchMesh.Vec3 a, BlockbenchMesh.Vec3 b) {
        return new BlockbenchMesh.Vec3(a.x() - b.x(), a.y() - b.y(), a.z() - b.z());
    }

    private static BlockbenchMesh.Vec3 scale(BlockbenchMesh.Vec3 a, double factor) {
        return new BlockbenchMesh.Vec3(a.x() * factor, a.y() * factor, a.z() * factor);
    }

    private static double dot(BlockbenchMesh.Vec3 a, BlockbenchMesh.Vec3 b) {
        return a.x() * b.x() + a.y() * b.y() + a.z() * b.z();
    }

    private static BlockbenchMesh.Vec3 cross(BlockbenchMesh.Vec3 a, BlockbenchMesh.Vec3 b) {
        return new BlockbenchMesh.Vec3(a.y() * b.z() - a.z() * b.y(),
                a.z() * b.x() - a.x() * b.z(), a.x() * b.y() - a.y() * b.x());
    }

    private static double length(BlockbenchMesh.Vec3 a) {
        return Math.sqrt(dot(a, a));
    }

    private static BlockbenchMesh.Vec3 normalize(BlockbenchMesh.Vec3 a) {
        double length = length(a);
        return length < EPSILON ? null : scale(a, 1.0 / length);
    }
}
