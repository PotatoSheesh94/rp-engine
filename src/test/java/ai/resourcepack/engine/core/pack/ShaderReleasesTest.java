package ai.resourcepack.engine.core.pack;

import ai.resourcepack.common.shader.MergedShaders;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Shader merging can lag a new pack format while a shader port is in progress.
 * Every release the shared merger knows must still have a corresponding pack
 * format in RP Engine; newer formats may deliberately use the non-shader path.
 */
class ShaderReleasesTest {

    @Test
    void everyMergedShaderReleaseHasAnEnginePackFormat() {
        List<String> ours = PackFormats.ranges().stream().map(r -> r.format() + " " + r.label()).toList();
        List<String> merge = MergedShaders.RELEASES.stream().map(r -> r.format() + " " + r.label()).toList();
        assertTrue(ours.containsAll(merge),
                "Every shader merge release must be represented in RP Engine's pack format table.");
    }
}
