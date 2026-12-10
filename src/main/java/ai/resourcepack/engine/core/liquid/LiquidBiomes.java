package ai.resourcepack.engine.core.liquid;

import ai.resourcepack.engine.api.ContentId;
import ai.resourcepack.engine.api.LiquidInfo;
import ai.resourcepack.common.datapack.DataPackFolder;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.World;
import org.bukkit.block.Biome;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.logging.Logger;

/**
 * What makes a liquid a colour.
 *
 * <p>Minecraft draws water from one texture and tints it by BIOME. There is no
 * per-block water colour and no way to add one from a plugin, so a liquid that
 * wants to be green has to stand in a biome whose water is green — which means
 * this class does two things a long way apart in time:
 *
 * <ol>
 *   <li><strong>Writes a datapack</strong> holding one biome per tinted
 *       liquid. Worldgen registries are frozen when the server starts, so a
 *       colour that appeared during this run does not exist until the next
 *       one. That is why {@link #write} reports whether it changed anything:
 *       the honest thing to tell an owner is "restart", not to fail quietly.</li>
 *   <li><strong>Paints</strong> that biome over a pool or a placed block, at
 *       runtime, through the ordinary Bukkit API.</li>
 * </ol>
 *
 * <h2>Two limits that are the game's, not ours</h2>
 *
 * <p>Biomes are stored per 4x4x4 cell, so painting one block paints its
 * neighbours; and the client blends biome colours across several blocks, so
 * the edge of a pool fades into the water around it rather than stopping. Both
 * are visible, neither is fixable here, and a pool smaller than about 8 blocks
 * across will not reach its full colour at all. Say so in the docs rather than
 * pretending otherwise.
 */
public final class LiquidBiomes {

    /** Where the generated biomes live. Ours alone; rewritten on every load. */
    private static final String PACK = "rpengine_liquids";

    /** The namespace the generated biomes are registered under. */
    private static final String NAMESPACE = "rpengine";

    /** How big a biome cell is, in blocks, in each direction. */
    private static final int CELL = 4;

    private final Logger log;

    /**
     * Whether this server can load the biomes {@link #biome} writes
     * ({@code Feature.LIQUID_TINTING}). Below it nothing is written, and a pack
     * an earlier engine wrote is taken away: the biome format is not the old
     * game's, and a datapack biome it cannot parse does not lose its colour, it
     * stops the SERVER starting ("Failed to load registries"), before any
     * plugin can do anything about it. Found on Paper 1.19.4.
     */
    private final boolean supported;

    /** Whether the datapack on disk names a colour this run does not have. */
    private volatile boolean restartWanted;

    public LiquidBiomes(Logger log, boolean supported) {
        this.log = log;
        this.supported = supported;
    }

    /** The biome a liquid's tint is registered as. */
    public static NamespacedKey keyOf(ContentId liquid) {
        return new NamespacedKey(NAMESPACE,
                (liquid.namespace() + "_" + liquid.path()).toLowerCase(Locale.ROOT));
    }

    /** Whether this server can show a liquid's colour at all (after a restart). */
    public boolean supported() {
        return supported;
    }

    /**
     * Whether a restart is needed before the colours written last load can be
     * seen.
     */
    public boolean restartWanted() {
        return restartWanted;
    }

    /**
     * Writes one biome per tinted liquid into the world's datapack folder.
     *
     * <p>Into the main world's level because that is where the server reads
     * datapacks from, whatever else is loaded — a datapack is per-level and
     * the level is the first world's. Which directory that is is
     * {@link DataPackFolder}'s question, and not the same as the world folder.
     *
     * <p>Rewritten wholesale rather than patched: this directory is ours, its
     * contents are derived from the content folder, and a colour somebody
     * deleted from their pack should stop existing.
     */
    public void write(Collection<LiquidInfo> liquids) {
        List<World> worlds = Bukkit.getWorlds();
        if (worlds.isEmpty()) {
            return;
        }
        Path root = DataPackFolder.of(worlds.get(0), PACK);
        if (!supported) {
            removeUnloadable(root);
            return;
        }
        Path biomes = root.resolve("data/" + NAMESPACE + "/worldgen/biome");
        Set<String> wanted = new LinkedHashSet<>();
        boolean changed = false;
        try {
            Files.createDirectories(biomes);
            changed = writeIfDifferent(root.resolve("pack.mcmeta"), mcmeta());
            for (LiquidInfo liquid : liquids) {
                OptionalInt color = liquid.color();
                if (color.isEmpty()) {
                    continue;
                }
                String file = keyOf(liquid.id()).getKey() + ".json";
                wanted.add(file);
                changed |= writeIfDifferent(biomes.resolve(file), biome(color.getAsInt()));
            }
            changed |= removeOthers(biomes, wanted);
        } catch (IOException e) {
            log.warning("Could not write the liquid colour datapack: " + e.getMessage());
            return;
        }

        // Only ever set, never cleared: once this run is missing a biome it
        // stays missing until the server restarts, and a later reload that
        // happens to write nothing new does not change that.
        if (changed) {
            restartWanted = true;
        }
        if (restartWanted && !wanted.isEmpty()) {
            log.info("Liquid colours were written to " + root
                    + ". Restart the server for them to take effect:"
                    + " biomes are registered at startup and a reload cannot add one.");
        }
    }

