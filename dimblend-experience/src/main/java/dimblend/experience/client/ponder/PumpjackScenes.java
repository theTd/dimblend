package dimblend.experience.client.ponder;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.AllItems;
import com.simibubi.create.foundation.ponder.CreateSceneBuilder;
import net.createmod.catnip.math.Pointing;
import net.createmod.ponder.api.PonderPalette;
import net.createmod.ponder.api.scene.SceneBuilder;
import net.createmod.ponder.api.scene.SceneBuildingUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * 抽油机新变化思索（2 幕）：
 * <ol>
 *   <li>{@code oil/pumpjack_fracturing}：基岩/磐石油源、曲柄 ≥32 RPM 启动与 1/4 缩放（8 SU/RPM）、水平口 1:1 压裂用水；</li>
 *   <li>{@code oil/pumpjack_anchoring}：首次产油锚定、下方管道逐格永久转化为抽油管道、拒绝扳手/活塞/装置移动、破坏仅掉残料。</li>
 * </ol>
 */
final class PumpjackScenes {

    private static final BlockPos DEPOSIT = new BlockPos(3, 1, 3);
    private static final BlockPos PIPE_LOW = new BlockPos(3, 2, 3);
    private static final BlockPos PIPE_HIGH = new BlockPos(3, 3, 3);
    private static final BlockPos HOLE = new BlockPos(3, 4, 3);

    private static final BlockPos MOTOR = new BlockPos(2, 1, 1);
    private static final BlockPos DIAL = new BlockPos(3, 1, 1);
    private static final BlockPos CRANK = new BlockPos(4, 1, 1);

    private static final BlockPos WATER_PUMP = new BlockPos(1, 4, 3);
    private static final BlockPos WATER_COG = new BlockPos(1, 4, 4);
    private static final BlockPos OIL_PUMP = new BlockPos(5, 4, 3);
    private static final BlockPos OIL_COG = new BlockPos(5, 4, 4);

    static void fracturing(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("pumpjack_fracturing", "Pumpjack Fracturing & Speed");
        scene.configureBasePlate(0, 0, 7);
        scene.scaleSceneView(0.85F);
        scene.showBasePlate();
        scene.idle(10);

        // 1) 油源扩展：基岩或磐石均可作为抽油管柱底端油源
        scene.world().showSection(util.select().fromTo(DEPOSIT, HOLE), Direction.DOWN);
        scene.idle(15);
        scene.overlay().showText(95).attachKeyFrame()
                .text("In the rotating world, Pumpjack pipes can draw from either Bedrock or Panshi in oil-rich chunks.")
                .pointAt(util.vector().blockSurface(DEPOSIT, Direction.NORTH));
        scene.overlay().showOutline(PonderPalette.GREEN, "deposit", util.select().position(DEPOSIT), 85);
        scene.idle(45);
        BlockState panshi = PonderStates.block("dimblend:panshi");
        if (!panshi.isAir()) {
            scene.world().setBlock(DEPOSIT, panshi, true);
        }
        scene.idle(60);

        // 2) 转速门槛 ≥32 RPM、实际转速 1/4 缩放、应力 8 SU/RPM
        var crankLine = util.select().fromTo(MOTOR, CRANK);
        scene.world().showSection(crankLine, Direction.DOWN);
        scene.idle(15);
        scene.overlay().showText(105).attachKeyFrame()
                .text("Pumpjack Cranks require at least 32 RPM to extract, run at 1/4 effective speed, and cost 8 SU/RPM.")
                .pointAt(util.vector().topOf(CRANK));
        scene.world().setKineticSpeed(crankLine, 16);
        scene.overlay().showOutline(PonderPalette.RED, "crank_slow", util.select().fromTo(DIAL, CRANK), 40);
        scene.idle(45);
        scene.world().setKineticSpeed(crankLine, 32);
        scene.effects().rotationSpeedIndicator(CRANK);
        scene.overlay().showOutline(PonderPalette.GREEN, "crank_ok", util.select().fromTo(DIAL, CRANK), 55);
        scene.idle(70);

        // 3) 水平面 1:1 压裂用水入水出油
        scene.world().showSection(util.select().fromTo(0, 4, 3, 2, 5, 4), Direction.EAST);
        scene.world().showSection(util.select().fromTo(4, 4, 3, 6, 5, 4), Direction.WEST);
        scene.idle(15);
        scene.world().setKineticSpeed(util.select().position(WATER_PUMP), 32);
        scene.world().setKineticSpeed(util.select().position(WATER_COG), -32);
        scene.world().setKineticSpeed(util.select().position(OIL_PUMP), 32);
        scene.world().setKineticSpeed(util.select().position(OIL_COG), -32);
        scene.overlay().showText(110).attachKeyFrame()
                .text("Pump fracturing water of any purity into a horizontal face at a 1:1 ratio to extract oil from horizontal ports.")
                .pointAt(util.vector().topOf(HOLE));
        scene.overlay().showBigLine(PonderPalette.INPUT,
                util.vector().centerOf(0, 4, 3), util.vector().centerOf(HOLE), 90);
        scene.overlay().showBigLine(PonderPalette.OUTPUT,
                util.vector().centerOf(HOLE), util.vector().centerOf(6, 4, 3), 90);
        scene.idle(120);

        // 4) 缺水停产不扣油储、不锚定
        scene.world().setKineticSpeed(util.select().position(WATER_PUMP), 0);
        scene.world().setKineticSpeed(util.select().position(WATER_COG), 0);
        scene.overlay().showText(95).attachKeyFrame()
                .text("Without fracturing water, extraction halts without depleting chunk oil or anchoring the Pumpjack Hole.")
                .pointAt(util.vector().topOf(WATER_PUMP));
        scene.overlay().showOutline(PonderPalette.RED, "no_water", util.select().position(HOLE), 80);
        scene.idle(105);
        scene.markAsFinished();
    }

