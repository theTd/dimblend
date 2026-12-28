package dimblend.experience.client.ponder;

import com.simibubi.create.AllItems;
import com.simibubi.create.content.kinetics.gauge.StressGaugeBlockEntity;
import com.simibubi.create.foundation.ponder.CreateSceneBuilder;
import net.createmod.catnip.math.Pointing;
import net.createmod.ponder.api.PonderPalette;
import net.createmod.ponder.api.scene.SceneBuilder;
import net.createmod.ponder.api.scene.SceneBuildingUtil;
import net.createmod.ponder.api.scene.Selection;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * 柴油引擎（Create Diesel Generators）：替换上游"红石可停机"的基础幕，并为普通、组合式、大型三种引擎补上
 * 运转特性与过载修复。思索世界不跑本模组的服务端状态机，转速、烟雾和掉落都由场景直接演示。
 */
final class DieselEngineScenes {
    /** 小型柴油引擎的额定转速。 */
    private static final int RATED = 96;

    static void basics(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("diesel_engine_basics", "Using the Diesel Engine");
        BlockPos engine = new BlockPos(4, 2, 2);
        BlockPos second = new BlockPos(0, 2, 2);
        var line = util.select().fromTo(1, 2, 2, 4, 2, 2);
        plate(scene);
        scene.world().showSection(util.select().fromTo(1, 1, 2, 4, 2, 2), Direction.DOWN);
        scene.idle(10);
        fuelSupply(scene, util, 4);
        scene.idle(15);

        scene.overlay().showText(100).attachKeyFrame()
                .text("Pump liquid fuel into a Diesel Engine to generate rotational force.")
                .pointAt(util.vector().blockSurface(engine, Direction.NORTH));
        pump(scene, util, 4, 32);
        scene.overlay().showBigLine(PonderPalette.INPUT, new Vec3(4.5, 1.5, 4.5), new Vec3(4.5, 1.5, 2.5), 80);
        scene.idle(25);
        climb(scene, line, 16, RATED, 5);
        scene.effects().rotationSpeedIndicator(engine);
        scene.idle(50);

        // 停机靠断燃料：水泵停下，引擎随后熄火
        scene.overlay().showText(120).attachKeyFrame()
                .text("Control it via fuel supply; redstone cannot stop or throttle it.")
                .pointAt(util.vector().blockSurface(new BlockPos(4, 1, 3), Direction.NORTH));
        scene.overlay().showOutline(PonderPalette.INPUT, "pump", util.select().position(4, 1, 3), 110);
        scene.idle(25);
        pump(scene, util, 4, 0);
        scene.idle(15);
        scene.world().setKineticSpeed(line, 0);
        scene.idle(35);
        pump(scene, util, 4, 32);
        scene.idle(10);
        climb(scene, line, 16, RATED, 4);
        scene.idle(30);

        scene.overlay().showText(110).attachKeyFrame()
                .text("Connect only to a stationary shaft, or it breaks immediately.")
                .pointAt(util.vector().topOf(1, 2, 2));
        scene.effects().rotationSpeedIndicator(new BlockPos(1, 2, 2));
        scene.idle(20);
        scene.world().showSection(util.select().position(second), Direction.EAST);
        scene.idle(15);
        scene.overlay().showOutline(PonderPalette.RED, "second", util.select().position(second), 60);
        scene.world().destroyBlock(second);
        scene.idle(80);
        scene.markAsFinished();
    }

