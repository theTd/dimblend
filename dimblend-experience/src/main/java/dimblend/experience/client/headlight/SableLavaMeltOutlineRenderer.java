package dimblend.experience.client.headlight;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import dev.ryanhcode.sable.api.sublevel.ClientSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dimblend.experience.compat.sable.SableLavaMeltPayload;
import dimblend.experience.headlight.HeadlightLavaMath;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.LevelEvent;

/**
 * 正在被岩浆熔毁的载具方块红色外框：服务端同步 plot 格（{@link SableLavaMeltPayload}），
 * 客户端每帧按载具当帧 {@code renderPose(partialTick)} 把格盒 8 个角投影到世界空间再画线。
 *
 * <p><b>为什么不能复用 {@code HeadlightLavaHighlight} 的扫描。</b>外框完全来自服务端的进度表：
 * 客户端扫世界只能看到岩浆，看不到「哪一格正在累计进度、还差多久熔穿」。同步只发 plot 坐标
 * （全局存储坐标）与载具 UUID，不发服务端每 5 tick 采样的世界坐标——列车 20 m/s 时那个
 * 采样会有一格跳变，渲染锚点必须用客户端插值后的 pose。</p>
 *
 * <p><b>距离与上限。</b>按用户决策「跟随客户端有效渲染距离」：相机到格心的 3D 欧氏距离
 * &le; {@code options.getEffectiveRenderDistance() * 16}（与 {@code HeadlightCollector}
 * 对光源的口径一致），不再沿用旧岩浆外框的 64 格硬裁剪。单个载具的坐标表可能很大，
 * 绘制侧仍保留 1024 盒上限（等同 {@code HeadlightLavaMath.MAX_SURFACES} 的量级），
 * 防止一列车被大面积浇淋时把线批次撑爆。</p>
 *
 * <p><b>两趟绘制。</b>与 {@code HeadlightLavaHighlight} 同一套管线：先在
 * {@link LavaOutlineRenderTypes#SEE_THROUGH_LINES}（无深度测试、写主目标）上画
 * {@link HeadlightLavaMath#hiddenAlpha(float)} 的暗红边，再在 {@link RenderType#lines()}
 * 上画满 alpha 的深测边；被车体/地形挡住的边仍保留暗轮廓。两趟用的顶点完全同一份：先把
 * 可见盒的 8 个角投影进 {@link #PROJECTED}，再分别喂两个 consumer。
 * <b>顺序不能合并</b>——两个 {@link RenderType} 共用 {@code Minecraft} 里唯一的那个
 * {@code BufferBuilder}，在第一个 pass {@code endBatch} 之前调第二个 {@code getBuffer}
 * 会关掉前一个 builder（{@code IllegalStateException: Not building!}）。颜色是警示红
 * （1.0, 0.15, 0.15），alpha 用 {@link HeadlightLavaMath#alpha(double)} 的 1 Hz 脉冲
 * （与岩浆外框同节拍，避免两种描边各闪各的）。</p>
 *
 * <p><b>与探照灯的关系。</b>熔毁警示与车灯开关无关：只要服务端同步了熔毁中方块就画，
 * 车灯关着也画。注册点跟着 {@code HeadlightRenderer}（sable + veil 门控）走，接收器由
 * {@code DimBlendClient} 在客户端 setup 里安装；断线 / 换维度时 {@code HeadlightRenderer#reset}
 * 调 {@link #clear()} 清表。</p>
 */
public final class SableLavaMeltOutlineRenderer {

    private static boolean initialized;

