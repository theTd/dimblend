package dimblend.experience.compat.hopper;

import java.util.List;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.vehicle.MinecartHopper;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.phys.AABB;

/**
 * 「这一格是不是一个漏斗」的世界查询（2026-11-29），供 {@code HopperBlockEntityTransferMixin} 用。
 *
 * <p>放在普通包里而不是 mixin 包里：mixin 包只允许放 mixin 类与插件类
 * （仓库 {@code AGENTS.md} 的硬规则，反例见 commit {@code 13d397b}）。
 * 判定口径本身在 {@link HopperTransferRules}（纯谓词、可单测），本类只负责取世界状态。</p>
 *
 * <p>先查方块（{@code instanceof HopperBlock} 覆盖原版与所有 {@code HopperBlock} 子类），
 * 调用方在方块命中后应跳过实体查询；查矿车只在那一格（{@code new AABB(pos)}，1×1×1）里找
 * 存活的 {@link MinecartHopper}。</p>
 */
public final class HopperTargetProbe {

    /** 该格的方块是否为 {@code HopperBlock}（含所有子类）。 */
    public static boolean isHopperBlockAt(Level level, BlockPos pos) {
        return level.getBlockState(pos).getBlock() instanceof HopperBlock;
    }

    /** 该格是否有存活的漏斗矿车。只在方块不是漏斗时调用，省掉一次实体查询。 */
    public static boolean hasHopperMinecartAt(Level level, BlockPos pos) {
        List<MinecartHopper> minecarts = level.getEntitiesOfClass(MinecartHopper.class, new AABB(pos));
        for (MinecartHopper minecart : minecarts) {
            if (minecart.isAlive()) {
                return true;
            }
        }
        return false;
    }

    private HopperTargetProbe() {
    }
}
