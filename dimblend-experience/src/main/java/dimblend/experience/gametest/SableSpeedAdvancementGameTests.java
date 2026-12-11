package dimblend.experience.gametest;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.mojang.authlib.GameProfile;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.ticket.SubLevelLoadingTicketType;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dimblend.experience.advancement.DblAdvancements;
import dimblend.experience.compat.sable.SableSpeedAdvancement;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.advancements.AdvancementType;
import net.minecraft.advancements.DisplayInfo;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Unit;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector3d;

/**
 * 「回到未来」的运行时核验：进度真实加载后的形态（父节点 / challenge / hidden / 判据键），
 * 以及 {@link SableSpeedAdvancement#checkPlayer(ServerPlayer)} 这条完整判定链路在真物理世界里的行为
 * ——车上的活人过阈值才解锁，地面玩家、死人、阈值下方都不行。
 *
 * <p>速度断言全部在同一个回调里「先钉速度、再读回、立刻判定」：{@code addLinearAndAngularVelocity}
 * 与 {@code getLinearVelocity} 都是对物理场景的同步原生调用，中间没有 tick 边界，因此不受重力
 * 与自由落体影响（若隔 tick 再判，-9.8 m/s² 的下坠分量会把 39.0 m/s 抬过阈值）。</p>
 *
 * <p>车上替身必须真的落在载具 plot 里：{@link SableSpeedAdvancement#checkPlayer(ServerPlayer)} 的归属
 * 解析走 {@code Sable.HELPER.getTrackingOrVehicleSubLevel} / {@code getContaining}，而后者按
 * {@code entity.level()} 的区块找 plot。因此替身由本类的 {@link #createPlayerIn} 直接造在
 * {@code dimblend:rotating} 里（{@link GameTestPlayers} 固定用 {@code helper.getLevel()}，替身会落在
 * overworld，永远解析不到载具）。</p>
 *
 * <p>不加 {@code @GameTestHolder}：引用 Sable，只由 {@code DimBlend} 在 Sable
 * 在场时显式注册（模板走 {@code -PwithChassis} 的 {@code dimblend_chassis} 命名空间）。</p>
 */
@PrefixGameTestTemplate(false)
public final class SableSpeedAdvancementGameTests {
    private static final String TEMPLATE = "empty";
    private static final String NAMESPACE = "dimblend_chassis";
    /** 组装位：与 Sable 葡萄区域用例 (512, 240, 128) 完全不重叠的地表车道空域（y=240 一定在世界高度内）。 */
    private static final BlockPos SITE = new BlockPos(640, 240, 128);
    /** 地面替身的站位：同维度、离载具 plot 很远的普通区块（不属于任何子层级）。 */
    private static final BlockPos GROUND_PROBE = new BlockPos(640, 242, 160);
    /** 阈值下方 / 上方的测试速度（m/s）。 */
    private static final double BELOW_THRESHOLD = 39.0D;
    private static final double ABOVE_THRESHOLD = 40.0D;
    /** 读回容差：速度是浮点原生写入，±0.05 m/s 已远超任何量化误差。 */
    private static final double VELOCITY_TOLERANCE = 0.05D;

