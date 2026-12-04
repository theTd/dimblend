package dimblend.dragonchase.gametest;

import dimblend.api.TrainBrakeService;
import dimblend.dragonchase.DimBlendDragonChase;
import dimblend.dragonchase.chase.ChaseDirector;
import dimblend.dragonchase.chase.DragonChaseSavedData;
import dimblend.dragonchase.chase.HeldBreathCurtains;
import java.util.UUID;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * §3.4（批次 1204）held 龙息幕墙的世界级检查：真实 {@link ServerLevel}、真实调度点（
 * {@code ChaseDirector.onLevelTick}，相位 IDLE、追猎早退也一样 tick）、按维度隔离、
 * 追猎失败不清表、以及"纯视觉"——墙不推人、不伤人。
 *
 * <p>声音/粒子在客户端的观感只能实机；这里钉住的是数据与状态机，以及帧内可判定的副作用。
 * {@code TrainBrakeService} 在 dragonchase 的 GameTest 运行里没有 experience 实现（NONE 恒 false），
 * 所以本套件临时注册一个代用服务来驱动锁存代号，结束时原样还原。
 */
@PrefixGameTestTemplate(false)
public final class ChaseBreathCurtainGameTests {
    /** The corridor dimension the fixture preset loads; used only for the isolation test. */
    private static final ResourceKey<Level> ROTATING =
            ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse("dimblend:rotating"));
    /** A fixed plane far away from every other GameTest site. */
    private static final double PLANE_X = 3000.5D;
    /** The Sable sub-level-style carriage id the tests pretend triggered the wall. */
    private static final UUID CARRIAGE = UUID.fromString("00000000-0000-0000-0000-00000000c0c0");

    public static void register(RegisterGameTestsEvent event) {
        event.register(ChaseBreathCurtainGameTests.class);
    }

    private static ServerLevel rotating(GameTestHelper helper) {
        ServerLevel level = helper.getLevel().getServer().getLevel(ROTATING);
        helper.assertTrue(level != null, "the rotating dimension must be loaded by the fixture preset");
        return level;
    }

    /**
     * Registers the wall, then waits three real server ticks with the chase in its default IDLE
     * state and no nest: that is exactly the director path that returns before any chase work,
     * so a full particle batch after the wait proves the held tick sits outside the early returns.
     * Then walks the whole lifetime: new generation drops the old wall, the same plane re-registers
     * as a fresh wall, and a redstone release (token 0) removes it.
     */
    @GameTest(template = "empty", templateNamespace = DimBlendDragonChase.MODID,
            batch = "dc_curtain_lifecycle", timeoutTicks = 100)
    public static void heldCurtainFollowsTheLatchGeneration(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        TrainBrakeService previous = TrainBrakeService.get();
        TokenBrakeService stub = new TokenBrakeService(CARRIAGE);
        stub.token = 7L;
        TrainBrakeService.register(stub);
        try {
            helper.assertTrue(HeldBreathCurtains.register(level, PLANE_X, CARRIAGE, 7L),
                    "a latch generation registers a held curtain");
            helper.assertTrue(HeldBreathCurtains.count(level) == 1, "exactly one wall is held");
            helper.runAfterDelay(3, () -> {
                try {
                    helper.assertTrue(HeldBreathCurtains.lastEmittedSamples(level)
                                    == HeldBreathCurtains.PARTICLES_PER_TICK,
                            "the director must emit the held wall with no chase running, got "
                                    + HeldBreathCurtains.lastEmittedSamples(level));
                    helper.assertTrue(HeldBreathCurtains.count(level) == 1,
                            "the same generation keeps the wall");

                    stub.token = 8L;
                    HeldBreathCurtains.tick(level);
                    helper.assertTrue(HeldBreathCurtains.count(level) == 0,
                            "a re-latch under a new generation drops the old wall at once");

                    helper.assertTrue(HeldBreathCurtains.register(level, PLANE_X, CARRIAGE, 8L),
                            "the same plane under the new generation is a fresh wall");
                    HeldBreathCurtains.tick(level);
                    helper.assertTrue(HeldBreathCurtains.count(level) == 1,
                            "the fresh wall survives its own generation");
                    helper.assertTrue(HeldBreathCurtains.lastEmittedSamples(level)
                                    == HeldBreathCurtains.PARTICLES_PER_TICK,
                            "one held wall asks for twice the live zone's per-tick samples");

                    stub.latched = false;
                    HeldBreathCurtains.tick(level);
                    helper.assertTrue(HeldBreathCurtains.count(level) == 0,
                            "a redstone release (token 0) drops the wall");
                    helper.assertFalse(HeldBreathCurtains.register(level, PLANE_X, CARRIAGE, 0L),
                            "token 0 never registers a wall");
                    helper.assertTrue(HeldBreathCurtains.lastEmittedSamples(level) == 0,
                            "a dropped wall asks for no more samples");
                    helper.succeed();
                } finally {
                    TrainBrakeService.register(previous == TrainBrakeService.NONE ? null : previous);
                    HeldBreathCurtains.clearAll();
                }
            });
        } catch (RuntimeException | Error error) {
            TrainBrakeService.register(previous == TrainBrakeService.NONE ? null : previous);
            HeldBreathCurtains.clearAll();
            throw error;
        }
    }

    /**
     * The table is keyed by {@link ServerLevel} identity: a wall in the corridor must not appear in
     * the overworld, ticking one level must not advance the other, and clearing one keeps the other.
     */
    @GameTest(template = "empty", templateNamespace = DimBlendDragonChase.MODID,
            batch = "dc_curtain_isolation", timeoutTicks = 100)
    public static void heldCurtainsAreIsolatedPerLevel(GameTestHelper helper) {
        ServerLevel overworld = helper.getLevel();
        ServerLevel rotating = rotating(helper);
        TrainBrakeService previous = TrainBrakeService.get();
        TokenBrakeService stub = new TokenBrakeService(CARRIAGE);
        stub.token = 3L;
        TrainBrakeService.register(stub);
        try {
            helper.assertTrue(HeldBreathCurtains.register(rotating, PLANE_X, CARRIAGE, 3L),
                    "the corridor accepts a held wall");
            helper.assertTrue(HeldBreathCurtains.count(rotating) == 1, "the corridor holds one wall");
            helper.assertTrue(HeldBreathCurtains.count(overworld) == 0, "the overworld holds none");

            HeldBreathCurtains.tick(overworld);
            helper.assertTrue(HeldBreathCurtains.lastEmittedSamples(overworld) == 0,
                    "a level without a table emits nothing");
            helper.assertTrue(HeldBreathCurtains.count(rotating) == 1,
                    "ticking another level must not touch the corridor's wall");

            HeldBreathCurtains.tick(rotating);
            helper.assertTrue(HeldBreathCurtains.lastEmittedSamples(rotating)
                            == HeldBreathCurtains.PARTICLES_PER_TICK,
                    "the corridor's wall emits a full batch");

            HeldBreathCurtains.clear(rotating);
            helper.assertTrue(HeldBreathCurtains.count(rotating) == 0,
                    "unloading the level drops its wall");
        } finally {
            TrainBrakeService.register(previous == TrainBrakeService.NONE ? null : previous);
            HeldBreathCurtains.clearAll();
        }
        helper.succeed();
    }

    /**
     * A failed chase clears the combat zones but must not touch the held walls: they belong to the
     * ender latch, which survives the chase. The same pass proves the wall is visual only — an
     * armour stand sitting on the plane is neither pushed nor hurt.
     */
    @GameTest(template = "empty", templateNamespace = DimBlendDragonChase.MODID,
            batch = "dc_curtain_failchase", timeoutTicks = 100)
    public static void chaseEndKeepsTheWallAndNothingCollides(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        DragonChaseSavedData data = DragonChaseSavedData.get(level);
        data.phase = DragonChaseSavedData.Phase.ACTIVE;
        data.breathZones.add(new DragonChaseSavedData.BreathZone(PLANE_X - 40.0D, PLANE_X));
        TrainBrakeService previous = TrainBrakeService.get();
        TokenBrakeService stub = new TokenBrakeService(CARRIAGE);
        stub.token = 11L;
        TrainBrakeService.register(stub);
        try {
            helper.assertTrue(HeldBreathCurtains.register(level, PLANE_X, CARRIAGE, 11L),
                    "the triggered wall is held before the chase ends");
            ChaseDirector.failChase(level, data);
            helper.assertTrue(data.phase == DragonChaseSavedData.Phase.IDLE,
                    "the failure ends the chase, got " + data.phase);
            helper.assertTrue(data.breathZones.isEmpty(),
                    "the failure clears the combat zones");
            helper.assertTrue(HeldBreathCurtains.count(level) == 1,
                    "held walls belong to the ender latch, not to the chase");

            ArmorStand probe = EntityType.ARMOR_STAND.create(level);
            helper.assertTrue(probe != null, "the interaction probe assembles");
            if (probe != null) {
                probe.setNoGravity(true);
                probe.setPos(PLANE_X, 70.0D, 0.5D);
                helper.assertTrue(level.addFreshEntity(probe), "the probe joins the level");
                float health = probe.getHealth();
                for (int tick = 0; tick < 5; tick++) {
                    HeldBreathCurtains.tick(level);
                }
                helper.assertTrue(!probe.isRemoved(), "the wall must not remove entities");
                helper.assertTrue(Math.abs(probe.getX() - PLANE_X) < 1.0E-6D
                                && Math.abs(probe.getZ() - 0.5D) < 1.0E-6D,
                        "the wall has no collision box; the probe must not be pushed, at "
                                + probe.position());
                helper.assertTrue(probe.getHealth() == health, "the wall deals no damage");
                probe.discard();
            }
        } finally {
            TrainBrakeService.register(previous == TrainBrakeService.NONE ? null : previous);
            HeldBreathCurtains.clearAll();
        }
        helper.succeed();
    }

    /**
     * Stands in for the experience module's ender latch so the suite can drive tokens without the
     * full physics stack; {@link #register} restores the real service afterwards.
     */
    private static final class TokenBrakeService implements TrainBrakeService {
        private final UUID carriage;
        long token;
        boolean latched = true;

        TokenBrakeService(UUID carriage) {
            this.carriage = carriage;
        }

        @Override
        public boolean latch(ServerLevel level, UUID id) {
            return this.latched && this.carriage.equals(id);
        }

        @Override
        public boolean isLatched(ServerLevel level, UUID id) {
            return this.latched && this.carriage.equals(id);
        }

        @Override
        public long enderBrakeToken(ServerLevel level, UUID id) {
            return this.latched && this.carriage.equals(id) ? this.token : 0L;
        }
    }

    private ChaseBreathCurtainGameTests() {
    }
}
