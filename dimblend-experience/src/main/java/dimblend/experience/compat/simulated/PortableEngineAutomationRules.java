package dimblend.experience.compat.simulated;

import javax.annotation.Nullable;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.common.util.FakePlayer;

/**
 * 便携式引擎（{@code simulated:*_portable_engine}）玩家交互自动化拦截规则（2026-12-28，B7）。
 *
 * <p>Create 机械手通过 {@code DeployerHandler#activateInner -> BlockHelper.invokeUse ->
 * BlockState.useItemOn} 走 {@code PortableEngineBlock#useItemOn} 直接操作内部
 * {@code ContainerSlot}，绕过了 {@code SingleSlotContainer} 的自动化拦截。
 * 机械手使用 {@code FakePlayer} 触发交互，在燃料操作入口前识别并拒绝所有假人与空玩家，
 * 保留真人手动取放、染色及拆除掉落。</p>
 */
public final class PortableEngineAutomationRules {

    /** 纯规则入口（便于无头单测）：空玩家或假人（机械手等自动化伪玩家）一律视为自动化操作。 */
    public static boolean isAutomatedActor(boolean nullPlayer, boolean fakePlayer) {
        return nullPlayer || fakePlayer;
    }

    /** 实时判定当前交互发起者是否为自动化假人（机械手、方块激活器等）。 */
    public static boolean isAutomatedPlayer(@Nullable Player player) {
        return isAutomatedActor(player == null, player instanceof FakePlayer);
    }

    private PortableEngineAutomationRules() {
    }
}
