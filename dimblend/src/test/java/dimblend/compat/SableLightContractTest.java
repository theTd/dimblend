package dimblend.compat;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.TestSourceTree;
import java.io.IOException;
import java.nio.file.Files;
import org.junit.jupiter.api.Test;

class SableLightContractTest {
    private String registeredMixin(String name) throws IOException {
        String config = Files.readString(TestSourceTree.mainFile("resources/dimblend.sable.mixins.json"));
        assertTrue(config.contains("dimblend.mixin.sable.SableMixinPlugin"));
        assertTrue(config.contains("\"sable." + name + "\""));
        String source = Files.readString(TestSourceTree.mainFile("java/dimblend/mixin/sable/" + name + ".java"));
        assertTrue(source.contains("require = 1, allow = 1"));
        return source;
    }

    @Test
    void plotFallbackIsLocalToLightChanges() throws IOException {
        String source = registeredMixin("PlotChunkHolderLightMixin");
        assertTrue(source.contains("@Mixin(ChunkHolder.class)"));
        assertTrue(source.contains("sectionLightChanged(Lnet/minecraft/world/level/LightLayer;I)V"));
        // @WrapOperation(Operation<ChunkAccess>) is load-bearing: it keeps the vanilla call and
        // decides afterwards. A @Redirect (or a void/handler that swallows the original) would
        // silently stop vanilla's light dirty tracking for every holder, so pin both the injector
        // and the carry-through type instead of only the target descriptor.
        assertTrue(source.contains("@WrapOperation("));
        assertTrue(source.contains("Operation<ChunkAccess> original"));
        assertFalse(source.contains("@Redirect"));
        assertTrue(source.contains("Lnet/minecraft/server/level/ChunkHolder;getChunkIfPresent("
                + "Lnet/minecraft/world/level/chunk/status/ChunkStatus;)Lnet/minecraft/world/level/chunk/ChunkAccess;"));
        assertTrue(source.contains("original.call(holder, status)"));
        assertTrue(source.contains("chunk == null && holder instanceof PlotChunkHolder plot ? plot.getChunk() : chunk"));
    }

    @Test
    void fullSyncDrainsPendingPlotWorkBeforeSerialization() throws IOException {
        String source = registeredMixin("SubLevelTrackingLightMixin");
        assertTrue(source.contains("SubLevelTrackingSystem.class"));
        assertTrue(source.contains("sendFullSync(Lnet/minecraft/server/level/ServerPlayer;"
                + "Ldev/ryanhcode/sable/sublevel/ServerSubLevel;"
                + "Lnet/minecraft/network/protocol/common/custom/CustomPacketPayload;)V"));
        assertTrue(source.contains("@At(\"HEAD\")"));
        assertTrue(source.contains("subLevel.getPlot().getLightEngine()"));
        assertTrue(source.contains("pass < 64 && engine.hasLightWork()"));
        assertTrue(source.contains("engine.runLightUpdates()"));
    }
}
