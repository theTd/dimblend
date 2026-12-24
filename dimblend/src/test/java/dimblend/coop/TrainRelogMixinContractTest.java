package dimblend.coop;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.TestSourceTree;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Unit tests never apply mixins, so pin the parts of the login hooks the fix depends on. */
class TrainRelogMixinContractTest {
    private static String registeredMixin(String name) throws IOException {
        String config = Files.readString(TestSourceTree.mainFile("resources/dimblend.sable.mixins.json"));
        assertTrue(config.contains("\"sable." + name + "\""), name + " must sit behind the Sable gate");
        String source = Files.readString(TestSourceTree.mainFile("java/dimblend/mixin/sable/" + name + ".java"));
        assertTrue(source.contains("require = 1, allow = 1"), name);
        return source;
    }

    @Test
    void loginPointIsHiddenForTheWholeLoad() throws IOException {
        String source = registeredMixin("EntityLoginPointMixin");
        assertTrue(source.contains("@WrapMethod(method = \"load(Lnet/minecraft/nbt/CompoundTag;)V\""));
    }

    /** Sable merges both methods into Player at the default priority 1000. */
    @Test
    void freezeTimerIsAppliedAfterSable() throws IOException {
        String source = registeredMixin("PlayerFreezeTimerMixin");
        assertTrue(source.contains("@Mixin(value = Player.class, priority = 1100)"));
        assertTrue(source.contains("sable$freezeTo(Ljava/util/UUID;Lorg/joml/Vector3dc;)V"));
        assertTrue(source.contains("sable$tickStopFreezing()V"));
        assertTrue(source.contains("sable$frozenTicks:I"));
    }

    @Test
    void waitingPlayerIsNotKickedForFlying() throws IOException {
        String source = registeredMixin("FrozenPlayerFloatingMixin");
        assertTrue(source.contains("method = \"tick()V\""));
        assertTrue(source.contains("ServerGamePacketListenerImpl;clientIsFloating:Z"));
    }

    @Test
    void firstSaveOfAnUnloadedTrainReachesItsPoints() throws IOException {
        String source = registeredMixin("SubLevelHoldingChunkMapPointerMixin");
        assertTrue(source.contains("method = \"saveAll()V\""));
        assertTrue(source.contains("HoldingSubLevel;setPointer("));
    }

    @Test
    void loginPointIsRestoredRightAfterTheLevelIsAssigned() throws IOException {
        String source = registeredMixin("PlayerListLoginPointMixin");
        assertTrue(source.contains("Lnet/minecraft/server/level/ServerPlayer;setServerLevel("
                + "Lnet/minecraft/server/level/ServerLevel;)V"));
        assertTrue(source.contains("At.Shift.AFTER"));
        assertTrue(source.contains("@Local(ordinal = 0) Optional<CompoundTag>"));
    }

    @Test
    void midJumpLoginPointIsWrittenAtTheEndOfTheSave() throws IOException {
        String source = registeredMixin("ServerPlayerMidJumpLoginPointMixin");
        assertTrue(source.contains("addAdditionalSaveData(Lnet/minecraft/nbt/CompoundTag;)V"));
        assertTrue(source.contains("@At(\"TAIL\")"));
    }

    @Test
    void classesLoadedWithoutSableNameNoSableType() throws IOException {
        for (String name : List.of("TrainRelogRecovery", "TrainRelogState", "TrainRelogPolicy",
                "TrainRelogTickets")) {
            String source = Files.readString(TestSourceTree.mainFile("java/dimblend/coop/" + name + ".java"));
            assertFalse(source.contains("dev.ryanhcode.sable"), name);
        }
    }
}
