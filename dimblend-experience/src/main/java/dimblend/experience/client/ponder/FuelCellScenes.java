package dimblend.experience.client.ponder;

import com.simibubi.create.foundation.ponder.CreateSceneBuilder;
import net.createmod.ponder.api.PonderPalette;
import net.createmod.ponder.api.scene.SceneBuilder;
import net.createmod.ponder.api.scene.SceneBuildingUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.phys.Vec3;

/**
 * 燃料电池（{@code createpropulsion:coral_generator}）思索（2026-12-28，Item 7）：
 * 10 mB/s 持续燃烧、CDG 燃料表、侧面进液 / FACING 轴出电、实时配置与 JEI、
 * 只吃 CDG 燃料（拒珊瑚）、岩浆级热源 + 黑烟、满电也烧（1,000,000 FE 上限溢出丢弃）。
 */
final class FuelCellScenes {

    private static final BlockPos GENERATOR = new BlockPos(2, 1, 2);
    private static final BlockPos PIPE = new BlockPos(1, 1, 2);

    static void fuelCell(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("fuel_cell", "Fuel Cell");
        scene.configureBasePlate(0, 0, 5);
        scene.showBasePlate();
        scene.idle(5);

        scene.world().showSection(util.select().fromTo(0, 1, 2, 2, 1, 2), Direction.DOWN);
        scene.idle(10);

        scene.overlay().showText(120).attachKeyFrame()
                .text("The Fuel Cell burns liquid fuel from the Diesel Generator fuel table at 10 mB/s — continuously, even while its buffer is full.")
                .pointAt(util.vector().topOf(GENERATOR));
        scene.idle(125);

        scene.overlay().showText(100).attachKeyFrame()
                .text("Fuel enters through any side; FE is extracted from the faces along its facing axis.")
                .pointAt(util.vector().topOf(GENERATOR));
        scene.overlay().showOutline(PonderPalette.BLUE, "fuel_in", util.select().position(PIPE), 60);
        scene.idle(105);

        scene.overlay().showText(120).attachKeyFrame()
                .text("Output follows the live Alternator settings and the Fuel Cell extra efficiency factor, and is listed in JEI.")
                .pointAt(util.vector().centerOf(GENERATOR));
        scene.idle(125);

        scene.overlay().showText(140).attachKeyFrame()
                .text("It accepts Diesel Generator fuels only (never coral), emits lava-grade heat and black smoke while burning, and wastes energy beyond 1,000,000 FE.")
                .pointAt(util.vector().topOf(GENERATOR));
        var smoke = scene.effects().particleEmitterWithinBlockSpace(ParticleTypes.SMOKE,
                new Vec3(0.5D, 1.04D, 0.5D));
        scene.effects().emitParticles(util.vector().topOf(GENERATOR), smoke, 1, 60);
        scene.overlay().showOutline(PonderPalette.RED, "burns", util.select().position(GENERATOR), 80);
        scene.idle(145);
        scene.markAsFinished();
    }

    private FuelCellScenes() {
    }
}