package dimblend.blocks.compat.create.ponder;

import com.simibubi.create.foundation.ponder.CreateSceneBuilder;

import dimblend.blocks.power.isotope.IsotopeGeneratorBlock;
import dimblend.blocks.power.isotope.IsotopeGeneratorStructuralBlock;
import net.createmod.ponder.api.PonderPalette;
import net.createmod.ponder.api.scene.SceneBuilder;
import net.createmod.ponder.api.scene.SceneBuildingUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * 同位素发电机 Ponder 场景（批次 1229 B2/N15：仅保留基本操作说明，去掉全部数值，修复底板与文字重叠）。
 */
public final class IsotopeGeneratorScenes {
    public static void basics(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("isotope_generator", "Isotope Generator");
        scene.configureBasePlate(0, 0, 7);
        scene.scaleSceneView(.9f);
        scene.showBasePlate();
        scene.idle(10);

        BlockPos core = new BlockPos(3, 2, 3);
        var cube = util.select().fromTo(core.offset(-1, -1, -1), core.offset(1, 1, 1));

        // 1) 多方块整体与放置空间
        scene.world().showSection(cube, Direction.DOWN);
        scene.idle(15);
        scene.overlay().showText(90).attachKeyFrame()
                .text("The Isotope Generator is a compact multiblock generator — ensure enough clear space before placing it.")
                .pointAt(core.getCenter());
        scene.overlay().showOutline(PonderPalette.GREEN, "footprint", cube, 75);
        scene.idle(100);

        // 2) 底层四面正中的取电口
        BlockPos northPort = core.offset(0, -1, -1);
        BlockPos southPort = core.offset(0, -1, 1);
        BlockPos westPort = core.offset(-1, -1, 0);
        BlockPos eastPort = core.offset(1, -1, 0);
        var ports = util.select().position(northPort).add(util.select().position(southPort))
                .add(util.select().position(westPort)).add(util.select().position(eastPort));
        scene.overlay().showText(90).attachKeyFrame()
                .text("Energy can be extracted from the bottom-center port on any of its four sides.")
                .pointAt(northPort.getCenter());
        scene.overlay().showOutline(PonderPalette.OUTPUT, "ports", ports, 75);
        outArrow(scene, northPort, Direction.NORTH, 75);
        outArrow(scene, southPort, Direction.SOUTH, 75);
        outArrow(scene, westPort, Direction.WEST, 75);
        outArrow(scene, eastPort, Direction.EAST, 75);
        scene.idle(100);

        // 3) 仅在下界 / 末地 / 虚空工作
        scene.overlay().showText(95).attachKeyFrame()
                .text("It only operates in the Nether, the End, and the Voidscape, animating and humming while active.")
                .pointAt(core.getCenter());
        setActive(scene, cube, true);
        scene.effects().indicateSuccess(core);
        scene.idle(105);

        // 4) 离开工作区域结冰休眠
        scene.overlay().showText(90).attachKeyFrame()
                .text("Outside those regions it freezes into an ice-blue dormant state and stops generating power.")
                .colored(PonderPalette.BLUE).pointAt(core.getCenter());
        setActive(scene, cube, false);
        scene.overlay().chaseBoundingBoxOutline(PonderPalette.BLUE, "frozen", new AABB(core).inflate(1.0D), 75);
        scene.idle(100);

        // 5) 休眠期间散发灵魂营火级寒气
        scene.overlay().showText(90).attachKeyFrame()
                .text("While dormant, the generator radiates strong Soul Campfire-grade cold around itself.")
                .pointAt(core.getCenter());
        scene.overlay().showOutline(PonderPalette.BLUE, "cold", cube, 75);
        scene.idle(100);

        scene.markAsFinished();
    }

    private static void setActive(CreateSceneBuilder scene, net.createmod.ponder.api.scene.Selection cube, boolean active) {
        scene.world().modifyBlocks(cube, state -> withActive(state, active), false);
    }

    private static BlockState withActive(BlockState state, boolean active) {
        if (state.hasProperty(IsotopeGeneratorBlock.ACTIVE)) {
            return state.setValue(IsotopeGeneratorBlock.ACTIVE, active);
        }
        if (state.hasProperty(IsotopeGeneratorStructuralBlock.ACTIVE)) {
            return state.setValue(IsotopeGeneratorStructuralBlock.ACTIVE, active);
        }
        return state;
    }

    private static void outArrow(CreateSceneBuilder scene, BlockPos port, Direction outward, int duration) {
        Vec3 from = port.getCenter().add(outward.getStepX() * 0.1, 0, outward.getStepZ() * 0.1);
        Vec3 to = port.getCenter().add(outward.getStepX() * 0.9, 0, outward.getStepZ() * 0.9);
        scene.overlay().showBigLine(PonderPalette.OUTPUT, from, to, duration);
    }
}
