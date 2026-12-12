package dimblend.experience.compat.create;

import dev.ryanhcode.sable.Sable;
import dimblend.experience.compat.sable.SableWorldPosition;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.neoforged.fml.ModList;

/**
 * Sable 子层级桥上给 Create {@code OpenEndedPipe} 用的小工具（2026-12-12）。
 *
 * <p>两个判断都走“先看 mod 在不在，再进嵌套类”，把 {@code dev.ryanhcode.sable.*}
 * 的类解析推迟到实际调用时刻：sable 缺席时本类可正常加载，不会在类加载期
 * {@code NoClassDefFoundError}（同 {@code SableWorldPosition} / {@code SableBlockMixin}
 * 的写法）。</p>
 */
public final class OpenEndedPipeSableOutput {

    /** {@code pos} 是否落在某个 Sable 子层级（plot）里。 */
    public static boolean inSubLevel(Level level, BlockPos pos) {
        if (level == null || pos == null || !ModList.get().isLoaded("sable")) {
            return false;
        }
        return SableHost.contains(level, pos);
    }

    /**
     * 把子层级内坐标投影成当前世界坐标；不在子层级或投影失败时返回原位。
     * 仅供 {@code OpenEndedPipeSableOutputPosMixin} 在 {@code isLoaded} 判定里用。
     */
    public static BlockPos projectBlock(Level level, BlockPos pos) {
        if (level == null || pos == null) {
            return pos;
        }
        BlockPos projected = SableWorldPosition.projectBlock(level, pos);
        return projected == null ? pos : projected;
    }

    /** 惰性解析 sable 类：只有 {@link #inSubLevel} 真的被调到（mod 在场）才会加载。 */
    private static final class SableHost {

        static boolean contains(Level level, BlockPos pos) {
            return Sable.HELPER.getContaining(level, pos) != null;
        }
    }

    private OpenEndedPipeSableOutput() {
    }
}
