package dimblend.blocks.compat.create.ponder;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.AllItems;
import com.simibubi.create.foundation.ponder.CreateSceneBuilder;

import dimblend.blocks.api.CreativeCopycatHidable;
import net.createmod.catnip.math.Pointing;
import net.createmod.ponder.api.PonderPalette;
import net.createmod.ponder.api.scene.SceneBuilder;
import net.createmod.ponder.api.scene.SceneBuildingUtil;
import net.createmod.ponder.api.scene.Selection;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Copycats must be shown through {@link ModelDataSection}; {@code world().showSection} would leave them invisible.
 * Their state is written as saved data, which keeps Copycats+ and Car Wash classes out of this file.
 */
public final class CreativeCopycatScenes {
    /** Saved by dimblend_carwash. This module has no dependency on it; without it the keys are ignored. */
    private static final String GRIME = "DimBlendCarwashDirt";
    private static final String GRIME_VARIANT = "DimBlendCarwashVariant";
    /** What one sponge click, bucket or spray hit removes in dimblend_carwash. */
    private static final int WASH_STEP = 32;
    private static final ResourceLocation NOZZLE =
            ResourceLocation.fromNamespaceAndPath("createfirefightingadd", "handheld_nozzle_controller");

    public static void edit(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("copycat_edit", "Train Copycat Blocks: Editing Appearance");
        scene.configureBasePlate(0, 0, 7);
        scene.scaleSceneView(.9f);
        scene.showBasePlate();
        var slabs = util.select().fromTo(1, 1, 2, 2, 1, 4);
        var panels = util.select().fromTo(3, 1, 5, 5, 2, 5);
        var beams = util.select().fromTo(4, 1, 2, 6, 1, 2);
        Vec3 slab = util.vector().of(2, 1.5, 3.5);
        Vec3 panel = util.vector().of(4.5, 2, 5.8);
        Vec3 beam = util.vector().centerOf(5, 1, 2);
        ModelDataSection.show(scene, slabs, Direction.DOWN);
        scene.idle(5);
        ModelDataSection.show(scene, panels, Direction.DOWN);
        scene.idle(5);
        ModelDataSection.show(scene, beams, Direction.DOWN);
        scene.idle(18);

        scene.overlay().showText(110).attachKeyFrame()
                .text("Right-click permanent train copycat frames with a block to copy it")
                .pointAt(slab);
        use(scene, slab, AllBlocks.BRASS_CASING.asStack());
        fillSlabs(scene, slabs, AllBlocks.BRASS_CASING.get(), true);
        scene.idle(12);
        use(scene, panel, AllBlocks.ANDESITE_CASING.asStack());
        fill(scene, panels, AllBlocks.ANDESITE_CASING.get());
        scene.idle(12);
        use(scene, beam, new ItemStack(Blocks.DARK_OAK_PLANKS));
        fill(scene, beams, Blocks.DARK_OAK_PLANKS);
        scene.idle(35);

        scene.overlay().showText(85).attachKeyFrame()
                .text("Right-click with a Wrench to remove the material without breaking it")
                .pointAt(panel);
        use(scene, panel, AllItems.WRENCH.asStack());
        clear(scene, panels);
        scene.idle(12);
        use(scene, beam, AllItems.WRENCH.asStack());
        clear(scene, beams);
        scene.idle(40);

        scene.overlay().showText(90).attachKeyFrame()
                .text("Right-click a filled block with an empty hand to toggle connected textures")
                .pointAt(slab);
        use(scene, slab, ItemStack.EMPTY);
        fillSlabs(scene, slabs, AllBlocks.BRASS_CASING.get(), false);
        scene.idle(30);
        use(scene, slab, ItemStack.EMPTY);
        fillSlabs(scene, slabs, AllBlocks.BRASS_CASING.get(), true);
        scene.idle(35);
        scene.markAsFinished();
    }