    @GameTest(template = TEMPLATE, templateNamespace = NAMESPACE, batch = "sable_speed_advancement",
            timeoutTicks = 120)
    public static void dblChallengeUnlocksOnlyAboveThreshold(GameTestHelper helper) {
        ServerLevel level = rotating(helper);
        AdvancementHolder holder = level.getServer().getAdvancements().get(DblAdvancements.BACK_TO_THE_FUTURE);
        helper.assertTrue(holder != null,
                "dimblend_experience:dbl/back_to_the_future must be loaded");
        ResourceLocation parent = holder.value().parent().orElse(null);
        helper.assertTrue(DblAdvancements.ROOT_ID.equals(parent),
                "the challenge must hang from the DBL root, got parent " + parent);
        DisplayInfo display = holder.value().display().orElse(null);
        helper.assertTrue(display != null, "the challenge must carry a display section");
        helper.assertTrue(display.getType() == AdvancementType.CHALLENGE,
                "the frame must be challenge (史诗类成就), got " + display.getType());
        helper.assertTrue(!display.isHidden(), "the challenge must be visible before unlocking");
        helper.assertTrue(holder.value().criteria().containsKey(SableSpeedAdvancement.CRITERION_KEY),
                "the loaded advancement must declare the " + SableSpeedAdvancement.CRITERION_KEY + " criterion");

        ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        helper.assertTrue(container != null, "the rotating fixture must own a sub-level container");
        ServerSubLevel[] carRef = new ServerSubLevel[1];
        List<ServerPlayer> probes = new ArrayList<>();
        try {
            ServerSubLevel car = assembleProbe(level, helper);
            carRef[0] = car;
            container.addForceLoadTicket(car, SubLevelLoadingTicketType.COMMAND_FORCED, Unit.INSTANCE);

            RigidBodyHandle handle = RigidBodyHandle.of(car);
            helper.assertTrue(handle != null && handle.isValid(), "the assembled plot must have a valid rigid body");

            // plot 空间里石头正上方那格：替身站进 plot 区块，Sable 才会把它判给这辆车。
            BlockPos anchor = BlockPos.containing(car.logicalPose().transformPositionInverse(SITE.getCenter()));
            Vec3 onBoard = Vec3.atCenterOf(anchor.above());
            ServerPlayer onCar = createPlayerIn(level, GameType.SURVIVAL, onBoard);
            probes.add(onCar);
            helper.assertTrue(Sable.HELPER.getContaining(onCar) == car,
                    "the rider must sit inside the carriage plot at " + anchor + ", got "
                            + Sable.HELPER.getContaining(onCar));
            helper.assertTrue(Sable.HELPER.getTrackingOrVehicleSubLevel(onCar) == null,
                    "a connectionless rider has no tracking/vehicle sub-level; checkPlayer must fall back to the plot");

            pinVelocity(handle, BELOW_THRESHOLD);
            helper.assertTrue(!SableSpeedAdvancement.subLevelExceedsThreshold(car),
                    "39.0 m/s must stay below the 39.4 m/s threshold");
            helper.assertTrue(!SableSpeedAdvancement.checkPlayer(onCar),
                    "a rider at 39.0 m/s must not unlock the challenge");
            helper.assertTrue(!SableSpeedAdvancement.grantIfEligible(onCar, car), "no award below the threshold");
            helper.assertTrue(!onCar.getAdvancements().getOrStartProgress(holder).isDone(),
                    "the challenge must still be locked below the threshold");

            pinVelocity(handle, ABOVE_THRESHOLD);
            helper.assertTrue(SableSpeedAdvancement.subLevelExceedsThreshold(car),
                    "40.0 m/s must exceed the 39.4 m/s threshold");

            // 地面玩家：同维度但不在任何 plot 里，车再快也不能解锁。
            ServerPlayer groundPlayer = createPlayerIn(level, GameType.SURVIVAL, Vec3.atCenterOf(GROUND_PROBE));
            probes.add(groundPlayer);
            helper.assertTrue(Sable.HELPER.getContaining(groundPlayer) == null,
                    "the ground probe must stay outside every sub-level plot");
            helper.assertTrue(Sable.HELPER.getTrackingOrVehicleSubLevel(groundPlayer) == null,
                    "the ground probe must not track or ride any sub-level");
            helper.assertTrue(!SableSpeedAdvancement.checkPlayer(groundPlayer),
                    "a player standing on the ground must not unlock while the carriage runs at 40.0 m/s");
            helper.assertTrue(!groundPlayer.getAdvancements().getOrStartProgress(holder).isDone(),
                    "the ground player's challenge must stay locked");

            // 尸体乘客：die() 后座位还在 plot 里，只有存活判定能挡住它。
            ServerPlayer deadOnCar = createPlayerIn(level, GameType.SURVIVAL, onBoard);
            probes.add(deadOnCar);
            deadOnCar.setHealth(0.0F);
            helper.assertTrue(!deadOnCar.isAlive(), "the dead rider probe must actually be dead");
            helper.assertTrue(Sable.HELPER.getContaining(deadOnCar) == car,
                    "the dead rider must still sit in the carriage plot, otherwise the case proves nothing");
            helper.assertTrue(!SableSpeedAdvancement.checkPlayer(deadOnCar),
                    "a dead rider must not unlock the challenge via checkPlayer");
            helper.assertTrue(!SableSpeedAdvancement.grantIfEligible(deadOnCar, car),
                    "a dead rider must not unlock the challenge via grantIfEligible");
            helper.assertTrue(!deadOnCar.getAdvancements().getOrStartProgress(holder).isDone(),
                    "the dead rider's challenge must stay locked");

            helper.assertTrue(SableSpeedAdvancement.checkPlayer(onCar),
                    "a live rider on a 40.0 m/s carriage must unlock the challenge");
            helper.assertTrue(onCar.getAdvancements().getOrStartProgress(holder).isDone(),
                    "checkPlayer must complete " + SableSpeedAdvancement.CRITERION_KEY + " on the challenge");
            helper.assertTrue(!SableSpeedAdvancement.checkPlayer(onCar),
                    "an already unlocked challenge must be a no-op on the fast path");
            helper.assertTrue(!SableSpeedAdvancement.grantIfEligible(onCar, car),
                    "grantIfEligible must stay a no-op once the challenge is done");
        } catch (RuntimeException | Error e) {
            cleanup(container, carRef, probes);
            throw e;
        }
        cleanup(container, carRef, probes);
        helper.runAfterDelay(5, helper::succeed);
    }

