package dimblend.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dimblend.TestSourceTree;
import java.io.IOException;
import java.nio.file.Files;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Pins mixin registration, side scoping, cancellability, and Sable optionality for empty pause. */
class EmptyPauseMixinContractTest {

    @Test
    void dedicatedServerMixinsAreRegisteredOnlyUnderServerSection() throws IOException {
        JsonObject json = JsonParser.parseString(
                Files.readString(TestSourceTree.mainFile("resources/dimblend.mixins.json"))).getAsJsonObject();
        Set<String> common = stringSet(json.getAsJsonArray("mixins"));
        Set<String> client = stringSet(json.getAsJsonArray("client"));
        Set<String> server = stringSet(json.getAsJsonArray("server"));

        for (String mixin : List.of("DedicatedServerPropertiesMixin", "MinecraftServerEmptyPauseMixin")) {
            assertTrue(server.contains(mixin), mixin + " must be registered in dimblend.mixins.json server[]");
            assertFalse(common.contains(mixin), mixin + " must not apply on common/client dist");
            assertFalse(client.contains(mixin), mixin + " must not apply on client dist");
        }
    }

    @Test
    void sableTrackingAccessorIsBehindOptionalSableGate() throws IOException {
        JsonObject json = JsonParser.parseString(
                Files.readString(TestSourceTree.mainFile("resources/dimblend.sable.mixins.json"))).getAsJsonObject();
        assertFalse(json.get("required").getAsBoolean());
        assertEquals("dimblend.mixin.sable.SableMixinPlugin", json.get("plugin").getAsString());
        Set<String> mixins = stringSet(json.getAsJsonArray("mixins"));
        assertTrue(mixins.contains("sable.SubLevelTrackingSystemAccessor"));

        String source = Files.readString(
                TestSourceTree.mainFile("java/dimblend/mixin/sable/SubLevelTrackingSystemAccessor.java"));
        assertTrue(source.contains("@Mixin(SubLevelTrackingSystem.class)"));
        assertTrue(source.contains("@Accessor(\"lastSendMs\")"));
    }

    @Test
    void serverMixinsPinTargetsCancellableAndPrivateHandlers() throws IOException {
        String propsMixin = Files.readString(
                TestSourceTree.mainFile("java/dimblend/mixin/DedicatedServerPropertiesMixin.java"));
        assertTrue(propsMixin.contains("implements EmptyPausePropertiesAccess"));
        assertTrue(propsMixin.contains("method = \"<init>(Ljava/util/Properties;)V\", at = @At(\"TAIL\"), require = 1, allow = 1"));
        assertFalse(propsMixin.contains("public static"));

        String serverMixin = Files.readString(
                TestSourceTree.mainFile("java/dimblend/mixin/MinecraftServerEmptyPauseMixin.java"));
        assertTrue(serverMixin.contains("method = \"isPaused()Z\", at = @At(\"HEAD\"), cancellable = true, require = 1, allow = 1"));
        assertTrue(serverMixin.contains("method = \"tickServer(Ljava/util/function/BooleanSupplier;)V\""));
        assertTrue(serverMixin.contains("cancellable = true"));
        assertFalse(serverMixin.contains("public static"));
    }

    @Test
    void nonBridgeClassesNameNoSableType() throws IOException {
        for (String name : List.of("EmptyServerPauseState", "EmptyPausePropertiesAccess", "DedicatedServerEmptyPause")) {
            String source = Files.readString(TestSourceTree.mainFile("java/dimblend/server/" + name + ".java"));
            assertFalse(source.contains("dev.ryanhcode.sable"), name + " must not import Sable directly");
        }
    }

    @Test
    void controllerFiltersFakePlayersYieldsToSprintAndGatesPauseCommand() throws IOException {
        String controller = Files.readString(
                TestSourceTree.mainFile("java/dimblend/server/DedicatedServerEmptyPause.java"));
        assertTrue(controller.contains("Player::isFakePlayer"),
                "realPlayerCount must explicitly exclude NeoForge FakePlayer");
        assertTrue(controller.contains("player.isFakePlayer()"),
                "onPlayerLoggedIn must ignore FakePlayer login events");
        assertTrue(controller.contains("isPausedForTickLoop(server.tickRateManager().isSprinting())"),
                "isPaused must yield to /tick sprint before runServer sprint scheduling");
        assertFalse(controller.contains("server.getPlayerCount()"),
                "all player counts must flow through realPlayerCount(server)");

        String commands = Files.readString(
                TestSourceTree.mainFile("java/dimblend/command/DimBlendCommands.java"));
        assertTrue(commands.contains(".requires(source -> source.getServer() != null && source.getServer().isDedicatedServer())"),
                "/dimblend pause node must be gated to dedicated servers");
        assertTrue(commands.contains("source.sendFailure(Component.literal(\"empty pause is only active on dedicated servers\"))"),
                "non-dedicated execution fallback must fail rather than report success");
    }

    private static Set<String> stringSet(JsonArray array) {
        Set<String> result = new HashSet<>();
        if (array != null) {
            for (JsonElement element : array) {
                result.add(element.getAsString());
            }
        }
        return result;
    }
}
