package dimblend.experience.compat.create;

import java.util.ArrayList;
import java.util.List;

import com.simibubi.create.content.fluids.drain.ItemDrainBlockEntity;

import dimblend.experience.Config;
import dimblend.experience.DimBlend;
import dimblend.experience.compat.grapes.GrapeRegionRules;
import dimblend.experience.exploration.VoidGrowthRules;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.BonemealableBlock;
import net.minecraft.world.level.block.FarmBlock;
import net.minecraft.world.level.block.GrassBlock;
import net.minecraft.world.level.block.LevelEvent;
import net.minecraft.world.level.block.MossBlock;
import net.minecraft.world.level.block.NyliumBlock;
import net.minecraft.world.level.block.PinkPetalsBlock;
import net.minecraft.world.level.block.RootedDirtBlock;
import net.minecraft.world.level.block.SeagrassBlock;
import net.minecraft.world.level.block.TallGrassBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction;

/**
 * 分液池催熟（原版骨粉逻辑；保湿见 {@link ItemDrainIrrigation}）。
 *
 * <p>规则（需求口径）：存水不低于阈值（默认 200mb）时，每周期（默认 30 秒）在
 * 覆盖范围内<b>随机挑一株</b>植物走原版骨粉逻辑催熟；催熟<b>生效才扣</b>
 * 配置水量（默认 20mb）存水。低于阈值停止催熟（保湿不受影响），回水后自动恢复。范围内
 * <b>无可催熟作物时倒计时停走</b>（不上弦/击发点卸弦），作物出现后下一拍
 * 自动重新计时。</p>
 *
 * <p>“原版骨粉逻辑”= {@code BonemealableBlock} 三段式：
 * {@code isValidBonemealTarget} 筛候选 → {@code isBonemealSuccess} 判生效 →
 * {@code performBonemeal} 执行生长。扣水门 = {@code isBonemealSuccess} 通过
 * （即 {@code performBonemeal} 被调用），据此扣配置水量（默认 20mb）——注意两点：
 * ① 这与原版骨粉物品的消耗时机不同（原版对有效目标无论 success 与否都消耗骨粉），
 * 此处是“生效才扣”的需求口径；② 已知限制：个别 {@code performBonemeal} 实现
 * 可能零世界变化仍被计为生效并扣水（如竹子顶端上方被非空方块遮挡、树苗长成
 * 阶段树生成失败（空间/上方被挡）），严格“世界真变化才扣”需做前后快照检测，
 * 覆盖不全，故不采用。另：本路径不走物品/事件语义——不触发
 * NeoForge {@code BonemealEvent}，第三方靠骨粉事件拦截/联动的模组不会感知本催熟。
 * 催熟生效时在目标格发原版
 * {@link LevelEvent#PARTICLES_AND_SOUND_PLANT_GROWTH}（1505，与骨粉物品/发射器同一事件，
 * 客户端出绿色成长粒子 + 骨粉音效）。</p>
 *
 * <p>候选范围：“范围内一株植物”= 保湿同款 7x7（半径可配）柱体的
 * <b>池体同层 y 与其上一层 y+1</b>——作物长在同层土壤上方，只扫 y 层永远找不到
 * 作物；候选是两层内一切<b>作物型</b> {@code BonemealableBlock} 且
 * {@code isValidBonemealTarget} 的方块。草方块/草丛/苔藓/菌岩/
 * 缠根泥土/海草/粉红色花簇这类蔓延/装饰型骨粉目标<b>不算候选</b>
 * （2026-10-22 修订，见 {@link #isCropCandidate}）：户外农田四周几乎恒有草方块，
 * 算候选时“无作物停走”永远不可观察，击发还会抽中草——照扣配置水量（默认 20mb）
 * 却零可见变化。另按 2026-12-16 口径，候选还必须是<b>直接种在耕地上方</b>的作物
 * （{@code pos.below()} 为 {@code FarmBlock}）：悬挂葡萄、灵魂沙地狱疣等一律不算候选。</p>
 *
 * <p>消耗口径：只认水（与保湿同一水箱，非水时保湿/催熟都不工作）；扣水走公开
 * capability（DOWN 面，理由同 {@link ItemDrainIrrigation}），SIMULATE 先验、
 * 不足则本拍不催不扣；探头派生自水箱实存 stack（保数据组件）——{@code FluidTank}
 * 按类型+组件匹配，存水带组件时裸水探头抽不出。扣水后手动标脏 + 同步（capability
 * 排液不走 behaviour 的 updateFluids）。成本 0 = 免费催熟。每次周期只催一株，
 * 无论成功与否不重试。</p>
 */
public final class ItemDrainGrowthBoost {

    /** Mixin 侧持有的单池催熟状态（内存态，重启/卸载即丢，可重新上弦）。 */
    public static final class State {
        /** 距下次催熟的节拍数（1 节拍 = 10 tick，由调用方节拍驱动）；&le;0 表示待上弦。 */
        public int countdown;
    }

