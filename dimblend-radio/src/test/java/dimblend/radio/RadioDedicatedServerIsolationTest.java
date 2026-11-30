package dimblend.radio;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

class RadioDedicatedServerIsolationTest {
    private static final Pattern CLIENT_REFERENCE = Pattern.compile("(?:dimblend\\.radio|net\\.minecraft)\\.client\\.");

    @Test
    void commonSourcesNeverReferenceClientPackages() throws IOException {
        Path main = Path.of("../src/main");
        var mixins = JsonParser.parseString(Files.readString(main.resolve("resources/dimblend_radio.mixins.json")))
                .getAsJsonObject();
        Set<Path> clientMixins = new HashSet<>();
        mixins.getAsJsonArray("client").forEach(mixin ->
                clientMixins.add(Path.of("mixin", mixin.getAsString().replace('.', '/') + ".java")));
        assertEquals(12, clientMixins.size());
        assertTrue(clientMixins.contains(Path.of("mixin/SoundBufferMixin.java")));
        Set<String> commonMixins = new HashSet<>();
        mixins.getAsJsonArray("mixins").forEach(mixin -> commonMixins.add(mixin.getAsString()));
        assertEquals(Set.of("JukeboxControlMixin", "JukeboxRedstoneInputMixin"), commonMixins);

        Path sources = main.resolve("java/dimblend/radio");
        try (var files = Files.walk(sources)) {
            for (Path file : files.filter(path -> path.toString().endsWith(".java")).toList()) {
                Path relative = sources.relativize(file);
                if (relative.startsWith("client") || clientMixins.contains(relative)) {
                    continue;
                }
                assertFalse(CLIENT_REFERENCE.matcher(Files.readString(file)).find(),
                        () -> "Client class reference in " + relative);
            }
        }
    }
}
