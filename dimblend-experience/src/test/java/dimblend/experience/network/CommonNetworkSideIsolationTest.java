package dimblend.experience.network;

import static org.junit.jupiter.api.Assertions.assertFalse;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

class CommonNetworkSideIsolationTest {
    private static final Pattern CLIENT_REFERENCES =
            Pattern.compile("(dimblend[.]experience[.]client|net[.]minecraft[.]client|com[.]mojang[.]blaze3d)[.]");
    private static final Set<String> COMMON_NETWORK_SUPPORT = Set.of(
            "DimBlend.java", "ClientPayloadReceiver.java", "MinimumSpeedSync.java",
            "BogeyJadeStatusSync.java", "TrainDeadmanSync.java", "NicknameSync.java");

    @Test
    void commonNetworkSourcesDoNotReferenceClientPackages() throws IOException {
        Path sources = Path.of("src/main/java/dimblend/experience");
        if (!Files.isDirectory(sources)) {
            sources = Path.of("dimblend-experience").resolve(sources);
        }

        try (var paths = Files.walk(sources)) {
            for (Path source : paths.filter(CommonNetworkSideIsolationTest::isCommonNetworkSource).toList()) {
                assertFalse(CLIENT_REFERENCES.matcher(Files.readString(source)).find(), source::toString);
            }
        }
    }

    private static boolean isCommonNetworkSource(Path source) {
        String name = source.getFileName().toString();
        return name.endsWith("Network.java") || name.endsWith("Payload.java")
                || COMMON_NETWORK_SUPPORT.contains(name);
    }
}
