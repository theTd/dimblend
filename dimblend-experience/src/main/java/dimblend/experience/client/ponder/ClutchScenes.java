package dimblend.experience.client.ponder;

import com.simibubi.create.foundation.ponder.CreateSceneBuilder;
import net.createmod.catnip.math.Pointing;
import net.createmod.ponder.api.PonderPalette;
import net.createmod.ponder.api.scene.SceneBuilder;
import net.createmod.ponder.api.scene.SceneBuildingUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.phys.Vec3;

/**
 * 离合器转速匹配耦合思索（批次 1229 B2：补齐棋盘底板、修正每段文字停留与等待时长避免重叠）。
 */
final class ClutchScenes {

    private static final BlockPos CLUTCH = new BlockPos(2, 1, 2);
    private static final BlockPos LEVER = new BlockPos(2, 2, 2);
    private static final BlockPos COG = new BlockPos(4, 1, 2);

    static void coupling(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("clutch_coupling", "Speed-Matching Clutch Coupling");
        scene.configureBasePlate(0, 0, 5);
        scene.showBasePlate();
        scene.idle(10);

        var left = util.select().fromTo(0, 1, 2, 1, 1, 2);
        var right = util.select().fromTo(3, 1, 2, 4, 1, 2);
        var whole = util.select().fromTo(0, 1, 2, 4, 1, 2);
        var clutchLever = util.select().fromTo(CLUTCH, LEVER);
        scene.world().showSection(util.select().fromTo(0, 1, 2, 4, 2, 2), Direction.DOWN);
        scene.idle(15);

        // 初始：红石充能 → 离合器断开
        scene.world().toggleRedstonePower(clutchLever);
        scene.idle(15);

        scene.overlay().showText(95).attachKeyFrame()
                .text("A Clutch only couples when both ends are stopped, or spin at matching speed in the same direction.")
                .pointAt(util.vector().topOf(CLUTCH));
        scene.idle(105);

        // 1) 两端 0 转速 → 取消充能即尝试耦合：成功
        scene.overlay().showText(90).attachKeyFrame()
                .text("Both ends stopped: removing the signal couples them with a click and redstone dust.")
                .pointAt(util.vector().topOf(LEVER));
        scene.overlay().showControls(util.vector().topOf(LEVER), Pointing.DOWN, 30)
                .rightClick();
        scene.idle(25);
        scene.world().toggleRedstonePower(clutchLever);
        scene.effects().indicateRedstone(LEVER);
        var dust = scene.effects().particleEmitterWithinBlockSpace(DustParticleOptions.REDSTONE,
                new Vec3(0.0, 0.08, 0.0));
        scene.effects().emitParticles(util.vector().centerOf(CLUTCH), dust, 3, 25);
        scene.overlay().showOutline(PonderPalette.GREEN, "coupled", util.select().position(CLUTCH), 55);
        scene.idle(75);

        // 2) 两端同向同速 → 耦合成功并带动右侧
        scene.overlay().showText(90).attachKeyFrame()
                .text("Both ends spinning the same way at the same speed: the Clutch couples and relays rotation.")
                .pointAt(util.vector().centerOf(CLUTCH));
        scene.world().setKineticSpeed(whole, 32);
        scene.effects().rotationSpeedIndicator(COG);
        scene.overlay().showOutline(PonderPalette.GREEN, "coupled2", util.select().position(CLUTCH), 65);
        scene.idle(100);

        // 3) 两端转速不匹配 → 拒绝耦合
        scene.world().toggleRedstonePower(clutchLever);
        scene.idle(15);
        scene.world().setKineticSpeed(left, -32);
        scene.world().setKineticSpeed(right, 32);
        scene.idle(15);
        scene.overlay().showText(100).attachKeyFrame()
                .text("Mismatched speeds or directions: coupling is refused — overstress sparks fly and goggles warn.")
                .pointAt(util.vector().centerOf(CLUTCH));
        scene.world().toggleRedstonePower(clutchLever);
        scene.effects().indicateRedstone(LEVER);
        scene.overlay().showOutline(PonderPalette.RED, "rejected", util.select().position(CLUTCH), 70);
        var sparks = scene.effects().particleEmitterWithinBlockSpace(ParticleTypes.ENCHANTED_HIT,
                new Vec3(0.0, 0.08, 0.0));
        scene.effects().emitParticles(util.vector().centerOf(CLUTCH), sparks, 3, 25);
        scene.idle(110);

        // 4) 撤销耦合尝试后重置；匹配转速再试即成功
        scene.overlay().showText(95).attachKeyFrame()
                .text("Power the Clutch again to cancel the attempt; matching the speeds lets it couple.")
                .pointAt(util.vector().topOf(LEVER));
        scene.world().toggleRedstonePower(clutchLever);
        scene.idle(25);
        scene.world().setKineticSpeed(whole, 32);
        scene.effects().rotationSpeedIndicator(COG);
        scene.idle(25);
        scene.world().toggleRedstonePower(clutchLever);
        scene.effects().indicateRedstone(LEVER);
        var dust2 = scene.effects().particleEmitterWithinBlockSpace(DustParticleOptions.REDSTONE,
                new Vec3(0.0, 0.08, 0.0));
        scene.effects().emitParticles(util.vector().centerOf(CLUTCH), dust2, 3, 25);
        scene.overlay().showOutline(PonderPalette.GREEN, "coupled3", util.select().position(CLUTCH), 55);
        scene.idle(55);

        // 5) 额外建议：用模拟传动器统一控制列车速度与离合
        scene.overlay().showText(90).attachKeyFrame()
                .text("Consider using an Analog Transmission to control train speed and clutching.")
                .pointAt(util.vector().topOf(CLUTCH));
        scene.idle(100);
        scene.markAsFinished();
    }

    private ClutchScenes() {
    }
}
