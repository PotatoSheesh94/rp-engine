package ai.resourcepack.engine.test;

import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.mockbukkit.mockbukkit.MockBukkit;

/** Provides a lightweight server context for Paper API registry-dependent unit tests. */
public final class PaperTestServer implements BeforeEachCallback, AfterEachCallback {

    @Override
    public void beforeEach(ExtensionContext context) {
        MockBukkit.mock();
    }

    @Override
    public void afterEach(ExtensionContext context) {
        MockBukkit.unmock();
    }
}