    /** 独立于车灯/Veil/Iris 初始化：只要 Sable 在场即接管 S2C 熔毁红框绘制。 */
    public static void initialize() {
        if (initialized) {
            return;
        }
        initialized = true;
        dimblend.experience.compat.sable.SableLavaMeltNetwork.RECEIVER
                .install(SableLavaMeltOutlineRenderer::accept);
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

    /** 单帧最多画的熔毁格数（每格 12 条边 = 24 个顶点）。 */
    private static final int MAX_BOXES = 1024;

    /** 一个盒的投影角点数 × 坐标分量数。 */
    private static final int CORNERS_PER_BOX = 8 * 3;

    /**
     * 本帧可见盒的世界空间角点（盒优先、再 8 角、每角 x/y/z）。
     *
     * <p>两趟绘制必须共用同一份投影结果：{@code SEE_THROUGH_LINES} 与 {@code RenderType.lines()}
     * 共用同一个 {@code BufferBuilder}，第一趟没 {@code endBatch} 之前拿不到第二个 consumer，
     * 所以角点先落进这个静态缓冲，再分别写两遍。按 {@link #MAX_BOXES} 一次分配、每帧只改写用到的
     * 前缀，绘制期零分配。</p>
     */
    private static final double[] PROJECTED = new double[MAX_BOXES * CORNERS_PER_BOX];

    /** 格盒外扩（格）：避免线框与方块面共面时 z-fighting。 */
    private static final double INFLATE = 0.004;

    /** 警示红（与岩浆外框的暖橙区分）。 */
    private static final float RED = 1.0F;
    private static final float GREEN = 0.15F;
    private static final float BLUE = 0.15F;

    /** 载具 UUID → 正在熔毁的 plot 格（已按服务端排序，客户端只读）。 */
    private static final Map<UUID, long[]> MELTING = new HashMap<>();

    /** 网络接收器（由客户端 setup 安装；同一 tick 的多个包按到达顺序覆盖，集合是最新快照）。 */
    static void accept(SableLavaMeltPayload payload) {
        if (payload == null) {
            return;
        }
        if (payload.isEmpty()) {
            MELTING.remove(payload.subLevelId());
        } else {
            MELTING.put(payload.subLevelId(), payload.plotBlockPositions());
        }
    }

    /** 在 {@code AFTER_TRANSLUCENT_BLOCKS} 调用；与车灯开关无关。 */
    static void render(RenderLevelStageEvent event) {
        if (MELTING.isEmpty()) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        ClientLevel level = minecraft.level;
        if (level == null) {
            return;
        }
        ClientSubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null) {
            return;
        }
        Vec3 camera = event.getCamera().getPosition();
        double drawDistance = minecraft.options.getEffectiveRenderDistance() * 16.0;
        double drawDistanceSqr = drawDistance * drawDistance;
        float partialTick = event.getCamera().getPartialTickTime();
        float alpha = HeadlightLavaMath.alpha(level.getGameTime() + partialTick);
        float hiddenAlpha = HeadlightLavaMath.hiddenAlpha(alpha);
        PoseStack.Pose pose = event.getPoseStack().last();
        // 先收集可见盒、再按 pass 绘制：两个线 {@code RenderType} 共用 Minecraft 里唯一的
        // {@code BufferBuilder}，第一趟未 endBatch 就 getBuffer 第二个会关掉前一个 builder
        // （IllegalStateException: Not building!），所以投影与写顶点必须分成两段。
        int boxes = collect(container, camera, drawDistanceSqr, partialTick);
        if (boxes == 0) {
            return;
        }
        MultiBufferSource.BufferSource buffers = minecraft.renderBuffers().bufferSource();
        // 第一趟：无深度测试的暗红底边，挡在车体/地形后的部分仍留轮廓。
        VertexConsumer seeThrough = buffers.getBuffer(LavaOutlineRenderTypes.SEE_THROUGH_LINES);
        emitBoxes(seeThrough, pose, boxes, camera, hiddenAlpha);
        buffers.endBatch(LavaOutlineRenderTypes.SEE_THROUGH_LINES);
        // 第二趟：深测的满 alpha 边，可见段覆亮同一批线段。
        VertexConsumer depthTested = buffers.getBuffer(RenderType.lines());
        emitBoxes(depthTested, pose, boxes, camera, alpha);
        buffers.endBatch(RenderType.lines());
        // 与 HeadlightLavaHighlight 同款收尾：vanilla line 的 clear 会重绑主目标，把半透明层
        // 自己的目标还回去，后续同阶段的 clear/绘制才看到它们预期的状态。
        LavaOutlineRenderTypes.restoreStageTarget();
    }

