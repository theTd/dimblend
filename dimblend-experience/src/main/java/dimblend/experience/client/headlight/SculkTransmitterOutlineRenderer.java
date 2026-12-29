package dimblend.experience.client.headlight;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dimblend.experience.compat.deeperdarker.SculkTransmitterBoundNetwork;
import dimblend.experience.compat.deeperdarker.SculkTransmitterBoundPayload;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.LevelEvent;

/**
 * 批次 1229 N10（玩家决策页追加）：被幽匿传讯器绑定的方块在玩家靠近时显示深蓝绿色（幽匿色）高亮框。
 *
 * <p>复用与 {@link SableLavaMeltOutlineRenderer} 相同的两趟线条管线（透视暗边 + 深测亮边）与
 * Sable 客户端插值 {@code renderPose(partialTick)}，列车行驶时边框紧密贴合方块、零抖动，
 * 且自动合并双箱两半；距离超过 {@value #MAX_VISIBLE_DISTANCE} 格后完全隐去。</p>
 */
public final class SculkTransmitterOutlineRenderer {

    /** 玩家走近到此距离（格）内开始显示深蓝绿色高亮框。 */
    public static final double MAX_VISIBLE_DISTANCE = 12.0D;
    /** 满亮距离（格）：以内满 alpha，8~12 格平滑淡出。 */
    public static final double FULL_ALPHA_DISTANCE = 8.0D;

    /** 深蓝绿色（幽匿系青蓝 #0B8B8E）。 */
    private static final float RED = 0.045F;
    private static final float GREEN = 0.545F;
    private static final float BLUE = 0.560F;

    private static final int MAX_BOXES = 256;
    private static final int CORNERS_PER_BOX = 8 * 3;
    private static final double INFLATE = 0.005D;

    private static final double[] PROJECTED = new double[MAX_BOXES * CORNERS_PER_BOX];
    private static final float[] BOX_ALPHA = new float[MAX_BOXES];

    private static boolean initialized;
    private static ResourceLocation syncedDimension;
    private static long[] syncedPositions = new long[0];

    private SculkTransmitterOutlineRenderer() {
    }

