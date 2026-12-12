package dimblend.experience.compat.create;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;

/**
 * Sable 子层级上 {@code OpenEndedPipe} 的“可达输出位置是否已加载”鸭子接口（2026-12-12）。
 *
 * <p><b>为什么放在 {@code compat.create} 而不是 {@code mixin.*}：</b>{@code AGENTS.md} 规定
 * mixin 声明的包内只放 mixin 类与插件类——{@code OpenEndedPipe$OpenEndFluidHandler} 的 mixin 要
 * 从<b>包外</b>引用这个接口（内层 handler 读的是外层的 {@code outputPos}），接口若落在 mixin 包内，
 * 类加载期就是 {@code IllegalClassLoadError}。这里放普通包，两个 mixin 都只做实现/调用。</p>
 *
 * <p><b>语义：</b>把 Create 的 {@code if (!world.isLoaded(outputPos)) return} 早退判断，换成
 * “先把管子面坐标（子层级 plot 坐标）投影成当前世界坐标，再判那个世界坐标是否加载”。
 * 非子层级（含 sable 缺席）时逐字退化成原逻辑。</p>
 */
public interface OpenEndedPipeSableAccess {

    /**
     * @param level   调用点所属的世界（Create 四个调用点都先判过 {@code world != null}）
     * @param queried Create 原本要判加载的那个坐标（可能是被 Sable 改写成世界坐标的旧缓存）
     * @return 子层级内按当前位姿投影后的加载状态；子层级外等价于 {@code level.isLoaded(queried)}
     */
    boolean dimblend$isReachableOutputLoaded(Level level, BlockPos queried);
}
