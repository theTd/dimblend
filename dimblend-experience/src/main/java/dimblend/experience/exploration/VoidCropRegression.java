package dimblend.experience.exploration;

import java.util.Collection;
import java.util.Collections;

import dimblend.experience.compat.grapes.GrapeRegionRules;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.AttachedStemBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BonemealableBlock;
import net.minecraft.world.level.block.CocoaBlock;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.NetherWartBlock;
import net.minecraft.world.level.block.PitcherCropBlock;
import net.minecraft.world.level.block.SaplingBlock;
import net.minecraft.world.level.block.StemBlock;
import net.minecraft.world.level.block.SweetBerryBushBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;

/**
 * 虚空区（Voidscape 原生 {@code voidscape:void}、旋转维度的虚空带、Sable 列车上的 plot 坐标）
 * 内<b>所有作物按随机刻倒退到 0%</b>，且<b>永不破坏、永不掉落</b>（2026-12-12，W7）。
 *
 * <p>与既有规则的分工：{@link VoidGrowthRules#onCropGrow} 只把 {@code CropGrowEvent.Pre}
 * 置成 {@code DO_NOT_GROW}（<b>不上长</b>），骨粉照旧放行；本类补上「<b>倒着长</b>」这一半。
 * 两者互为纵深：事件口径挡不住两类方块——</p>
 *
 * <ol>
 *   <li>已经长到 {@code maxAge} 的作物：{@code CropBlock#randomTick} 在
 *       {@code CommonHooks.canCropGrow} 之前就跳过（{@code i < getMaxAge()} 判断），事件根本不发；
 *       而且 {@code CropBlock#isRandomlyTicking} 在 maxAge 时返回 {@code false}，
 *       连随机刻都不会落到它头上（见 {@link #tickMatureCrops}）。</li>
 *   <li>{@code PitcherCropBlock#randomTick}：直接 {@code grow(...)}，不走
 *       {@code CommonHooks.canCropGrow}，事件也拦不到（既有 {@code PitcherCropVoidGrowthMixin} 负责）。</li>
 * </ol>
 *
 * <p>倒退口径：只动 {@code age} 一个属性，<b>逐级 -1</b>，到属性最小值（0%）即停——不调用
 * {@code destroyBlock}/{@code dropResources}，也不触发邻居形状更新（用
 * {@code Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE}：后者让 {@code Level#markAndNotifyBlock}
 * 跳过 {@code updateNeighbourShapes}，否则倒退会走 {@code updateShape} → {@code canSurvive}
 * 把作物「顶掉」），所以既不掉落也不会把作物「顶掉」。属性一律按名字
 * {@code "age"} 找（不写死 {@code CropBlock.AGE}）：火把花 {@code AGE_2}、瓶子草 {@code AGE_4}、
 * 葡萄 {@code AGE_5}、西瓜茎 {@code AGE_7} 等子类把 {@code getAgeProperty()} 覆盖成别的
 * {@code AGE_n}，写死会 {@code setValue} 抛 {@link IllegalArgumentException}。</p>
 *
 * <p>两格高作物（{@code BlockStateProperties.DOUBLE_BLOCK_HALF}，如 {@link PitcherCropBlock}）：
 * 上半格只取消随机刻、不单独倒退（由下半格驱动）；下半格倒退后若仍在双格区间（瓶子草
 * age 4 → 3）就把上半格的 {@code age} 同步成同一个值，否则两格错位——上半格停在旧年龄、
 * 玩家看到的是「上半格还是成熟的」。下半格跨过双格阈值（瓶子草 age 3）时用
 * {@code UPDATE_SUPPRESS_DROPS | UPDATE_KNOWN_SHAPE} 把上半格换成空气，不掉落、不连带
 * 破坏下半格。</p>
 */
public final class VoidCropRegression {

    /** 倒退只发客户端更新 + 抑制邻居形状更新（避免作物被自己的 updateShape 顶掉）。 */
    private static final int REGRESS_FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
    /** 摘除上半格：抑制掉落 + 抑制形状更新，再叠客户端更新。 */
    private static final int REMOVE_UPPER_FLAGS =
            Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS;
    /** 作物族的年龄属性名（原版与 Kaleidoscope 全家都用这个）。 */
    private static final String AGE_PROPERTY = "age";
    /** 瓶子草的双格阈值：{@code age >= 3} 才占两格（{@code PitcherCropBlock#isDouble}）。 */
    private static final int PITCHER_DOUBLE_TALL_AGE = 3;

    private VoidCropRegression() {
    }

