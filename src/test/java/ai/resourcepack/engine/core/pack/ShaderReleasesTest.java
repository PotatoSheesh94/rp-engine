package ai.resourcepack.engine.core.pack;

import ai.resourcepack.common.shader.MergedShaders;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Every release for which the shared shader library has a merge plan must be
 * known to RP Engine's pack-format table. The engine may know a newer vanilla
 * pack format before the shared shader library has a verified merge port for
 * it; that is not a reason to hide the vanilla release from pack generation.
 */
class ShaderReleasesTest {

    @Test
    void everyMergedShaderReleaseIsKnownToRpEngine() {
        List<String> ours = PackFormats.ranges().stream().map(r -> r.format() + " " + r.label()).toList();
        List<String> merge = MergedShaders.RELEASES.stream().map(r -> r.format() + " " + r.label()).toList();
        assertTrue(ours.containsAll(merge),
                () -> "RP Engine is missing pack-format ranges for merged shader releases: "
                        + merge.stream().filter(r -> !ours.contains(r)).toList());
    }
}
