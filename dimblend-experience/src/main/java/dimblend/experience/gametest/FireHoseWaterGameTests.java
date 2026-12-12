package dimblend.experience.gametest;

import com.mikoalopex.createfirefightingadd.CreateFireFightingAdd;
import com.mikoalopex.createfirefightingadd.content.blocks.fire_hose.FireHoseBlock;
import com.mikoalopex.createfirefightingadd.content.blocks.fire_hose.FireHoseBlockEntity;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.api.equipment.goggles.IHaveGoggleInformation;
import com.simibubi.create.content.fluids.FluidTransportBehaviour;
import dimblend.experience.compat.water.PipeWaterStatus;
import dimblend.experience.compat.water.WaterFluids;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * 消防水带脏水路径的运行时验证（Slice 1）：水带可以把脏水交回管网
 * （{@code allowsDirtyStorageOutput}）、直推相邻容器时受 {@code acceptsDirtyPipeWater} 白名单约束、
 * 护目镜在被拒绝的输出面显示「太脏了 堵住了」，且拒绝停止后文案自行消失。
 *
 * <p>夹具是<b>两只真实连接的水带</b>：控制器在 {@link #CENTER}（{@code FACING=EAST}，back 指向
 * {@link #TARGET}），伙伴在 {@link #PARTNER}（{@code FACING=WEST}）。两端用
 * {@code setFireHoseConnection} 互相绑定后，{@code FireHoseBlockEntity#tick()} 才会走到末尾的
 * {@code tryContainerInteraction(back)}；未连接的单只水带每 tick 都会被
 * {@code updateDisconnectedEndpoint()} 清空 {@code pumpSide}，根本到不了直推分支。</p>
 *
 * <p>泵不是世界状态：这里反射写 {@code pumpSide/pumpPushesTowardHose/pumpSpeed}，同时把
 * {@code pumpScanTimer} 推高，避免 {@code scanForPumpAndLock} 在下一 tick 把构型覆盖回 0。
 * {@code pumpSide=2, pushesTowardHose=true} 是「泵把水推向水带、水带往 back 面推」且
 * {@code shouldDriveBackPressure()} 为真；{@code pumpSide=1, pushesTowardHose=false} 同样是推，
 * 但 back 面完全没有压强——这正是「直推拒绝必须独立于 {@code PipeConnection#hasPressure()}」的回归点。</p>
 *
 * <p>目标方块只从 Create 里选（{@code -PwithFireHoseWater} 下 Create 恒在，{@code fluid:} 模组不在）：
 * {@code create:fluid_tank} 在白名单内（{@code COPPER_TANK}），{@code create:spout} 属
 * {@code DIRECT_FLUID_INTERACTIONS}、暴露流体能力但不在白名单，正好当「禁止目标」。</p>
 *
 * <p>文案断言走 {@link TranslatableContents#getKey()} 递归匹配：{@code Component#getString()} 返回的是
 * 已解析文本（服务端有 en_us 表），拿它比翻译键只会假红。</p>
 */
@PrefixGameTestTemplate(false)
public final class FireHoseWaterGameTests {

    private static final String NS = "dimblend_experience";
    private static final String TEMPLATE = "item_drain_refill";
    private static final BlockPos CENTER = new BlockPos(1, 1, 1);
    private static final BlockPos PARTNER = CENTER.east();
    private static final BlockPos TARGET = CENTER.west();
    private static final Direction BACK = Direction.WEST;
    private static final int BACK_BIT = 1 << BACK.get3DDataValue();
    private static final String CLOG_KEY = "tooltip.dimblend_experience.dirty_water_clogged";
    private static final int PUMP_SPEED = 20;
    private static final int HOLD_PUMP_SCAN = 10_000;
    private static final int CLOG_POLL_TICKS = 10;

    private FireHoseWaterGameTests() {
    }

    /** 脏水可以被管网从水带里抽走（{@code allowsDirtyStorageOutput} 口径，与直推无关）。 */
    @GameTest(template = TEMPLATE, templateNamespace = NS, timeoutTicks = 60)
    public static void fireHoseExportsDirtyWaterToPipes(GameTestHelper helper) {
        helper.setBlock(CENTER, hose(Direction.UP));
        IFluidHandler hose = helper.getLevel().getCapability(Capabilities.FluidHandler.BLOCK,
                helper.absolutePos(CENTER), Direction.DOWN);
        int filled = fillDirtyWater(helper, hose);
        int expected = Math.min(100, filled);
        FluidStack simulated = hose.drain(expected, FluidAction.SIMULATE);
        helper.assertTrue(simulated.getAmount() == expected,
                "allowsDirtyStorageOutput must let pipes drain the hose, got " + simulated);
        helper.succeed();
    }

    /** 白名单内的 {@code create:fluid_tank}：真实 tick 下按泵速收到脏水，且不报堵塞。 */
    @GameTest(template = TEMPLATE, templateNamespace = NS, timeoutTicks = 80)
    public static void fireHosePushesDirtyWaterIntoAllowlistedTank(GameTestHelper helper) {
        FireHoseBlockEntity hose = placeConnectedRig(helper, AllBlocks.FLUID_TANK.get());
        helper.runAfterDelay(2, () -> {
            forcePump(hose, 2, true);
            IFluidHandler hoseTank = hoseTank(helper);
            int filled = fillDirtyWater(helper, hoseTank);
            helper.runAfterDelay(3, () -> {
                IFluidHandler tank = targetHandler(helper);
                helper.assertTrue(tank != null, "the copper tank must expose its fluid capability");
                int moved = tank.getFluidInTank(0).getAmount();
                helper.assertTrue(moved > 0 && moved <= 3 * PUMP_SPEED,
                        "a dirty push into an allowlisted tank must move pump-speed water, got " + moved);
                helper.assertTrue(WaterFluids.dirty(tank.getFluidInTank(0)),
                        "the tank must have received dirty water, got " + tank.getFluidInTank(0));
                helper.assertTrue(hoseTank.getFluidInTank(0).getAmount() == filled - moved,
                        "the hose must be the only source of the pushed water, hose="
                                + hoseTank.getFluidInTank(0));
                assertNoClog(helper, hose);
                helper.succeed();
            });
        });
    }

    /**
     * {@code pumpSide=2}（唯一让 {@code shouldDriveBackPressure()} 为真的构型）：
     * {@code create:spout} 必须被拒绝，水带水一滴不少。注意 back 侧是容器不是管道，
     * 根本没有 {@code PipeConnection}，所以旧的压力口径在这里同样是 false——本用例与
     * {@link #fireHoseReportsClogWithoutBackPressure} 一起钉住「直推拒绝不走压力」。
     */
    @GameTest(template = TEMPLATE, templateNamespace = NS, timeoutTicks = 100)
    public static void fireHoseRefusesDirtyPushIntoForbiddenContainer(GameTestHelper helper) {
        FireHoseBlockEntity hose = placeConnectedRig(helper, AllBlocks.SPOUT.get());
        helper.runAfterDelay(2, () -> {
            forcePump(hose, 2, true);
            IFluidHandler hoseTank = hoseTank(helper);
            int filled = fillDirtyWater(helper, hoseTank);
            helper.runAfterDelay(3, () -> {
                IFluidHandler spout = targetHandler(helper);
                helper.assertTrue(spout != null, "the forbidden container must expose a fluid capability");
                helper.assertTrue(spout.getFluidInTank(0).isEmpty(),
                        "the forbidden container must stay dry, spout=" + spout.getFluidInTank(0));
                helper.assertTrue(hoseTank.getFluidInTank(0).getAmount() == filled,
                        "dirty water must never leave the hose for a forbidden container, hose="
                                + hoseTank.getFluidInTank(0));
                pollClog(helper, hose, 0, false);
            });
        });
    }

    /**
     * P1 回归：{@code pumpSide=1} 时水带不驱动 back 背压（{@code shouldDriveBackPressure()} 为 false），
     * 但直推照常发生。堵塞状态必须照旧发布，护目镜文案必须出现且恰好一行。
     */
    @GameTest(template = TEMPLATE, templateNamespace = NS, timeoutTicks = 100)
    public static void fireHoseReportsClogWithoutBackPressure(GameTestHelper helper) {
        FireHoseBlockEntity hose = placeConnectedRig(helper, AllBlocks.SPOUT.get());
        helper.runAfterDelay(2, () -> {
            forcePump(hose, 1, false);
            IFluidHandler hoseTank = hoseTank(helper);
            int filled = fillDirtyWater(helper, hoseTank);
            helper.runAfterDelay(3, () -> {
                helper.assertTrue(hoseTank.getFluidInTank(0).getAmount() == filled,
                        "the refused push must not move water, hose=" + hoseTank.getFluidInTank(0));
                pollClog(helper, hose, 0, false);
            });
        });
    }

    /** 拒绝停止（禁止目标换成白名单储罐）后，面掩码与文案都必须自行消失。 */
    @GameTest(template = TEMPLATE, templateNamespace = NS, timeoutTicks = 120)
    public static void fireHoseClearsClogWhenForbiddenTargetIsReplaced(GameTestHelper helper) {
        FireHoseBlockEntity hose = placeConnectedRig(helper, AllBlocks.SPOUT.get());
        helper.runAfterDelay(2, () -> {
            forcePump(hose, 1, false);
            fillDirtyWater(helper, hoseTank(helper));
            pollClog(helper, hose, 0, true);
        });
    }

    private static FireHoseBlockEntity placeConnectedRig(GameTestHelper helper, Block target) {
        helper.setBlock(TARGET, target);
        helper.setBlock(CENTER, hose(Direction.EAST));
        helper.setBlock(PARTNER, hose(Direction.WEST));
        FireHoseBlockEntity controller = requireHose(helper, CENTER);
        FireHoseBlockEntity partner = requireHose(helper, PARTNER);
        controller.setFireHoseConnection(true, helper.absolutePos(PARTNER), null, null, false);
        partner.setFireHoseConnection(false, helper.absolutePos(CENTER), null, null, false);
        return controller;
    }

    /**
     * 逐 tick 轮询已经同步到 behaviour 的面掩码（拒绝发生在 BE tick 末尾的直推里，晚于同一 tick 的
     * behaviour tick，因此最快下一次 behaviour tick 才可见）。{@code thenClear} 为真时改判「清空」。
     */
    private static void pollClog(GameTestHelper helper, FireHoseBlockEntity hose, int attempt, boolean thenClear) {
        if (clogBit(hose) != 0) {
            assertClogTooltip(helper, hose);
            if (!thenClear) {
                helper.succeed();
                return;
            }
            helper.setBlock(TARGET, AllBlocks.FLUID_TANK.get());
            helper.runAfterDelay(4, () -> {
                int mask = clogBit(hose);
                helper.assertTrue(mask == 0, "the clog must clear once the push is allowed again, mask=" + mask);
                List<Component> tooltip = new ArrayList<>();
                boolean shown = ((IHaveGoggleInformation) hose).addToGoggleTooltip(tooltip, false);
                helper.assertTrue(!shown && tooltip.isEmpty(),
                        "the goggles must stop reporting the clog, tooltip=" + tooltip);
                helper.succeed();
            });
            return;
        }
        if (attempt >= CLOG_POLL_TICKS) {
            helper.fail("the hose goggles must report the refused direct push within "
                    + CLOG_POLL_TICKS + " ticks, mask=" + clogBit(hose));
            return;
        }
        helper.runAfterDelay(1, () -> pollClog(helper, hose, attempt + 1, thenClear));
    }

    private static void assertClogTooltip(GameTestHelper helper, FireHoseBlockEntity hose) {
        List<Component> tooltip = new ArrayList<>();
        boolean shown = ((IHaveGoggleInformation) hose).addToGoggleTooltip(tooltip, false);
        helper.assertTrue(shown, "the goggles must report the clogged hose");
        helper.assertTrue(tooltip.size() == 1,
                "the clog must be exactly one tooltip line, got " + tooltip);
        helper.assertTrue(clogKeyCount(tooltip.get(0)) == 1,
                "the single line must carry the clog translation key, got " + tooltip.get(0));
    }

    private static void assertNoClog(GameTestHelper helper, FireHoseBlockEntity hose) {
        int mask = clogBit(hose);
        helper.assertTrue(mask == 0, "an allowlisted push must not publish a clog, mask=" + mask);
        List<Component> tooltip = new ArrayList<>();
        boolean shown = ((IHaveGoggleInformation) hose).addToGoggleTooltip(tooltip, false);
        helper.assertTrue(!shown && tooltip.isEmpty(),
                "the goggles must stay silent for an allowlisted push, tooltip=" + tooltip);
    }

    private static int clogBit(FireHoseBlockEntity hose) {
        FluidTransportBehaviour behaviour = hose.getBehaviour(FluidTransportBehaviour.TYPE);
        return behaviour instanceof PipeWaterStatus status
                ? status.dimblend$blockedWaterFaces() & BACK_BIT
                : 0;
    }

    private static int clogKeyCount(Component component) {
        int count = 0;
        if (component.getContents() instanceof TranslatableContents translatable
                && CLOG_KEY.equals(translatable.getKey())) {
            count++;
        }
        for (Component sibling : component.getSiblings()) {
            count += clogKeyCount(sibling);
        }
        return count;
    }

    private static FireHoseBlockEntity requireHose(GameTestHelper helper, BlockPos pos) {
        BlockEntity blockEntity = helper.getBlockEntity(pos);
        helper.assertTrue(blockEntity instanceof FireHoseBlockEntity,
                "the fire hose at " + pos + " must have a block entity, got " + blockEntity);
        return (FireHoseBlockEntity) blockEntity;
    }

    private static IFluidHandler hoseTank(GameTestHelper helper) {
        IFluidHandler tank = helper.getLevel().getCapability(Capabilities.FluidHandler.BLOCK,
                helper.absolutePos(CENTER), BACK);
        helper.assertTrue(tank != null, "the fire hose must expose its pump-side fluid capability");
        return tank;
    }

    private static IFluidHandler targetHandler(GameTestHelper helper) {
        return helper.getLevel().getCapability(Capabilities.FluidHandler.BLOCK,
                helper.absolutePos(TARGET), BACK.getOpposite());
    }

    private static BlockState hose(Direction facing) {
        return CreateFireFightingAdd.FIRE_HOSE.get().defaultBlockState()
                .setValue(FireHoseBlock.FACING, facing);
    }

    private static int fillDirtyWater(GameTestHelper helper, IFluidHandler hoseTank) {
        helper.assertTrue(hoseTank != null, "the fire hose must expose its pump-side fluid capability");
        int wanted = Math.min(400, hoseTank.getTankCapacity(0));
        helper.assertTrue(wanted > 40, "the hose tank must hold enough water for the test, capacity="
                + hoseTank.getTankCapacity(0));
        helper.assertTrue(hoseTank.fill(new FluidStack(Fluids.WATER, wanted), FluidAction.EXECUTE) == wanted,
                "the hose must accept dirty water from a pump");
        helper.assertTrue(WaterFluids.dirty(hoseTank.getFluidInTank(0)), "the hose must hold dirty water");
        return wanted;
    }

    /**
     * 手写泵构型。{@code pumpScanTimer} 必须一起推高：它每 tick 递减，归零时
     * {@code scanForPumpAndLock} 会把三个泵字段重新写成扫到的结果（夹具里没有泵，即全 0）。
     */
    private static void forcePump(FireHoseBlockEntity hose, int side, boolean pushesTowardHose) {
        setField(hose, "pumpSide", side);
        setField(hose, "pumpPushesTowardHose", pushesTowardHose);
        setField(hose, "pumpSpeed", (float) PUMP_SPEED);
        setField(hose, "pumpScanTimer", HOLD_PUMP_SCAN);
    }

    private static void setField(Object target, String name, Object value) {
        try {
            Field field = findField(target.getClass(), name);
            field.setAccessible(true);
            field.set(target, value);
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException("cannot set " + name + " on " + target.getClass().getName(), exception);
        }
    }

    private static Field findField(Class<?> type, String name) throws NoSuchFieldException {
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            try {
                return current.getDeclaredField(name);
            } catch (NoSuchFieldException ignored) {
                // keep walking: the sable variant keeps the fields on the parent class.
            }
        }
        throw new NoSuchFieldException(name + " on " + type.getName());
    }
}
