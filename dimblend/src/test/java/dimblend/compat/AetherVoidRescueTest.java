package dimblend.compat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.loading.LoadingModList;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class AetherVoidRescueTest {
    @BeforeAll
    static void prepareVanillaBlocks() throws ReflectiveOperationException {
        if (LoadingModList.get() == null) {
            LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        }
        SharedConstants.tryDetectVersion();
        Field bootstrapped = Bootstrap.class.getDeclaredField("isBootstrapped");
        bootstrapped.setAccessible(true);
        bootstrapped.setBoolean(null, true);
    }

    @Test
    void onlyUnforcedBedsInBedEnabledDimensionsQualify() {
        assertTrue(AetherVoidRescue.isBedRespawnBlock(false, Blocks.RED_BED, true));
        assertFalse(AetherVoidRescue.isBedRespawnBlock(true, Blocks.RED_BED, true));
        assertFalse(AetherVoidRescue.isBedRespawnBlock(false, Blocks.RESPAWN_ANCHOR, true));
        assertFalse(AetherVoidRescue.isBedRespawnBlock(false, Blocks.AIR, true));
        assertFalse(AetherVoidRescue.isBedRespawnBlock(false, Blocks.RED_BED, false));
    }

    @Test
    void rescueZoneRequiresTheAetherLaneAndStrictlyNegativeHeight() {
        assertTrue(AetherBand.isAether("aether"));
        assertFalse(AetherBand.isAether(""));
        assertFalse(AetherBand.isAether("twilightforest"));
        assertTrue(AetherBand.belowRescueHeight(-0.01));
        assertFalse(AetherBand.belowRescueHeight(0));
        assertFalse(AetherBand.belowRescueHeight(5));
    }

    @Test
    void onlyAirborneSurvivalPlayersOffCooldownCanAttemptRescue() {
        assertTrue(AetherVoidRescue.canAttempt(true, false, false, false, null, 100));
        assertFalse(AetherVoidRescue.canAttempt(false, false, false, false, null, 100));
        assertFalse(AetherVoidRescue.canAttempt(true, true, false, false, null, 100));
        assertFalse(AetherVoidRescue.canAttempt(true, false, true, false, null, 100));
        assertFalse(AetherVoidRescue.canAttempt(true, false, false, true, null, 100));
        assertFalse(AetherVoidRescue.canAttempt(true, false, false, false, 81, 100));
        assertTrue(AetherVoidRescue.canAttempt(true, false, false, false, 80, 100));
    }

    @Test
    void passengersDismountBeforeTeleport() {
        List<String> calls = new ArrayList<>();
        assertFalse(AetherVoidRescue.rescue(true, () -> calls.add("dismount"), () -> {
            calls.add("teleport");
            return false;
        }));
        assertEquals(List.of("dismount", "teleport"), calls);
        calls.clear();
        assertTrue(AetherVoidRescue.rescue(false, () -> calls.add("dismount"), () -> {
            calls.add("teleport");
            return true;
        }));
        assertEquals(List.of("teleport"), calls);
    }

    @Test
    void missingBedsAndInZoneBedsOrLandingsAreRejected() {
        Vec3 safe = new Vec3(0, 0, 0);
        Vec3 inZone = new Vec3(0, -1, 0);
        Predicate<Vec3> inRescueZone = pos -> AetherBand.belowRescueHeight(pos.y);
        assertTrue(AetherVoidRescue.usableBedLanding(false, safe, safe, inRescueZone));
        assertFalse(AetherVoidRescue.usableBedLanding(true, safe, safe, inRescueZone));
        assertFalse(AetherVoidRescue.usableBedLanding(false, inZone, safe, inRescueZone));
        assertFalse(AetherVoidRescue.usableBedLanding(false, safe, inZone, inRescueZone));
    }

    @Test
    void immunityIsPerPlayerAndCancelsOnlyOneFall() {
        var immunity = new AetherVoidRescue.FallImmunity();
        UUID rescued = UUID.randomUUID();
        immunity.arm(rescued, 100);
        assertFalse(immunity.consume(UUID.randomUUID(), 101));
        assertTrue(immunity.consume(rescued, 299));
        assertFalse(immunity.consume(rescued, 299));
    }

    @Test
    void timeoutAndLifecycleResetRemoveUnusedImmunity() {
        var immunity = new AetherVoidRescue.FallImmunity();
        UUID player = UUID.randomUUID();
        immunity.arm(player, 100);
        assertFalse(immunity.consume(player, 300));
        immunity.arm(player, 300);
        immunity.expire(500);
        assertFalse(immunity.consume(player, 500));
        immunity.arm(player, 500);
        immunity.clear(player);
        assertFalse(immunity.consume(player, 501));
        immunity.arm(player, 501);
        immunity.clearAll();
        assertFalse(immunity.consume(player, 502));
    }
}
