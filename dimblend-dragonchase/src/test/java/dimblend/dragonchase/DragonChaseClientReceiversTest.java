package dimblend.dragonchase;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;

import dimblend.dragonchase.entity.CrystalBeams;
import dimblend.dragonchase.entity.CrystalMountsPayload;
import dimblend.dragonchase.entity.WorldCrystalPillars;
import dimblend.dragonchase.music.ChaseMusicPhase;
import dimblend.dragonchase.music.ChaseMusicStatePayload;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

class DragonChaseClientReceiversTest {
    @Test
    void receivesOnServerWithNoClientInstallationAndForwardsWhenInstalled() {
        var beams = new CrystalBeams(1, new int[] {2});
        var mounts = new CrystalMountsPayload(List.of());
        var music = new ChaseMusicStatePayload(ChaseMusicPhase.PHASE_A, 1, false);
        var pillars = new WorldCrystalPillars(
                ResourceLocation.fromNamespaceAndPath("dimblend", "rotating"), new int[] {3});
        assertDoesNotThrow(() -> {
            DragonChaseClientReceivers.receive(beams);
            DragonChaseClientReceivers.receive(mounts);
            DragonChaseClientReceivers.receive(music);
            DragonChaseClientReceivers.receive(pillars);
        });

        List<CustomPacketPayload> received = new ArrayList<>();
        DragonChaseClientReceivers.install(new DragonChaseClientReceivers(
                received::add, received::add, received::add, received::add));
        try {
            DragonChaseClientReceivers.receive(beams);
            DragonChaseClientReceivers.receive(mounts);
            DragonChaseClientReceivers.receive(music);
            DragonChaseClientReceivers.receive(pillars);
            assertEquals(List.of(beams, mounts, music, pillars), received);
        } finally {
            DragonChaseClientReceivers.install(DragonChaseClientReceivers.NO_OP);
        }
    }
}