    /**
     * Paints a box.
     *
     * <p>Every biome cell the box touches, which is a slightly bigger box: a
     * cell belongs to whichever liquid painted it, so the alternative is a
     * pool with an unpainted rim.
     *
     * @return the biome that was there before, for {@link #restore}
     */
    public Optional<Biome> paint(World world, int minX, int minY, int minZ,
                                 int maxX, int maxY, int maxZ, ContentId liquid) {
        Optional<Biome> tint = biomeOf(liquid);
        if (world == null || tint.isEmpty()) {
            return Optional.empty();
        }
        int sampleY = Math.max(world.getMinHeight(), Math.min(minY, world.getMaxHeight() - 1));
        Biome before = storedBiome(world, minX, sampleY, minZ);
        forEachCell(world, minX, minY, minZ, maxX, maxY, maxZ, tint.get());
        refresh(world, minX, minZ, maxX, maxZ);
        return Optional.of(before);
    }

    /** Puts a box back to the biome it had, as far as one biome can. */
    public void restore(World world, int minX, int minY, int minZ,
                        int maxX, int maxY, int maxZ, Biome before) {
        if (world == null || before == null) {
            return;
        }
        forEachCell(world, minX, minY, minZ, maxX, maxY, maxZ, before);
        refresh(world, minX, minZ, maxX, maxZ);
    }

    /**
     * The biome a liquid is tinted with, or empty when there is no tint or the
     * datapack has not been loaded yet.
     *
     * <p>The second case is the interesting one and is not an error: it is a
     * server that has been told to restart and has not yet.
     */
    public Optional<Biome> biomeOf(ContentId liquid) {
        if (liquid == null) {
            return Optional.empty();
        }
        try {
            return Optional.ofNullable(Registry.BIOME.get(keyOf(liquid)));
        } catch (RuntimeException | NoClassDefFoundError e) {
            return Optional.empty();
        }
    }

    private static void forEachCell(World world, int minX, int minY, int minZ,
                                    int maxX, int maxY, int maxZ, Biome biome) {
        for (int x : steps(minX, maxX)) {
            for (int z : steps(minZ, maxZ)) {
                for (int y : steps(Math.max(minY, world.getMinHeight()),
                        Math.min(maxY, world.getMaxHeight() - 1))) {
                    setBiomeCell(world, x, y, z, biome);
                }
            }
        }
    }

    /**
     * Paper 26.4's Bukkit adapters pass block coordinates into the internal
     * 4x4x4 biome palette APIs without converting them to quart coordinates.
     * Keep the adjusted position in the same 16-block section, but replace
     * each section-local block coordinate with its quart-local index.
     */
    private static void setBiomeCell(World world, int x, int y, int z, Biome biome) {
        world.setBiome(paperBiomeCoordinate(x), paperBiomeCoordinate(y),
                paperBiomeCoordinate(z), biome);
    }

    private static int paperBiomeCoordinate(int block) {
        int sectionBase = Math.floorDiv(block, 16) * 16;
        int quartInSection = Math.floorMod(Math.floorDiv(block, CELL), 4);
        return sectionBase + quartInSection;
    }

    /**
     * Reads the actual biome palette stored in the chunk. The Bukkit
     * getBiome/ChunkSnapshot adapters also pass block coordinates through to
     * the quart palette on this Paper version, so supply quart-local X/Z and
     * section-relative quart Y instead.
     */
    private static Biome storedBiome(World world, int x, int y, int z) {
        org.bukkit.ChunkSnapshot snapshot = world.getChunkAt(x >> 4, z >> 4)
                .getChunkSnapshot(false, true, false);
        int quartX = Math.floorMod(Math.floorDiv(x, CELL), 4);
        int quartY = Math.floorMod(Math.floorDiv(y, CELL), 4);
        int quartZ = Math.floorMod(Math.floorDiv(z, CELL), 4);
        int sectionY = Math.floorDiv(y, 16) * 16 + quartY;
        return snapshot.getBiome(quartX, sectionY, quartZ);
    }

