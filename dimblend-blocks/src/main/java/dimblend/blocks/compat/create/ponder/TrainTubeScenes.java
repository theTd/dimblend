package dimblend.blocks.compat.create.ponder;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.AllItems;
import com.simibubi.create.content.decoration.bracket.BracketBlock;
import com.simibubi.create.content.decoration.bracket.BracketedBlockEntityBehaviour;
import com.simibubi.create.foundation.ponder.CreateSceneBuilder;

import dimblend.blocks.compat.rail.TrainPressuredTubeBlock;
import dimblend.blocks.compat.rail.TrainPressuredTubeBlockEntity;
import dimblend.blocks.compat.rail.TrainTubeBracketRules;
import dimblend.blocks.compat.rail.TrainTubes;
import net.createmod.catnip.math.Pointing;
import net.createmod.ponder.api.PonderPalette;
import net.createmod.ponder.api.scene.SceneBuilder;
import net.createmod.ponder.api.scene.SceneBuildingUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;

public final class TrainTubeScenes {
    private static final BlockPos PUSH = new BlockPos(7, 4, 4);
    private static final BlockPos DRAW = new BlockPos(1, 4, 4);
    private static final BlockPos FIRST = new BlockPos(5, 4, 4);
    private static final BlockPos SECOND = new BlockPos(3, 4, 4);

    public static void basics(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("train_pressured_tube_basics", "Pressurized Fluid Piping on Trains");
        track(scene, util);
        scene.world().showSection(util.select().fromTo(1, 2, 3, 7, 3, 5), Direction.DOWN);
        scene.idle(15);
        // Keep the schematic loadable without firefighting. Iron markers stand in for absent pumps.
        if (ModList.get().isLoaded("createfirefightingadd")) {
            var pump = BuiltInRegistries.BLOCK.get(TrainTubes.HIGH_PRESSURE_PUMP).defaultBlockState()
                    .setValue(BlockStateProperties.FACING, Direction.WEST);
            scene.world().setBlock(PUSH, pump, false);
            scene.world().setBlock(DRAW, pump, false);
        }
        BlockPos entry = PUSH.west();
        BlockPos middle = entry.west(2);
        var tubes = util.select().fromTo(entry, DRAW.east());
        var pumps = util.select().position(PUSH).add(util.select().position(DRAW));
        scene.world().showSection(tubes, Direction.DOWN);
        scene.overlay().showText(90).attachKeyFrame()
                .text("Carriage-only: Train Pressured Tubes only join each other or coaxial High Pressure Pumps.")
                .pointAt(middle.getCenter());
        scene.idle(30);
        scene.world().showSection(pumps, Direction.DOWN);
        scene.idle(12);
        scene.overlay().showOutline(PonderPalette.OUTPUT, "pumps", pumps, 45);
        scene.idle(55);

        scene.overlay().showText(100).attachKeyFrame()
                .text("Push and draw fluid with High Pressure Pumps; the whole network shares a 100 mB buffer.")
                .pointAt(PUSH.getCenter());
        scene.overlay().showControls(PUSH.getCenter(), Pointing.DOWN, 25).withItem(new ItemStack(Items.WATER_BUCKET));
        for (int i = 0; i < 6; i++) {
            scene.overlay().showBigLine(PonderPalette.BLUE, flow(PUSH.west(i)), flow(PUSH.west(i + 1)), 103 - 9 * i);
            scene.idle(9);
        }
        scene.effects().indicateSuccess(DRAW);
        scene.overlay().showOutline(PonderPalette.BLUE, "pool", tubes, 49);
        scene.idle(54);

        scene.overlay().showText(90).attachKeyFrame()
                .text("Adding, breaking, or changing tubes empties the buffer. Stop pumps and drain first.")
                .pointAt(middle.getCenter());
        scene.overlay().showLine(PonderPalette.BLUE, flow(entry), flow(DRAW.east()), 24);
        scene.overlay().showControls(middle.getCenter(), Pointing.DOWN, 24).leftClick();
        scene.idle(24);
        scene.world().setBlock(middle, Blocks.AIR.defaultBlockState(), true);
        disconnect(scene, middle.east(), Direction.WEST);
        disconnect(scene, middle.west(), Direction.EAST);
        scene.overlay().chaseBoundingBoxOutline(PonderPalette.RED, middle, new AABB(middle), 40);
        scene.idle(50);
        scene.world().restoreBlocks(util.select().fromTo(middle.west(), middle.east()));
        scene.idle(24);

        scene.overlay().showText(100).attachKeyFrame()
                .text("Warning: pumping a different fluid into a non-empty network destroys the entry tube!")
                .colored(PonderPalette.RED).pointAt(entry.getCenter());
        scene.overlay().showBigLine(PonderPalette.BLUE, flow(entry), flow(DRAW.east()), 55);
        scene.overlay().showOutline(PonderPalette.BLUE, "pool", tubes, 55);
        scene.idle(20);
        scene.overlay().showControls(PUSH.getCenter(), Pointing.DOWN, 34).withItem(new ItemStack(Items.LAVA_BUCKET));
        scene.overlay().showBigLine(PonderPalette.OUTPUT, flow(PUSH), flow(entry), 35);
        scene.idle(35);
        scene.world().setBlock(entry, Blocks.AIR.defaultBlockState(), true);
        disconnect(scene, entry.west(), Direction.EAST);
        scene.overlay().chaseBoundingBoxOutline(PonderPalette.RED, entry, new AABB(entry), 45);
        scene.idle(55);
        scene.markAsFinished();
    }

