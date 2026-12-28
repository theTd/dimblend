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
 * 交流发电机物理转向架再生制动思索（2026-12-28，Item 8）：
 * 面朝下贴在 physics_bogey 上（带黄铜套环）→ 制动时旋转并储电 → 2 m/s 以下平滑衰减到 0。
 */
final class AlternatorScenes {

    private static final BlockPos BOGEY = new BlockPos(2, 1, 2);
    private static final BlockPos ALTERNATOR = new BlockPos(2, 2, 2);

    static void alternatorRegen(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("alternator_regen", "Alternator Regenerative Braking");
        scene.configureBasePlate(0, 0, 5);
        scene.showBasePlate();
        scene.idle(5);

        scene.world().showSection(util.select().fromTo(2, 1, 2, 2, 2, 2), Direction.DOWN);
        scene.idle(10);

        scene.overlay().showText(130).attachKeyFrame()
                .text("Place an Alternator face-down on a Physics Bogey: a brass collar forms around its shaft.")
                .pointAt(util.vector().blockSurface(ALTERNATOR, Direction.UP));
        scene.overlay().showOutline(PonderPalette.BLUE, "mounted", util.select().fromTo(BOGEY, ALTERNATOR), 70);
        scene.idle(75);

        scene.overlay().showText(130).attachKeyFrame()
                .text("While the bogey brakes, braking energy spins the alternator and stores FE.")
                .pointAt(util.vector().centerOf(ALTERNATOR));
        scene.world().setKineticSpeed(util.select().position(ALTERNATOR), 96);
        scene.effects().rotationSpeedIndicator(ALTERNATOR);
        var sparks = scene.effects().particleEmitterWithinBlockSpace(ParticleTypes.ENCHANTED_HIT,
                new Vec3(0.5D, 0.5D, 0.5D));
        scene.effects().emitParticles(util.vector().centerOf(ALTERNATOR), sparks, 1, 40);
        scene.overlay().showOutline(PonderPalette.GREEN, "charging",
                util.select().fromTo(BOGEY, ALTERNATOR), 70);
        scene.idle(80);

        scene.overlay().showText(130).attachKeyFrame()
                .text("Below 2 m/s the rotation smoothly decays to zero as the train comes to a stop.")
                .pointAt(util.vector().topOf(ALTERNATOR));
        scene.world().setKineticSpeed(util.select().position(ALTERNATOR), 32);
        scene.idle(30);
        scene.world().setKineticSpeed(util.select().position(ALTERNATOR), 0);
        scene.idle(45);

        scene.overlay().showText(120).attachKeyFrame()
                .text("A mounted alternator takes no stress and skips idle drain while the train is fast.")
                .pointAt(util.vector().topOf(ALTERNATOR));
        scene.idle(125);
        scene.markAsFinished();
    }

    private AlternatorScenes() {
    }
}