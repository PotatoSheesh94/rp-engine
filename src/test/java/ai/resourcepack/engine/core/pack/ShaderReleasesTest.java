package ai.resourcepack.engine.core.pack;

import ai.resourcepack.common.shader.MergedShaders;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The shared shader library may lag the current Minecraft pack-format table.
 * Every format it knows must remain in our table, while this fork can add a
 * newer server format without waiting for that shared dependency to release.
 */
class ShaderReleasesTest {

    @Test
    void theMergesReleasesAreRpEnginesReleases() {
        List<String> ours = PackFormats.ranges().stream().map(r -> r.format() + " " + r.label()).toList();
        List<String> merge = MergedShaders.RELEASES.stream().map(r -> r.format() + " " + r.label()).toList();
        assertEquals(merge, ours.subList(0, merge.size()));
    }
}
