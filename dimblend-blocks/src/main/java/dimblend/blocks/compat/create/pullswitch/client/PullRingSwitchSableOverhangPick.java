package dimblend.blocks.compat.create.pullswitch.client;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3d;
import dev.ryanhcode.sable.companion.math.JOMLConversion;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

final class PullRingSwitchSableOverhangPick {
    // A full block in every world direction covers the 14px overhang even on rotated plots.
    private static final double QUERY_MARGIN = 1.0;

    private PullRingSwitchSableOverhangPick() {
    }

    static Vec3 eyePosition(Entity camera, float partialTick) {
        return Sable.HELPER.getEyePositionInterpolated(camera, partialTick);
    }

    static boolean isInMainLevel(ClientLevel level, BlockPos pos) {
        return Sable.HELPER.getContaining(level, pos) == null;
    }

    static Vec3 toWorld(ClientLevel level, Vec3 point, float partialTick) {
        if (Sable.HELPER.getContaining(level, point) instanceof ClientSubLevel subLevel) {
            return JOMLConversion.toMojang(subLevel.renderPose(partialTick).transformPosition(JOMLConversion.toJOML(point)));
        }
        return point;
    }

    static void scanSubLevels(ClientLevel level, Vec3 start, Vec3 end, float partialTick,
            PullRingSwitchOverhangPick.BestHit best) {
        SubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null || !container.hasSubLevels()) {
            return;
        }

        AABB bounds = new AABB(start, end).inflate(QUERY_MARGIN);
        BoundingBox3d query = new BoundingBox3d(new Vec3(bounds.minX, bounds.minY, bounds.minZ),
                new Vec3(bounds.maxX, bounds.maxY, bounds.maxZ));
        for (SubLevel sub : container.queryIntersecting(query)) {
            if (!(sub instanceof ClientSubLevel clientSubLevel) || clientSubLevel.isRemoved()) {
                continue;
            }
            Pose3dc pose = clientSubLevel.renderPose(partialTick);
            Vec3 localStart = JOMLConversion.toMojang(pose.transformPositionInverse(JOMLConversion.toJOML(start)));
            Vec3 localEnd = JOMLConversion.toMojang(pose.transformPositionInverse(JOMLConversion.toJOML(end)));
            PullRingSwitchOverhangPick.scan(level, localStart, localEnd,
                    point -> JOMLConversion.toMojang(pose.transformPosition(JOMLConversion.toJOML(point))),
                    pos -> Sable.HELPER.getContaining(level, pos) == clientSubLevel, best);
        }
    }
}
