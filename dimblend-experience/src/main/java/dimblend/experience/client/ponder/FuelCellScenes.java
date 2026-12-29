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
 * 燃料电池（{@code createpropulsion:coral_generator}）思索（批次 1229 B2：补齐棋盘底板与完整供油管线，修正节奏）。
 */
final class FuelCellScenes {

    private static final BlockPos PUMP = new BlockPos(2, 1, 3);
    private static final BlockPos COG = new BlockPos(2, 1, 4);
    private static final BlockPos PIPE = new BlockPos(3, 1, 3);
    private static final BlockPos GENERATOR = new BlockPos(4, 1, 3);

    static void fuelCell(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("fuel_cell", "Fuel Cell");
        scene.configureBasePlate(0, 0, 7);
        scene.scaleSceneView(.9f);
        scene.showBasePlate();
        scene.idle(10);

        scene.world().showSection(util.select().fromTo(1, 1, 3, 4, 2, 4), Direction.DOWN);
        scene.idle(15);
        scene.world().setKineticSpeed(util.select().position(PUMP), 32);
        scene.world().setKineticSpeed(util.select().position(COG), -32);

        scene.overlay().showText(100).attachKeyFrame()
                .text("The Fuel Cell burns liquid fuel from the Diesel Generator fuel table at 10 mB/s — continuously, even while its buffer is full.")
                .pointAt(util.vector().topOf(GENERATOR));
        scene.idle(110);

        scene.overlay().showText(90).attachKeyFrame()
                .text("Fuel enters through any side; FE is extracted from the faces along its facing axis.")
                .pointAt(util.vector().centerOf(PIPE));
        scene.overlay().showOutline(PonderPalette.BLUE, "fuel_in", util.select().fromTo(PUMP, PIPE), 70);
        scene.overlay().showOutline(PonderPalette.OUTPUT, "fe_out", util.select().position(GENERATOR), 70);
        scene.idle(100);

        scene.overlay().showText(95).attachKeyFrame()
                .text("Output follows the live Alternator settings and the Fuel Cell extra efficiency factor, and is listed in JEI.")
                .pointAt(util.vector().centerOf(GENERATOR));
        scene.idle(105);

        scene.overlay().showText(105).attachKeyFrame()
                .text("It accepts Diesel Generator fuels only (never coral), emits lava-grade heat and black smoke while burning, and wastes energy beyond 1,000,000 FE.")
                .pointAt(util.vector().topOf(GENERATOR));
        var smoke = scene.effects().particleEmitterWithinBlockSpace(ParticleTypes.SMOKE,
                new Vec3(0.0D, 0.1D, 0.0D));
        scene.effects().emitParticles(util.vector().topOf(GENERATOR), smoke, 2, 70);
        scene.overlay().showOutline(PonderPalette.RED, "burns", util.select().position(GENERATOR), 85);
        scene.idle(115);
        scene.markAsFinished();
    }

    private FuelCellScenes() {
    }
}
