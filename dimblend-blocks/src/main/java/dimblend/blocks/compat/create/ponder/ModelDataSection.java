package dimblend.blocks.compat.create.ponder;

import java.util.HashMap;
import java.util.Map;

import com.mojang.blaze3d.vertex.MeshData;
import com.simibubi.create.foundation.ponder.CreateSceneBuilder;
import com.simibubi.create.foundation.utility.worldWrappers.WrappedBlockAndTintGetter;

import net.createmod.catnip.client.render.model.BakedModelBufferer;
import net.createmod.catnip.render.SuperByteBuffer;
import net.createmod.catnip.render.SuperByteBufferBuilder;
import net.createmod.ponder.api.element.ElementLink;
import net.createmod.ponder.api.element.WorldSectionElement;
import net.createmod.ponder.api.level.PonderLevel;
import net.createmod.ponder.api.scene.Selection;
import net.createmod.ponder.foundation.element.WorldSectionElementImpl;
import net.createmod.ponder.foundation.instruction.DisplayWorldSectionInstruction;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.client.model.data.ModelData;

/**
 * An independent world section that hands block entity model data to the baked models.
 *
 * <p>{@link PonderLevel} keeps NeoForge's default {@code getModelData}, which is always empty. Copycat
 * models read their material from that data, so an ordinary section draws copycats as nothing at all.</p>
 */
final class ModelDataSection extends WorldSectionElementImpl {
    private final Map<RenderType, SuperByteBuffer> layers = new HashMap<>();
    private Selection selection;
    private boolean stale = true;

    private ModelDataSection(Selection selection) {
        super(selection);
        this.selection = selection.copy();
    }

    /** Counterpart of {@code world().showIndependentSection}; the link works with every section instruction. */
    static ElementLink<WorldSectionElement> show(CreateSceneBuilder scene, Selection selection, Direction from) {
        var instruction = new Show(selection, from);
        scene.addInstruction(instruction);
        return instruction.createLink(scene.getScene());
    }

    @Override
    public void set(Selection selection) {
        this.selection = selection.copy();
        super.set(selection);
    }

    @Override
    public void queueRedraw() {
        super.queueRedraw();
        stale = true;
    }

    @Override
    protected void renderLayer(PonderLevel world, MultiBufferSource buffer, RenderType type, GuiGraphics graphics,
            float fade, float pt) {
        if (stale) {
            rebuild(world);
            stale = false;
        }
        SuperByteBuffer layer = layers.get(type);
        if (layer == null || layer.isEmpty()) return;
        transformMS(layer.getTransforms(), pt);
        layer.light(lightCoordsFromFade(fade)).renderInto(graphics.pose(), buffer.getBuffer(type));
    }

    private void rebuild(PonderLevel world) {
        var builders = new HashMap<RenderType, SuperByteBufferBuilder>();
        world.setMask(selection);
        world.pushFakeLight(0);
        BakedModelBufferer.bufferBlocks(selection.iterator(), new ModelDataLevel(world), null, true,
                (RenderType type, boolean shaded, MeshData mesh) -> builders.computeIfAbsent(type, key -> {
                    var builder = new SuperByteBufferBuilder();
                    builder.prepare();
                    return builder;
                }).add(mesh, shaded));
        world.popLight();
        world.clearMask();
        layers.clear();
        builders.forEach((type, builder) -> layers.put(type, builder.build()));
    }

    private static final class Show extends DisplayWorldSectionInstruction {
        private Show(Selection selection, Direction from) {
            super(15, from, selection, null);
            element = new ModelDataSection(selection);
        }
    }

    private static final class ModelDataLevel extends WrappedBlockAndTintGetter {
        private ModelDataLevel(BlockAndTintGetter level) {
            super(level);
        }

        @Override
        public ModelData getModelData(BlockPos pos) {
            BlockEntity blockEntity = wrapped.getBlockEntity(pos);
            return blockEntity == null ? ModelData.EMPTY : blockEntity.getModelData();
        }

        // The wrapper would otherwise ask the real light engine instead of Ponder's fake light.
        @Override
        public int getBrightness(LightLayer layer, BlockPos pos) {
            return wrapped.getBrightness(layer, pos);
        }

        @Override
        public int getRawBrightness(BlockPos pos, int darkening) {
            return wrapped.getRawBrightness(pos, darkening);
        }
    }
}
