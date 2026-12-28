package dimblend.experience.client.ponder;

import com.simibubi.create.AllItems;
import com.simibubi.create.foundation.ponder.CreateSceneBuilder;
import net.createmod.catnip.math.Pointing;
import net.createmod.ponder.api.PonderPalette;
import net.createmod.ponder.api.scene.SceneBuilder;
import net.createmod.ponder.api.scene.SceneBuildingUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** 过滤器框架（Yet Another Thirst）：抽水方向、滤芯装卸、净化一级、扳手换向、更换堵塞滤芯。 */
final class FilterFrameScenes {
    private static final BlockPos FRAME = new BlockPos(3, 1, 3);
    private static final BlockPos PUMP_IN = new BlockPos(1, 1, 3);
    private static final BlockPos PUMP_OUT = new BlockPos(5, 1, 3);

    static void filterFrame(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("filter_frame", "Filter Frame: Water Filtration");
        scene.configureBasePlate(0, 0, 7);
        scene.showBasePlate();
        scene.idle(5);

        var pumps = util.select().position(PUMP_IN).add(util.select().position(PUMP_OUT));
        scene.world().showSection(util.select().position(FRAME), Direction.DOWN);
        scene.idle(10);
        scene.world().showSection(util.select().fromTo(0, 1, 3, 2, 2, 3), Direction.EAST);
        scene.world().showSection(util.select().fromTo(4, 1, 3, 6, 2, 3), Direction.WEST);
        scene.idle(10);
        scene.world().showSection(util.select().fromTo(1, 1, 4, 6, 1, 4), Direction.NORTH);
        scene.world().setKineticSpeed(util.select().fromTo(1, 1, 4, 6, 1, 4), 32);
        scene.world().setKineticSpeed(pumps, -32);
        scene.idle(15);

        Vec3 top = util.vector().topOf(FRAME);
        scene.overlay().showText(90).attachKeyFrame()
                .text("Water enters the Filter Frame's back and exits front via pumps")
                .pointAt(top);
        scene.overlay().showOutline(PonderPalette.WHITE, "pumps", pumps, 80);
        scene.overlay().showBigLine(PonderPalette.INPUT, PUMP_IN.getCenter(), FRAME.getCenter(), 80);
        scene.idle(15);
        scene.overlay().showBigLine(PonderPalette.OUTPUT, FRAME.getCenter(), PUMP_OUT.getCenter(), 65);
        scene.idle(85);

        var sandCore = PonderStates.item("yet_another_thirst:sand_filter_core");
        scene.overlay().showText(120).attachKeyFrame()
                .text("Right-click to insert a Filter Core; bare-hand right-click to remove")
                .pointAt(top);
        scene.overlay().showControls(top, Pointing.DOWN, 25).rightClick().withItem(sandCore);
        scene.idle(7);
        core(scene, "sand");
        scene.idle(38);
        scene.overlay().showControls(top, Pointing.DOWN, 25).rightClick();
        scene.idle(7);
        core(scene, "empty");
        scene.idle(33);
        scene.overlay().showControls(top, Pointing.DOWN, 25).rightClick().withItem(sandCore);
        scene.idle(7);
        core(scene, "sand");
        scene.idle(38);

        // 每个框架只净化一级：左侧脏水（红）→ 右侧略脏的水（蓝）
        scene.overlay().showText(100).attachKeyFrame()
                .text("Dirty Water purifies to Slightly Dirty Water; do not chain frames")
                .pointAt(top);
        scene.overlay().showOutline(PonderPalette.RED, "dirty", util.select().fromTo(0, 1, 3, 0, 2, 3), 90);
        scene.overlay().showBigLine(PonderPalette.RED, PUMP_IN.getCenter(), FRAME.getCenter(), 90);
        scene.idle(20);
        scene.overlay().showBigLine(PonderPalette.BLUE, FRAME.getCenter(), PUMP_OUT.getCenter(), 70);
        scene.overlay().showOutline(PonderPalette.BLUE, "cleaner", util.select().fromTo(6, 1, 3, 6, 2, 3), 70);
        scene.idle(90);

        // 扳手翻的是 reversed，不是 facing；演示完再翻回去，与两侧水泵的方向保持一致
        scene.overlay().showText(110).attachKeyFrame()
                .text("Right-click the Filter Frame with a Wrench to reverse flow direction")
                .pointAt(top);
        reverse(scene, top, true);
        scene.overlay().chaseBoundingBoxOutline(PonderPalette.INPUT, "in", port(4), 45);
        scene.overlay().chaseBoundingBoxOutline(PonderPalette.OUTPUT, "out", port(3), 45);
        scene.idle(53);
        reverse(scene, top, false);
        scene.overlay().chaseBoundingBoxOutline(PonderPalette.INPUT, "in", port(3), 45);
        scene.overlay().chaseBoundingBoxOutline(PonderPalette.OUTPUT, "out", port(4), 45);
        scene.idle(55);

        core(scene, "clogged_sand");
        scene.overlay().showText(100).attachKeyFrame()
                .text("Clogged Filter Cores cannot be cleaned; right-click with a fresh one")
                .pointAt(top);
        scene.overlay().showOutline(PonderPalette.RED, "frame", util.select().position(FRAME), 40);
        scene.idle(40);
        scene.overlay().showControls(top, Pointing.DOWN, 25).rightClick().withItem(sandCore);
        scene.idle(7);
        core(scene, "sand");
        scene.effects().indicateSuccess(FRAME);
        scene.overlay().showOutline(PonderPalette.GREEN, "frame", util.select().position(FRAME), 40);
        scene.idle(63);
        scene.markAsFinished();
    }

    private static void core(CreateSceneBuilder scene, String core) {
        scene.world().modifyBlock(FRAME, state -> PonderStates.with(state, "core", core), false);
    }

    private static void reverse(CreateSceneBuilder scene, Vec3 top, boolean reversed) {
        scene.overlay().showControls(top, Pointing.DOWN, 20).rightClick().withItem(AllItems.WRENCH.asStack());
        scene.idle(7);
        scene.world().modifyBlock(FRAME, state -> PonderStates.with(state, "reversed", String.valueOf(reversed)), true);
    }

    /** 框架与水管的接口面（x 为接口平面）。 */
    private static AABB port(int x) {
        return new AABB(x, 1.5, 3.5, x, 1.5, 3.5).inflate(0.05, 0.35, 0.35);
    }

    private FilterFrameScenes() {
    }
}