    /**
     * 在指定维度里造一个没有连接的 {@link ServerPlayer} 替身。
     *
     * <p>与 {@link GameTestPlayers#create} 同款：覆写按游戏模式判断的 {@code isCreative}/{@code isSpectator}
     * 并设置 abilities，但不入玩家表、不被 tick。区别只在维度——归属解析读 {@code entity.level()}，
     * 车上替身必须和载具同在 {@code dimblend:rotating}。</p>
     */
    private static ServerPlayer createPlayerIn(ServerLevel level, GameType mode, Vec3 position) {
        ServerPlayer player = new ServerPlayer(level.getServer(), level,
                new GameProfile(UUID.randomUUID(), "dbx-" + mode.getName()), ClientInformation.createDefault()) {
            @Override
            public boolean isCreative() {
                return mode.isCreative();
            }

            @Override
            public boolean isSpectator() {
                return mode == GameType.SPECTATOR;
            }
        };
        mode.updatePlayerAbilities(player.getAbilities());
        // 不用 moveTo：ServerPlayer 版会调 connection.resetPosition()，替身没有连接
        player.setPos(position.x, position.y, position.z);
        return player;
    }

    /** 单方块载具：清空组装位三格立方、放一块石头、原样组装成子层级。 */
    private static ServerSubLevel assembleProbe(ServerLevel level, GameTestHelper helper) {
        for (int cx = (SITE.getX() - 8) >> 4; cx <= (SITE.getX() + 8) >> 4; cx++) {
            for (int cz = (SITE.getZ() - 8) >> 4; cz <= (SITE.getZ() + 8) >> 4; cz++) {
                level.getChunk(cx, cz);
            }
        }
        for (BlockPos pos : BlockPos.betweenClosed(SITE.offset(-1, -1, -1), SITE.offset(1, 1, 1))) {
            level.setBlockAndUpdate(pos.immutable(), Blocks.AIR.defaultBlockState());
        }
        level.setBlockAndUpdate(SITE, Blocks.STONE.defaultBlockState());
        ServerSubLevel car = SubLevelAssemblyHelper.assembleBlocks(level, SITE, List.of(SITE),
                new BoundingBox3i(SITE, SITE));
        helper.assertTrue(car != null, "the single stone block must assemble into a sub-level");
        return car;
    }

    /**
     * 把刚体线速度钉到指定模长（清零下坠分量）：先读当前速度，再补差值，再读回核验。
     * 读回断言让「速度没写进去却断言通过/失败」的假绿/假红无法发生。
     */
    private static void pinVelocity(RigidBodyHandle handle, double metersPerSecond) {
        Vector3d current = handle.getLinearVelocity(new Vector3d());
        handle.addLinearAndAngularVelocity(
                new Vector3d(metersPerSecond - current.x, -current.y, -current.z), new Vector3d());
        double pinned = handle.getLinearVelocity(new Vector3d()).length();
        if (Math.abs(pinned - metersPerSecond) > VELOCITY_TOLERANCE) {
            throw new IllegalStateException("the test rig must pin the body at " + metersPerSecond
                    + " m/s but read back " + pinned);
        }
    }

    /**
     * 收尾：卸下力加载票据并移除子层级，同时让替身注册到判据触发器上的监听不再堆积
     * （替身不进玩家表，{@code PlayerAdvancements} 只能自己停）。
     */
    private static void cleanup(ServerSubLevelContainer container, ServerSubLevel[] carRef, List<ServerPlayer> probes) {
        for (ServerPlayer probe : probes) {
            probe.getAdvancements().stopListening();
        }
        probes.clear();
        ServerSubLevel car = carRef[0];
        if (container != null && car != null) {
            container.removeForceLoadTicket(car, SubLevelLoadingTicketType.COMMAND_FORCED, Unit.INSTANCE);
            car.markRemoved();
        }
    }

    private static ServerLevel rotating(GameTestHelper helper) {
        ServerLevel level = helper.getLevel().getServer().getLevel(ResourceKey.create(Registries.DIMENSION,
                ResourceLocation.parse("dimblend:rotating")));
        helper.assertTrue(level != null, "the chassis fixture must supply dimblend:rotating");
        return level;
    }

    private SableSpeedAdvancementGameTests() {
    }
}