    /**
     * 随机刻入口（{@code BlockBehaviour.BlockStateBase#randomTick} HEAD 注入）：
     * 虚空区内的作物倒退一级并返回 {@code true}（调用方必须 {@code ci.cancel()}，
     * 该拍绝不允许继续向前生长）。
     *
     * <p>非虚空区第一句就返回：{@link VoidGrowthRules#isVoidRegion} 对主世界只做两次
     * 维度 id 比较，是所有随机刻都能承受的 O(1) 开销。</p>
     */
    public static boolean onRandomTick(BlockState state, ServerLevel level, BlockPos pos) {
        if (!VoidGrowthRules.isVoidRegion(level, pos) || !isRegressibleCrop(state)) {
            return false;
        }
        regress(state, level, pos);
        return true;
    }

    /**
     * 成熟作物的补扫（{@code ServerLevel#tickChunk} TAIL 注入）。
     *
     * <p>为什么要单独扫：{@code CropBlock#isRandomlyTicking(state)} 是
     * {@code !isMaxAge(state)}，{@code PitcherCropBlock} 是
     * {@code HALF == LOWER && !isMaxAge}——100% 成熟的作物<b>永远拿不到随机刻</b>，
     * 光靠 {@link #onRandomTick} 的 HEAD 注入会让它卡在 maxAge 不动。
     * 这里按原版 {@code tickBlocks} 同一节拍（每个随机刻的 section 抽
     * {@code randomTickSpeed} 个格）抽自己的样本，<b>只处理原版不会给随机刻的格子</b>
     * （{@code state.isRandomlyTicking()} 为 false），避免与常规路径叠加导致倒退速度翻倍。</p>
     *
     * <p>section 级过滤<b>不能</b>用 {@code section.isRandomlyTicking()}：那一节里只要
     * 作物全成熟（{@code CropBlock#isRandomlyTicking} = false），整节就没有任何随机刻方块，
     * 恰恰是这里唯一要扫的形状；早先按它过滤时，石台/黏土上整片的成熟作物一格都退不动。
     * 改用 {@link LevelChunkSection#hasOnlyAir()}：纯空气节照旧 O(1) 跳过（占绝大多数），
     * 全成熟节仍会被采样。样本是否该退仍逐格判 {@code isRandomlyTicking()}，口径不变。</p>
     *
     * <p>成本：{@link VoidGrowthRules#isVoidDimension} 先按维度短路，主世界/下界/末地
     * 一个格都不采样；只有虚空维度和旋转维度才走采样循环（样本数与原生随机刻同量级）。</p>
     */
    public static void tickMatureCrops(ServerLevel level, LevelChunk chunk, int randomTickSpeed) {
        if (randomTickSpeed <= 0 || !VoidGrowthRules.isVoidDimension(level)) {
            return;
        }
        LevelChunkSection[] sections = chunk.getSections();
        if (sections.length == 0) {
            return;
        }
        ChunkPos chunkPos = chunk.getPos();
        int minX = chunkPos.getMinBlockX();
        int minZ = chunkPos.getMinBlockZ();
        RandomSource random = level.getRandom();
        for (int index = 0; index < sections.length; index++) {
            LevelChunkSection section = sections[index];
            if (section.hasOnlyAir()) {
                continue;
            }
            int baseY = SectionPos.sectionToBlockCoord(chunk.getSectionYFromSectionIndex(index));
            for (int sample = 0; sample < randomTickSpeed; sample++) {
                BlockPos pos = new BlockPos(minX + random.nextInt(16), baseY + random.nextInt(16),
                        minZ + random.nextInt(16));
                BlockState state = chunk.getBlockState(pos);
                if (state.isRandomlyTicking() || isUpperHalf(state) || !isRegressibleCrop(state)) {
                    continue;
                }
                if (!VoidGrowthRules.isVoidRegion(level, pos)) {
                    continue;
                }
                regress(state, level, pos);
            }
        }
    }