    /**
     * 把本帧所有可见熔毁盒的角点投影进 {@link #PROJECTED}，返回盒数（&le; {@link #MAX_BOXES}）。
     * 只做投影与距离裁剪，不碰任何 {@code VertexConsumer}。
     */
    private static int collect(ClientSubLevelContainer container, Vec3 camera, double drawDistanceSqr,
            float partialTick) {
        int boxes = 0;
        for (Map.Entry<UUID, long[]> entry : MELTING.entrySet()) {
            if (boxes >= MAX_BOXES) {
                break;
            }
            SubLevel subLevel = container.getSubLevel(entry.getKey());
            if (!(subLevel instanceof ClientSubLevel clientSubLevel)) {
                continue;
            }
            var subLevelPose = clientSubLevel.renderPose(partialTick);
            for (long packed : entry.getValue()) {
                if (boxes >= MAX_BOXES) {
                    break;
                }
                BlockPos plotPos = BlockPos.of(packed);
                Vec3 center = subLevelPose.transformPosition(
                        new Vec3(plotPos.getX() + 0.5D, plotPos.getY() + 0.5D, plotPos.getZ() + 0.5D));
                if (center.distanceToSqr(camera) > drawDistanceSqr) {
                    continue;
                }
                projectCorners(subLevelPose, plotPos, PROJECTED, boxes * CORNERS_PER_BOX);
                boxes++;
            }
        }
        return boxes;
    }

    /** 对所有已投影的盒写边（每盒 {@link #CORNERS_PER_BOX} 个 double）。 */
    private static void emitBoxes(VertexConsumer consumer, PoseStack.Pose pose, int boxes, Vec3 camera,
            float alpha) {
        for (int box = 0; box < boxes; box++) {
            emitEdges(consumer, pose, PROJECTED, box * CORNERS_PER_BOX, camera, alpha);
        }
    }

    /** 把 plot 格盒（外扩 {@link #INFLATE}）的 8 个角投影进世界空间，写在 {@code out[offset..]}。 */
    private static void projectCorners(Pose3dc pose, BlockPos pos, double[] out, int offset) {
        double x0 = pos.getX() - INFLATE;
        double x1 = pos.getX() + 1.0D + INFLATE;
        double y0 = pos.getY() - INFLATE;
        double y1 = pos.getY() + 1.0D + INFLATE;
        double z0 = pos.getZ() - INFLATE;
        double z1 = pos.getZ() + 1.0D + INFLATE;
        int index = offset;
        for (int corner = 0; corner < 8; corner++) {
            double x = (corner & 1) == 0 ? x0 : x1;
            double y = (corner & 2) == 0 ? y0 : y1;
            double z = (corner & 4) == 0 ? z0 : z1;
            Vec3 world = transform(pose, x, y, z);
            out[index++] = world.x;
            out[index++] = world.y;
            out[index++] = world.z;
        }
    }

    /** 12 条边：每个角只向 x/y/z 三个正方向连一次（{@code b > a}），避免重复段。 */
    private static void emitEdges(VertexConsumer consumer, PoseStack.Pose pose, double[] corners, int base,
            Vec3 camera, float alpha) {
        for (int a = 0; a < 8; a++) {
            for (int bit = 1; bit <= 4; bit <<= 1) {
                int b = a ^ bit;
                if (b < a) {
                    continue;
                }
                int from = base + a * 3;
                int to = base + b * 3;
                float nx = (float) (corners[to] - corners[from]);
                float ny = (float) (corners[to + 1] - corners[from + 1]);
                float nz = (float) (corners[to + 2] - corners[from + 2]);
                appendVertex(consumer, pose, corners, from, nx, ny, nz, camera, alpha);
                appendVertex(consumer, pose, corners, to, nx, ny, nz, camera, alpha);
            }
        }
    }

    /** 与 {@code HeadlightLavaHighlight.Appender} 同口径：normal 是线段自身方向（不归一化）。 */
    private static void appendVertex(VertexConsumer consumer, PoseStack.Pose pose, double[] corners,
            int index, float nx, float ny, float nz, Vec3 camera, float alpha) {
        consumer.addVertex(pose,
                        (float) (corners[index] - camera.x),
                        (float) (corners[index + 1] - camera.y),
                        (float) (corners[index + 2] - camera.z))
                .setColor(RED, GREEN, BLUE, alpha)
                .setNormal(pose, nx, ny, nz);
    }

    private static Vec3 transform(Pose3dc pose, double x, double y, double z) {
        return pose.transformPosition(new Vec3(x, y, z));
    }

    /** 断线 / 换维度 / 熔毁特性关闭：丢掉所有外框数据。 */
    static void clear() {
        MELTING.clear();
    }

    private SableLavaMeltOutlineRenderer() {
    }
}
