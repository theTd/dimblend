package dimblend.blocks.compat.create.ponder;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.AllItems;
import com.simibubi.create.foundation.ponder.CreateSceneBuilder;

import dimblend.blocks.compat.create.CreativeKinetics;
import net.createmod.catnip.math.Pointing;
import net.createmod.ponder.api.PonderPalette;
import net.createmod.ponder.api.scene.SceneBuilder;
import net.createmod.ponder.api.scene.SceneBuildingUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;

public final class TrainKineticScenes {
    private static final float SPEED = 32;

    public static void convert(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("creative_shaft_convert", "Train Shaft & Train Cogwheel: Converting");
        scene.configureBasePlate(0, 0, 7);
        scene.scaleSceneView(.9f);
        scene.showBasePlate();
        BlockPos middle = new BlockPos(3, 1, 3);
        BlockPos brass = new BlockPos(2, 1, 3);
        BlockPos end = new BlockPos(5, 1, 3);
        BlockPos gear = new BlockPos(3, 1, 4);
        BlockPos blocker = new BlockPos(5, 2, 3);
        var line = util.select().fromTo(1, 1, 3, 5, 1, 3);
        var output = util.select().fromTo(3, 1, 4, 5, 1, 4);
        scene.world().showSection(line, Direction.DOWN);
        scene.idle(8);
        scene.world().showSection(output, Direction.NORTH);
        scene.world().setKineticSpeed(line, SPEED);
        scene.idle(12);

        scene.overlay().showText(80).attachKeyFrame()
                .text("Train Shafts and Train Cogwheels cannot be broken in Survival")
                .pointAt(middle.getCenter());
        scene.overlay().showControls(middle.getCenter(), Pointing.DOWN, 30).leftClick();
        scene.idle(15);
        scene.overlay().showOutline(PonderPalette.RED, "permanent", util.select().fromTo(brass, end), 50);
        scene.idle(75);

        scene.overlay().showText(90).attachKeyFrame()
                .text("Right-click with a Wrench to convert while keeping axis and rotation")
                .pointAt(middle.getCenter());
        wrench(scene, middle);
        swap(scene, middle, CreativeKinetics.CREATIVE_COGWHEEL.get());
        scene.world().setKineticSpeed(output, -SPEED);
        scene.effects().rotationSpeedIndicator(middle);
        scene.idle(75);

        scene.overlay().showText(125).attachKeyFrame()
                .text("Train Cogwheels mesh with nearby gears; obstructions skip conversion")
                .pointAt(gear.getCenter());
        scene.overlay().showOutline(PonderPalette.GREEN, "mesh",
                util.select().position(middle).add(util.select().position(gear)), 40);
        scene.idle(45);
        // A large cogwheel right beside the shaft leaves no room for another one.
        scene.world().showSection(util.select().position(blocker), Direction.DOWN);
        scene.idle(15);
        wrench(scene, end);
        scene.overlay().chaseBoundingBoxOutline(PonderPalette.RED, blocker, new AABB(blocker).inflate(0, .5, .5), 35);
        scene.idle(40);
        scene.world().hideSection(util.select().position(blocker), Direction.UP);
        wrench(scene, middle);
        swap(scene, middle, CreativeKinetics.CREATIVE_SHAFT.get());
        scene.world().setKineticSpeed(output, 0);
        scene.idle(25);

        scene.overlay().showText(115).attachKeyFrame()
                .text("Encase free with Andesite or Brass Casing; sneak-Wrench to remove")
                .pointAt(middle.getCenter());
        use(scene, middle, AllBlocks.ANDESITE_CASING.asStack());
        swap(scene, middle, CreativeKinetics.CREATIVE_ANDESITE_ENCASED_SHAFT.get());
        scene.idle(12);
        use(scene, brass, AllBlocks.BRASS_CASING.asStack());
        swap(scene, brass, CreativeKinetics.CREATIVE_BRASS_ENCASED_SHAFT.get());
        scene.idle(18);
        scene.overlay().showControls(middle.getCenter(), Pointing.DOWN, 24).rightClick().whileSneaking()
                .withItem(AllItems.WRENCH.asStack());
        scene.idle(22);
        swap(scene, middle, CreativeKinetics.CREATIVE_SHAFT.get());
        scene.idle(35);
        scene.markAsFinished();
    }

    /** Casings replace the block entity, so the speed has to be restored after every swap. */
    private static void swap(CreateSceneBuilder scene, BlockPos pos, Block block) {
        scene.world().modifyBlock(pos, state -> block.defaultBlockState().setValue(BlockStateProperties.AXIS,
                state.getValue(BlockStateProperties.AXIS)), false);
        scene.world().setKineticSpeed(scene.getScene().getSceneBuildingUtil().select().position(pos), SPEED);
    }

    private static void wrench(CreateSceneBuilder scene, BlockPos pos) {
        use(scene, pos, AllItems.WRENCH.asStack());
    }

    private static void use(CreateSceneBuilder scene, BlockPos pos, ItemStack item) {
        scene.overlay().showControls(pos.getCenter(), Pointing.DOWN, 22).rightClick().withItem(item);
        scene.idle(20);
    }
}