    /**
     * 倒退一级（{@code age - 1}，到属性最小值即停），不做任何破坏/掉落。
     *
     * <p>两格高作物一律由下半格驱动：传进来的是上半格就整体 no-op（两格共用一个
     * {@code AGE}，各退一级会退成两级）；传进来的是下半格时，倒退后仍在双格区间
     * （瓶子草 age 4 → 3）就把上半格的 {@code age} 同步成同一个值，跨过阈值
     * （age 3 → 2）则把上半格摘掉。</p>
     */
    public static void regress(BlockState state, ServerLevel level, BlockPos pos) {
        if (isUpperHalf(state)) {
            return;
        }
        IntegerProperty age = ageProperty(state);
        if (age == null) {
            return;
        }
        int current = state.getValue(age);
        int next = regressedAge(current, minAge(age));
        if (next == current) {
            // 已经 0%：不破坏、不掉落，保持原样
            return;
        }
        if (!level.setBlock(pos, state.setValue(age, next), REGRESS_FLAGS)) {
            // 区块已卸载/状态被别处换掉：这一拍什么都不做，也绝不去动上半格
            return;
        }
        if (state.getBlock() instanceof PitcherCropBlock
                && current >= PITCHER_DOUBLE_TALL_AGE && next < PITCHER_DOUBLE_TALL_AGE) {
            removeUpperHalfOfPitcher(state, level, pos);
        } else if (state.getBlock() instanceof PitcherCropBlock && next >= PITCHER_DOUBLE_TALL_AGE) {
            // 仍在双格区间（瓶子草 age 4 → 3）：上半格必须同步成同一个 age，
            // 否则上半格停在旧年龄，玩家看到的是「上半格还是成熟的」
            BlockPos above = pos.above();
            BlockState aboveState = level.getBlockState(above);
            if (aboveState.is(state.getBlock()) && isUpperHalf(aboveState)) {
                level.setBlock(above, aboveState.setValue(age, next), REGRESS_FLAGS);
            }
        }
    }

    /** 瓶子草从双格退到单格：上半格换空气（不掉落、不连带形状更新）。 */
    private static void removeUpperHalfOfPitcher(BlockState state, ServerLevel level, BlockPos pos) {
        BlockPos above = pos.above();
        if (!level.getBlockState(above).is(state.getBlock())) {
            // 上半格本来就不在（被拆过）：什么都不做，绝不碰下半格
            return;
        }
        level.setBlock(above, Blocks.AIR.defaultBlockState(), REMOVE_UPPER_FLAGS);
    }

    /**
     * 纯数学：{@code current - 1} 但不低于 {@code min}（0%）。单独拆出来供单测钉死
     * 「永远不到负」「到 0 就停」。
     */
    public static int regressedAge(int current, int min) {
        return current <= min ? current : current - 1;
    }

    /**
     * 是否属于会被倒退的「作物」。
     *
     * <p>显式白名单：原版作物族（{@link CropBlock} 含全部模组子类、{@link StemBlock}、
     * {@link NetherWartBlock}、{@link SweetBerryBushBlock}、{@link CocoaBlock}、
     * {@link PitcherCropBlock}）+ Kaleidoscope 的 10 种葡萄作物/棚架
     * （{@link GrapeRegionRules#isTrackedGrape}）。</p>
     *
     * <p>兜底：{@code #minecraft:crops} 或任意 {@link BonemealableBlock}，且<b>必须</b>带
     * 名为 {@code age} 的整数属性——这条把草方块/苔藓/菌岩/缠根泥土/高草/粉红花瓣这类
     * 蔓延装饰型骨粉目标（没有 age）自然排掉；{@link SaplingBlock}（{@code stage}）与
     * {@link AttachedStemBlock}（无 age，且拆掉会断瓜）也显式排除。</p>
     */
    public static boolean isRegressibleCrop(BlockState state) {
        Block block = state.getBlock();
        if (block instanceof AttachedStemBlock || block instanceof SaplingBlock) {
            return false;
        }
        if (block instanceof CropBlock || block instanceof StemBlock || block instanceof NetherWartBlock
                || block instanceof SweetBerryBushBlock || block instanceof CocoaBlock
                || block instanceof PitcherCropBlock) {
            return true;
        }
        if (GrapeRegionRules.isTrackedGrape(state)) {
            return true;
        }
        if (state.is(BlockTags.CROPS) || block instanceof BonemealableBlock) {
            return ageProperty(state) != null;
        }
        return false;
    }

    /** 双格作物的上半格（瓶子草/高秆作物）。 */
    public static boolean isUpperHalf(BlockState state) {
        return state.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)
                && state.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.UPPER;
    }

    /**
     * 年龄属性：一律按名字 {@code "age"} 从该状态自己的属性表里找。
     *
     * <p>不写 {@code CropBlock.AGE}：火把花等子类把年龄属性覆盖成 {@code AGE_2}，
     * 拿 {@code AGE_7} 去 {@code setValue} 会直接抛异常；也不调
     * {@code CropBlock#getAgeProperty()}（protected，包外不可见）。</p>
     */
    public static IntegerProperty ageProperty(BlockState state) {
        Collection<Property<?>> properties = state.getProperties();
        for (Property<?> property : properties) {
            if (property instanceof IntegerProperty integer && AGE_PROPERTY.equals(property.getName())) {
                return integer;
            }
        }
        return null;
    }

    private static int minAge(IntegerProperty age) {
        return Collections.min(age.getPossibleValues());
    }
}