    public static void hide(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("copycat_hide", "Train Copycat Slab & Panel: Hiding");
        scene.configureBasePlate(0, 0, 7);
        scene.scaleSceneView(.9f);
        scene.showBasePlate();
        var machinery = util.select().fromTo(1, 1, 4, 5, 2, 4);
        var shaft = util.select().fromTo(1, 2, 4, 5, 2, 4);
        var beam = util.select().fromTo(5, 1, 3, 5, 2, 3);
        var panels = util.select().fromTo(2, 1, 3, 4, 2, 3);
        var slabs = util.select().fromTo(2, 3, 4, 4, 3, 4);
        var covers = panels.copy().add(slabs);
        Vec3 panel = util.vector().of(3.5, 2.5, 3.8);
        Vec3 slab = util.vector().of(3.5, 3.5, 4.5);
        scene.world().showSection(machinery, Direction.DOWN);
        scene.world().setKineticSpeed(shaft, 32);
        scene.idle(12);
        ModelDataSection.show(scene, covers.copy().add(beam), Direction.SOUTH);
        scene.idle(18);

        scene.overlay().showText(90).attachKeyFrame()
                .text("Right-click an empty Train Copycat Slab or Panel bare-handed to hide")
                .pointAt(panel);
        use(scene, panel, ItemStack.EMPTY);
        setHidden(scene, panels, true);
        scene.idle(12);
        use(scene, slab, ItemStack.EMPTY);
        setHidden(scene, slabs, true);
        scene.idle(40);

        Vec3 behind = util.vector().centerOf(3, 2, 4);
        scene.overlay().showText(90).attachKeyFrame()
                .text("Hidden blocks let clicks pass through (Train Copycat Beams cannot hide)")
                .pointAt(behind);
        use(scene, behind, AllBlocks.ANDESITE_CASING.asStack());
        scene.overlay().showOutline(PonderPalette.GREEN, "reachable", shaft, 35);
        scene.idle(38);
        scene.overlay().showOutline(PonderPalette.RED, "beam", beam, 35);
        scene.idle(42);

        scene.overlay().showText(95).attachKeyFrame()
                .text("Hold a Wrench to see hidden outlines, then right-click to restore")
                .pointAt(panel);
        scene.overlay().showControls(util.vector().of(3, 4.2, 3), Pointing.DOWN, 28).withItem(AllItems.WRENCH.asStack());
        for (BlockPos pos : panels)
            outline(scene, pos, new AABB(0, 0, 13 / 16d, 1, 1, 1));
        for (BlockPos pos : slabs)
            outline(scene, pos, new AABB(0, 0, 0, 1, .5, 1));
        scene.idle(34);
        use(scene, panel, AllItems.WRENCH.asStack());
        setHidden(scene, panels, false);
        scene.idle(8);
        use(scene, slab, AllItems.WRENCH.asStack());
        setHidden(scene, slabs, false);
        scene.idle(30);
        scene.markAsFinished();
    }

    public static void wash(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("copycat_wash", "Train Copycat Slab & Panel: Grime & Washing");
        scene.configureBasePlate(0, 0, 9);
        scene.scaleSceneView(.76f);
        scene.setSceneOffsetY(-1);
        scene.showBasePlate();
        scene.world().showSection(util.select().fromTo(0, 1, 4, 8, 1, 4), Direction.DOWN);
        var frames = util.select().fromTo(2, 3, 3, 5, 3, 5);
        var panels = util.select().fromTo(3, 3, 2, 5, 3, 2);
        var clean = util.select().fromTo(6, 3, 3, 6, 3, 5);
        var dirty = frames.copy().add(panels);
        fillSlabs(scene, frames.copy().add(clean), Blocks.SMOOTH_QUARTZ, true);
        fill(scene, panels, Blocks.SMOOTH_QUARTZ);
        scene.idle(10);
        var car = ModelDataSection.show(scene, util.select().fromTo(2, 2, 2, 6, 4, 5), Direction.DOWN);
        scene.idle(20);

        BlockPos scrubbed = new BlockPos(3, 3, 3);
        BlockPos center = new BlockPos(4, 3, 4);
        Vec3 deck = util.vector().topOf(center);
        scene.overlay().showText(110).attachKeyFrame()
                .text("Moving trains dirty non-clean slabs and down-facing panels; rain rinses")
                .pointAt(deck);
        Vec3 trip = new Vec3(1.75, 0, 0);
        BlockPos bogey = new BlockPos(4, 2, 4);
        scene.world().moveSection(car, trip, 45);
        scene.world().animateBogey(bogey, (float) -trip.x, 45);
        grime(scene, dirty, 64);
        scene.idle(45);
        scene.world().moveSection(car, trip.reverse(), 45);
        scene.world().animateBogey(bogey, (float) trip.x, 45);
        grime(scene, dirty, 128);
        scene.idle(45);
        grime(scene, dirty, 192);
        scene.idle(30);

        Vec3 top = util.vector().topOf(scrubbed);
        scene.overlay().showText(90).attachKeyFrame()
                .text("Right-click dirty blocks with a Wet Sponge to scrub without consuming")
                .pointAt(top);
        scene.overlay().showControls(top, Pointing.DOWN, 55).rightClick().withItem(new ItemStack(Items.WET_SPONGE));
        for (int left = 192 - WASH_STEP; left >= 0; left -= WASH_STEP) {
            scene.idle(9);
            grime(scene, util.select().position(scrubbed), left);
            splash(scene, top, 4);
        }
        scene.effects().indicateSuccess(scrubbed);
        scene.idle(46);

        var unwashed = dirty.copy().substract(util.select().position(scrubbed));
        scene.overlay().showText(100).attachKeyFrame()
                .text("A Water Bucket washes a 5×5×5 area at once, consuming water safely")
                .pointAt(deck);
        scene.overlay().chaseBoundingBoxOutline(PonderPalette.BLUE, "bucket", new AABB(center).inflate(2), 90);
        scene.idle(10);
        for (int left = 160; left >= 96; left -= WASH_STEP) {
            scene.overlay().showControls(deck, Pointing.DOWN, 18).rightClick().withItem(new ItemStack(Items.WATER_BUCKET));
            scene.idle(12);
            grime(scene, unwashed, left);
            splash(scene, deck, 12);
            scene.idle(14);
        }
        scene.idle(22);

        scene.overlay().showText(110).attachKeyFrame()
                .text("Nozzle sprays wash continuously; Clean Train Copycat blocks stay clean")
                .pointAt(util.vector().topOf(6, 3, 4));
        Vec3 nozzle = util.vector().of(.5, 5, 1.5);
        BuiltInRegistries.ITEM.getOptional(NOZZLE).ifPresent(item ->
                scene.overlay().showControls(nozzle, Pointing.DOWN, 45).withItem(new ItemStack(item)));
        scene.effects().emitParticles(nozzle, scene.effects().simpleParticleEmitter(ParticleTypes.CLOUD,
                deck.subtract(nozzle).scale(.09)), 3, 40);
        for (int left = 64; left >= 0; left -= WASH_STEP) {
            scene.idle(12);
            grime(scene, unwashed, left);
            splash(scene, deck, 12);
        }
        scene.idle(10);
        scene.overlay().showOutline(PonderPalette.GREEN, "clean", clean, 50);
        scene.idle(65);
        scene.markAsFinished();
    }

