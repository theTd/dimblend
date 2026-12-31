package dimblend.experience.client.ponder;

import com.simibubi.create.foundation.ponder.CreateSceneBuilder;
import net.createmod.catnip.math.Pointing;
import net.createmod.ponder.api.PonderPalette;
import net.createmod.ponder.api.scene.SceneBuilder;
import net.createmod.ponder.api.scene.SceneBuildingUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.phys.Vec3;

/**
 * 列车集中供暖/冷气（强加载 Sable 专属）思索：挂载于锅炉 / 冷冻盒 / 烟囱。
 */
final class TrainHvacScenes {

    private static final BlockPos BOILER = new BlockPos(1, 1, 2);
    private static final BlockPos BOILER_LEVER = new BlockPos(1, 2, 2);
    private static final BlockPos HOT_PUMP = new BlockPos(2, 1, 2);
    private static final BlockPos HOT_DRIVE = new BlockPos(2, 1, 3);
    private static final BlockPos HOT_MOTOR = new BlockPos(1, 1, 3);
    private static final BlockPos VENT_1 = new BlockPos(4, 2, 2);
    private static final BlockPos VENT_2 = new BlockPos(6, 2, 2);
    private static final BlockPos COLD_PUMP = new BlockPos(7, 1, 2);
    private static final BlockPos ICEBOX = new BlockPos(8, 1, 2);
    private static final BlockPos ICEBOX_LEVER = new BlockPos(8, 2, 2);
    private static final BlockPos COLD_DRIVE = new BlockPos(7, 1, 3);
    private static final BlockPos COLD_MOTOR = new BlockPos(8, 1, 3);

