package dimblend.experience.mixin.compat.yat;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.minhnh.yetanotherthirst.core.purity.WaterPurity;

import dimblend.experience.compat.sable.SableWorldPosition;
import dimblend.experience.compat.yat.FlowingWaterPurityResolver;
import dimblend.experience.compat.yat.WaterSourcePurityStore;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * YAT 方块纯度判定的总闸，两件事：
 *
 * <h2>1. Sable 世界坐标 Y 带投影（既有）</h2>
 * <p>{@code WaterPurity#getBlockPurity} 先看 {@code pos.getY()} 落在哪个高度带再决定基准纯度
 * （{@code WaterPurity.java:396-398}），随后才看水源/炼药锅。Sable 子层级上的方块坐标是 plot
 * 坐标（Y 在 0 附近），直接喂进去会命中错误的"高度带"，同一桶水在船上和在陆地上纯度过不同。</p>
 *
 * <p>修法：进函数前把 {@code pos} 用 {@link SableWorldPosition#projectBlock} 投到世界坐标；
 * 世界坐标幂等（非 Sable 方块原样返回），所以陆地上行为零变化。</p>
 *
 * <p><b>炼药锅例外（P2-2）</b>：{@code getBlockPurity} 对炼药锅走的是
 * {@code level.getBlockState(pos).getBlock() instanceof AbstractCauldronBlock} →
 * 读 {@code WaterPurity.BLOCK_PURITY} 属性（字节码 offset 0-89）。锅挂在 Sable 载具上时 {@code pos}
 * 是 plot 坐标，投影到世界后那里通常只是一片空气，YAT 于是完全绕过锅自己的 {@code BLOCK_PURITY}
 * 去走 Y 高度带，和 Jade 侧 {@code getDisplayPurity}（拿同一格读锅）给出两个答案。所以炼药锅一律
 * 原样传 {@code pos}；只有非炼药锅的非流动水（水源 / 空气 / 其他方块）才投影。判断前先过
 * {@code ChunkSource#getChunkNow}（只读已加载区块、绝不建票加载），读不到就当不是锅、保持原投影。</p>
 *
 * <h2>2. 野生流动水按"上游水源"继承纯度（M3）</h2>
 * <p>YAT 原本对非水源流动水做 {@code purity + RUNNING_WATER_PURIFICATION_AMOUNT}（+1），
 * 于是深处过滤水被地表脏水瀑布汇入后反而"越流越干净"。新口径（
 * {@link FlowingWaterPurityResolver}）：非水源水不看自己的 y、也不加 +1，而是沿
 * {@code FlowingFluid#getNewLiquid} 的上游图找所有可达水源，取最脏的一档（{@code min}）；
 * 玩家截断脏水瀑布后，那批格子立刻不再是上游，纯度当 tick 回到干净档。</p>
 *
 * <p><b>三个入口一次覆盖、且不重复包</b>（{@code javap -p -c} 对
 * {@code YetAnotherThirst-neoforge-1.21-1.5.2.jar} 核实）：</p>
 * <ul>
 *   <li>{@code public static int getBlockPurity(Level, BlockPos)} —— 自带一份内联的
 *       "Y 带 + 流动水 +1"，并在炼药锅 {@code BLOCK_PURITY == 0} 时写回默认值（服务端）；
 *       本处用 {@link WrapMethod} 包住，<b>无覆盖的非流动水走原方法</b>（含写回）。</li>
 *   <li>{@code private static int getOpenWaterPurity(Level, BlockPos)} —— 只读版，
 *       给 {@code getDisplayPurity} 用；这里 HEAD 注入，拦截流动水和锁档水源。</li>
 *   <li>{@code public static int getDisplayPurity(Level, BlockPos)} —— 炼药锅分支自己读方块态，
 *       其余分支 {@code invokestatic getOpenWaterPurity}（字节码 offset 58-63）。
 *       所以<b>包上面两个就等于包住它</b>：再包一次会让同一格被解析两次，炼药锅那支还会因为
 *       二次投影读到世界里的空气。故这里刻意<b>不</b>包 {@code getDisplayPurity}。</li>
 * </ul>
 *
 * <p>只读性：{@code getDisplayPurity} 链路（Jade 每帧）绝不写世界——本类新增的两个分支
 * 只查流水图与已有区块附件，其内部只有
 * {@code getChunkNow} + 读取，没有任何 {@code setBlock}。</p>
 */
@Mixin(WaterPurity.class)
public abstract class WaterPurityBlockPosMixin {

    @WrapMethod(method = "getBlockPurity", remap = false, require = 1, allow = 1)
    private static int dimblend$projectSablePos(Level level, BlockPos pos, Operation<Integer> original) {
        int resolved = FlowingWaterPurityResolver.resolveFlowingWaterPurity(level, pos);
        if (resolved != FlowingWaterPurityResolver.NOT_FLOWING_WATER) {
            return resolved;
        }
        if (level == null || pos == null) {
            return original.call(level, pos);
        }
        // 炼药锅必须拿原始坐标调用：锅在载具上时那是 plot 坐标，投影到世界会读到空气，
        // 把 BLOCK_PURITY 绕过去；Jade 侧 getDisplayPurity 读的是同一格原始坐标，两边要同口径。
        if (FlowingWaterPurityResolver.isCauldronAt(level, pos)) {
            return original.call(level, pos);
        }
        int locked = WaterSourcePurityStore.lockedSource(level, pos);
        if (locked >= 0) return locked;
        return original.call(level, SableWorldPosition.projectBlock(level, pos));
    }

    @Inject(method = "getOpenWaterPurity", at = @At("HEAD"), cancellable = true,
            remap = false, require = 1, allow = 1)
    private static void dimblend$resolveFlowingWaterPurity(Level level, BlockPos pos,
                                                           CallbackInfoReturnable<Integer> cir) {
        int resolved = FlowingWaterPurityResolver.resolveFlowingWaterPurity(level, pos);
        if (resolved != FlowingWaterPurityResolver.NOT_FLOWING_WATER) {
            cir.setReturnValue(resolved);
            return;
        }
        int locked = WaterSourcePurityStore.lockedSource(level, pos);
        if (locked >= 0) {
            cir.setReturnValue(locked);
        }
    }
}
