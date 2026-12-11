package ai.resourcepack.engine.core.pack;

import ai.resourcepack.engine.api.McVersion;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class PackFormatsTest {

    @Test
    void mapsMinecraft264ToItsReleasedResourcePackFormat() {
        assertEquals(104, PackFormats.forVersion(McVersion.of(26, 4)).orElseThrow());
    }

    @Test
    void keeps263OnItsOwnFormat() {
        assertEquals(97, PackFormats.forVersion(McVersion.of(26, 3)).orElseThrow());
    }

    @Test
    void doesNotAssumeAnUnknownFutureVersionUsesTheLatestFormat() {
        assertFalse(PackFormats.forVersion(McVersion.of(26, 5)).isPresent());
    }
}
