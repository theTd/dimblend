package dimblend.experience.spawner;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

class SpawnerRetireHelperTest {

    private static final BlockPos OWNER_POS = new BlockPos(1, 64, 1);
    private static final BlockPos TICK_POS = new BlockPos(2, 64, 1);

    @Test
    void successfulDestroySkipsFallbackAndDeduplicatesTheSamePosition() {
        FakeOps ops = new FakeOps(TICK_POS);
        assertEquals(new SpawnerRetireHelper.Result(true, true), retire(ops, TICK_POS, false));
        assertEquals(List.of("destroy", "burst"), ops.calls);
        assertEquals(List.of(TICK_POS), ops.destroyedAt);
    }

    @Test
    void falseDestroyUsesForcedAirAndSendsTheActualState() {
        FakeOps ops = new FakeOps(TICK_POS);
        ops.destroyResult = false;
        ops.destroyClearsBlock = false;
        assertTrue(retire(ops, null, false).removed());
        assertEquals(List.of("destroy", "removeBlockEntity", "setAir", "sync:SPAWNER->AIR", "burst"), ops.calls);
    }

    @Test
    void trueDestroyWithSpawnerStillPresentUsesFallback() {
        FakeOps ops = new FakeOps(TICK_POS);
        ops.destroyClearsBlock = false;
        ops.entities.clear();
        assertTrue(retire(ops, null, false).removed());
        assertEquals(List.of("destroy", "removeBlockEntity", "setAir", "sync:SPAWNER->AIR", "burst"), ops.calls);
    }

    @Test
    void failedAirWriteTriesRemoveBlockAndSyncsAgain() {
        FakeOps ops = new FakeOps(TICK_POS);
        ops.destroyClearsBlock = false;
        ops.setAirClearsBlock = false;
        assertTrue(retire(ops, null, false).removed());
        assertEquals(List.of("destroy", "removeBlockEntity", "setAir", "sync:SPAWNER->SPAWNER",
                "removeBlock", "sync:SPAWNER->AIR", "burst"), ops.calls);
    }

    @Test
    void clearsBothPositionsAndPlaysOneBurstAtTheOwnerPosition() {
        FakeOps ops = new FakeOps(OWNER_POS, TICK_POS);
        assertTrue(retire(ops, OWNER_POS, false).removed());
        assertEquals(List.of(OWNER_POS, TICK_POS), ops.destroyedAt);
        assertEquals(List.of(OWNER_POS), ops.burstsAt);
        assertTrue(ops.states.isEmpty());
    }

    @Test
    void identicalCoordinatesInDifferentWorldsAreBothCleared() {
        FakeOps ownerOps = new FakeOps(TICK_POS);
        FakeOps tickOps = new FakeOps(TICK_POS);
        assertTrue(SpawnerRetireHelper.retireBlockSpawner(ownerOps, tickOps, TICK_POS, TICK_POS, false).removed());
        assertEquals(List.of(TICK_POS), ownerOps.destroyedAt);
        assertEquals(List.of(TICK_POS), tickOps.destroyedAt);
        assertEquals(List.of(TICK_POS), ownerOps.burstsAt);
        assertTrue(tickOps.burstsAt.isEmpty());
    }

    @Test
    void alreadyClearedOwnerFallsBackToTickPosition() {
        FakeOps ops = new FakeOps(TICK_POS);
        assertTrue(retire(ops, OWNER_POS, false).removed());
        assertEquals(List.of(TICK_POS), ops.destroyedAt);
        assertEquals(List.of(TICK_POS), ops.burstsAt);
    }

    @Test
    void alreadyAirWithoutBlockEntityIsComplete() {
        FakeOps ops = new FakeOps();
        assertTrue(retire(ops, null, false).removed());
        assertEquals(List.of("burst"), ops.calls);
    }

    @Test
    void airAtTickPositionWithOrphanedBlockEntityStillGetsCleanedUp() {
        FakeOps ops = new FakeOps();
        ops.entities.put(TICK_POS, "SpawnerBlockEntity");
        ops.destroyResult = false;
        ops.destroyClearsBlock = false;
        assertTrue(retire(ops, null, false).removed());
        assertEquals(List.of("destroy", "removeBlockEntity", "setAir", "sync:AIR->AIR", "burst"), ops.calls);
        assertTrue(ops.entities.isEmpty());
    }