    /** Mixin 实现：提供 {@link State} 持有。 */
    public interface HasState {
        State dimblend$growthState();
    }

    /**
     * 催熟推进（调用方保证：服务端、总开关已开、约每 10 tick 一次）。
     * 刚启动/复位后先上弦满一个周期才首催（防止区块重载刷催熟），且仅当范围内
     * 存在可催熟候选才上弦——无候选时倒计时保持停走，下一拍回本分支复扫（天然
     * 轮询），作物出现后自动上弦。击发点无目标同样卸弦停走；低于阈值/骨粉判定
     * 未生效/水不足只跳过本拍，下一周期重试。
     * 热改周期配置只在下次上弦/击发重置时取新值，已上弦的倒计时沿用旧值到本次击发为止。
     */
    public static void tick(ServerLevel level, ItemDrainBlockEntity be, State state) {
        int beats = IrrigationMath.intervalBeats(Config.ITEM_DRAIN_GROWTH_INTERVAL_SECONDS.get() * 20);
        int radius = Config.ITEM_DRAIN_COVERAGE_RADIUS.get();
        if (state.countdown <= 0) {
            // 无候选不上弦（倒计时停走，HUD 无倒计时行）；有候选才上弦并同步，
            // 让 HUD（护目镜/Jade）拿到下次击发时刻（见 ItemDrainHudSyncMixin）
            if (!hasCandidate(level, be.getBlockPos(), radius)) {
                return;
            }
            state.countdown = beats;
            be.sendData();
            return;
        }
        if (--state.countdown > 0) {
            return;
        }
        RandomSource random = level.getRandom();
        Target target = randomTarget(level, be.getBlockPos(), radius, random);
        if (target == null) {
            // 击发点无目标：卸弦停走而非空转下一周期（倒计时停走即“范围内无可催熟
            // 作物”的用户可见信号）；同步一次让客户端清掉 HUD 倒计时
            state.countdown = 0;
            be.sendData();
            return;
        }
        state.countdown = beats;
        // 击发点重新上弦后同步一次（判定未生效/水不足等提前 return 的分支也要覆盖），
        // 否则 HUD 倒计时走到 0 后会停在旧值（见 ItemDrainHudSyncMixin）
        be.sendData();
        IFluidHandler handler = ItemDrainPipeRefill.localTank(be);
        if (handler == null || handler.getTanks() < 1) {
            // 击发点静默分支全部留一次性 DEBUG 日志（2026-10-22，实机定位"倒计时走但不催不扣"）；
            // 正常池子不会命中这些分支，命中即配置/环境问题
            DimBlend.LOGGER.debug("drain growth skipped at {}: no DOWN fluid capability", be.getBlockPos());
            return;
        }
        FluidStack stored = handler.getFluidInTank(0);
        if (stored.isEmpty() || !stored.is(Fluids.WATER)
                || IrrigationMath.belowThreshold(stored.getAmount(), Config.ITEM_DRAIN_GROWTH_MIN_MB.get())) {
            DimBlend.LOGGER.debug("drain growth skipped at {}: stored {} mb of {} (need water >= {} mb)",
                    be.getBlockPos(), stored.getAmount(), stored.isEmpty() ? "empty" : stored.getFluid().toString(),
                    Config.ITEM_DRAIN_GROWTH_MIN_MB.get());
            return;
        }
        // 生效才扣：扣水门 = isBonemealSuccess 通过（performBonemeal 被调用）；
        // 零世界变化的边界见类 javadoc“已知限制”。未生效本拍不催也不扣，下一周期重新抽目标
        if (!target.plant.isBonemealSuccess(level, random, target.pos, target.state)) {
            DimBlend.LOGGER.debug("drain growth skipped at {}: isBonemealSuccess false for {} at {}",
                    be.getBlockPos(), target.state.getBlock(), target.pos);
            return;
        }
        int cost = Config.ITEM_DRAIN_GROWTH_COST_MB.get();
        if (cost > 0) {
            // SIMULATE 先验再 EXECUTE：并发抽水导致不足时本拍不催不扣，残水留给后续周期。
            // 探头必须派生自 stored 保数据组件：FluidTank.drain(FluidStack) 按
            // isSameFluidSameComponents 匹配，存水一旦带组件（供水链路差异，
            // 2026-10-23 实机 "cannot drain 10 mb" 事故）裸探头失配、永远抽不出
            FluidStack probe = stored.copyWithAmount(cost);
            if (handler.drain(probe.copy(), FluidAction.SIMULATE).getAmount() < cost) {
                DimBlend.LOGGER.debug("drain growth skipped at {}: cannot drain {} mb of {} (components={})",
                        be.getBlockPos(), cost, stored.getFluid(), stored.getComponentsPatch());
                return;
            }
            grow(level, random, target);
            handler.drain(probe, FluidAction.EXECUTE);
            // capability 排液不走 behaviour 的 updateFluids（ItemDrain 的 fluidUpdateCallback
            // 是 no-op），这里手动标脏 + 同步，保证存档与护目镜显示正确
            be.setChanged();
            be.sendData();
        } else {
            grow(level, random, target);
            // 免费催熟无排水、不触发水箱同步；HUD 倒计时已由上方击发点的 sendData 刷新
        }
    }

