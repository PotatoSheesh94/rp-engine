package ai.resourcepack.engine.test;

import org.junit.jupiter.api.extension.AfterAllCallback;
import org.junit.jupiter.api.extension.BeforeAllCallback;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.mockbukkit.mockbukkit.MockBukkit;

/** Provides one lightweight Paper-compatible server context per test class. */
public final class PaperTestServer implements BeforeAllCallback, AfterAllCallback {

    @Override
    public void beforeAll(ExtensionContext context) {
        MockBukkit.mock();
    }

    @Override
    public void afterAll(ExtensionContext context) {
        MockBukkit.unmock();
    }
}
