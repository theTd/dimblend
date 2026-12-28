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
 * 同位素发电机 Ponder 场景：
 * <ol>
 *   <li>3×3×3 多方块 + 100,000 FE 容量 / 2,000 FE/s 额定输出；</li>
 *   <li>4 个输出端口 = 底层四面正中的结构块（北/南/东/西）；</li>
 *   <li>仅下界 / 末地 / 虚空运行：燃料棒活动 + 嗡鸣；</li>
 *   <li>温和环境冻结成冰蓝休眠态并停止发电；</li>
 *   <li>休眠期间全部 27 格散发灵魂营火级寒气。</li>
 * </ol>
 */
public final class IsotopeGeneratorScenes {
    public static void basics(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("isotope_generator", "Isotope Generator: Extreme Environments");
        scene.configureBasePlate(0, 0, 7);
        scene.scaleSceneView(.9f);
        scene.showBasePlate();

        BlockPos core = new BlockPos(3, 2, 3);
        var cube = util.select().fromTo(core.offset(-1, -1, -1), core.offset(1, 1, 1));

        // 1) 3×3×3 外观 + 容量 / 额定输出
        scene.world().showSection(cube, Direction.DOWN);
        scene.idle(20);
        scene.overlay().showText(110).attachKeyFrame()
                .text("The Isotope Generator is a 3x3x3 multiblock that stores 100,000 FE and outputs up to 2,000 FE/s.")
                .pointAt(core.getCenter());
        scene.overlay().showOutline(PonderPalette.GREEN, "footprint", cube, 60);
        scene.idle(75);

        // 2) 底层四面正中 = 4 个输出端口
        BlockPos northPort = core.offset(0, -1, -1);
        BlockPos southPort = core.offset(0, -1, 1);
        BlockPos westPort = core.offset(-1, -1, 0);
        BlockPos eastPort = core.offset(1, -1, 0);
        var ports = util.select().position(northPort).add(util.select().position(southPort))
                .add(util.select().position(westPort)).add(util.select().position(eastPort));
        scene.overlay().showText(115).attachKeyFrame()
                .text("Its four output ports are the bottom-center side blocks, facing North, South, East and West.")
                .pointAt(northPort.getCenter());
        scene.overlay().showOutline(PonderPalette.OUTPUT, "ports", ports, 65);
        outArrow(scene, northPort, Direction.NORTH, 55);
        outArrow(scene, southPort, Direction.SOUTH, 55);
        outArrow(scene, westPort, Direction.WEST, 55);
        outArrow(scene, eastPort, Direction.EAST, 55);
        scene.idle(80);

        // 3) 工作区域：下界 / 末地 / 虚空 → 燃料棒活动 + 嗡鸣
        scene.overlay().showText(105).attachKeyFrame()
                .text("It works only in the Nether, End or Voidscape: the fuel rods animate and the generator hums.")
                .pointAt(core.getCenter());
        setActive(scene, cube, true);
        scene.effects().indicateSuccess(core);
        scene.idle(80);

        // 4) 离开工作区域 → 冰蓝休眠态，停止发电
        scene.overlay().showText(105).attachKeyFrame()
                .text("Outside those regions it freezes into an ice-blue state and stops generating power.")
                .colored(PonderPalette.BLUE).pointAt(core.getCenter());
        setActive(scene, cube, false);
        scene.overlay().chaseBoundingBoxOutline(PonderPalette.BLUE, "frozen", new AABB(core).inflate(1.0D), 55);
        scene.idle(70);

        // 5) 全部 27 格散发灵魂营火级寒气
        scene.overlay().showText(115).attachKeyFrame()
                .text("While frozen, all 27 blocks radiate Soul Campfire-grade cold to anyone nearby.")
                .pointAt(core.getCenter());
        scene.overlay().showOutline(PonderPalette.BLUE, "cold", cube, 70);
        scene.idle(85);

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