    @Test
    void failedRetirementReportsDiagnosticsAndRetryDoesNotReplayBurst() {
        FakeOps ops = new FakeOps(TICK_POS);
        ops.destroyResult = false;
        ops.destroyClearsBlock = false;
        ops.setAirClearsBlock = false;
        ops.removeBlockClearsBlock = false;

        SpawnerRetireHelper.Result failed = retire(ops, null, false);
        assertFalse(failed.removed());
        assertTrue(failed.burstPlayed());
        assertEquals(List.of("destroy", "removeBlockEntity", "setAir", "sync:SPAWNER->SPAWNER",
                "removeBlock", "sync:SPAWNER->SPAWNER", "warn", "burst"), ops.calls);
        assertEquals(List.of(new Failure(TICK_POS, State.SPAWNER, State.SPAWNER, "SpawnerBlockEntity",
                null, false, false)), ops.failures);

        ops.setAirClearsBlock = true;
        assertEquals(new SpawnerRetireHelper.Result(true, true), retire(ops, null, failed.burstPlayed()));
        assertEquals(List.of(TICK_POS, TICK_POS), ops.destroyedAt);
        assertEquals(List.of(TICK_POS), ops.burstsAt);
        assertEquals(1, ops.failures.size());
    }

    private static SpawnerRetireHelper.Result retire(FakeOps ops, BlockPos ownerPos, boolean burstAlreadyPlayed) {
        return SpawnerRetireHelper.retireBlockSpawner(ops, ops, TICK_POS, ownerPos, burstAlreadyPlayed);
    }

    private enum State { AIR, SPAWNER }

    private record Failure(BlockPos pos, State before, State after, String beforeEntity,
                           String remainingEntity, boolean destroyed, Boolean forced) {
    }

    private static final class FakeOps implements SpawnerRetireHelper.BlockRemovalOps<State, String> {
        private final Map<BlockPos, State> states = new HashMap<>();
        private final Map<BlockPos, String> entities = new HashMap<>();
        private final List<String> calls = new ArrayList<>();
        private final List<BlockPos> destroyedAt = new ArrayList<>();
        private final List<BlockPos> burstsAt = new ArrayList<>();
        private final List<Failure> failures = new ArrayList<>();
        private boolean destroyResult = true;
        private boolean destroyClearsBlock = true;
        private boolean setAirClearsBlock = true;
        private boolean removeBlockClearsBlock = true;

        private FakeOps(BlockPos... spawners) {
            for (BlockPos pos : spawners) {
                states.put(pos, State.SPAWNER);
                entities.put(pos, "SpawnerBlockEntity");
            }
        }

        @Override
        public State state(BlockPos pos) {
            return states.getOrDefault(pos, State.AIR);
        }

        @Override
        public boolean isAir(State state) {
            return state == State.AIR;
        }

        @Override
        public boolean sameBlock(State before, State after) {
            return before == after;
        }

        @Override
        public String blockEntity(BlockPos pos) {
            return entities.get(pos);
        }

        @Override
        public boolean destroy(BlockPos pos) {
            calls.add("destroy");
            destroyedAt.add(pos);
            if (destroyClearsBlock) {
                states.remove(pos);
                entities.remove(pos);
            }
            return destroyResult;
        }

        @Override
        public void removeBlockEntity(BlockPos pos) {
            calls.add("removeBlockEntity");
            entities.remove(pos);
        }

        @Override
        public boolean setAir(BlockPos pos) {
            calls.add("setAir");
            return setAirClearsBlock && states.remove(pos) != null;
        }

        @Override
        public void sendBlockUpdated(BlockPos pos, State before, State after) {
            calls.add("sync:" + before + "->" + after);
        }

        @Override
        public void removeBlock(BlockPos pos) {
            calls.add("removeBlock");
            if (removeBlockClearsBlock) {
                states.remove(pos);
            }
        }

        @Override
        public boolean playBurst(BlockPos pos) {
            calls.add("burst");
            burstsAt.add(pos);
            return true;
        }

        @Override
        public void removalFailed(BlockPos pos, State before, State after, String beforeEntity,
                                  String remainingEntity, boolean destroyed, Boolean forced) {
            calls.add("warn");
            failures.add(new Failure(pos, before, after, beforeEntity, remainingEntity, destroyed, forced));
        }
    }
}