    /** 执行原版骨粉生长并在目标格发原版骨粉成长粒子（1505，data=15 与骨粉物品一致）。 */
    private static void grow(ServerLevel level, RandomSource random, Target target) {
        target.plant.performBonemeal(level, random, target.pos, target.state);
        level.levelEvent(LevelEvent.PARTICLES_AND_SOUND_PLANT_GROWTH, target.pos, 15);
    }

    /** 一株催熟候选：目标格 + 判过 {@code isValidBonemealTarget} 的骨粉方块与其状态。 */
    private static final class Target {
        final BlockPos pos;
        final BlockState state;
        final BonemealableBlock plant;

        Target(BlockPos pos, BlockState state, BonemealableBlock plant) {
            this.pos = pos;
            this.state = state;
            this.plant = plant;
        }
    }

    /**
     * 候选必须是作物型骨粉目标（2026-10-22 修订）：蔓延/装饰型不算——草方块
     * （长草长花）、草丛（拔高）、苔藓（蔓延）、菌岩（抽芽）、缠根泥土（垂根）、
     * 海草/粉红色花簇（拔高/复制）。户外农田四周几乎恒有草方块，它们当候选时
     * “无作物停走”永不触发，击发抽中草还白扣默认 20mb 零可见变化。作物（含模组
     * {@code CropBlock} 子类）、茎、可可、浆果丛、树苗、海带、竹子等生长型目标
     * 不受影响。
     */
    private static boolean isCropCandidate(BonemealableBlock plant) {
        return !(plant instanceof GrassBlock)
                && !(plant instanceof TallGrassBlock)
                && !(plant instanceof MossBlock)
                && !(plant instanceof NyliumBlock)
                && !(plant instanceof RootedDirtBlock)
                && !(plant instanceof SeagrassBlock)
                && !(plant instanceof PinkPetalsBlock);
    }

    private static boolean canBoostTarget(ServerLevel level, BlockPos pos, BlockState state, BonemealableBlock plant) {
        // 仅对直接种在耕地上方的作物催熟（2026-12-16 用户口径）：悬挂葡萄、灵魂沙地狱疣等一律不碰
        return isCropCandidate(plant)
                && level.isLoaded(pos.below())
                && level.getBlockState(pos.below()).getBlock() instanceof FarmBlock
                && !VoidGrowthRules.pausesDrainGrowth(level, pos)
                && !GrapeRegionRules.isUnsuitable(level, pos, state)
                && plant.isValidBonemealTarget(level, pos, state);
    }

    /**
     * 在覆盖柱体（7x7 的 y 与 y+1 两层，边界数学见
     * {@link IrrigationMath#coverageCells}）内随机挑一株骨粉候选；无候选返回 null。
     * 未加载格跳过（与保湿一致，中心区块必已加载）。
     */
    private static Target randomTarget(ServerLevel level, BlockPos center, int radius, RandomSource random) {
        int[] cells = IrrigationMath.coverageCells(center.getX(), center.getY(), center.getZ(), radius);
        List<Target> candidates = new ArrayList<>();
        for (int y = cells[1]; y <= cells[1] + 1; y++) {
            for (int x = cells[0]; x <= cells[3]; x++) {
                for (int z = cells[2]; z <= cells[4]; z++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    if (!level.isLoaded(pos)) {
                        continue;
                    }
                    BlockState state = level.getBlockState(pos);
                    if (state.getBlock() instanceof BonemealableBlock plant && canBoostTarget(level, pos, state, plant)) {
                        candidates.add(new Target(pos, state, plant));
                    }
                }
            }
        }
        return candidates.isEmpty() ? null : candidates.get(random.nextInt(candidates.size()));
    }

    /** 覆盖柱体内是否存在任一骨粉候选（范围与判定同 {@link #randomTarget}，找到即短路）。 */
    private static boolean hasCandidate(ServerLevel level, BlockPos center, int radius) {
        int[] cells = IrrigationMath.coverageCells(center.getX(), center.getY(), center.getZ(), radius);
        for (int y = cells[1]; y <= cells[1] + 1; y++) {
            for (int x = cells[0]; x <= cells[3]; x++) {
                for (int z = cells[2]; z <= cells[4]; z++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    if (!level.isLoaded(pos)) {
                        continue;
                    }
                    BlockState state = level.getBlockState(pos);
                    if (state.getBlock() instanceof BonemealableBlock plant && canBoostTarget(level, pos, state, plant)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** 复位（开关关闭/BE 销毁时调用，多次调用安全）：丢弃倒计时，恢复后重新上弦满周期。 */
    public static void reset(State state) {
        state.countdown = 0;
    }

    private ItemDrainGrowthBoost() {
    }
}
