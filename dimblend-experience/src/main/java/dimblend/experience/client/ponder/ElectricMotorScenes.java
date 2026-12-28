package dimblend.experience.client.ponder;

import com.simibubi.create.content.kinetics.gauge.StressGaugeBlockEntity;
import com.simibubi.create.content.redstone.analogLever.AnalogLeverBlockEntity;
import com.simibubi.create.foundation.ponder.CreateSceneBuilder;
import net.createmod.catnip.math.Pointing;
import net.createmod.ponder.api.PonderPalette;
import net.createmod.ponder.api.scene.SceneBuilder;
import net.createmod.ponder.api.scene.SceneBuildingUtil;
import net.createmod.ponder.api.scene.Selection;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.phys.Vec3;

/** 电动马达（Create Crafts & Additions）：替换上游基础幕（改为红石启动、按信号强度调速），并补上过载锁定。 */
final class ElectricMotorScenes {
    private static final BlockPos MOTOR = new BlockPos(1, 2, 3);
    private static final BlockPos ENERGY = new BlockPos(1, 1, 3);
    private static final BlockPos LEVER = new BlockPos(1, 2, 2);

    static void basics(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("electric_motor_basics", "Using the Electric Motor");
        var line = util.select().fromTo(1, 2, 3, 5, 2, 3);
        Vec3 panel = util.vector().blockSurface(MOTOR, Direction.WEST);
        setup(scene, util);

        scene.overlay().showText(100).attachKeyFrame()
                .text("Supply Forge Energy to the Electric Motor; it stays idle without redstone.")
                .pointAt(util.vector().topOf(MOTOR));
        scene.overlay().showOutline(PonderPalette.INPUT, "energy", util.select().position(ENERGY), 90);
        scene.idle(110);

        // 面板 64 RPM：强度 5 → 约 21，10 → 约 43，15 → 64
        scene.overlay().showText(140).attachKeyFrame()
                .text("Redstone strength (1–15) scales live speed and energy use up to panel RPM.")
                .pointAt(util.vector().topOf(LEVER));
        for (int signal = 5; signal <= 15; signal += 5) {
            signal(scene, util, signal);
            scene.world().setKineticSpeed(line, 64f * signal / 15);
            scene.effects().rotationSpeedIndicator(new BlockPos(4, 2, 3));
            scene.idle(45);
        }
        scene.idle(15);

        scene.overlay().showText(120).attachKeyFrame()
                .text("Adjust the side value panel to set target speed and direction.")
                .pointAt(panel);
        scene.overlay().showCenteredScrollInput(MOTOR, Direction.WEST, 100);
        scene.overlay().showControls(panel, Pointing.LEFT, 90).rightClick();
        scene.idle(30);
        scene.world().setKineticSpeed(line, 96);
        scene.effects().rotationDirectionIndicator(new BlockPos(4, 2, 3));
        scene.idle(45);
        scene.world().setKineticSpeed(line, -96);
        scene.effects().rotationDirectionIndicator(new BlockPos(4, 2, 3));
        scene.idle(55);

        scene.overlay().showText(110).attachKeyFrame()
                .text("Above 128 RPM, it plays distinct startup, running, and shutdown sounds.")
                .pointAt(util.vector().topOf(MOTOR));
        scene.world().setKineticSpeed(line, 192);
        scene.effects().rotationSpeedIndicator(new BlockPos(4, 2, 3));
        scene.effects().emitParticles(util.vector().topOf(MOTOR), scene.effects()
                .simpleParticleEmitter(ParticleTypes.NOTE, new Vec3(0.35, 0, 0)), 0.2f, 70);
        scene.idle(75);
        signal(scene, util, 0);
        scene.world().setKineticSpeed(line, 0);
        scene.idle(45);
        scene.markAsFinished();
    }

