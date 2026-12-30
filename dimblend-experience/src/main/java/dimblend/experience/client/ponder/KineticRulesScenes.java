package dimblend.experience.client.ponder;

import com.simibubi.create.AllItems;
import com.simibubi.create.foundation.ponder.CreateSceneBuilder;
import net.createmod.catnip.math.Pointing;
import net.createmod.ponder.api.PonderPalette;
import net.createmod.ponder.api.scene.SceneBuilder;
import net.createmod.ponder.api.scene.SceneBuildingUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

/**
 * DimBlend 机械动力停机编辑规则 + 仪表盘单端半轴思索（追加在传动杆 / 齿轮 / 大齿轮思索末尾）。
 */
final class KineticRulesScenes {

    private static final BlockPos MOTOR = new BlockPos(1, 1, 2);
    private static final BlockPos SHAFT = new BlockPos(2, 1, 2);
    private static final BlockPos COG = new BlockPos(3, 1, 2);
    private static final BlockPos ENCASED = new BlockPos(4, 1, 2);
    private static final BlockPos GAUGE = new BlockPos(5, 1, 2);
    private static final BlockPos LARGE_COG = new BlockPos(3, 2, 3);

    static void safetyRules(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("kinetic_safety_rules", "Stop-Before-Edit & Single-Shaft Gauges");
        scene.configureBasePlate(0, 0, 7);
        scene.scaleSceneView(.9f);
        scene.showBasePlate();
        scene.idle(10);

        var line = util.select().fromTo(MOTOR, GAUGE);
        scene.world().showSection(line, Direction.DOWN);
        scene.world().showSection(util.select().position(LARGE_COG), Direction.DOWN);
        scene.idle(15);

        // 先让整条传动线转起来
        scene.world().setKineticSpeed(line, 32);
        scene.world().setKineticSpeed(util.select().position(LARGE_COG), -16);
        scene.idle(10);

        // 1) 运转中禁止扳手旋转
        scene.overlay().showText(95).attachKeyFrame()
                .text("Rotating a spinning kinetic block with a Wrench is blocked — stop the network to 0 RPM first.")
                .pointAt(util.vector().topOf(COG));
        scene.overlay().showControls(util.vector().topOf(COG), Pointing.DOWN, 40)
                .rightClick().withItem(AllItems.WRENCH.asStack());
        scene.overlay().showOutline(PonderPalette.RED, "rotate_blocked", util.select().position(COG), 75);
        scene.idle(105);

        // 2) 运转中潜行拆解：首拆拦截/仅拆机壳，4 秒内二次确认拆解生效
        scene.overlay().showText(105).attachKeyFrame()
                .text("Sneak-wrenching a spinning block is blocked once (or strips casing only). Sneak-wrench again within 4s to force dismantle.")
                .pointAt(util.vector().topOf(ENCASED));
        scene.overlay().showControls(util.vector().topOf(ENCASED), Pointing.DOWN, 35)
                .rightClick().whileSneaking().withItem(AllItems.WRENCH.asStack());
        scene.idle(25);
        scene.world().setBlock(ENCASED, PonderStates.with(PonderStates.block("create:shaft"), "axis", "x"), true);
        scene.world().setKineticSpeed(util.select().position(ENCASED), 32);
        scene.overlay().showOutline(PonderPalette.RED, "dismantle_warn", util.select().position(ENCASED), 65);
        scene.idle(85);

        // 3) 停机到 0 RPM 后可正常旋转/编辑
        scene.overlay().showText(90).attachKeyFrame()
                .text("Once the network is stopped at 0 RPM, kinetic components can be rotated, placed, and edited freely.")
                .pointAt(util.vector().topOf(SHAFT));
        scene.world().setKineticSpeed(line, 0);
        scene.world().setKineticSpeed(util.select().position(LARGE_COG), 0);
        scene.overlay().showOutline(PonderPalette.GREEN, "stopped_ok", util.select().fromTo(SHAFT, ENCASED), 70);
        scene.idle(100);

        // 4) 应力表/转速表仅单端有转轴（不穿透传力），且豁免停机限制随时可旋转
        scene.world().setKineticSpeed(line, 32);
        scene.world().setKineticSpeed(util.select().position(LARGE_COG), -16);
        scene.idle(10);
        scene.overlay().showText(100).attachKeyFrame()
                .text("Stressometers and Speedometers now have only one shaft end and never relay rotation through the back.")
                .pointAt(util.vector().topOf(GAUGE));
        scene.overlay().showOutline(PonderPalette.BLUE, "single_shaft", util.select().position(GAUGE), 80);
        scene.idle(110);

        scene.overlay().showText(95).attachKeyFrame()
                .text("Gauges are exempt from the 0 RPM rule and can be rotated with a Wrench even while spinning.")
                .pointAt(util.vector().topOf(GAUGE));
        scene.overlay().showControls(util.vector().topOf(GAUGE), Pointing.DOWN, 40)
                .rightClick().withItem(AllItems.WRENCH.asStack());
        scene.overlay().showOutline(PonderPalette.GREEN, "gauge_exempt", util.select().position(GAUGE), 75);
        scene.idle(105);

        scene.markAsFinished();
    }

    private KineticRulesScenes() {
    }
}
