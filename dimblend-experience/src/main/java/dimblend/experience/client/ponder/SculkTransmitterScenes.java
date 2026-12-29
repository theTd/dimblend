package dimblend.experience.client.ponder;

import com.simibubi.create.foundation.ponder.CreateSceneBuilder;
import net.createmod.catnip.math.Pointing;
import net.createmod.ponder.api.PonderPalette;
import net.createmod.ponder.api.scene.SceneBuilder;
import net.createmod.ponder.api.scene.SceneBuildingUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

/**
 * 批次 1229 N11：幽匿传讯器思索（17 色 {@code deeperdarker:*sculk_transmitter}，需 {@code deeperdarker} + {@code sable} + {@code simurail}）。
 */
final class SculkTransmitterScenes {

    private static final BlockPos BOGEY = new BlockPos(3, 2, 3);
    private static final BlockPos CHEST = new BlockPos(3, 3, 3);
    private static final BlockPos HOPPER = new BlockPos(4, 3, 3);

    static void transmitter(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("sculk_transmitter", "Sculk Transmitter");
        scene.configureBasePlate(0, 0, 7);
        scene.scaleSceneView(.9f);
        scene.showBasePlate();
        scene.idle(10);

        // 1) 只能绑定位于已挂物理转向架的正式列车上的方块
        scene.world().showSection(util.select().fromTo(1, 1, 3, 5, 1, 3), Direction.DOWN);
        scene.idle(10);
        scene.world().showSection(util.select().fromTo(2, 2, 3, 4, 2, 3), Direction.DOWN);
        scene.world().showSection(util.select().position(CHEST), Direction.DOWN);
        scene.idle(15);
        scene.overlay().showText(95).attachKeyFrame()
                .text("A Sculk Transmitter can only link to blocks mounted on an assembled train with physics bogeys.")
                .pointAt(util.vector().topOf(CHEST));
        scene.overlay().showControls(util.vector().topOf(CHEST), Pointing.DOWN, 40)
                .rightClick().withItem(PonderStates.item("deeperdarker:sculk_transmitter"));
        scene.overlay().showOutline(PonderPalette.BLUE, "train", util.select().fromTo(2, 2, 3, 4, 3, 3), 80);
        scene.idle(105);

        // 2) 玩家与被绑定方块必须位于同一区域
        scene.overlay().showText(90).attachKeyFrame()
                .text("Both the player and the linked block must remain in the same region to open and keep using it.")
                .pointAt(util.vector().centerOf(BOGEY));
        scene.overlay().showOutline(PonderPalette.GREEN, "region", util.select().position(CHEST), 75);
        scene.idle(100);

        // 3) 靠近显示深蓝绿色高亮框；被绑定的储藏方块拒绝一切自动物流
        scene.world().showSection(util.select().position(HOPPER), Direction.WEST);
        scene.idle(15);
        scene.overlay().showText(100).attachKeyFrame()
                .text("Linked blocks show a deep teal highlight nearby; linked storage blocks reject all automated logistics.")
                .pointAt(util.vector().topOf(HOPPER));
        scene.overlay().showOutline(PonderPalette.BLUE, "highlight", util.select().position(CHEST), 85);
        scene.overlay().showOutline(PonderPalette.RED, "blocked", util.select().position(HOPPER), 85);
        scene.idle(110);

        // 4) 潜行右键解绑/改绑或拆放方块可恢复自动物流
        scene.overlay().showText(90).attachKeyFrame()
                .text("Sneak-right-click to unlink or rebind — or break the block — to restore automation.")
                .pointAt(util.vector().topOf(CHEST));
        scene.overlay().showControls(util.vector().topOf(CHEST), Pointing.DOWN, 40)
                .rightClick().whileSneaking().withItem(PonderStates.item("deeperdarker:sculk_transmitter"));
        scene.overlay().showOutline(PonderPalette.GREEN, "restored", util.select().fromTo(CHEST, HOPPER), 75);
        scene.idle(100);
        scene.markAsFinished();
    }

    private SculkTransmitterScenes() {
    }
}