    static void centralHvac(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("train_central_hvac", "Train Central Heating & Cooling");
        scene.configureBasePlate(0, 0, 9);
        scene.scaleSceneView(.8f);
        scene.showBasePlate();
        scene.idle(10);

        // 展示热源侧：锅炉 + 拉杆 + 背对高压水泵 + 动力 + 管道 + 两个出风口烟囱（含铜机壳出风口）
        scene.world().showSection(util.select().fromTo(1, 1, 2, 6, 2, 3), Direction.DOWN);
        scene.idle(15);

        // 1) 强加载列车上，背对高压水泵触发泵驱模式（6 面均可接，单台机器最多同时供 1 台高压水泵）
        scene.overlay().showText(105).attachKeyFrame()
                .text("On force-loaded trains, placing an outward High Pressure Pump on any side of a Boiler or Icebox switches it to central HVAC mode (at most 1 pump per machine).")
                .pointAt(util.vector().topOf(HOT_PUMP));
        scene.overlay().showOutline(PonderPalette.BLUE, "boiler_pump",
                util.select().fromTo(BOILER, HOT_PUMP), 85);
        scene.idle(115);

        // 2) 红石启动 + ≥64 RPM 送入热气/冷气到加压管道（不存液，强制灌液会爆）
        scene.overlay().showText(105).attachKeyFrame()
                .text("Power the machine with redstone and run the pump at 64 RPM or more to feed Hot or Cold Air into Pressured Tubes (liquids explode it).")
                .pointAt(util.vector().topOf(BOILER_LEVER));
        scene.overlay().showControls(util.vector().topOf(BOILER_LEVER), Pointing.DOWN, 30).rightClick();
        scene.idle(20);
        scene.world().toggleRedstonePower(util.select().position(BOILER_LEVER));
        scene.effects().indicateRedstone(BOILER_LEVER);
        scene.world().modifyBlock(BOILER, s -> PonderStates.with(s, "lit", "true"), false);
        scene.world().setKineticSpeed(util.select().position(HOT_MOTOR), 64);
        scene.world().setKineticSpeed(util.select().position(HOT_DRIVE), 64);
        scene.world().setKineticSpeed(util.select().position(HOT_PUMP), -64);
        scene.effects().rotationSpeedIndicator(HOT_PUMP);
        scene.idle(95);

        // 3) 64 RPM 只供应距离最近的 1 个出风口烟囱（16 格 / 4000 格空间 / 温暖/凉爽 V~VIII 级）
        scene.overlay().showText(105).attachKeyFrame()
                .text("Each 64 RPM step supplies 1 nearest connected Smokestack (64/128/192/256 RPM for 1/2/3/4 outlets; each active outlet starts at Level V and ramps to Level VIII across 16 blocks / 4000 volume).")
                .pointAt(util.vector().topOf(VENT_1));
        scene.overlay().showOutline(PonderPalette.GREEN, "vent1", util.select().position(VENT_1), 80);
        var warm1 = scene.effects().particleEmitterWithinBlockSpace(ParticleTypes.FLAME, new Vec3(0.0, 0.08, 0.0));
        scene.effects().emitParticles(util.vector().topOf(VENT_1), warm1, 2, 70);
        scene.idle(115);

        // 4) 提速到 128 RPM（或多台机器叠加）供应更远处烟囱；裸露烟囱可套铜机壳（出风口为 7/8 高度）；燃料按活跃出风口数倍增
        scene.overlay().showText(105).attachKeyFrame()
                .text("Raising pump speed to 128 RPM — or adding more machines — supplies farther outlets (copper-encased outlets stay 7/8 tall). Fuel burn scales with active outlets.")
                .pointAt(util.vector().topOf(VENT_2));
        scene.world().setKineticSpeed(util.select().position(HOT_MOTOR), 128);
        scene.world().setKineticSpeed(util.select().position(HOT_DRIVE), 128);
        scene.world().setKineticSpeed(util.select().position(HOT_PUMP), -128);
        scene.effects().rotationSpeedIndicator(HOT_PUMP);
        scene.overlay().showOutline(PonderPalette.GREEN, "vent2", util.select().position(VENT_2), 80);
        scene.effects().emitParticles(util.vector().topOf(VENT_1), warm1, 2, 70);
        scene.effects().emitParticles(util.vector().topOf(VENT_2), warm1, 2, 70);
        scene.idle(115);

        // 5) 车上没人（或全员坐在坐垫上挂机）时出风口自动停风，无活跃出风口时机器待机不耗燃料
        scene.overlay().showText(110).attachKeyFrame()
                .text("If a carriage has no players — or everyone on it is sitting on a Seat — its vents automatically shut off, and idle machines enter standby without burning fuel.")
                .pointAt(util.vector().topOf(VENT_1));
        scene.overlay().showOutline(PonderPalette.BLUE, "vent_standby",
                util.select().fromTo(VENT_1, VENT_2), 85);
        scene.idle(120);

        // 6) 揭示右侧冷气源：同时通入热气与冷气 → 中和（不炸管，但所有烟囱停止出风）
        scene.world().showSection(util.select().fromTo(7, 1, 2, 8, 2, 3), Direction.WEST);
        scene.idle(15);
        scene.world().toggleRedstonePower(util.select().position(ICEBOX_LEVER));
        scene.effects().indicateRedstone(ICEBOX_LEVER);
        scene.world().modifyBlock(ICEBOX, s -> PonderStates.with(s, "frosted", "true"), false);
        scene.world().setKineticSpeed(util.select().position(COLD_MOTOR), 64);
        scene.world().setKineticSpeed(util.select().position(COLD_DRIVE), 64);
        scene.world().setKineticSpeed(util.select().position(COLD_PUMP), -64);
        scene.overlay().showText(105).attachKeyFrame()
                .text("Feeding both Hot Air and Cold Air into the same tube neutralizes it: goggles show Neutralized and all vents stop safely.")
                .pointAt(util.vector().topOf(new BlockPos(5, 1, 2)));
        scene.overlay().showOutline(PonderPalette.RED, "neutralized",
                util.select().fromTo(3, 1, 2, 6, 1, 2), 85);
        scene.idle(115);

        scene.markAsFinished();
    }

    private TrainHvacScenes() {
    }
}