    static void overload(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("electric_motor_overload", "Electric Motor Overload Lock");
        var line = util.select().fromTo(1, 2, 3, 5, 2, 3);
        var extraLoad = util.select().fromTo(4, 2, 3, 5, 2, 3);
        var motor = util.select().position(MOTOR);
        Vec3 top = util.vector().topOf(MOTOR);
        scene.configureBasePlate(0, 0, 7);
        scene.showBasePlate();
        scene.idle(5);
        scene.world().showSection(util.select().fromTo(1, 1, 2, 3, 2, 3), Direction.DOWN);
        scene.idle(15);
        signal(scene, util, 15);
        turn(scene, util, line, 128, 0.5f);
        scene.effects().rotationSpeedIndicator(MOTOR);
        scene.idle(25);

        scene.overlay().showText(130).attachKeyFrame()
                .text("Overstress above 64 RPM locks it with sparks and alarms (≤ 64 RPM won't).")
                .pointAt(top);
        scene.world().showSection(extraLoad, Direction.WEST);
        scene.idle(15);
        turn(scene, util, line, 0, 1.125f);
        scene.effects().emitParticles(MOTOR.getCenter(), scene.effects()
                .particleEmitterWithinBlockSpace(ParticleTypes.ENCHANTED_HIT, new Vec3(0, 0.1, 0)), 3, 275);
        scene.overlay().showOutline(PonderPalette.RED, "motor", motor, 275);
        scene.idle(125);

        // 拉下拉杆也不会停：锁定照旧，耗能翻倍
        scene.overlay().showText(130).attachKeyFrame()
                .text("While locked, speed freezes, panel and redstone are ignored, and draw doubles.")
                .pointAt(util.vector().topOf(LEVER));
        scene.idle(15);
        signal(scene, util, 0);
        scene.idle(25);
        scene.overlay().showOutline(PonderPalette.INPUT, "energy", util.select().position(ENERGY), 85);
        scene.overlay().showBigLine(PonderPalette.INPUT, ENERGY.getCenter().add(-0.2, 0, -0.6),
                MOTOR.getCenter().add(-0.2, 0, -0.6), 85);
        scene.overlay().showBigLine(PonderPalette.INPUT, ENERGY.getCenter().add(0.2, 0, -0.6),
                MOTOR.getCenter().add(0.2, 0, -0.6), 85);
        scene.idle(100);

        scene.overlay().showText(120).attachKeyFrame()
                .text("Relieve network load or cut power to clear the lock—nothing breaks.")
                .pointAt(util.vector().topOf(4, 2, 3));
        scene.world().hideSection(extraLoad, Direction.EAST);
        scene.idle(15);
        dial(scene, util, 0);
        scene.overlay().showOutline(PonderPalette.GREEN, "motor", motor, 90);
        scene.effects().indicateSuccess(MOTOR);
        scene.idle(25);
        signal(scene, util, 15);
        turn(scene, util, line, 128, 0.5f);
        scene.effects().rotationSpeedIndicator(MOTOR);
        scene.idle(85);
        scene.markAsFinished();
    }

    private static void setup(CreateSceneBuilder scene, SceneBuildingUtil util) {
        scene.configureBasePlate(0, 0, 7);
        scene.showBasePlate();
        scene.idle(5);
        scene.world().showSection(util.select().fromTo(1, 1, 2, 1, 2, 3), Direction.DOWN);
        scene.idle(10);
        scene.world().showSection(util.select().fromTo(2, 1, 3, 5, 2, 3), Direction.WEST);
        scene.idle(20);
    }

    private static void signal(CreateSceneBuilder scene, SceneBuildingUtil util, int strength) {
        scene.world().modifyBlockEntityNBT(util.select().position(LEVER), AnalogLeverBlockEntity.class,
                nbt -> nbt.putInt("State", strength));
        scene.effects().indicateRedstone(LEVER);
    }

    private static void turn(CreateSceneBuilder scene, SceneBuildingUtil util, Selection line, float speed, float load) {
        scene.world().setKineticSpeed(line, speed);
        dial(scene, util, load);
    }

    private static void dial(CreateSceneBuilder scene, SceneBuildingUtil util, float load) {
        scene.world().modifyBlockEntityNBT(util.select().position(2, 2, 3), StressGaugeBlockEntity.class,
                nbt -> nbt.putFloat("Value", load));
    }

    private ElectricMotorScenes() {
    }
}
