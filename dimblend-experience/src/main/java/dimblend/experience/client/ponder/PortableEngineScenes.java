package dimblend.experience.client.ponder;

import com.simibubi.create.foundation.ponder.CreateSceneBuilder;
import net.createmod.catnip.math.Pointing;
import net.createmod.ponder.api.PonderPalette;
import net.createmod.ponder.api.scene.SceneBuilder;
import net.createmod.ponder.api.scene.SceneBuildingUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/** 便携式引擎（Simulated）：同一动力网络限一台、多余的会损坏掉落、不能与物理转向架同网、离合器可分隔网络。 */
final class PortableEngineScenes {
    private static final BlockPos ENGINE = new BlockPos(0, 2, 3);
    private static final BlockPos CLUTCH = new BlockPos(2, 2, 3);
    private static final BlockPos LEVER = new BlockPos(2, 3, 3);
    private static final BlockPos SECOND = new BlockPos(4, 3, 3);
    private static final BlockPos BOGEY = new BlockPos(5, 2, 3);

    static void limit(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("portable_engine_limit", "Portable Engine Limits");
        scene.configureBasePlate(0, 0, 7);
        scene.showBasePlate();
        scene.idle(5);

        var line = util.select().fromTo(0, 2, 3, 4, 2, 3);
        scene.world().showSection(util.select().fromTo(0, 1, 3, 2, 2, 3), Direction.DOWN);
        scene.world().showSection(util.select().fromTo(3, 2, 3, 4, 2, 3), Direction.DOWN);
        scene.idle(15);
        lit(scene, true);
        scene.world().setKineticSpeed(line, 32);
        scene.effects().rotationSpeedIndicator(new BlockPos(1, 2, 3));
        scene.idle(10);

        // 静止的网络同样只认一台：熄火后外框不变
        scene.overlay().showText(110).attachKeyFrame()
                .text("Each kinetic network allows at most one Portable Engine, even when idle.")
                .pointAt(util.vector().topOf(ENGINE));
        scene.overlay().showOutline(PonderPalette.GREEN, "network", line, 100);
        scene.idle(50);
        lit(scene, false);
        scene.world().setKineticSpeed(line, 0);
        scene.idle(70);

        scene.world().showSection(util.select().position(3, 3, 3), Direction.DOWN);
        scene.idle(15);
        scene.overlay().showText(120).attachKeyFrame()
                .text("Adding a second or merging networks breaks extra engines with their fuel.")
                .pointAt(util.vector().topOf(SECOND));
        scene.world().showSection(util.select().position(SECOND), Direction.WEST);
        scene.idle(20);
        scene.overlay().showOutline(PonderPalette.RED, "second", util.select().position(SECOND), 40);
        scene.idle(10);
        breakEngine(scene, SECOND, "simulated:blue_portable_engine");
        scene.idle(35);
        scene.world().hideSection(util.select().position(3, 3, 3), Direction.UP);
        scene.idle(15);

        scene.overlay().showText(140).attachKeyFrame()
                .text("Connecting to a Physics Bogey breaks them all; disengaged clutches split.")
                .pointAt(util.vector().topOf(BOGEY));
        scene.world().showSection(util.select().fromTo(4, 1, 3, 6, 1, 3), Direction.UP);
        scene.world().showSection(util.select().position(BOGEY), Direction.DOWN);
        scene.idle(20);
        scene.overlay().showOutline(PonderPalette.RED, "network", util.select().fromTo(ENGINE, BOGEY), 40);
        scene.idle(10);
        breakEngine(scene, ENGINE, "simulated:red_portable_engine");
        scene.idle(5);
        // 离合器通电即断开：左右两侧各成一网，左侧可以重新装上引擎
        scene.world().showSection(util.select().position(LEVER), Direction.DOWN);
        scene.idle(15);
        scene.world().toggleRedstonePower(util.select().fromTo(CLUTCH, LEVER));
        scene.effects().indicateRedstone(LEVER);
        scene.idle(15);
        scene.world().restoreBlocks(util.select().position(ENGINE));
        scene.idle(10);
        lit(scene, true);
        scene.world().setKineticSpeed(util.select().fromTo(ENGINE, CLUTCH), 32);
        scene.effects().indicateSuccess(ENGINE);
        scene.overlay().showOutline(PonderPalette.GREEN, "network", util.select().fromTo(0, 2, 3, 1, 2, 3), 60);
        scene.overlay().showOutline(PonderPalette.BLUE, "bogey", util.select().fromTo(3, 2, 3, 5, 2, 3), 60);
        scene.idle(80);

        // 2026-12-28：禁全部自动化 I/O——只能玩家手动右键塞燃料/取出
        scene.overlay().showText(100).attachKeyFrame()
                .text("Only players can add or remove fuel by hand — hoppers, funnels and Mechanical Arms cannot.")
                .pointAt(util.vector().topOf(ENGINE));
        scene.overlay().showControls(util.vector().topOf(ENGINE), Pointing.DOWN, 40)
                .rightClick().withItem(new ItemStack(Items.COAL));
        scene.idle(30);
        scene.overlay().showOutline(PonderPalette.RED, "automation", util.select().position(ENGINE), 60);
        scene.idle(80);
        scene.markAsFinished();
    }

    private static void lit(CreateSceneBuilder scene, boolean lit) {
        scene.world().modifyBlock(ENGINE, state -> PonderStates.with(state, "lit", String.valueOf(lit)), false);
    }

    /** 引擎损坏并掉落本体与燃料，稍后清掉掉落物，免得挡住后面的演示。 */
    private static void breakEngine(CreateSceneBuilder scene, BlockPos pos, String item) {
        scene.world().destroyBlock(pos);
        var engine = scene.world().createItemEntity(pos.getCenter(), new Vec3(0, 0.15, -0.08), PonderStates.item(item));
        var fuel = scene.world().createItemEntity(pos.getCenter(), new Vec3(0.03, 0.15, -0.05), new ItemStack(Items.COAL));
        scene.idle(40);
        scene.world().modifyEntity(engine, Entity::discard);
        scene.world().modifyEntity(fuel, Entity::discard);
    }

    private PortableEngineScenes() {
    }
}
