package dimblend.block;

import dimblend.DimBlendRegistries;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.entity.TheEndGatewayBlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Gateway block entity for the warp gate. Keeps the starfield look and the vanilla NBT, drops the
 * spawn/cooldown beam, and owns its own type:
 * the vanilla {@code BlockEntityType.END_GATEWAY} rejects every block except
 * {@code Blocks.END_GATEWAY} in its ticking {@code isValidBlockState} check, which would
 * skip the ticker and spam the log.
 *
 * <p><b>No beam.</b> {@link WarpGateBlock#getTicker} returns {@code null}, so {@code age} never
 * advances and {@code teleportCooldown} stays {@code 0}. Vanilla's predicates are
 * {@code age < 200} and {@code teleportCooldown > 0}, so with a frozen {@code age} the renderer
 * would treat the gate as permanently spawning and draw the magenta beam forever. Both are forced
 * to {@code false}: the block only keeps its starfield cube, particles, light, collision and the
 * {@link dimblend.coop.WarpGateReturnHandler} teleport entry point.
 *
 * <p><b>Not final on purpose.</b> NeoForge's {@code BlockEntity#isValidBlockState} calls the virtual
 * {@code getType()}, so any construction (even in a plain unit test) resolves the registry holder.
 * A unit-test subclass can override only {@code getType()} to a vanilla type and still exercise the
 * real beam predicates; production always uses this class.
 */
public class WarpGateBlockEntity extends TheEndGatewayBlockEntity {
    public WarpGateBlockEntity(BlockPos pos, BlockState state) {
        super(pos, state);
    }

    @Override
    public BlockEntityType<?> getType() {
        return DimBlendRegistries.WARP_GATE_BE.get();
    }

    /**
     * The gate is a static corridor cross-section, not a gateway that is "opening": never draw the
     * spawn beam. See the class comment for why this cannot be left to the vanilla {@code age}.
     */
    @Override
    public boolean isSpawning() {
        return false;
    }

    /** Same for the cooldown beam; no ticker means the cooldown bookkeeping never runs at all. */
    @Override
    public boolean isCoolingDown() {
        return false;
    }

    /**
     * The inherited vanilla culling ({@code Block.shouldRenderFace}) drops every face
     * whose neighbor fully occludes it — including faces flush against the solid null
     * block wall and carved terrain, which left gaps in the starfield along the
     * cross-section's edges. Cull only faces shared with another gate cell instead, so
     * the starfield covers the whole exposed cross-section. Bonus: this is cheaper than
     * the per-frame occlusion-shape lookup it replaces, and particles (which reuse this
     * check) now only spawn on exposed faces.
     */
    @Override
    public boolean shouldRenderFace(Direction face) {
        if (this.level == null) {
            return face.getAxis() == Direction.Axis.Y;
        }
        return !this.level.getBlockState(this.getBlockPos().relative(face)).is(this.getBlockState().getBlock());
    }
}