    static void running(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("diesel_running", "Diesel Engine Operation");
        BlockPos engine = new BlockPos(4, 2, 2);
        BlockPos dial = new BlockPos(2, 2, 2);
        BlockPos booster = new BlockPos(0, 2, 2);
        var line = util.select().fromTo(1, 2, 2, 4, 2, 2);
        plate(scene);
        scene.world().showSection(util.select().fromTo(1, 1, 2, 4, 2, 2), Direction.DOWN);
        fuelSupply(scene, util, 4);
        pump(scene, util, 4, 32);
        scene.idle(15);

        scene.overlay().showText(130).attachKeyFrame()
                .text("Diesel engines start slowly and climb to rated speed; stopping resets it.")
                .pointAt(util.vector().topOf(dial));
        climb(scene, line, 16, RATED, 7);
        scene.effects().rotationSpeedIndicator(engine);
        scene.idle(15);
        scene.world().setKineticSpeed(line, 0);
        scene.idle(20);
        climb(scene, line, 16, 32, 7);
        scene.idle(10);

        climb(scene, line, 40, RATED, 1);
        scene.overlay().showText(120).attachKeyFrame()
                .text("Near rated speed, output fluctuates naturally between 80% and 100%.")
                .pointAt(util.vector().topOf(dial));
        for (int speed : new int[] {82, 94, 78, 90, 85, 95}) {
            scene.idle(20);
            scene.world().setKineticSpeed(line, speed);
        }
        scene.idle(20);

        // 助推起步：先由另一动力源带动传动杆，点火后直接从额定的 80% 起爬
        scene.world().setKineticSpeed(line, 0);
        scene.idle(15);
        var boosterBlock = util.select().fromTo(0, 1, 2, 0, 2, 2);
        scene.world().showSection(boosterBlock, Direction.EAST);
        scene.idle(10);
        scene.overlay().showText(130).attachKeyFrame()
                .text("Pre-spinning the shaft faster triggers a boost start up to 80% speed.")
                .pointAt(util.vector().topOf(booster));
        var boosted = util.select().fromTo(0, 2, 2, 4, 2, 2);
        scene.world().setKineticSpeed(boosted, RATED * 0.8f);
        scene.effects().rotationSpeedIndicator(booster);
        scene.overlay().showOutline(PonderPalette.INPUT, "booster", util.select().position(booster), 50);
        scene.idle(55);
        scene.overlay().showOutline(PonderPalette.OUTPUT, "engine", util.select().position(engine), 60);
        scene.effects().indicateSuccess(engine);
        climb(scene, boosted, 80, RATED, 10);
        scene.idle(55);

        scene.world().hideSection(util.select().fromTo(0, 1, 2, 4, 2, 2), Direction.UP);
        scene.world().hideSection(fuelBlocks(util, 4), Direction.UP);
        scene.idle(25);
        BlockPos huge = new BlockPos(2, 1, 3);
        BlockPos extra = new BlockPos(2, 5, 3);
        var shafts = util.select().fromTo(1, 3, 3, 3, 3, 3);
        scene.world().showSection(shafts, Direction.DOWN);
        scene.idle(5);
        scene.world().showSection(util.select().position(huge), Direction.UP);
        scene.idle(15);
        scene.overlay().showText(120).attachKeyFrame()
                .text("Place only on stationary shafts; limit one Huge Diesel Engine per shaft.")
                .pointAt(util.vector().blockSurface(new BlockPos(2, 3, 3), Direction.NORTH));
        scene.overlay().showOutline(PonderPalette.GREEN, "huge", util.select().position(huge), 40);
        scene.idle(40);
        scene.world().showSection(util.select().position(extra), Direction.DOWN);
        scene.idle(15);
        scene.overlay().showOutline(PonderPalette.RED, "extra", util.select().position(extra), 25);
        scene.idle(25);
        scene.world().hideSection(util.select().position(extra), Direction.UP);
        scene.idle(15);
        scene.world().setKineticSpeed(shafts, 64);
        scene.effects().rotationSpeedIndicator(new BlockPos(1, 3, 3));
        scene.idle(45);
        scene.markAsFinished();
    }

