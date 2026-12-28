package dimblend.blocks.power.client.solar;

import org.jetbrains.annotations.Nullable;

import com.simibubi.create.foundation.block.connected.CTSpriteShiftEntry;
import com.simibubi.create.foundation.block.connected.SimpleCTBehaviour;

import dimblend.blocks.power.solar.SolarPanelBlock;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 光伏发电板顶面的连通纹理行为：
 * <ul>
 *   <li>只有 {@code Direction.UP} 返回 {@link SolarPanelCT#TOP}，其余面返回 {@code null}——
 *       {@code CTModel} 只在贴图与 shift 的 {@code getOriginal()} 相等时替换，顶面贴图才会被连接；</li>
 *   <li>连接判定：两者都是光伏发电板且同 Y（联排只在同水平层连通，上下层不连）。</li>
 * </ul>
 */
public final class SolarPanelCTBehaviour extends SimpleCTBehaviour {
    public SolarPanelCTBehaviour() {
        super(SolarPanelCT.TOP);
    }

    @Nullable
    @Override
    public CTSpriteShiftEntry getShift(BlockState state, Direction direction, @Nullable TextureAtlasSprite sprite) {
        return direction == Direction.UP ? shift : null;
    }

    @Override
    public boolean connectsTo(BlockState state, BlockState other, BlockAndTintGetter reader, BlockPos pos,
            BlockPos otherPos, Direction face) {
        if (face != Direction.UP) {
            return false;
        }
        return state.getBlock() instanceof SolarPanelBlock
                && other.getBlock() instanceof SolarPanelBlock
                && pos.getY() == otherPos.getY();
    }
}