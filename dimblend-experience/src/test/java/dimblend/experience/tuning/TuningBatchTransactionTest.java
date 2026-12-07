package dimblend.experience.tuning;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Pins the ordering contract of the batch transaction: every forward step registers one restore,
 * and a failure unwinds them in reverse, continuing past a broken restore so the log can list
 * every material that still needs manual repair.
 */
class TuningBatchTransactionTest {
    @Test
    void rollbackRunsRegistrationsInReverseOrder() {
        List<String> log = new ArrayList<>();
        TuningBatchHandler.RollbackPlan plan = new TuningBatchHandler.RollbackPlan();
        plan.register(() -> log.add("stage-originals"));
        plan.register(() -> log.add("persist-originals"));
        plan.register(() -> log.add("sable-runtime"));
        plan.register(() -> log.add("game-rule"));
        plan.register(() -> log.add("spyglass"));

        assertFalse(plan.run((step, failure) -> log.add("unexpected failure")));
        assertEquals(List.of("spyglass", "game-rule", "sable-runtime", "persist-originals", "stage-originals"),
                log);
    }

    @Test
    void oneBrokenRestoreDoesNotSkipTheRemainingMaterial() {
        List<String> log = new ArrayList<>();
        TuningBatchHandler.RollbackPlan plan = new TuningBatchHandler.RollbackPlan();
        plan.register(() -> log.add("memory"));
        plan.register(() -> {
            throw new IllegalStateException("disk still locked");
        });
        plan.register(() -> log.add("spyglass"));

        assertTrue(plan.run((step, failure) -> log.add("failed:" + failure.getMessage())));
        // Reverse order continues through the broken disk write and still restores the sources.
        assertEquals(List.of("spyglass", "failed:disk still locked", "memory"), log);
    }

    @Test
    void commitOrderPutsExperienceFirstAndOptionalOwnersInALockedSequence() {
        var owners = EnumSet.of(TuningOption.Owner.DRAGON_CHASE, TuningOption.Owner.CARWASH,
                TuningOption.Owner.SIMURAIL, TuningOption.Owner.SABLE, TuningOption.Owner.EXPERIENCE);
        assertEquals(List.of(TuningOption.Owner.EXPERIENCE, TuningOption.Owner.SABLE,
                        TuningOption.Owner.SIMURAIL, TuningOption.Owner.CARWASH,
                        TuningOption.Owner.DRAGON_CHASE),
                TuningBatchHandler.commitOrder(owners));
        // Owners that are not dirty are skipped instead of saved twice.
        assertEquals(List.of(TuningOption.Owner.EXPERIENCE),
                TuningBatchHandler.commitOrder(EnumSet.of(TuningOption.Owner.EXPERIENCE)));
        assertTrue(TuningBatchHandler.commitOrder(EnumSet.noneOf(TuningOption.Owner.class)).isEmpty());
    }
}