    static void anchoring(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("pumpjack_anchoring", "Pumpjack Anchoring & Oil Pipes");
        scene.configureBasePlate(0, 0, 7);
        scene.scaleSceneView(0.9F);
        scene.showBasePlate();
        scene.idle(10);

        scene.world().showSection(util.select().fromTo(DEPOSIT, HOLE), Direction.DOWN);
        scene.world().showSection(util.select().position(2, 4, 3), Direction.EAST);
        scene.world().showSection(util.select().position(4, 4, 3), Direction.WEST);
        scene.idle(15);

        // 1) 首次成功产油立即锚定
        scene.overlay().showText(95).attachKeyFrame()
                .text("Once a Pumpjack Hole extracts its first oil, it becomes anchored in place.")
                .pointAt(util.vector().topOf(HOLE));
        scene.effects().indicateSuccess(HOLE);
        scene.overlay().showOutline(PonderPalette.BLUE, "anchored", util.select().position(HOLE), 80);
        scene.idle(105);

        // 2) 下方管道自上而下永久转化为抽油管道
        scene.overlay().showText(105).attachKeyFrame()
                .text("Fluid pipes beneath it convert downward into permanent Oil Pipes, immune to wrenches and contraptions.")
                .pointAt(util.vector().blockSurface(PIPE_HIGH, Direction.NORTH));
        BlockState oilPipe = PonderStates.with(
                PonderStates.with(PonderStates.block("dimblend_blocks:oil_pipe"), "up", "true"),
                "down", "true");
        scene.idle(20);
        if (!oilPipe.isAir()) {
            scene.world().setBlock(PIPE_HIGH, oilPipe, true);
        }
        scene.idle(25);
        if (!oilPipe.isAir()) {
            scene.world().setBlock(PIPE_LOW, oilPipe, true);
        }
        scene.overlay().showOutline(PonderPalette.GREEN, "oil_pipes", util.select().fromTo(PIPE_LOW, PIPE_HIGH), 55);
        scene.idle(70);

        // 3) 已锚定油泵拒绝扳手切换/拆卸、活塞与动态结构移动
        scene.overlay().showText(95).attachKeyFrame()
                .text("Anchored Pumpjack Holes reject the Wrench, pistons, and Create contraptions.")
                .pointAt(util.vector().topOf(HOLE));
        scene.overlay().showControls(util.vector().topOf(HOLE), Pointing.DOWN, 40)
                .rightClick().withItem(AllItems.WRENCH.asStack());
        scene.overlay().showOutline(PonderPalette.RED, "locked", util.select().position(HOLE), 80);
        scene.idle(105);

        // 4) 强行破坏或炸毁仅掉落 1 铜机壳 + 2 锁链残料
        scene.overlay().showText(105).attachKeyFrame()
                .text("Breaking or blasting an anchored hole drops salvage only: one Copper Casing and two Chains.")
                .pointAt(util.vector().topOf(HOLE));
        scene.overlay().showControls(util.vector().topOf(HOLE), Pointing.DOWN, 20).leftClick();
        scene.idle(25);
        scene.world().destroyBlock(HOLE);
        Vec3 dropPos = util.vector().centerOf(HOLE);
        scene.world().createItemEntity(dropPos.add(-0.15D, 0.0D, 0.0D), new Vec3(0.0D, 0.15D, 0.0D),
                AllBlocks.COPPER_CASING.asStack(1));
        scene.world().createItemEntity(dropPos.add(0.15D, 0.0D, 0.0D), new Vec3(0.0D, 0.15D, 0.0D),
                new ItemStack(Items.CHAIN, 2));
        scene.idle(90);
        scene.markAsFinished();
    }

    private PumpjackScenes() {
    }
}
