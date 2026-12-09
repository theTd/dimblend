package dimblend.blocks.compat.create.pullswitch;

import java.util.EnumMap;
import java.util.Map;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.simibubi.create.foundation.blockEntity.behaviour.ValueBoxTransform;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

public final class PullRingSwitchFrequencySlot extends ValueBoxTransform.Dual {
    private static final double PLATE_BOTTOM = 12.5 / 16;
    private static final double BASE_UNDERSIDE = 13.0 / 16;
    private static final double HALF_WIDTH = 2.0 / 16;
    private static final double EDGE_TOLERANCE = 1.0e-5;
    private static final Map<Direction, VoxelShape> PLATES = new EnumMap<>(Direction.class);

    static {
        for (Direction facing : Direction.Plane.HORIZONTAL) {
            PLATES.put(facing, Shapes.or(plate(center(facing, true)), plate(center(facing, false))));
        }
    }

    public PullRingSwitchFrequencySlot(boolean first) {
        super(first);
    }

    public static VoxelShape pickingShape(BlockState state) {
        return PLATES.get(state.getValue(PullRingSwitchBlock.FACING));
    }

    private static Vec3 center(Direction facing, boolean first) {
        double distance = (first ? 3.5 : -3.5) / 16;
        return new Vec3(0.5 + facing.getStepX() * distance, PLATE_BOTTOM, 0.5 + facing.getStepZ() * distance);
    }

    private static VoxelShape plate(Vec3 center) {
        return Shapes.box(center.x - HALF_WIDTH, PLATE_BOTTOM, center.z - HALF_WIDTH,
                center.x + HALF_WIDTH, BASE_UNDERSIDE, center.z + HALF_WIDTH);
    }

    @Override
    public Vec3 getLocalOffset(LevelAccessor level, BlockPos pos, BlockState state) {
        return center(state.getValue(PullRingSwitchBlock.FACING), isFirst());
    }

    @Override
    public void rotate(LevelAccessor level, BlockPos pos, BlockState state, PoseStack poseStack) {
        poseStack.mulPose(Axis.YN.rotationDegrees(PullRingSwitchBlock.modelYaw(state)));
        poseStack.mulPose(Axis.XP.rotationDegrees(270));
    }

    @Override
    public boolean testHit(LevelAccessor level, BlockPos pos, BlockState state, Vec3 localHit) {
        Vec3 center = getLocalOffset(level, pos, state);
        return localHit.y >= PLATE_BOTTOM - EDGE_TOLERANCE && localHit.y <= BASE_UNDERSIDE + EDGE_TOLERANCE
                && Math.abs(localHit.x - center.x) <= HALF_WIDTH + EDGE_TOLERANCE
                && Math.abs(localHit.z - center.z) <= HALF_WIDTH + EDGE_TOLERANCE;
    }
}
