package dimblend.dragonchase;

import dimblend.dragonchase.entity.CrystalBeams;
import dimblend.dragonchase.entity.CrystalMountsPayload;
import dimblend.dragonchase.entity.WorldCrystalPillars;
import dimblend.dragonchase.music.ChaseMusicStatePayload;
import java.util.function.Consumer;

/** Common payload dispatch. Only the physical client installs receivers. */
public final class DragonChaseClientReceivers {
    static final DragonChaseClientReceivers NO_OP = new DragonChaseClientReceivers(
            payload -> {}, payload -> {}, payload -> {}, payload -> {});
    private static volatile DragonChaseClientReceivers current = NO_OP;

    private final Consumer<CrystalBeams> beams;
    private final Consumer<CrystalMountsPayload> mounts;
    private final Consumer<ChaseMusicStatePayload> music;
    private final Consumer<WorldCrystalPillars> pillars;

    public DragonChaseClientReceivers(Consumer<CrystalBeams> beams, Consumer<CrystalMountsPayload> mounts,
            Consumer<ChaseMusicStatePayload> music, Consumer<WorldCrystalPillars> pillars) {
        this.beams = beams;
        this.mounts = mounts;
        this.music = music;
        this.pillars = pillars;
    }

    public static void install(DragonChaseClientReceivers receivers) {
        current = receivers;
    }

    public static void receive(CrystalBeams payload) {
        current.beams.accept(payload);
    }

    public static void receive(CrystalMountsPayload payload) {
        current.mounts.accept(payload);
    }

    public static void receive(ChaseMusicStatePayload payload) {
        current.music.accept(payload);
    }

    public static void receive(WorldCrystalPillars payload) {
        current.pillars.accept(payload);
    }
}
