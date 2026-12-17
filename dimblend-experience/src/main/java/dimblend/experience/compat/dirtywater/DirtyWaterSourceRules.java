package dimblend.experience.compat.dirtywater;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

/**
 * 世界水源纯度读取与脏水判定。
 *
 * <p>森罗物语茶壶（{@code kaleidoscope_cookery:teapot}）现在允许直接从世界水源盛取脏水
 * （{@code Purity = 0}）再烧成浑浊的热水壶，因此不再借 {@link #isDirtyWaterInReach} 拦截茶壶盛水，
 * 而是通过 {@link #readWorldWaterPurity} 读取该格水源的真实纯度并随壶保存。</p>
 */
public final class DirtyWaterSourceRules {

    /** 读取指定格世界水源的 YAT 纯度（0..3）；YAT 缺席时回退 0。 */
    public static int readWorldWaterPurity(Level level, BlockPos pos) {
        if (level == null || pos == null || !DirtyWaterCompat.purityAvailable()) {
            return 0;
        }
        int purity = DirtyWaterPurity.blockPurity(level, pos);
        return Math.max(0, Math.min(3, purity));
    }

    /** 玩家视线内（方块交互距离）的取水目标是否是脏水水源。 */
    public static boolean isDirtyWaterInReach(Level level, Player player) {
        if (!DirtyWaterCompat.purityAvailable()) {
            return false;
        }
        HitResult hit = player.pick(player.blockInteractionRange(), 1.0F, true);
        if (!(hit instanceof BlockHitResult blockHit) || hit.getType() != HitResult.Type.BLOCK) {
            return false;
        }
        BlockPos pos = blockHit.getBlockPos();
        FluidState fluid = level.getFluidState(pos);
        if (!fluid.is(Fluids.WATER) || !fluid.isSource()) {
            return false;
        }
        return DirtyWaterRules.isDirtyPurity(DirtyWaterPurity.blockPurity(level, pos));
    }

    private DirtyWaterSourceRules() {
    }
}