    /**
     * One aligned coordinate per 4x4x4 biome cell touched by the bounds.
     *
     * <p>Biome storage is quart-based, with cells aligned to world coordinate
     * zero, not to the pool's first block. Rounding the first coordinate down
     * is essential when a pool begins part-way through a cell: stepping from
     * that arbitrary block by four can leave a neighbouring cell untouched.
     */
    private static int[] steps(int from, int to) {
        if (to < from) {
            return new int[0];
        }
        int first = Math.floorDiv(from, CELL) * CELL;
        int last = Math.floorDiv(to, CELL) * CELL;
        int count = (last - first) / CELL + 1;
        int[] at = new int[count];
        for (int i = 0; i < count; i++) {
            at[i] = first + i * CELL;
        }
        return at;
    }

    /**
     * Sends the changed chunks again.
     *
     * <p>A biome lives in the chunk packet, not the block packet, so a client
     * that is not re-sent the chunk keeps the old colour until it walks away
     * and back. Deprecated in Bukkit and still the only thing in the API that
     * does this; the alternative is NMS, which this plugin does not use.
     */
    @SuppressWarnings("deprecation")
    private static void refresh(World world, int minX, int minZ, int maxX, int maxZ) {
        for (int x = minX >> 4; x <= maxX >> 4; x++) {
            for (int z = minZ >> 4; z <= maxZ >> 4; z++) {
                if (world.isChunkLoaded(x, z)) {
                    world.refreshChunk(x, z);
                }
            }
        }
    }

    /**
     * Takes away a datapack this server could not load, so the next start does
     * not fail on it. Ours alone, so the whole folder goes.
     */
    private void removeUnloadable(Path root) {
        if (!Files.isDirectory(root)) {
            return;
        }
        try (java.util.stream.Stream<Path> walk = Files.walk(root)) {
            List<Path> all = new ArrayList<>();
            walk.forEach(all::add);
            all.sort(java.util.Comparator.reverseOrder());
            for (Path path : all) {
                Files.deleteIfExists(path);
            }
            log.warning("Removed " + root + ": it holds liquid colours in a biome format"
                    + " this Minecraft cannot read, and would stop the server starting.");
        } catch (IOException e) {
            log.warning("Could not remove " + root + " (" + e.getMessage() + "). Delete it before"
                    + " the next restart: this Minecraft cannot read its biomes and will not start.");
        }
    }

    /** True when the file was not already exactly this. */
    private static boolean writeIfDifferent(Path path, String content) throws IOException {
        if (Files.isRegularFile(path)
                && new String(Files.readAllBytes(path), StandardCharsets.UTF_8).equals(content)) {
            return false;
        }
        Files.write(path, content.getBytes(StandardCharsets.UTF_8));
        return true;
    }

    /** Deletes biomes for liquids that are no longer tinted, or no longer exist. */
    private static boolean removeOthers(Path biomes, Set<String> keep) throws IOException {
        List<Path> gone = new ArrayList<>();
        try (java.util.stream.Stream<Path> found = Files.list(biomes)) {
            found.filter(path -> !keep.contains(path.getFileName().toString())).forEach(gone::add);
        }
        for (Path path : gone) {
            Files.deleteIfExists(path);
        }
        return !gone.isEmpty();
    }

    /** Minecraft 26.4's data-pack format. */
    private static String mcmeta() {
        return """
                {
                  "pack": {
                    "description": "RP Engine liquid colours. Generated. Edits are overwritten.",
                    "min_format": [122, 0],
                    "max_format": [122, 0]
                  }
                }
                """;
    }

    /**
     * A biome that exists only to be a colour.
     *
     * <p>Nothing spawns in it, nothing generates in it and it never rains
     * there: it is never a biome the world generator places, only one painted
     * over water that is already there, and every field it has beyond the
     * colour is a way for it to surprise somebody.
     *
     * <p>Which is why grass and foliage are left out. A biome cell is 4x4x4
     * and a pool has a bank, so painting one over a lake paints the grass
     * beside it too — naming a colour for that would repaint somebody's shore
     * to go with water they only wanted greener.
     */
    private static String biome(int rgb) {
        String water = String.format(Locale.ROOT, "#%06x", rgb & 0xFFFFFF);
        return "{\n"
                + "  \"has_precipitation\": false,\n"
                + "  \"temperature\": 0.5,\n"
                + "  \"downfall\": 0.5,\n"
                + "  \"effects\": {\n"
                + "    \"water_color\": \"" + water + "\"\n"
                + "  },\n"
                + "  \"carvers\": [],\n"
                + "  \"features\": []\n"
                + "}\n";
    }
}
