package dimblend.experience.client.ponder;

import com.simibubi.create.foundation.ponder.CreateSceneBuilder;
import net.createmod.catnip.math.Pointing;
import net.createmod.ponder.api.PonderPalette;
import net.createmod.ponder.api.scene.SceneBuilder;
import net.createmod.ponder.api.scene.SceneBuildingUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/**
 * 温石（{@code cold_sweat:thermolith}）思索：原版比例输出、脆冰模式（>30°C）、熔岩模式（<10°C）与外源红石抑制。
 */
final class ThermolithScenes {

    private static final BlockPos THERMOLITH = new BlockPos(2, 1, 2);
    private static final BlockPos WIRE = new BlockPos(3, 1, 2);
    private static final BlockPos LAMP = new BlockPos(4, 1, 2);
    private static final BlockPos LEVER = new BlockPos(2, 1, 3);

    static void modes(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("thermolith_modes", "Thermolith Modes & Redstone Stop");
        scene.configureBasePlate(0, 0, 5);
        scene.showBasePlate();
        scene.idle(10);

        scene.world().showSection(util.select().fromTo(THERMOLITH, LAMP), Direction.DOWN);
        scene.idle(15);

        // 1) 原版模式：按环境温度连续输出红石信号
        scene.overlay().showText(95).attachKeyFrame()
                .text("By default, a Thermolith outputs a redstone signal proportional to the ambient temperature.")
                .pointAt(util.vector().topOf(THERMOLITH));
        scene.world().modifyBlock(THERMOLITH, s -> PonderStates.with(s, "powered", "true"), false);
        scene.world().modifyBlock(WIRE, s -> PonderStates.with(s, "power", "8"), false);
        scene.world().modifyBlock(LAMP, s -> PonderStates.with(s, "lit", "true"), false);
        scene.idle(105);

        // 2) 脆冰右键 → 冰模式（>30°C 才输出满 15）
        scene.overlay().showText(100).attachKeyFrame()
                .text("Right-click with Fragile Ice to lock Ice Mode: outputs full strength only above 30°C.")
                .pointAt(util.vector().topOf(THERMOLITH));
        scene.overlay().showControls(util.vector().topOf(THERMOLITH), Pointing.DOWN, 40)
                .rightClick().withItem(PonderStates.item("dimblend_blocks:fragile_ice"));
        scene.idle(25);
        scene.world().modifyBlock(THERMOLITH,
                s -> PonderStates.with(PonderStates.with(s, "dimblend_mode", "ice"), "powered", "true"), false);
        scene.world().modifyBlock(WIRE, s -> PonderStates.with(s, "power", "15"), false);
        scene.overlay().showOutline(PonderPalette.BLUE, "ice_mode", util.select().position(THERMOLITH), 65);
        scene.idle(85);

        // 3) 岩浆块右键 → 熔岩模式（<10°C 才输出满 15；拆放恢复原版）
        scene.overlay().showText(105).attachKeyFrame()
                .text("Right-click with a Magma Block for Magma Mode: outputs full strength only below 10°C. Break to reset.")
                .pointAt(util.vector().topOf(THERMOLITH));
        scene.overlay().showControls(util.vector().topOf(THERMOLITH), Pointing.DOWN, 40)
                .rightClick().withItem(new ItemStack(Items.MAGMA_BLOCK));
        scene.idle(25);
        scene.world().modifyBlock(THERMOLITH,
                s -> PonderStates.with(PonderStates.with(s, "dimblend_mode", "magma"), "powered", "true"), false);
        scene.overlay().showOutline(PonderPalette.RED, "magma_mode", util.select().position(THERMOLITH), 70);
        scene.idle(90);

        // 4) 非输出侧通入外源红石信号 → 强制停止输出并冒红石粉尘
        scene.world().showSection(util.select().position(LEVER), Direction.NORTH);
        scene.idle(15);
        scene.overlay().showText(100).attachKeyFrame()
                .text("Supplying external redstone to any other side suppresses the Thermolith and forces its output to zero.")
                .pointAt(util.vector().topOf(LEVER));
        scene.overlay().showControls(util.vector().topOf(LEVER), Pointing.DOWN, 30).rightClick();
        scene.idle(20);
        scene.world().toggleRedstonePower(util.select().position(LEVER));
        scene.effects().indicateRedstone(LEVER);
        scene.world().modifyBlock(THERMOLITH,
                s -> PonderStates.with(PonderStates.with(s, "powered", "false"), "dimblend_suppressed", "true"), false);
        scene.world().modifyBlock(WIRE, s -> PonderStates.with(s, "power", "0"), false);
        scene.world().modifyBlock(LAMP, s -> PonderStates.with(s, "lit", "false"), false);
        var dust = scene.effects().particleEmitterWithinBlockSpace(
                DustParticleOptions.REDSTONE, new Vec3(0.0, 0.06, 0.0));
        scene.effects().emitParticles(util.vector().centerOf(THERMOLITH), dust, 3, 45);
        scene.overlay().showOutline(PonderPalette.RED, "suppressed", util.select().position(THERMOLITH), 65);
        scene.idle(90);

        scene.markAsFinished();
    }

    private ThermolithScenes() {
    }
}