    private static void use(CreateSceneBuilder scene, Vec3 at, ItemStack item) {
        var input = scene.overlay().showControls(at, Pointing.DOWN, 22).rightClick();
        if (!item.isEmpty()) input.withItem(item);
        scene.idle(18);
    }

    private static void outline(CreateSceneBuilder scene, BlockPos pos, AABB shape) {
        BlockPos key = pos.immutable();
        scene.overlay().chaseBoundingBoxOutline(PonderPalette.OUTPUT, key, shape.move(key), 60);
    }

    private static void splash(CreateSceneBuilder scene, Vec3 at, int amount) {
        scene.effects().emitParticles(at, scene.effects().simpleParticleEmitter(ParticleTypes.SPLASH, Vec3.ZERO), amount, 3);
    }

    /** Panels and beams: loading rejects a material that does not match the consumed item, so write both. */
    private static void fill(CreateSceneBuilder scene, Selection selection, Block material) {
        var registries = scene.world().getHolderLookupProvider();
        write(scene, selection, tag -> {
            tag.put("Item", new ItemStack(material).saveOptional(registries));
            tag.put("Material", NbtUtils.writeBlockState(material.defaultBlockState()));
        });
    }

    private static void clear(CreateSceneBuilder scene, Selection selection) {
        write(scene, selection, tag -> {
            tag.put("Item", new CompoundTag());
            tag.put("Material", NbtUtils.writeBlockState(AllBlocks.COPYCAT_BASE.getDefaultState()));
        });
    }

    /** Slabs store one material per half. */
    private static void fillSlabs(CreateSceneBuilder scene, Selection selection, Block material, boolean connected) {
        var registries = scene.world().getHolderLookupProvider();
        write(scene, selection, tag -> {
            CompoundTag halves = new CompoundTag();
            for (String half : new String[]{"top", "bottom"}) {
                CompoundTag data = new CompoundTag();
                data.put("material", NbtUtils.writeBlockState(material.defaultBlockState()));
                data.put("consumedItem", new ItemStack(material).saveOptional(registries));
                data.putBoolean("enableCT", connected);
                halves.put(half, data);
            }
            tag.put("material_data", halves);
        });
    }

    private static void setHidden(CreateSceneBuilder scene, Selection selection, boolean hidden) {
        write(scene, selection, tag -> tag.putBoolean(CreativeCopycatHidable.HIDDEN_KEY, hidden));
    }

    private static void grime(CreateSceneBuilder scene, Selection selection, int amount) {
        write(scene, selection, tag -> {
            tag.putInt(GRIME, amount);
            tag.putInt(GRIME_VARIANT, tag.getInt("x") * 7 + tag.getInt("z") * 3 & 15);
        });
    }

    private static void write(CreateSceneBuilder scene, Selection selection, java.util.function.Consumer<CompoundTag> data) {
        scene.world().modifyBlockEntityNBT(selection, BlockEntity.class, data, true);
    }
}
