package dimblend.network;

import static org.junit.jupiter.api.Assertions.assertFalse;

import com.google.gson.JsonParser;
import dimblend.TestSourceTree;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

class CommonSideIsolationTest {
    private static final Pattern CLIENT_IMPORT = Pattern.compile(
            "(?m)^\\s*import\\s+(?:static\\s+)?(?:dimblend\\.client\\.|"
                    + "(?:net\\.minecraft|net\\.neoforged\\.neoforge)\\.client\\.)");
    private static final Pattern CLIENT_MIXIN_TARGET = Pattern.compile(
            "(?m)^.*@Mixin.*(?:\\.client\\.|ESClientHandler|SodiumWorldRenderer)");

    @Test
    void commonClassesIncludingAllPayloadsHaveNoPhysicalClientImports() throws Exception {
        Path source = TestSourceTree.mainFile("java/dimblend");
        try (var files = Files.walk(source)) {
            for (Path file : files.filter(path -> path.toString().endsWith(".java")).toList()) {
                String rootPackage = source.relativize(file).getName(0).toString();
                if (!rootPackage.equals("client") && !rootPackage.equals("mixin")) {
                    assertFalse(CLIENT_IMPORT.matcher(Files.readString(file)).find(), file.toString());
                }
            }
        }
    }

    @Test
    void commonMixinListsHaveNoPhysicalClientImportsOrTargets() throws Exception {
        try (var configs = Files.newDirectoryStream(TestSourceTree.mainFile("resources"), "dimblend*.mixins.json")) {
            for (Path config : configs) {
                var json = JsonParser.parseString(Files.readString(config)).getAsJsonObject();
                if (!json.has("mixins")) {
                    continue;
                }
                String basePackage = json.get("package").getAsString();
                for (var entry : json.getAsJsonArray("mixins")) {
                    String name = basePackage + "." + entry.getAsString();
                    Path source = TestSourceTree.mainFile("java/" + name.replace('.', '/') + ".java");
                    String code = Files.readString(source);
                    assertFalse(CLIENT_IMPORT.matcher(code).find(), name);
                    assertFalse(CLIENT_MIXIN_TARGET.matcher(code).find(), name);
                }
            }
        }
    }
}