    private static void disconnect(CreateSceneBuilder scene, BlockPos pos, Direction side) {
        scene.world().modifyBlock(pos, state -> TrainPressuredTubeBlock.derive(
                state.setValue(side == Direction.WEST ? BlockStateProperties.WEST : BlockStateProperties.EAST, false)), false);
    }

    private static Vec3 flow(BlockPos pos) {
        return pos.getCenter().add(0, .22, -.32);
    }

    public static void linking(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("train_pressured_tube_linking", "Linking Tubes Across Coupled Carriages");
        track(scene, util);
        scene.world().showSection(util.select().fromTo(5, 2, 3, 8, 4, 5), Direction.DOWN);
        var car = scene.world().showIndependentSection(util.select().fromTo(0, 2, 3, 3, 4, 5), Direction.DOWN);
        var coupler = util.select().position(4, 3, 4);
        BlockPos leftBogey = new BlockPos(1, 2, 4);
        scene.world().showSection(coupler, Direction.DOWN);
        scene.idle(18);
        scene.overlay().showText(90).attachKeyFrame()
                .text("Leave one free single-end tube on each directly coupled carriage (cannot skip a carriage).")
                .pointAt(FIRST.getCenter());
        scene.overlay().showOutline(PonderPalette.GREEN, "coupled", coupler, 35);
        scene.idle(30);
        var ends = util.select().position(FIRST).add(util.select().position(SECOND));
        scene.overlay().showOutline(PonderPalette.GREEN, "ends", ends, 55);
        scene.idle(66);

        scene.overlay().showText(100).attachKeyFrame()
                .text("Right-click one end with a Wrench (gold outline), then the other within 24 blocks to link.")
                .pointAt(SECOND.getCenter());
        connect(scene, 55);
        scene.idle(55);

        scene.overlay().showText(135).attachKeyFrame()
                .text("Uncoupling, breaking an end, or >26 blocks breaks the link and buffer. Relink with Wrench.")
                .pointAt(FIRST.getCenter());
        Vec3 shift = new Vec3(-1.5, 0, 0);
        scene.world().hideSection(coupler, Direction.DOWN);
        scene.world().moveSection(car, shift, 18);
        scene.world().animateBogey(leftBogey, (float) -shift.x, 18);
        scene.idle(18);
        scene.overlay().chaseBoundingBoxOutline(PonderPalette.RED, FIRST, new AABB(FIRST), 32);
        scene.overlay().chaseBoundingBoxOutline(PonderPalette.RED, SECOND, new AABB(SECOND).move(shift), 32);
        scene.idle(38);
        scene.world().moveSection(car, shift.reverse(), 18);
        scene.world().animateBogey(leftBogey, (float) shift.x, 18);
        scene.idle(18);
        scene.world().showSection(coupler, Direction.UP);
        scene.idle(14);
        connect(scene, 80);
        scene.idle(10);

        BlockPos straight = FIRST.east();
        scene.overlay().showText(100).attachKeyFrame()
                .text("Straight tubes accept side brackets. Right-click a linked end with a Wrench to unlink.")
                .pointAt(straight.getCenter());
        scene.overlay().showControls(straight.getCenter().add(0, 0, -.25), Pointing.DOWN, 25)
                .rightClick().withItem(AllBlocks.METAL_BRACKET.asStack());
        scene.idle(25);
        var bracket = AllBlocks.METAL_BRACKET.getDefaultState()
                .setValue(BracketBlock.TYPE, BracketBlock.BracketType.PIPE)
                .setValue(BracketBlock.FACING, Direction.NORTH)
                .setValue(BracketBlock.AXIS_ALONG_FIRST_COORDINATE,
                        TrainTubeBracketRules.axisAlongFirstCoordinate(Direction.Axis.X, Direction.NORTH));
        scene.world().modifyBlockEntity(straight, TrainPressuredTubeBlockEntity.class,
                be -> be.getBehaviour(BracketedBlockEntityBehaviour.TYPE).applyBracket(bracket));
        scene.world().modifyBlock(straight, state -> state, false); // Rebuild the section with bracket model data.
        scene.idle(22);
        wrench(scene, FIRST);
        scene.effects().indicateSuccess(FIRST);
        scene.idle(35);
        scene.markAsFinished();
    }

    private static void track(CreateSceneBuilder scene, SceneBuildingUtil util) {
        scene.configureBasePlate(0, 0, 9);
        scene.scaleSceneView(.76f);
        scene.setSceneOffsetY(-1);
        scene.showBasePlate();
        scene.rotateCameraY(15);
        scene.world().showSection(util.select().fromTo(0, 1, 4, 8, 1, 4), Direction.DOWN);
        scene.idle(12);
    }

    private static void wrench(CreateSceneBuilder scene, BlockPos pos) {
        scene.overlay().showControls(pos.getCenter(), Pointing.DOWN, 22).rightClick().withItem(AllItems.WRENCH.asStack());
        scene.idle(23);
    }

    private static void connect(CreateSceneBuilder scene, int duration) {
        wrench(scene, FIRST);
        scene.overlay().chaseBoundingBoxOutline(PonderPalette.OUTPUT, FIRST, new AABB(FIRST), 30);
        scene.idle(7);
        wrench(scene, SECOND);
        scene.overlay().showLine(PonderPalette.BLUE, FIRST.getCenter().add(-.25, 0, 0),
                SECOND.getCenter().add(.25, 0, 0), duration);
    }
}
