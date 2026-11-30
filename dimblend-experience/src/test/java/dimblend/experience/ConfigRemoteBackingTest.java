package dimblend.experience;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.fail;

import java.nio.file.Path;
import net.neoforged.neoforge.common.ModConfigSpec;
import org.junit.jupiter.api.Test;

class ConfigRemoteBackingTest {
    private final Object loaded = new Object();

    @Test
    void selectsSyncedConfigWhenGetFullPathThrows() {
        assertSame(loaded, Config.selectRemoteBacking(Config.SPEC, () -> loaded, () -> {
            throw new IllegalStateException("Cannot call getFullPath() on non-file config "
                    + "LoadedConfig[config=SynchronizedConfig{}, path=null, modConfig=...] "
                    + "at path dimblend_experience-server.toml");
        }));
    }

    @Test
    void selectsConfigWhenGetFullPathReturnsNull() {
        assertSame(loaded, Config.selectRemoteBacking(Config.SPEC, () -> loaded, () -> null));
    }

    @Test
    void skipsFileBackedConfig() {
        assertNull(Config.selectRemoteBacking(Config.SPEC, () -> loaded,
                () -> Path.of("dimblend_experience-server.toml")));
    }

    @Test
    void skipsUnloadedConfigWithoutCheckingThePath() {
        assertNull(Config.selectRemoteBacking(Config.SPEC, () -> null,
                () -> fail("Unloaded config has no path to check")));
    }

    @Test
    void skipsNonFileConfigWithAnotherSpec() {
        var otherSpec = new ModConfigSpec.Builder().build();
        assertNull(Config.selectRemoteBacking(otherSpec, () -> loaded,
                () -> fail("Another mod's config path must not be checked")));
    }
}
