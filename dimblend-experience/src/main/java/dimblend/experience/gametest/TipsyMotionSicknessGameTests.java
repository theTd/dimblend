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
import dimblend.experience.compat.sable.TipsyMotionSickness;
import dimblend.experience.compat.tavern.SlightlyTipsyRules;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.util.Unit;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector3d;

/**
 * 微醺统一口径的两条实装核验：<b>喝什么</b>（区域特调 / 雪克杯收料 / 药水例外）与
 * <b>在什么载具上会晕</b>（Sable 严格 &gt; 4.0 m/s）。
 *
 * <p>喝的那条走真实链路：{@code startUsingItem} + 逐个 {@code doTick} 到
 * {@code finishUsingItem}，于是酒馆自己的 {@code addDrinkEffect} 会先按泡制等级加一份微醺，
 * 再由 {@code LivingEntityUseItemEvent.Finish} 上的 {@code SlightlyTipsyEvents} 压平成固定的
 * 600 tick / lvl 0。用例刻意先塞一瓶「45 秒 / lvl 2」的旧微醺，验证的是归一化而不是“恰好没冲突”。</p>
 *
 * <p>晕船那条不依赖“玩家被服务器 tick 到”，直接调
 * {@link TipsyMotionSickness#applyIfEligible} 喂真实 {@link ServerPlayer} 与真组装出来的物理体：
 * 3.9 m/s 不动、4.1 m/s 清微醺并给 600 tick 反胃、第二次调用空转（“一次”语义）。
 * 恰好 4.0 m/s 的边界不在物理体上钉——Rapier 的线速度读回不保证精确等于 4.0，
 * 那一条由 {@code SlightlyTipsyRulesTest} 在纯函数上钉死（{@code 4.0} 不算、{@code 4.0001} 才算）。</p>
 *
 * <p>不加 {@code @GameTestHolder}：引用 Sable 与酒馆，只由 {@code DimBlend} 在两者同时在场时显式注册
 * （模板分别走 {@code dimblend_compat_batch} 与 {@code -PwithChassis} 的 {@code dimblend_chassis} 命名空间）。</p>
 */
@PrefixGameTestTemplate(false)
public final class TipsyMotionSicknessGameTests {
    private static final String TEMPLATE = "empty";
    private static final String COMPAT_NAMESPACE = "dimblend_compat_batch";
    private static final String CHASSIS_NAMESPACE = "dimblend_chassis";
    /** 组装位：与「回到未来」(640,240,128)、葡萄区域 (512,240,128) 都不重叠的地表车道空域。 */
    private static final BlockPos SITE = new BlockPos(768, 240, 128);
    private static final double BELOW_THRESHOLD = 3.9D;
    private static final double ABOVE_THRESHOLD = 4.1D;
    /** 读回容差：速度是浮点原生写入，±0.05 m/s 已远超任何量化误差。 */
    private static final double VELOCITY_TOLERANCE = 0.05D;

    @GameTest(template = TEMPLATE, templateNamespace = COMPAT_NAMESPACE, batch = "tipsy_drink", timeoutTicks = 100)
    public static void qualifyingDrinksGrantFixedTipsyAndPotionsStayDry(GameTestHelper helper) {
        Holder<MobEffect> tipsy = SlightlyTipsyRules.tipsyEffect();
        helper.assertTrue(tipsy != null, "kaleidoscope_tavern:slightly_tipsy must be registered in this fixture");

        ServerPlayer player = BedRestGameTests.player(helper);
        player.setNoGravity(true);
        player.getFoodData().setFoodLevel(10);

        Item regional = tavernItem("signature_cocktail");
        helper.assertTrue(regional != Items.AIR, "signature_cocktail is missing from Tavern's registry");
        // 酒馆按泡制等级会先给一份 45 s / lvl 2；固定口径要求它被压平成 600 tick / lvl 0。
        player.addEffect(new MobEffectInstance(tipsy, 900, 2));
        drink(player, regional.getDefaultInstance());
        assertFixedTipsy(helper, player, tipsy, "a regional special cocktail");

        player.removeAllEffects();
        Item rum = tavernItem("rum");
        helper.assertTrue(rum != Items.AIR, "rum is missing from Tavern's registry");
        player.addEffect(new MobEffectInstance(tipsy, 200, 3));
        drink(player, rum.getDefaultInstance());
        assertFixedTipsy(helper, player, tipsy, "a shaker-accepted bottle");

        // 药水也在 #kaleidoscope_tavern:cocktail_ingredient 里（cocktail_ingredient_white 列了
        // minecraft:potion），靠 ShakerPotionRules.isBlockedPotion 这一层挡掉。
        player.removeAllEffects();
        drink(player, PotionContents.createItemStack(Items.POTION, Potions.HEALING));
        helper.assertFalse(player.hasEffect(tipsy),
                "a potion is inside the shaker tag and must still be vetoed by the blocked-potion gate");

        helper.succeed();
    }

