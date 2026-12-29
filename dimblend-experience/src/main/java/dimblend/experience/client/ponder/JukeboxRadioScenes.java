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
 * 批次 1229 N4：唱片机电台思索（{@code minecraft:jukebox}，需 {@code dimblend_radio} 在场）。
 */
final class JukeboxRadioScenes {

    private static final BlockPos JUKEBOX = new BlockPos(2, 1, 2);
    private static final BlockPos TOP_LEVER = new BlockPos(2, 2, 2);
    private static final BlockPos SIDE_LEVER = new BlockPos(1, 1, 2);

    static void radio(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("jukebox_radio", "Jukebox Radio");
        scene.configureBasePlate(0, 0, 5);
        scene.showBasePlate();
        scene.idle(10);

        // 1) 空唱片机接入红石可作电台；塞入唱片恢复原版模式
        scene.world().showSection(util.select().position(JUKEBOX), Direction.DOWN);
        scene.idle(15);
        scene.overlay().showText(95).attachKeyFrame()
                .text("An empty Jukebox can act as a radio when powered by redstone; inserting a music disc restores vanilla playback.")
                .pointAt(util.vector().centerOf(JUKEBOX));
        scene.overlay().showOutline(PonderPalette.BLUE, "jukebox", util.select().position(JUKEBOX), 80);
        scene.idle(105);

        // 2) 顶部红石选台（1..14；0 或 15 旁路原版）
        scene.world().showSection(util.select().position(TOP_LEVER), Direction.DOWN);
        scene.idle(15);
        scene.overlay().showText(95).attachKeyFrame()
                .text("Top redstone strength selects the station (1-14); 0 or 15 keeps vanilla mode.")
                .pointAt(util.vector().centerOf(TOP_LEVER));
        scene.effects().indicateRedstone(TOP_LEVER);
        scene.overlay().showOutline(PonderPalette.GREEN, "station", util.select().position(TOP_LEVER), 80);
        scene.idle(105);

        // 3) 水平侧面红石调音量（0 停播），底部忽略
        scene.world().showSection(util.select().position(SIDE_LEVER), Direction.EAST);
        scene.idle(15);
        scene.overlay().showText(90).attachKeyFrame()
                .text("Side redstone strength adjusts volume (0 mutes); bottom signals are ignored.")
                .pointAt(util.vector().centerOf(SIDE_LEVER));
        scene.effects().indicateRedstone(SIDE_LEVER);
        var notes = scene.effects().particleEmitterWithinBlockSpace(ParticleTypes.NOTE, new Vec3(0.0, 0.25, 0.0));
        scene.effects().emitParticles(util.vector().topOf(JUKEBOX), notes, 1, 50);
        scene.overlay().showOutline(PonderPalette.OUTPUT, "volume", util.select().position(SIDE_LEVER), 75);
        scene.idle(100);

        // 4) 电台状态空手右键开调频界面，护目镜查看曲目
        scene.overlay().showText(95).attachKeyFrame()
                .text("While playing as a radio, right-click with an empty hand to open the tuning screen, or wear goggles to view track info.")
                .pointAt(util.vector().centerOf(JUKEBOX));
        scene.overlay().showControls(util.vector().blockSurface(JUKEBOX, Direction.NORTH), Pointing.RIGHT, 45)
                .rightClick();
        scene.idle(105);
        scene.markAsFinished();
    }

    private JukeboxRadioScenes() {
    }
}
