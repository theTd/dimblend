package dimblend.experience.client.ponder;

import com.simibubi.create.foundation.ponder.CreateSceneBuilder;
import net.createmod.ponder.api.PonderPalette;
import net.createmod.ponder.api.scene.SceneBuilder;
import net.createmod.ponder.api.scene.SceneBuildingUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * 蒸汽笛作列车汽笛：紧邻引擎即可鸣响、引擎种类决定音色、一次脉冲响一声、远处可闻。
 * 思索里不播真实音频，用张嘴动画与三种颜色的音符表示。
 */
final class SteamWhistleScenes {
    private static final BlockPos WHISTLE = new BlockPos(3, 3, 3);
    private static final BlockPos ENGINE = new BlockPos(4, 3, 3);
    private static final BlockPos LEVER = new BlockPos(2, 3, 3);
    /** 音符粒子的颜色参数，与实机三种音色一致。 */
    private static final double STEAM = 0.60;
    private static final double DIESEL = 0.08;
    private static final double ELECTRIC = 0.35;

    static void trainHorn(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("steam_whistle_train_horn", "Using the Steam Whistle as a Train Horn");
        scene.configureBasePlate(0, 0, 7);
        scene.showBasePlate();
        scene.idle(5);
        Vec3 whistleFront = util.vector().blockSurface(WHISTLE, Direction.NORTH);
        scene.world().showSection(util.select().fromTo(3, 1, 3, 4, 2, 3), Direction.DOWN);
        scene.idle(10);
        scene.world().showSection(util.select().position(ENGINE), Direction.DOWN);
        scene.idle(10);
        scene.world().showSection(util.select().position(WHISTLE), Direction.DOWN);
        scene.idle(15);

        scene.overlay().showText(110).attachKeyFrame()
                .text("Place a Steam Whistle on a tank next to a steam, diesel, or electric engine.")
                .pointAt(whistleFront);
        scene.overlay().showOutline(PonderPalette.GREEN, "pair", util.select().fromTo(WHISTLE, ENGINE), 100);
        scene.idle(80);
        scene.world().showSection(util.select().fromTo(2, 1, 3, 2, 3, 3), Direction.EAST);
        scene.idle(40);

        // 储罐下方始终没有热源
        scene.overlay().showText(200).attachKeyFrame()
                .text("Adjacent engine type sets the horn tone—no boiler heat required.")
                .pointAt(util.vector().blockSurface(ENGINE, Direction.NORTH));
        scene.idle(10);
        pulse(scene, util, STEAM);
        swap(scene, "createdieselgenerators:diesel_engine");
        pulse(scene, util, DIESEL);
        swap(scene, "createaddition:electric_motor");
        pulse(scene, util, ELECTRIC);
        scene.idle(40);

        scene.overlay().showText(120).attachKeyFrame()
                .text("Apply a redstone pulse to sound once; holding the signal won't repeat it.")
                .pointAt(util.vector().topOf(LEVER));
        scene.idle(10);
        lever(scene, util);
        horn(scene, util, ELECTRIC);
        // 拉杆仍保持开启，汽笛已经合嘴
        scene.overlay().showOutline(PonderPalette.RED, "held", util.select().position(LEVER), 60);
        scene.idle(65);
        lever(scene, util);
        scene.idle(25);

        scene.overlay().showText(120).attachKeyFrame()
                .text("Train horns carry across huge distances so distant players hear you coming.")
                .pointAt(whistleFront);
        lever(scene, util);
        scene.world().toggleRedstonePower(util.select().position(WHISTLE));
        notes(scene, ELECTRIC, 30);
        AABB wave = new AABB(WHISTLE);
        for (int i = 0; i < 8; i++) {
            scene.overlay().chaseBoundingBoxOutline(PonderPalette.OUTPUT, "wave", wave.inflate(i * 0.75, 0, i * 0.75), 12);
            scene.idle(8);
        }
        scene.world().toggleRedstonePower(util.select().position(WHISTLE));
        lever(scene, util);
        scene.idle(65);
        scene.markAsFinished();
    }

    private static void swap(CreateSceneBuilder scene, String id) {
        scene.world().setBlock(ENGINE, PonderStates.with(PonderStates.block(id), "facing", "east"), true);
        scene.idle(20);
    }

    /** 一次完整脉冲：拉杆开、鸣一声、拉杆关。 */
    private static void pulse(CreateSceneBuilder scene, SceneBuildingUtil util, double hue) {
        lever(scene, util);
        horn(scene, util, hue);
        lever(scene, util);
        scene.idle(10);
    }

    private static void horn(CreateSceneBuilder scene, SceneBuildingUtil util, double hue) {
        var whistle = util.select().position(WHISTLE);
        scene.world().toggleRedstonePower(whistle);
        notes(scene, hue, 25);
        scene.idle(30);
        scene.world().toggleRedstonePower(whistle);
    }

    private static void lever(CreateSceneBuilder scene, SceneBuildingUtil util) {
        scene.world().toggleRedstonePower(util.select().position(LEVER));
        scene.effects().indicateRedstone(LEVER);
    }

    private static void notes(CreateSceneBuilder scene, double hue, int ticks) {
        scene.effects().emitParticles(WHISTLE.getCenter().add(0, 0.9, -0.45), scene.effects()
                .simpleParticleEmitter(ParticleTypes.NOTE, new Vec3(hue, 0, 0)), 0.5f, ticks);
    }

    private SteamWhistleScenes() {
    }
}
