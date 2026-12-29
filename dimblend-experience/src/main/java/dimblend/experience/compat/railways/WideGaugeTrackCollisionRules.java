package dimblend.experience.compat.railways;

import com.simibubi.create.content.trains.track.TrackShape;
import javax.annotation.Nullable;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * 批次 1229 N5（按玩家决策页确认口径）：
 * 宽轨（{@code WideGaugeTrackBlock} / {@code PhantomWideGaugeTrackBlock}）仅针对沿 X 轴延伸的
 * 轨道（{@code XO / TE / TW}）将原本非空的碰撞箱横向扩宽至三格（Z 轴 {@code [-16, 32]}），
 * 厚度与原碰撞箱保持一致；原本无碰撞箱（坡道、无碰撞基底等）与其他朝向保持原样。
 */
public final class WideGaugeTrackCollisionRules {

    /** 默认轨道厚度：2 像素（与 {@code AllShapes.TRACK_COLLISION} 一致）。 */
    private static final double DEFAULT_THICKNESS_PX = 2.0D;
    /** 无碰撞宽轨包壳后的半砖厚度：8 像素（与 {@code CRShapes.BOTTOM_SLAB} 一致）。 */
    private static final double SLAB_THICKNESS_PX = 8.0D;

    private static final VoxelShape XO_2PX = Block.box(0.0D, 0.0D, -16.0D, 16.0D, DEFAULT_THICKNESS_PX, 32.0D);
    private static final VoxelShape XO_8PX = Block.box(0.0D, 0.0D, -16.0D, 16.0D, SLAB_THICKNESS_PX, 32.0D);

    private WideGaugeTrackCollisionRules() {
    }

    /** 仅沿 X 轴的轨道形状需要横向三格宽碰撞箱。 */
    public static boolean isXAxisTrack(@Nullable TrackShape shape) {
        return shape == TrackShape.XO || shape == TrackShape.TE || shape == TrackShape.TW;
    }

    /**
     * 仅在 {@code original} 非空且轨道沿 X 轴时扩宽至三格并保持原始厚度；其余情形原样返回。
     */
    public static VoxelShape expandIfNonEmpty(@Nullable VoxelShape original, @Nullable TrackShape shape) {
        if (original == null || original.isEmpty() || !isXAxisTrack(shape)) {
            return original == null ? Shapes.empty() : original;
        }
        double minY = original.min(Direction.Axis.Y) * 16.0D;
        double maxY = original.max(Direction.Axis.Y) * 16.0D;
        if (Math.abs(minY) < 1.0e-4D) {
            if (Math.abs(maxY - DEFAULT_THICKNESS_PX) < 1.0e-4D) {
                return XO_2PX;
            }
            if (Math.abs(maxY - SLAB_THICKNESS_PX) < 1.0e-4D) {
                return XO_8PX;
            }
        }
        return Block.box(0.0D, minY, -16.0D, 16.0D, maxY, 32.0D);
    }
}
