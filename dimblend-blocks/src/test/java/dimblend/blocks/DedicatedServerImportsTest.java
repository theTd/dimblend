package dimblend.blocks;

import static org.junit.jupiter.api.Assertions.assertFalse;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

class DedicatedServerImportsTest {
    private static final Pattern CLIENT_IMPORT = Pattern.compile("(?m)^\\s*import\\s+[^;\\r\\n]*\\.client\\.");

    @Test
    void commonPayloadsAndBlockEntityBehavioursDoNotImportClientClasses() throws IOException {
        try (var paths = Files.walk(Path.of("src/main/java"))) {
            var sources = paths.filter(path -> !path.toString().replace('\\', '/').contains("/client/"))
                    .filter(path -> path.getFileName().toString().matches(".*(Payload|BlockEntity|Behaviour|Bridge)\\.java"))
                    .toList();
            assertFalse(sources.isEmpty());
            for (Path source : sources) {
                assertFalse(CLIENT_IMPORT.matcher(Files.readString(source)).find(), source.toString());
            }
        }
    }
}
