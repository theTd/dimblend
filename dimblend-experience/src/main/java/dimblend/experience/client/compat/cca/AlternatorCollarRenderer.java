package dimblend.experience.client.compat.cca;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mrh0.createaddition.blocks.alternator.AlternatorBlockEntity;
import com.mrh0.createaddition.index.CABlockEntities;
import com.simibubi.create.content.kinetics.base.DirectionalKineticBlock;
import dev.engine_room.flywheel.api.visual.BlockEntityVisual;
import dev.engine_room.flywheel.api.visualization.BlockEntityVisualizer;
import dev.engine_room.flywheel.api.visualization.VisualizationContext;
import dev.engine_room.flywheel.api.visualization.VisualizerRegistry;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 交流发电机贴装在物理转向架上时的黄铜套环渲染助手（2026-12-28，Item 8 / 2026-12-29 B5）。
 *
 * <p>由 {@code AlternatorCollarKineticRendererMixin} 在 {@code KineticBlockEntityRenderer#renderSafe}
 * 返回点统一调用 {@link #renderCollarIfMounted}，在 CCA 原渲染之上追加局部坐标
 * [4..12, 0..1, 4..12] 的黄铜套环（顶面 + 四侧面，纹理 {@code create:textures/block/brass_block.png}）。</p>
 *
 * <p>Flywheel 兼容（CCA 1.5.10 字节码核实）：CCA 的 {@code CABlockEntities.ALTERNATOR}
 * 注册了 {@code skipVanillaRender = true} 的 {@code SHAFT_HALF} 视觉。{@link #registerVisualizer()}
 * 在客户端启动阶段包装既有 {@link BlockEntityVisualizer}，令 {@code skipVanillaRender} 返回
 * {@code false}：Flywheel 开启时由 Flywheel 绘制旋转半轴、{@code KineticBlockEntityRenderer#renderSafe}
 * 早退后由混入补画套环；Flywheel 关闭或 Sable 子层级回退时由同一返回点补画套环。</p>
 */
public final class AlternatorCollarRenderer {

    private static final ResourceLocation BRASS_TEXTURE =
            ResourceLocation.fromNamespaceAndPath("create", "textures/block/brass_block.png");
    private static final ResourceLocation PHYSICS_BOGEY_ID =
            ResourceLocation.fromNamespaceAndPath("simurail", "physics_bogey");
    private static final float LO = 4.0F / 16.0F;
    private static final float HI = 12.0F / 16.0F;
    private static final float BOTTOM = 0.001F;
    private static final float TOP = 1.0F / 16.0F + 0.001F;
    private static final float UV_DELTA = 0.5F;
    private static final float SIDE_V_MAX = UV_DELTA + (1.0F / 16.0F);

    private AlternatorCollarRenderer() {
    }

    /**
     * 包装 CCA 已注册的 Flywheel 视觉，关闭 {@code skipVanillaRender} 以便
     * {@code AlternatorCollarKineticRendererMixin} 在 Flywheel 启用时也能补画黄铜套环。
     */
    public static void registerVisualizer() {
        BlockEntityType<AlternatorBlockEntity> type = CABlockEntities.ALTERNATOR.get();
        BlockEntityVisualizer<? super AlternatorBlockEntity> original = VisualizerRegistry.getVisualizer(type);
        if (original == null) {
            return;
        }
        VisualizerRegistry.setVisualizer(type, new BlockEntityVisualizer<>() {
            @Override
            public BlockEntityVisual<? super AlternatorBlockEntity> createVisual(
                    VisualizationContext ctx, AlternatorBlockEntity blockEntity, float partialTick) {
                return original.createVisual(ctx, blockEntity, partialTick);
            }

            @Override
            public boolean skipVanillaRender(AlternatorBlockEntity blockEntity) {
                return false;
            }
        });
    }

    /**
     * 供 {@code AlternatorCollarKineticRendererMixin} 在 {@code KineticBlockEntityRenderer#renderSafe}
     * 返回点统一补绘黄铜套环：不受 Registrate 渲染器注册顺序覆盖，且 Flywheel 启用早退、
     * Sable 子层级独立通道与 Ponder 场景均稳定生效。
     */
    public static void renderCollarIfMounted(AlternatorBlockEntity be, PoseStack ms, MultiBufferSource buffer,
            int light, int overlay) {
        if (!shouldRenderCollar(be)) {
            return;
        }
        VertexConsumer consumer = buffer.getBuffer(RenderType.entityCutoutNoCull(BRASS_TEXTURE));
        PoseStack.Pose pose = ms.last();
        // 顶面 y = TOP，法线 +Y，CCW 绕序（NW -> SW -> SE -> NE，8×8 像素采样 brass_block 右下象限）
        vertex(consumer, pose, LO, TOP, LO, UV_DELTA, UV_DELTA, light, overlay, 0.0F, 1.0F, 0.0F);
        vertex(consumer, pose, LO, TOP, HI, UV_DELTA, 1.0F, light, overlay, 0.0F, 1.0F, 0.0F);
        vertex(consumer, pose, HI, TOP, HI, 1.0F, 1.0F, light, overlay, 0.0F, 1.0F, 0.0F);
        vertex(consumer, pose, HI, TOP, LO, 1.0F, UV_DELTA, light, overlay, 0.0F, 1.0F, 0.0F);
        // 北面 z = LO，法线 -Z（8×1 像素条）
        vertex(consumer, pose, HI, BOTTOM, LO, 1.0F, SIDE_V_MAX, light, overlay, 0.0F, 0.0F, -1.0F);
        vertex(consumer, pose, LO, BOTTOM, LO, UV_DELTA, SIDE_V_MAX, light, overlay, 0.0F, 0.0F, -1.0F);
        vertex(consumer, pose, LO, TOP, LO, UV_DELTA, UV_DELTA, light, overlay, 0.0F, 0.0F, -1.0F);
        vertex(consumer, pose, HI, TOP, LO, 1.0F, UV_DELTA, light, overlay, 0.0F, 0.0F, -1.0F);
        // 南面 z = HI，法线 +Z
        vertex(consumer, pose, LO, BOTTOM, HI, UV_DELTA, SIDE_V_MAX, light, overlay, 0.0F, 0.0F, 1.0F);
        vertex(consumer, pose, HI, BOTTOM, HI, 1.0F, SIDE_V_MAX, light, overlay, 0.0F, 0.0F, 1.0F);
        vertex(consumer, pose, HI, TOP, HI, 1.0F, UV_DELTA, light, overlay, 0.0F, 0.0F, 1.0F);
        vertex(consumer, pose, LO, TOP, HI, UV_DELTA, UV_DELTA, light, overlay, 0.0F, 0.0F, 1.0F);
        // 西面 x = LO，法线 -X
        vertex(consumer, pose, LO, BOTTOM, LO, UV_DELTA, SIDE_V_MAX, light, overlay, -1.0F, 0.0F, 0.0F);
        vertex(consumer, pose, LO, BOTTOM, HI, 1.0F, SIDE_V_MAX, light, overlay, -1.0F, 0.0F, 0.0F);
        vertex(consumer, pose, LO, TOP, HI, 1.0F, UV_DELTA, light, overlay, -1.0F, 0.0F, 0.0F);
        vertex(consumer, pose, LO, TOP, LO, UV_DELTA, UV_DELTA, light, overlay, -1.0F, 0.0F, 0.0F);
        // 东面 x = HI，法线 +X
        vertex(consumer, pose, HI, BOTTOM, HI, 1.0F, SIDE_V_MAX, light, overlay, 1.0F, 0.0F, 0.0F);
        vertex(consumer, pose, HI, BOTTOM, LO, UV_DELTA, SIDE_V_MAX, light, overlay, 1.0F, 0.0F, 0.0F);
        vertex(consumer, pose, HI, TOP, LO, UV_DELTA, UV_DELTA, light, overlay, 1.0F, 0.0F, 0.0F);
        vertex(consumer, pose, HI, TOP, HI, 1.0F, UV_DELTA, light, overlay, 1.0F, 0.0F, 0.0F);
    }

    private static boolean shouldRenderCollar(AlternatorBlockEntity be) {
        Level level = be.getLevel();
        if (level == null) {
            return false;
        }
        BlockState state = be.getBlockState();
        if (!state.hasProperty(DirectionalKineticBlock.FACING)
                || state.getValue(DirectionalKineticBlock.FACING) != Direction.DOWN) {
            return false;
        }
        BlockState below = level.getBlockState(be.getBlockPos().below());
        return PHYSICS_BOGEY_ID.equals(BuiltInRegistries.BLOCK.getKey(below.getBlock()));
    }

    private static void vertex(VertexConsumer consumer, PoseStack.Pose pose, float x, float y, float z, float u,
            float v, int light, int overlay, float nx, float ny, float nz) {
        consumer.addVertex(pose, x, y, z).setColor(255, 255, 255, 255).setUv(u, v).setOverlay(overlay)
                .setLight(light).setNormal(pose, nx, ny, nz);
    }
}