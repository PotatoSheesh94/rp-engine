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
 * Bakes coplanar Blockbench mesh triangles into textured, freely-rotated plane
 * elements. A plane is a vanilla item-model carrier; its texture contains the
 * union alpha mask and UV-resampled source pixels for every triangle on it.
 * RPEngine's item-display rig applies the plane's full 3D orientation.
 *
 * <p>Coplanar triangles sharing a texture are combined into one carrier, which
 * keeps ordinary quad meshes from producing two display entities per face.
 * Non-coplanar surfaces remain separate. This avoids a client shader and does
 * not ask authors to remodel meshes as cubes. A future native mesh renderer
 * can replace these carriers without changing the parser or triangulator.
 */
final class BlockbenchMeshBaker {
    private static final double EPSILON = 1.0e-8;
    private static final double PLANE_TOLERANCE = 1.0e-4;
    private static final double NORMAL_TOLERANCE = 0.99999;
    private static final double PLANE_DEPTH = 0.01;
    private static final int MAX_TEXTURE_EDGE = 512;

    record UvSize(int width, int height) {}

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

    private record Frame(BlockbenchMesh.Vec3 x, BlockbenchMesh.Vec3 y,
                         BlockbenchMesh.Vec3 normal) {}
    private record Point2(double x, double y) {}
    private record ProjectedTriangle(BlockbenchMesh.Triangle source,
                                      Point2 a, Point2 b, Point2 c) {}
    private record Plane(BlockbenchMesh.Vec3 origin, double width, double height,
                         double[] angles) {}

    private static final class PlaneGroup {
        final int texture;
        final BlockbenchMesh.Vec3 origin;
        final BlockbenchMesh.Vec3 x;
        final BlockbenchMesh.Vec3 y;
        final BlockbenchMesh.Vec3 normal;
        final List<ProjectedTriangle> triangles = new ArrayList<>();
        double minX = Double.POSITIVE_INFINITY;
        double minY = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY;
        double maxY = Double.NEGATIVE_INFINITY;

        PlaneGroup(BlockbenchMesh.Triangle first, Frame frame) {
            texture = first.texture();
            origin = first.a().position();
            x = frame.x();
            y = frame.y();
            normal = frame.normal();
            add(first);
        }

        void add(BlockbenchMesh.Triangle triangle) {
            Point2 a = project(triangle.a().position());
            Point2 b = project(triangle.b().position());
            Point2 c = project(triangle.c().position());
            triangles.add(new ProjectedTriangle(triangle, a, b, c));
            minX = Math.min(minX, Math.min(a.x(), Math.min(b.x(), c.x())));
            minY = Math.min(minY, Math.min(a.y(), Math.min(b.y(), c.y())));
            maxX = Math.max(maxX, Math.max(a.x(), Math.max(b.x(), c.x())));
            maxY = Math.max(maxY, Math.max(a.y(), Math.max(b.y(), c.y())));
        }

        Point2 project(BlockbenchMesh.Vec3 point) {
            BlockbenchMesh.Vec3 relative = subtract(point, origin);
            return new Point2(dot(relative, x), dot(relative, y));
        }
    }

    private BlockbenchMeshBaker() {}

    static Result bake(List<BlockbenchMesh.Mesh> meshes, Map<Integer, byte[]> sourceImages,
                       Map<Integer, UvSize> sourceUvSizes, int resolutionWidth,
                       int resolutionHeight, String namespace,
                       String name, int firstElementIndex) {
        return bake(meshes, sourceImages, sourceUvSizes, resolutionWidth, resolutionHeight,
                namespace, name, firstElementIndex, false);
    }

