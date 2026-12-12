package dimblend.client;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import dimblend.compat.GerminatorPulsePayload;
import dimblend.compat.VoidscapeGerminator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.OptionalDouble;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.LevelEvent;

/**
 * Voidscape 催熟机的绿色范围框：收到 {@link GerminatorPulsePayload} 起，在
 * {@code pos +/- 4} 到 {@code pos + 5}（也就是 9x9x9 的影响体积）上画一圈亮绿描边，
 * 保持 1 s 后消失（用户口径：施加成功后出现绿框、1 s、32 格内可见）。
 *
 * <p><b>为什么只用一个 RenderType、且只画一趟。</b>{@code Minecraft} 里只有一个
 * {@code BufferBuilder}：同一帧内先 {@code getBuffer(A)} 不 {@code endBatch} 又
 * {@code getBuffer(B)} 会把前一个 builder 关掉（{@code IllegalStateException: Not building!}）。
 * 这里干脆只建一条 {@code POSITION_COLOR_NORMAL} 的 LINES 管线、写完后立刻
 * {@code endBatch}，不玩「先画透视层再画深测层」的两趟——也就没有任何共享 builder 冲突。</p>
 *
 * <p><b>为什么不深测。</b>范围框的意义是「让人看到影响范围」，被地形/机器挡住的边也要在；
 * 所以用 {@code NO_DEPTH_TEST} + {@code COLOR_WRITE}（<b>不写深度</b>：本阶段后面还有
 * 粒子/天气要按原深度测试画，写脏深度会把它们切掉）。{@code outputState} 留空，
 * 于是顶点直接写进当阶段已绑定的目标，不需要（也不能）事后重绑。</p>
 *
 * <p><b>数据与生命周期。</b>按到达时刻记 {@link System#nanoTime()}（单调、不受
 * {@code gameTime} 锁时间影响），超过 1 s 的条目在下一帧丢掉；相机到机器中心 &gt; 32 格不画
 * （服务端只发 32 格，客户端再兜一道，防止传送/相机脱体时画在远处）。断线、换维度、
 * 客户端等级卸载全部清表。</p>
 */
public final class GerminatorOutlineRenderer {

    /** 绿框存活时长：1 s（用户口径）。 */
    public static final long DURATION_NANOS = 1_000_000_000L;

    /** 最后 250 ms 渐隐，避免「啪」一下消失。 */
    private static final long FADE_NANOS = 250_000_000L;

    /** 满亮度 alpha：半透，不遮住框里的方块。 */
    private static final float PEAK_ALPHA = 0.85F;

    /** 客户端侧可见距离（格），与服务端发包半径一致。 */
    private static final double CULL_DISTANCE = VoidscapeGerminator.PULSE_RADIUS;

    /** 亮绿：范围框唯一用色。 */
    private static final float RED = 0.20F;
    private static final float GREEN = 1.00F;
    private static final float BLUE = 0.35F;

    /**
     * 一条独立线管线：2 px、半透明、无剔除、<b>不深测也不写深度</b>，输出目标跟随当前阶段。
     * 与 {@code OilScannerChunkBorderRenderer.SEAM_LINES} 同构，只改了眼深度与线宽。
     */
    private static final RenderType OUTLINE = RenderType.create(
            "dimblend_germinator_outline",
            DefaultVertexFormat.POSITION_COLOR_NORMAL,
            VertexFormat.Mode.LINES,
            1536,
            RenderType.CompositeState.builder()
                    .setShaderState(RenderStateShard.RENDERTYPE_LINES_SHADER)
                    .setLineState(new RenderStateShard.LineStateShard(OptionalDouble.of(2.0D)))
                    .setTransparencyState(RenderStateShard.TRANSLUCENT_TRANSPARENCY)
                    .setDepthTestState(RenderStateShard.NO_DEPTH_TEST)
                    .setWriteMaskState(RenderStateShard.COLOR_WRITE)
                    .setCullState(RenderStateShard.NO_CULL)
                    .createCompositeState(false));

    /** 机器方块坐标 → 该次施加的 {@link System#nanoTime()}。主线程读写，无需同步。 */
    private static final Map<BlockPos, Long> PULSES = new HashMap<>();

    private GerminatorOutlineRenderer() {
    }

    /** 客户端 setup 调用一次：装包接收器 + 渲染/清理监听。 */
    public static void register() {
        GerminatorPulsePayload.setSink(GerminatorOutlineRenderer::accept);
        NeoForge.EVENT_BUS.addListener(GerminatorOutlineRenderer::onRenderLevelStage);
        NeoForge.EVENT_BUS.addListener(GerminatorOutlineRenderer::onLevelUnload);
        NeoForge.EVENT_BUS.addListener(GerminatorOutlineRenderer::onLoggingOut);
    }

    /** 同一个坐标再收到一次就重置计时（机器每 8 s 触发一次，不会叠框）。 */
    static void accept(BlockPos pos) {
        if (pos == null) {
            return;
        }
        PULSES.put(pos.immutable(), System.nanoTime());
    }

