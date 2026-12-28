package dimblend.experience.client.ponder;

import com.simibubi.create.foundation.ponder.CreateSceneBuilder;
import net.createmod.ponder.api.PonderPalette;
import net.createmod.ponder.api.scene.SceneBuilder;
import net.createmod.ponder.api.scene.SceneBuildingUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.phys.Vec3;

/**
 * 离合器转速匹配耦合思索（2026-12-28，仅 create:clutch，反向离合器不做）：
 * 两端 0 转速可耦合；同向同速可耦合（合钩音 + 红石尘）；不匹配拒绝耦合（过载火花 + 护目镜红字）；
 * 红石信号撤销耦合尝试后恢复。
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
        scene.idle(5);

        var left = util.select().fromTo(0, 1, 2, 1, 1, 2);
        var right = util.select().fromTo(3, 1, 2, 4, 1, 2);
        var whole = util.select().fromTo(0, 1, 2, 4, 1, 2);
        var clutchLever = util.select().fromTo(CLUTCH, LEVER);
        scene.world().showSection(util.select().fromTo(0, 1, 2, 4, 2, 2), Direction.DOWN);
        scene.idle(10);

        // 初始：红石充能 → 离合器断开
        scene.world().toggleRedstonePower(clutchLever);
        scene.idle(15);

        scene.overlay().showText(130).attachKeyFrame()
                .text("A Clutch only couples when both ends are stopped, or spin at matching speed in the same direction.")
                .pointAt(util.vector().topOf(CLUTCH));
        scene.idle(70);

        // 1) 两端 0 转速 → 取消充能即尝试耦合：成功
        scene.overlay().showText(110).attachKeyFrame()
                .text("Both ends stopped: removing the signal couples them with a click and redstone dust.");
        scene.overlay().showControls(util.vector().topOf(LEVER), net.createmod.catnip.math.Pointing.DOWN, 35)
                .rightClick();
        scene.idle(20);
        scene.world().toggleRedstonePower(clutchLever);
        scene.effects().indicateRedstone(LEVER);
        var dust = scene.effects().particleEmitterWithinBlockSpace(DustParticleOptions.REDSTONE,
                new Vec3(0, 0.55, 0));
        scene.effects().emitParticles(util.vector().topOf(CLUTCH), dust, 1, 30);
        scene.overlay().showOutline(PonderPalette.GREEN, "coupled", util.select().position(CLUTCH), 45);
        scene.idle(60);

        // 2) 两端同向同速 → 耦合成功并带动右侧
        scene.overlay().showText(120).attachKeyFrame()
                .text("Both ends spinning the same way at the same speed: the Clutch couples and relays rotation.");
        scene.world().setKineticSpeed(whole, 32);
        scene.effects().rotationSpeedIndicator(COG);
        scene.overlay().showOutline(PonderPalette.GREEN, "coupled", util.select().position(CLUTCH), 45);
        scene.idle(75);

        // 3) 两端转速不匹配 → 拒绝耦合
        scene.world().toggleRedstonePower(clutchLever);
        scene.idle(15);
        scene.world().setKineticSpeed(left, -32);
        scene.world().setKineticSpeed(right, 32);
        scene.idle(15);
        scene.overlay().showText(140).attachKeyFrame()
                .text("Mismatched speeds or directions: coupling is refused — overstress sparks fly and goggles warn.")
                .pointAt(util.vector().topOf(CLUTCH));
        scene.world().toggleRedstonePower(clutchLever);
        scene.effects().indicateRedstone(LEVER);
        scene.overlay().showOutline(PonderPalette.RED, "rejected", util.select().position(CLUTCH), 60);
        var sparks = scene.effects().particleEmitterWithinBlockSpace(ParticleTypes.ENCHANTED_HIT,
                new Vec3(0, 0.55, 0));
        scene.effects().emitParticles(util.vector().topOf(CLUTCH), sparks, 1, 30);
        scene.idle(85);

        // 4) 撤销耦合尝试后重置；匹配转速再试即成功
        scene.overlay().showText(130).attachKeyFrame()
                .text("Power the Clutch again to cancel the attempt; matching the speeds lets it couple.");
        scene.world().toggleRedstonePower(clutchLever);
        scene.idle(20);
        scene.world().setKineticSpeed(whole, 32);
        scene.effects().rotationSpeedIndicator(COG);
        scene.idle(20);
        scene.world().toggleRedstonePower(clutchLever);
        scene.effects().indicateRedstone(LEVER);
        var dust2 = scene.effects().particleEmitterWithinBlockSpace(DustParticleOptions.REDSTONE,
                new Vec3(0, 0.55, 0));
        scene.overlay().showOutline(PonderPalette.GREEN, "coupled", util.select().position(CLUTCH), 50);
        scene.effects().emitParticles(util.vector().topOf(CLUTCH), dust2, 1, 25);
        scene.overlay().showOutline(PonderPalette.GREEN, "coupled", util.select().position(CLUTCH), 50);
        scene.idle(70);

        // 5) 额外建议：用模拟传动器统一控制列车速度与离合
        scene.overlay().showText(110).attachKeyFrame()
                .text("Consider using an Analog Transmission to control train speed and clutching.")
                .pointAt(util.vector().topOf(CLUTCH));
        scene.idle(70);
        scene.markAsFinished();
    }

    private ClutchScenes() {
    }
}