    static Result bake(List<BlockbenchMesh.Mesh> meshes, Map<Integer, byte[]> sourceImages,
                       Map<Integer, UvSize> sourceUvSizes, int resolutionWidth,
                       int resolutionHeight, String namespace,
                       String name, int firstElementIndex, boolean multiAxisRotation) {
        List<JsonObject> elements = new ArrayList<>();
        Map<String, byte[]> images = new LinkedHashMap<>();
        Map<String, String> references = new LinkedHashMap<>();
        Map<String, List<Integer>> indices = new LinkedHashMap<>();
        Map<Integer, BufferedImage> decoded = new LinkedHashMap<>();
        int resWidth = Math.max(1, resolutionWidth);
        int resHeight = Math.max(1, resolutionHeight);
        int sequence = 0;

        for (BlockbenchMesh.Mesh mesh : meshes) {
            List<PlaneGroup> groups = groupPlanes(BlockbenchMesh.triangulateTransformed(mesh));
            for (PlaneGroup group : groups) {
                Plane plane = plane(group);
                if (plane == null) continue;
                BufferedImage source = sourceImage(group.texture, sourceImages, decoded);
                UvSize uvSize = uvSize(group.texture, source, sourceImages, sourceUvSizes,
                        resWidth, resHeight);
                byte[] png = png(rasterize(group, plane, source, uvSize));
                if (png == null) continue;

                String file = name + "_mesh_" + sequence;
                String key = "mesh_" + sequence;
                String uuid = (mesh.uuid() == null ? "rpengine_mesh" : mesh.uuid())
                        + "_plane_" + sequence;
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
                if (multiAxisRotation) {
                    // Minecraft 1.21.11+ supports all three Euler axes on a
                    // vanilla model element. Keep free_rotation as RPEngine's
                    // display-entity contract, while also writing the native
                    // rotation so the same mesh is correct in a player's hand.
                    JsonObject vanillaRotation = new JsonObject();
                    vanillaRotation.add("origin", vector(plane.origin()));
                    vanillaRotation.addProperty("x", plane.angles()[0]);
                    vanillaRotation.addProperty("y", plane.angles()[1]);
                    vanillaRotation.addProperty("z", plane.angles()[2]);
                    element.add("rotation", vanillaRotation);
                }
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

    private static List<PlaneGroup> groupPlanes(List<BlockbenchMesh.Triangle> triangles) {
        List<PlaneGroup> groups = new ArrayList<>();
        for (BlockbenchMesh.Triangle triangle : triangles) {
            Frame frame = frame(triangle);
            if (frame == null) continue;
            PlaneGroup match = null;
            for (PlaneGroup candidate : groups) {
                if (candidate.texture == triangle.texture() && coplanar(candidate, triangle, frame)) {
                    match = candidate;
                    break;
                }
            }
            if (match == null) groups.add(new PlaneGroup(triangle, frame));
            else match.add(triangle);
        }
        return groups;
    }

    private static boolean coplanar(PlaneGroup group, BlockbenchMesh.Triangle triangle, Frame frame) {
        if (dot(group.normal, frame.normal()) < NORMAL_TOLERANCE) return false;
        return distanceFromPlane(group, triangle.a().position()) < PLANE_TOLERANCE
                && distanceFromPlane(group, triangle.b().position()) < PLANE_TOLERANCE
                && distanceFromPlane(group, triangle.c().position()) < PLANE_TOLERANCE;
    }

    private static double distanceFromPlane(PlaneGroup group, BlockbenchMesh.Vec3 point) {
        return Math.abs(dot(subtract(point, group.origin), group.normal));
    }

    private static Frame frame(BlockbenchMesh.Triangle triangle) {
        BlockbenchMesh.Vec3 a = triangle.a().position();
        BlockbenchMesh.Vec3 ab = subtract(triangle.b().position(), a);
        double width = length(ab);
        if (width < EPSILON) return null;
        BlockbenchMesh.Vec3 x = scale(ab, 1.0 / width);
        BlockbenchMesh.Vec3 ac = subtract(triangle.c().position(), a);
        BlockbenchMesh.Vec3 perpendicular = subtract(ac, scale(x, dot(ac, x)));
        BlockbenchMesh.Vec3 y = normalize(perpendicular);
        if (y == null) return null;
        BlockbenchMesh.Vec3 normal = normalize(cross(x, y));
        return normal == null ? null : new Frame(x, y, normal);
    }

    private static Plane plane(PlaneGroup group) {
        double width = group.maxX - group.minX;
        double height = group.maxY - group.minY;
        if (width < EPSILON || height < EPSILON) return null;
        BlockbenchMesh.Vec3 origin = add(group.origin,
                add(scale(group.x, group.minX), scale(group.y, group.minY)));
        return new Plane(origin, width, height, euler(group.x, group.y, group.normal));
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
        return new double[]{clean(Math.toDegrees(rx)), clean(Math.toDegrees(ry)),
                clean(Math.toDegrees(rz))};
    }

    private static double clean(double degrees) {
        if (Math.abs(degrees) < 1.0e-7) return 0.0;
        double rounded = Math.rint(degrees);
        return Math.abs(degrees - rounded) < 1.0e-7 ? rounded : degrees;
    }

    private static BufferedImage rasterize(PlaneGroup group, Plane plane, BufferedImage source,
                                           UvSize uvSize) {
        double density = textureDensity(group, source, uvSize);
        if (!Double.isFinite(density) || density <= 0.0) {
            density = 1.0;
        }
        // Cap both dimensions with one shared scale so large planes keep
        // their aspect ratio instead of being independently squashed.
        density = Math.min(density, MAX_TEXTURE_EDGE / Math.max(plane.width(), plane.height()));
        int width = Math.max(1, (int) Math.ceil(plane.width() * density));
        int height = Math.max(1, (int) Math.ceil(plane.height() * density));
        BufferedImage output = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);

        for (int py = 0; py < height; py++) {
            double localY = group.maxY - (py + 0.5) * plane.height() / height;
            for (int px = 0; px < width; px++) {
                double localX = group.minX + (px + 0.5) * plane.width() / width;
                for (ProjectedTriangle projected : group.triangles) {
                    double[] barycentric = barycentric(localX, localY,
                            projected.a(), projected.b(), projected.c());
                    if (barycentric == null) continue;
                    BlockbenchMesh.Triangle triangle = projected.source();
                    BlockbenchMesh.Uv uvA = uv(triangle.a().uv(), 0, 0);
                    BlockbenchMesh.Uv uvB = uv(triangle.b().uv(), uvSize.width(), 0);
                    BlockbenchMesh.Uv uvC = uv(triangle.c().uv(), 0, uvSize.height());
                    double u = barycentric[0] * uvA.u() + barycentric[1] * uvB.u() + barycentric[2] * uvC.u();
                    double v = barycentric[0] * uvA.v() + barycentric[1] * uvB.v() + barycentric[2] * uvC.v();
                    int sx = clamp((int) Math.floor(u * source.getWidth() / uvSize.width()),
                            0, source.getWidth() - 1);
                    int sy = clamp((int) Math.floor(v * source.getHeight() / uvSize.height()),
                            0, source.getHeight() - 1);
                    output.setRGB(px, py, source.getRGB(sx, sy));
                    break;
                }
            }
        }
        return output;
    }

    /**
     * Source texels per model pixel, derived from the actual UV mapping.
     *
     * <p>Using only sourceWidth / uvWidth assumes one UV unit per model
     * pixel. Blockbench meshes routinely map a much larger or smaller UV
     * rectangle onto a face, so that assumption stretched texture islands
     * across the generated plane. Measure both UV axes against the projected
     * triangle axes instead, taking the highest density needed by any face
     * sharing this plane.
     */
    private static double textureDensity(PlaneGroup group, BufferedImage source, UvSize uvSize) {
        double scaleU = source.getWidth() / (double) Math.max(1, uvSize.width());
        double scaleV = source.getHeight() / (double) Math.max(1, uvSize.height());
        double density = 0.0;
        for (ProjectedTriangle triangle : group.triangles) {
            Point2 a = triangle.a();
            Point2 b = triangle.b();
            Point2 c = triangle.c();
            double dx1 = b.x() - a.x();
            double dy1 = b.y() - a.y();
            double dx2 = c.x() - a.x();
            double dy2 = c.y() - a.y();
            double determinant = dx1 * dy2 - dx2 * dy1;
            if (Math.abs(determinant) < EPSILON) continue;

            BlockbenchMesh.Triangle sourceTriangle = triangle.source();
            BlockbenchMesh.Uv ua = uv(sourceTriangle.a().uv(), 0, 0);
            BlockbenchMesh.Uv ub = uv(sourceTriangle.b().uv(), uvSize.width(), 0);
            BlockbenchMesh.Uv uc = uv(sourceTriangle.c().uv(), 0, uvSize.height());
            double du1 = ub.u() - ua.u();
            double dv1 = ub.v() - ua.v();
            double du2 = uc.u() - ua.u();
            double dv2 = uc.v() - ua.v();

            double duDx = (du1 * dy2 - du2 * dy1) / determinant;
            double duDy = (dx1 * du2 - dx2 * du1) / determinant;
            double dvDx = (dv1 * dy2 - dv2 * dy1) / determinant;
            double dvDy = (dx1 * dv2 - dx2 * dv1) / determinant;

            density = Math.max(density, Math.hypot(duDx * scaleU, dvDx * scaleV));
            density = Math.max(density, Math.hypot(duDy * scaleU, dvDy * scaleV));
        }
        // Do not force one source texel per model pixel. A face can map
        // a small UV island across a much larger surface; clamping this to
        // 1.0 enlarges that island and produces the chunky, smeared patches
        // seen on low-poly meshes. rasterize() already enforces a one-pixel
        // minimum for the final image dimensions.
        return density;
    }

    private static double[] barycentric(double x, double y, Point2 a, Point2 b, Point2 c) {
        double denominator = (b.y() - c.y()) * (a.x() - c.x())
                + (c.x() - b.x()) * (a.y() - c.y());
        if (Math.abs(denominator) < EPSILON) return null;
        double wa = ((b.y() - c.y()) * (x - c.x())
                + (c.x() - b.x()) * (y - c.y())) / denominator;
        double wb = ((c.y() - a.y()) * (x - c.x())
                + (a.x() - c.x()) * (y - c.y())) / denominator;
        double wc = 1.0 - wa - wb;
        if (wa < -1.0e-6 || wb < -1.0e-6 || wc < -1.0e-6) return null;
        return new double[]{wa, wb, wc};
    }

    private static JsonObject face(String texture) {
        JsonObject face = new JsonObject();
        JsonArray uv = new JsonArray();
        uv.add(0); uv.add(0); uv.add(16); uv.add(16);
        face.add("uv", uv);
        face.addProperty("texture", "#" + texture);
        return face;
    }

    private static UvSize uvSize(int texture, BufferedImage source,
                                  Map<Integer, byte[]> sourceImages,
                                  Map<Integer, UvSize> declaredSizes,
                                  int fallbackWidth, int fallbackHeight) {
        UvSize declared = declaredSizes.get(texture);
        int width = declared != null && declared.width() > 0 ? declared.width()
                : sourceImages.containsKey(texture) ? source.getWidth() : fallbackWidth;
        int height = declared != null && declared.height() > 0 ? declared.height()
                : sourceImages.containsKey(texture) ? source.getHeight() : fallbackHeight;
        return new UvSize(Math.max(1, width), Math.max(1, height));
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

    private static BlockbenchMesh.Vec3 add(BlockbenchMesh.Vec3 a, BlockbenchMesh.Vec3 b) {
        return new BlockbenchMesh.Vec3(a.x() + b.x(), a.y() + b.y(), a.z() + b.z());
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