    public static void initialize() {
        if (initialized) {
            return;
        }
        initialized = true;
        SculkTransmitterBoundNetwork.RECEIVER.install(SculkTransmitterOutlineRenderer::accept);
        NeoForge.EVENT_BUS.addListener((RenderLevelStageEvent event) -> {
            if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) {
                render(event);
            }
        });
        NeoForge.EVENT_BUS.addListener((LevelEvent.Unload event) -> {
            if (event.getLevel() == Minecraft.getInstance().level) {
                clear();
            }
        });
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> clear());
    }

    /** 根据与相机的距离和当前时间计算高亮框透明度（超出 12 格为 0）。 */
    public static float proximityAlpha(double distanceBlocks, double timeTicks) {
        if (!Double.isFinite(distanceBlocks) || distanceBlocks > MAX_VISIBLE_DISTANCE) {
            return 0.0F;
        }
        float distanceFactor = distanceBlocks <= FULL_ALPHA_DISTANCE
                ? 1.0F
                : (float) ((MAX_VISIBLE_DISTANCE - distanceBlocks) / (MAX_VISIBLE_DISTANCE - FULL_ALPHA_DISTANCE));
        float pulse = 0.80F + 0.16F * (float) Math.sin(timeTicks * (Math.PI / 20.0D));
        return Math.max(0.0F, Math.min(1.0F, distanceFactor * pulse));
    }

    static void accept(SculkTransmitterBoundPayload payload) {
        if (payload == null) {
            return;
        }
        syncedDimension = payload.dimension();
        syncedPositions = payload.packedPositions() == null ? new long[0] : payload.packedPositions();
    }

    static void clear() {
        syncedDimension = null;
        syncedPositions = new long[0];
    }

    private static void render(RenderLevelStageEvent event) {
        if (syncedPositions.length == 0) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        ClientLevel level = minecraft.level;
        if (level == null || syncedDimension == null || !syncedDimension.equals(level.dimension().location())) {
            return;
        }
        Vec3 camera = event.getCamera().getPosition();
        float partialTick = event.getCamera().getPartialTickTime();
        double timeTicks = level.getGameTime() + partialTick;
        boolean sableLoaded = ModList.get().isLoaded("sable");

        int boxes = collect(level, camera, partialTick, timeTicks, sableLoaded);
        if (boxes == 0) {
            return;
        }

        PoseStack.Pose pose = event.getPoseStack().last();
        MultiBufferSource.BufferSource buffers = minecraft.renderBuffers().bufferSource();

        VertexConsumer seeThrough = buffers.getBuffer(LavaOutlineRenderTypes.SEE_THROUGH_LINES);
        emitBoxes(seeThrough, pose, boxes, camera, 0.35F);
        buffers.endBatch(LavaOutlineRenderTypes.SEE_THROUGH_LINES);

        VertexConsumer depthTested = buffers.getBuffer(RenderType.lines());
        emitBoxes(depthTested, pose, boxes, camera, 1.0F);
        buffers.endBatch(RenderType.lines());

        LavaOutlineRenderTypes.restoreStageTarget();
    }

    private static int collect(
            ClientLevel level, Vec3 camera, float partialTick, double timeTicks, boolean sableLoaded) {
        int boxes = 0;
        Set<Long> drawnDoublePartner = new HashSet<>();
        for (long packed : syncedPositions) {
            if (boxes >= MAX_BOXES) {
                break;
            }
            if (drawnDoublePartner.contains(packed)) {
                continue;
            }
            BlockPos pos = BlockPos.of(packed);
            double minX = pos.getX() - INFLATE;
            double minY = pos.getY() - INFLATE;
            double minZ = pos.getZ() - INFLATE;
            double maxX = pos.getX() + 1.0D + INFLATE;
            double maxY = pos.getY() + 1.0D + INFLATE;
            double maxZ = pos.getZ() + 1.0D + INFLATE;

            BlockState state = level.getBlockState(pos);
            if (state.getBlock() instanceof ChestBlock && state.hasProperty(ChestBlock.TYPE)
                    && state.getValue(ChestBlock.TYPE) != ChestType.SINGLE) {
                BlockPos other = pos.relative(ChestBlock.getConnectedDirection(state));
                drawnDoublePartner.add(other.asLong());
                minX = Math.min(minX, other.getX() - INFLATE);
                minZ = Math.min(minZ, other.getZ() - INFLATE);
                maxX = Math.max(maxX, other.getX() + 1.0D + INFLATE);
                maxZ = Math.max(maxZ, other.getZ() + 1.0D + INFLATE);
            }

            Vec3 localCenter = new Vec3((minX + maxX) * 0.5D, (minY + maxY) * 0.5D, (minZ + maxZ) * 0.5D);
            Object subPose = sableLoaded ? SablePoseBridge.renderPoseFor(level, pos, partialTick) : null;
            Vec3 worldCenter = subPose != null
                    ? SablePoseBridge.transform(subPose, localCenter.x, localCenter.y, localCenter.z)
                    : localCenter;
            double dist = worldCenter.distanceTo(camera);
            float alpha = proximityAlpha(dist, timeTicks);
            if (alpha <= 0.01F) {
                continue;
            }

            int offset = boxes * CORNERS_PER_BOX;
            for (int corner = 0; corner < 8; corner++) {
                double x = (corner & 1) == 0 ? minX : maxX;
                double y = (corner & 2) == 0 ? minY : maxY;
                double z = (corner & 4) == 0 ? minZ : maxZ;
                Vec3 world = subPose != null ? SablePoseBridge.transform(subPose, x, y, z) : new Vec3(x, y, z);
                PROJECTED[offset++] = world.x;
                PROJECTED[offset++] = world.y;
                PROJECTED[offset++] = world.z;
            }
            BOX_ALPHA[boxes] = alpha;
            boxes++;
        }
        return boxes;
    }

    private static void emitBoxes(
            VertexConsumer consumer, PoseStack.Pose pose, int boxes, Vec3 camera, float alphaScale) {
        for (int box = 0; box < boxes; box++) {
            float alpha = BOX_ALPHA[box] * alphaScale;
            int base = box * CORNERS_PER_BOX;
            for (int a = 0; a < 8; a++) {
                for (int bit = 1; bit <= 4; bit <<= 1) {
                    int b = a ^ bit;
                    if (b < a) {
                        continue;
                    }
                    int from = base + a * 3;
                    int to = base + b * 3;
                    float nx = (float) (PROJECTED[to] - PROJECTED[from]);
                    float ny = (float) (PROJECTED[to + 1] - PROJECTED[from + 1]);
                    float nz = (float) (PROJECTED[to + 2] - PROJECTED[from + 2]);
                    consumer.addVertex(pose,
                                    (float) (PROJECTED[from] - camera.x),
                                    (float) (PROJECTED[from + 1] - camera.y),
                                    (float) (PROJECTED[from + 2] - camera.z))
                            .setColor(RED, GREEN, BLUE, alpha)
                            .setNormal(pose, nx, ny, nz);
                    consumer.addVertex(pose,
                                    (float) (PROJECTED[to] - camera.x),
                                    (float) (PROJECTED[to + 1] - camera.y),
                                    (float) (PROJECTED[to + 2] - camera.z))
                            .setColor(RED, GREEN, BLUE, alpha)
                            .setNormal(pose, nx, ny, nz);
                }
            }
        }
    }

    private static final class SablePoseBridge {
        private static Object renderPoseFor(ClientLevel level, BlockPos pos, float partialTick) {
            SubLevel sub = Sable.HELPER.getContaining(level, pos);
            if (sub instanceof ClientSubLevel clientSub && !clientSub.isRemoved()) {
                return clientSub.renderPose(partialTick);
            }
            return null;
        }

        private static Vec3 transform(Object poseObj, double x, double y, double z) {
            return ((Pose3dc) poseObj).transformPosition(new Vec3(x, y, z));
        }
    }
}