    static void overload(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("diesel_overload", "Diesel Engine Overload & Repair");
        BlockPos engine = new BlockPos(5, 2, 2);
        BlockPos gauge = new BlockPos(4, 2, 2);
        Vec3 center = engine.getCenter();
        Vec3 top = util.vector().topOf(engine);
        var line = util.select().fromTo(1, 2, 2, 5, 2, 2);
        var extraLoad = util.select().fromTo(1, 2, 2, 2, 2, 2);
        plate(scene);
        scene.world().showSection(util.select().fromTo(3, 1, 2, 5, 2, 2), Direction.DOWN);
        fuelSupply(scene, util, 5);
        pump(scene, util, 5, 32);
        scene.idle(10);
        run(scene, util, line, gauge, 0.45f);
        scene.idle(20);

        scene.overlay().showText(130).attachKeyFrame()
                .text("Overstress gives a 2-second warning; relieve load in time to stay safe.")
                .pointAt(top);
        scene.world().showSection(extraLoad, Direction.DOWN);
        scene.idle(15);
        overstress(scene, util, line, gauge);
        scene.overlay().showOutline(PonderPalette.RED, "engine", util.select().position(engine), 30);
        scene.idle(30);
        scene.world().hideSection(extraLoad, Direction.UP);
        scene.idle(10);
        run(scene, util, line, gauge, 0.45f);
        scene.effects().indicateSuccess(engine);
        scene.overlay().showOutline(PonderPalette.GREEN, "engine", util.select().position(engine), 50);
        scene.idle(85);

        scene.overlay().showText(130).attachKeyFrame()
                .text("Ignoring it causes heavy smoke and an unstoppable shutdown, damaging it.")
                .pointAt(top);
        scene.world().showSection(extraLoad, Direction.DOWN);
        scene.idle(15);
        overstress(scene, util, line, gauge);
        scene.overlay().showOutline(PonderPalette.RED, "engine", util.select().position(engine), 105);
        scene.idle(40);
        smoke(scene, center, ParticleTypes.LARGE_SMOKE, 5, 45);
        scene.idle(45);
        smoke(scene, center, ParticleTypes.EXPLOSION, 2, 3);
        scene.idle(40);

        // 损坏后：扳手无效，直接破坏只掉废料；随后把方块复原，接着演示修复
        scene.overlay().showText(150).attachKeyFrame()
                .text("Damaged engines give no power, resist the Wrench, and drop scrap.")
                .pointAt(top);
        smoke(scene, center, ParticleTypes.SMOKE, 1, 70);
        scene.overlay().showControls(top, Pointing.DOWN, 35).rightClick().withItem(AllItems.WRENCH.asStack());
        scene.overlay().showOutline(PonderPalette.RED, "engine", util.select().position(engine), 40);
        scene.idle(50);
        scene.overlay().showControls(top, Pointing.DOWN, 20).leftClick();
        scene.idle(20);
        scene.world().destroyBlock(engine);
        var scrap = scene.world().createItemEntity(center, new Vec3(0, 0.15, 0),
                AllItems.BRASS_SHEET.asStack(2));
        scene.idle(75);
        scene.world().modifyEntity(scrap, Entity::discard);
        scene.world().restoreBlocks(util.select().position(engine));
        scene.world().hideSection(extraLoad, Direction.UP);
        smoke(scene, center, ParticleTypes.SMOKE, 1, 50);
        scene.idle(20);

        scene.overlay().showText(110).attachKeyFrame()
                .text("Right-click a damaged engine with an Engine Piston to repair it.")
                .pointAt(top);
        scene.idle(10);
        scene.overlay().showControls(top, Pointing.DOWN, 30).rightClick()
                .withItem(PonderStates.item("createdieselgenerators:engine_piston"));
        scene.idle(20);
        scene.effects().indicateSuccess(engine);
        scene.overlay().showOutline(PonderPalette.GREEN, "engine", util.select().position(engine), 50);
        dial(scene, util, gauge, 0.45f);
        climb(scene, line, 16, RATED, 5);
        scene.effects().rotationSpeedIndicator(engine);
        scene.idle(50);
        scene.markAsFinished();
    }

    private static void plate(CreateSceneBuilder scene) {
        scene.configureBasePlate(0, 0, 7);
        scene.showBasePlate();
        scene.idle(5);
    }

    /** 引擎 (x, 2, 2) 后方的油罐、水泵与传动。 */
    private static Selection fuelBlocks(SceneBuildingUtil util, int x) {
        return util.select().fromTo(x, 1, 3, x + 1, 2, 5);
    }

    private static void fuelSupply(CreateSceneBuilder scene, SceneBuildingUtil util, int x) {
        scene.world().showSection(fuelBlocks(util, x), Direction.NORTH);
        scene.idle(10);
    }

    private static void pump(CreateSceneBuilder scene, SceneBuildingUtil util, int x, float speed) {
        scene.world().setKineticSpeed(util.select().position(x, 1, 3), -speed);
        scene.world().setKineticSpeed(util.select().fromTo(x + 1, 1, 3, x + 1, 1, 5), speed);
    }

    /** 每 {@code ticks} 刻提高 8 RPM，直到额定转速。 */
    private static void climb(CreateSceneBuilder scene, Selection line,
            int from, int to, int ticks) {
        for (int speed = from; speed <= to; speed += 8) {
            scene.world().setKineticSpeed(line, speed);
            scene.idle(ticks);
        }
    }

    private static void run(CreateSceneBuilder scene, SceneBuildingUtil util,
            Selection line, BlockPos gauge, float load) {
        scene.world().setKineticSpeed(line, RATED);
        dial(scene, util, gauge, load);
    }

    /** 过载的动力网络整体停转，应力表打满。 */
    private static void overstress(CreateSceneBuilder scene, SceneBuildingUtil util,
            Selection line, BlockPos gauge) {
        scene.world().setKineticSpeed(line, 0);
        dial(scene, util, gauge, 1.125f);
    }

    private static void dial(CreateSceneBuilder scene, SceneBuildingUtil util, BlockPos gauge, float load) {
        scene.world().modifyBlockEntityNBT(util.select().position(gauge), StressGaugeBlockEntity.class,
                nbt -> nbt.putFloat("Value", load));
    }

    private static void smoke(CreateSceneBuilder scene, Vec3 at, ParticleOptions particle, float amount, int ticks) {
        scene.effects().emitParticles(at, scene.effects()
                .particleEmitterWithinBlockSpace(particle, new Vec3(0, 0.05, 0)), amount, ticks);
    }

    private DieselEngineScenes() {
    }
}
