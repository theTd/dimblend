package dimblend.blocks.power.client.isotope;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import dev.engine_room.flywheel.lib.model.baked.PartialModel;
import dimblend.blocks.DimBlendBlocks;
import dimblend.blocks.power.isotope.IsotopeGeneratorBlockEntity;
import dimblend.blocks.power.isotope.IsotopeGeneratorRules;
import net.createmod.catnip.render.CachedBuffers;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

/**
 * 同位素发电机核心的 BER：在核心格上渲染整台 3×3×3 的巨型模型（4 根燃料棒的上下运动由
 * 8 个 {@link PartialModel} 分状态渲染：运行 {@code _active}、休眠 {@code _frozen}）。
 *
 * <p>渲染包围盒覆写 {@link #getRenderBoundingBox(IsotopeGeneratorBlockEntity)} 为
 * {@code new AABB(be.getBlockPos()).inflate(1.0)}，正好覆盖 27 格——否则核心格外的部分会被
 * 视锥剔除/光照采样截断。</p>
 *
 * <p>4 根燃料棒按 {@link IsotopeGeneratorRules#rodDip(int, long, float, boolean)}：
 * 80 tick 周期、每根错开 20 tick，运行中依次下潜（{@code -0.375 × sin(π × local / 20)}），
 * 静止时渲染 frozen 模型不下潜。</p>
 */
public final class IsotopeGeneratorRenderer implements BlockEntityRenderer<IsotopeGeneratorBlockEntity> {
    private static final PartialModel[] ACTIVE_RODS = new PartialModel[IsotopeGeneratorRules.ROD_COUNT];
    private static final PartialModel[] FROZEN_RODS = new PartialModel[IsotopeGeneratorRules.ROD_COUNT];

    static {
        for (int i = 0; i < IsotopeGeneratorRules.ROD_COUNT; i++) {
            ACTIVE_RODS[i] = PartialModel.of(id("block/isotope_generator_rod_" + i + "_active"));
            FROZEN_RODS[i] = PartialModel.of(id("block/isotope_generator_rod_" + i + "_frozen"));
        }
    }

    /** 显式触发 {@code <clinit>}，确保 8 根燃料棒 {@link PartialModel} 在模型烘焙前登记到 Flywheel。 */
    public static void init() {
    }

    public IsotopeGeneratorRenderer(BlockEntityRendererProvider.Context context) {
    }

    @Override
    public void render(IsotopeGeneratorBlockEntity be, float partialTick, PoseStack poseStack,
            MultiBufferSource buffer, int light, int overlay) {
        BlockState state = be.getBlockState();
        VertexConsumer vertices = buffer.getBuffer(RenderType.cutout());
        boolean active = be.isActiveState();
        long gameTime = be.worldGameTime();
        int rodLight = active ? LightTexture.FULL_BRIGHT : light;
        for (int i = 0; i < IsotopeGeneratorRules.ROD_COUNT; i++) {
            PartialModel model = active ? ACTIVE_RODS[i] : FROZEN_RODS[i];
            float dy = IsotopeGeneratorRules.rodDip(i, gameTime, partialTick, active);
            poseStack.pushPose();
            poseStack.translate(0.0D, dy, 0.0D);
            CachedBuffers.partial(model, state).light(rodLight).overlay(overlay).renderInto(poseStack, vertices);
            poseStack.popPose();
        }
    }

    @Override
    public AABB getRenderBoundingBox(IsotopeGeneratorBlockEntity blockEntity) {
        // 3×3×3 巨型模型：核心格向六个方向各扩 1 格。
        return new AABB(blockEntity.getBlockPos()).inflate(1.0D);
    }

    @Override
    public boolean shouldRenderOffScreen(IsotopeGeneratorBlockEntity blockEntity) {
        return true;
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(DimBlendBlocks.MODID, path);
    }
}