    /** 表里有东西就每帧走一遍；过期条目当场清掉。 */
    static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (PULSES.isEmpty() || event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        ClientLevel level = minecraft.level;
        if (level == null) {
            return;
        }
        Vec3 camera = event.getCamera().getPosition();
        long now = System.nanoTime();
        // 第一趟只做清扫与可见性统计：没有可见框时连 BufferSource 都不碰。
        int visible = 0;
        for (Iterator<Map.Entry<BlockPos, Long>> it = PULSES.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<BlockPos, Long> entry = it.next();
            if (expired(now, entry.getValue())) {
                it.remove();
                continue;
            }
            if (withinCull(entry.getKey(), camera)) {
                visible++;
            }
        }
        if (visible == 0) {
            return;
        }
        // 第二趟真正写顶点：单一 RenderType，写完立刻 endBatch。
        MultiBufferSource.BufferSource buffers = minecraft.renderBuffers().bufferSource();
        VertexConsumer vertices = buffers.getBuffer(OUTLINE);
        PoseStack.Pose pose = event.getPoseStack().last();
        for (Map.Entry<BlockPos, Long> entry : PULSES.entrySet()) {
            if (!withinCull(entry.getKey(), camera)) {
                continue;
            }
            emitBox(vertices, pose, camera, entry.getKey(), alpha(now - entry.getValue()));
        }
        buffers.endBatch(OUTLINE);
    }

    /** 存活判定（纯函数，便于单测口径）：负时长（时钟回拨）与超时都算过期。 */
    public static boolean expired(long now, long stamp) {
        long age = now - stamp;
        return age < 0L || age > DURATION_NANOS;
    }

    /** 满亮保持 {@link #DURATION_NANOS} - {@link #FADE_NANOS}，最后 250 ms 线性渐隐。 */
    static float alpha(long ageNanos) {
        if (ageNanos < 0L || ageNanos > DURATION_NANOS) {
            return 0.0F;
        }
        if (ageNanos <= DURATION_NANOS - FADE_NANOS) {
            return PEAK_ALPHA;
        }
        return PEAK_ALPHA * (float) (DURATION_NANOS - ageNanos) / (float) FADE_NANOS;
    }

    /** 相机到机器中心（不是到框最近的角）在 32 格内才画。 */
    private static boolean withinCull(BlockPos pos, Vec3 camera) {
        double dx = pos.getX() + 0.5D - camera.x;
        double dy = pos.getY() + 0.5D - camera.y;
        double dz = pos.getZ() + 0.5D - camera.z;
        return dx * dx + dy * dy + dz * dz <= CULL_DISTANCE * CULL_DISTANCE;
    }

    /** 立方体的 12 条边：从角 0 只向 x/y/z 三个正方向连一次（{@code b > a}），避免重复段。 */
    private static void emitBox(VertexConsumer vertices, PoseStack.Pose pose, Vec3 camera, BlockPos pos,
            float alpha) {
        double x0 = pos.getX() - VoidscapeGerminator.RADIUS;
        double y0 = pos.getY() - VoidscapeGerminator.RADIUS;
        double z0 = pos.getZ() - VoidscapeGerminator.RADIUS;
        double x1 = pos.getX() + VoidscapeGerminator.RADIUS + 1.0D;
        double y1 = pos.getY() + VoidscapeGerminator.RADIUS + 1.0D;
        double z1 = pos.getZ() + VoidscapeGerminator.RADIUS + 1.0D;
        for (int a = 0; a < 8; a++) {
            double ax = (a & 1) == 0 ? x0 : x1;
            double ay = (a & 2) == 0 ? y0 : y1;
            double az = (a & 4) == 0 ? z0 : z1;
            for (int bit = 1; bit <= 4; bit <<= 1) {
                int b = a ^ bit;
                if (b < a) {
                    continue;
                }
                double bx = (b & 1) == 0 ? x0 : x1;
                double by = (b & 2) == 0 ? y0 : y1;
                double bz = (b & 4) == 0 ? z0 : z1;
                float nx = (float) (bx - ax);
                float ny = (float) (by - ay);
                float nz = (float) (bz - az);
                vertex(vertices, pose, camera, ax, ay, az, nx, ny, nz, alpha);
                vertex(vertices, pose, camera, bx, by, bz, nx, ny, nz, alpha);
            }
        }
    }

    /** 顶点一律相机相对：{@code PoseStack} 在这一阶段就是相机空间。 */
    private static void vertex(VertexConsumer vertices, PoseStack.Pose pose, Vec3 camera, double x, double y,
            double z, float nx, float ny, float nz, float alpha) {
        vertices.addVertex(pose,
                        (float) (x - camera.x),
                        (float) (y - camera.y),
                        (float) (z - camera.z))
                .setColor(RED, GREEN, BLUE, alpha)
                .setNormal(pose, nx, ny, nz);
    }

    private static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel().isClientSide()) {
            PULSES.clear();
        }
    }

    private static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        PULSES.clear();
    }
}