    @GameTest(template = TEMPLATE, templateNamespace = CHASSIS_NAMESPACE, batch = "tipsy_motion_sickness",
            timeoutTicks = 120)
    public static void onlyAboveFourMetersPerSecondCausesMotionSickness(GameTestHelper helper) {
        Holder<MobEffect> tipsy = SlightlyTipsyRules.tipsyEffect();
        helper.assertTrue(tipsy != null, "kaleidoscope_tavern:slightly_tipsy must be registered in this fixture");
        ServerLevel level = rotating(helper);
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
            ServerPlayer rider = createPlayerIn(level, GameType.SURVIVAL, onBoard);
            probes.add(rider);
            helper.assertTrue(Sable.HELPER.getContaining(rider) == car,
                    "the rider must sit inside the carriage plot at " + anchor + ", got "
                            + Sable.HELPER.getContaining(rider));

            // 没有微醺的乘客：车再快也不晕。
            pinVelocity(handle, ABOVE_THRESHOLD);
            helper.assertTrue(!TipsyMotionSickness.applyIfEligible(rider, car),
                    "a sober rider must never get motion sickness, however fast the carriage runs");
            helper.assertTrue(!rider.hasEffect(MobEffects.CONFUSION), "a sober rider must not gain nausea");

            rider.addEffect(new MobEffectInstance(tipsy, SlightlyTipsyRules.TIPSY_DURATION_TICKS, 0));
            helper.assertTrue(rider.hasEffect(tipsy), "the fixture must grant the tipsy effect");

            pinVelocity(handle, BELOW_THRESHOLD);
            helper.assertTrue(!TipsyMotionSickness.subLevelExceedsThreshold(car),
                    "3.9 m/s must stay below the 4.0 m/s threshold");
            helper.assertTrue(!TipsyMotionSickness.applyIfEligible(rider, car),
                    "a 3.9 m/s carriage must not cause motion sickness");
            helper.assertTrue(rider.hasEffect(tipsy), "the slow tick must keep the tipsy effect");
            helper.assertTrue(!rider.hasEffect(MobEffects.CONFUSION), "the slow tick must not add nausea");

            pinVelocity(handle, ABOVE_THRESHOLD);
            helper.assertTrue(TipsyMotionSickness.subLevelExceedsThreshold(car),
                    "4.1 m/s must exceed the 4.0 m/s threshold");
            helper.assertTrue(TipsyMotionSickness.applyIfEligible(rider, car),
                    "a tipsy rider on a 4.1 m/s carriage must get motion sickness");
            helper.assertTrue(!rider.hasEffect(tipsy), "the trigger must clear the tipsy effect");
            MobEffectInstance nausea = rider.getEffect(MobEffects.CONFUSION);
            helper.assertTrue(nausea != null, "the trigger must grant nausea");
            helper.assertTrue(nausea.getDuration() == SlightlyTipsyRules.NAUSEA_DURATION_TICKS,
                    "nausea must last exactly 600 ticks, got " + nausea.getDuration());
            helper.assertTrue(nausea.getAmplifier() == SlightlyTipsyRules.NAUSEA_AMPLIFIER,
                    "nausea must sit at level 0, got amplifier " + nausea.getAmplifier());

            // “获得一次”：微醺已被消掉，同一辆快车的下一次判定必须空转、也不续反胃。
            helper.assertTrue(!TipsyMotionSickness.applyIfEligible(rider, car),
                    "the sickness must trigger once, not every tick");
            helper.assertTrue(rider.getEffect(MobEffects.CONFUSION).getDuration()
                            == SlightlyTipsyRules.NAUSEA_DURATION_TICKS,
                    "the second call must not restack nausea");
        } catch (RuntimeException | Error e) {
            cleanup(container, carRef, probes);
            throw e;
        }
        cleanup(container, carRef, probes);
        helper.runAfterDelay(5, helper::succeed);
    }

    private static void assertFixedTipsy(GameTestHelper helper, ServerPlayer player, Holder<MobEffect> tipsy,
            String what) {
        MobEffectInstance effect = player.getEffect(tipsy);
        helper.assertTrue(effect != null, what + " must grant the tipsy effect");
        helper.assertTrue(effect.getDuration() == SlightlyTipsyRules.TIPSY_DURATION_TICKS,
                what + " must grant exactly 600 ticks, got " + effect.getDuration());
        helper.assertTrue(effect.getAmplifier() == SlightlyTipsyRules.TIPSY_AMPLIFIER,
                what + " must grant level 0, got amplifier " + effect.getAmplifier());
    }

    /** 喝一瓶：与 {@code RegionalCocktailGameTests#drink} 同款真链路（起手 → tick 到用完）。 */
    private static void drink(ServerPlayer player, ItemStack stack) {
        player.setItemInHand(InteractionHand.MAIN_HAND, stack);
        player.startUsingItem(InteractionHand.MAIN_HAND);
        BedRestGameTests.tick(player, stack.getUseDuration(player));
    }

    private static Item tavernItem(String path) {
        return BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("kaleidoscope_tavern", path));
    }

    /**
     * 在指定维度里造一个带“空连接”的 {@link ServerPlayer} 替身。
     *
     * <p>与 {@link GameTestPlayers#create} 同款（覆写游戏模式判定、设置 abilities、不入玩家表、不被 tick），
     * 区别有两点：维度必须和载具同在 {@code dimblend:rotating}（归属解析读 {@code entity.level()}）；
     * 另外必须挂一个 {@code send} 吞包的 {@link ServerGamePacketListenerImpl}——{@code addEffect} /
     * {@code removeEffect} 会经 {@code ServerPlayer#onEffectAdded/onEffectRemoved} 往
     * {@code player.connection} 发 {@code ClientboundUpdateMobEffectPacket} / {@code ClientboundRemoveMobEffectPacket}，
     * 裸替身会在这里 NPE。</p>
     */
    private static ServerPlayer createPlayerIn(ServerLevel level, GameType mode, Vec3 position) {
        ServerPlayer player = new ServerPlayer(level.getServer(), level,
                new GameProfile(UUID.randomUUID(), "dbt-" + mode.getName()), ClientInformation.createDefault()) {
            @Override
            public boolean isCreative() {
                return mode.isCreative();
            }

            @Override
            public boolean isSpectator() {
                return mode == GameType.SPECTATOR;
            }
        };
        new ServerGamePacketListenerImpl(level.getServer(), new Connection(PacketFlow.SERVERBOUND), player,
                CommonListenerCookie.createInitial(player.getGameProfile(), false)) {
            @Override
            public void send(Packet<?> packet) {
            }
        };
        mode.updatePlayerAbilities(player.getAbilities());
        // 不用 moveTo：ServerPlayer 版会调 connection.resetPosition()，替身没有真实通道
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

    private TipsyMotionSicknessGameTests() {
    }
}
