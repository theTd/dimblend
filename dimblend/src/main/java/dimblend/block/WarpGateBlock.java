package dimblend.block;

import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import dimblend.coop.WarpGateReturnHandler;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.EndGatewayBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.EntityCollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Warp gate: fills the railway corridor cross-section at region boundaries.
 *
 * Extends the vanilla end gateway, so it inherits the starfield block-entity look, the
 * portal particles, the light, and the unbreakable/no-drop properties. Players can
 * enter the block, and pedestrians return to their spawn using the server-side handler.
 *
 * <p>No beam and no block-entity ticker (2026-12-03): the gate is a static cross-section,
 * not a gateway that is "opening". {@link #getTicker} returns {@code null} on both sides and
 * {@link WarpGateBlockEntity} reports {@code isSpawning()/isCoolingDown() == false}, so the
 * renderer draws no spawn/cooldown beam. Starfield rendering, face culling, particles, light,
 * collision, the teleport entry point and old NBT all stay as they were, and vanilla end
 * gateways keep their own beam.
 *
 * Collision is split by the entity on {@link CollisionContext}, the same pattern as
 * scaffolding. Vanilla {@code CollisionContext.empty()} <em>is</em> an
 * {@link EntityCollisionContext} with a null entity (not a separate type), and
 * {@code BlockState.getCollisionShape(level, pos)} caches that empty-context result
 * for the 2-arg path Sable and Create trains use:
 * <ul>
 *   <li>null entity / empty context — empty. Sable {@code isSolid} and Create
 *       {@code ContraptionCollider} both see air;</li>
 *   <li>players and Create contraptions — empty;</li>
 *   <li>other entities — full cube on both client and server.</li>
 * </ul>
 * {@link dimblend.worldgen.WarpGatePassageGuard} stays as a clip/teleport safety net
 * and shares {@link #mayPass}.
 */
public final class WarpGateBlock extends EndGatewayBlock {
    public WarpGateBlock(BlockBehaviour.Properties properties) {
        super(properties);
    }

    @Override
    protected void entityInside(BlockState state, Level level, BlockPos pos, Entity entity) {
        if (!level.isClientSide && entity instanceof ServerPlayer player) {
            WarpGateReturnHandler.onPlayerTouchGate(player);
        }
    }

    @Override
    protected VoxelShape getCollisionShape(
            BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        Entity entity = context instanceof EntityCollisionContext entityContext
                ? entityContext.getEntity()
                : null;
        return collisionShapeFor(entity);
    }

    /**
     * {@code entity == null} covers {@link CollisionContext#empty()} and the 2-arg
     * {@code BlockState} collision cache. That path must stay empty so Sable's world
     * mesh does not bake the gate as solid.
     */
    static VoxelShape collisionShapeFor(@Nullable Entity entity) {
        return collisionShapeForType(entity == null ? null : entity.getClass());
    }

    static VoxelShape collisionShapeForType(@Nullable Class<? extends Entity> entityType) {
        return entityType == null || mayPassType(entityType) ? Shapes.empty() : Shapes.block();
    }

    public static boolean mayPass(Entity entity) {
        return mayPassType(entity.getClass());
    }

    private static boolean mayPassType(Class<? extends Entity> entityType) {
        return Player.class.isAssignableFrom(entityType) || AbstractContraptionEntity.class.isAssignableFrom(entityType);
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new WarpGateBlockEntity(pos, state);
    }

    /**
     * No ticker on either physical side. {@code portalTick} would advance {@code age} and the
     * 2400-tick cooldown block event, and {@code beamAnimationTick} would advance {@code age} on
     * the client — all three exist only to animate the gate beam, which this block must not draw
     * (see {@link WarpGateBlockEntity#isSpawning}). The entity traversal is handled by
     * {@link WarpGateReturnHandler} from {@link #entityInside}, not by the ticker.
     */
    @Nullable
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(
            Level level, BlockState state, BlockEntityType<T> blockEntityType) {
        return null;
    }

    @Override
    protected boolean isPathfindable(BlockState state, PathComputationType pathComputationType) {
        return false;
    }

    /**
     * End-gateway look without {@code noCollission()}: collision is decided per context
     * in {@link #getCollisionShape}. Suffocation and view-blocking stay off so clipping
     * into a cell does not black out the view or deal wall damage, and occlusion stays
     * off so the starfield faces are not culled as a solid cube.
     */
    public static BlockBehaviour.Properties createProperties() {
        return BlockBehaviour.Properties.of()
                .mapColor(MapColor.COLOR_BLACK)
                .noOcclusion()
                .isSuffocating((state, level, pos) -> false)
                .isViewBlocking((state, level, pos) -> false)
                .isValidSpawn((state, level, pos, type) -> false)
                .lightLevel(state -> 15)
                .strength(-1.0F, 3600000.0F)
                .noLootTable()
                .pushReaction(PushReaction.BLOCK);
    }
}
