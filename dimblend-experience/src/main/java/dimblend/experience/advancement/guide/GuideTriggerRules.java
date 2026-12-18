package dimblend.experience.advancement.guide;

import java.util.List;
import java.util.Set;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

/**
 * 指南成就触发规则的纯函数核心（不碰世界/玩家状态，单测可直接锁定行为）。
 *
 * <p>CREATE 6.0.10 的 {@code DisplayLinkBlockItem} 二次点击 {@code useOn} 走原版
 * {@code BlockItem.place} → {@code Level.setBlock}（抓快照）→
 * {@code CommonHooks.onPlaceItemIntoWorld} 里统一触发
 * {@code BlockEvent.EntityPlaceEvent}，因此摆放成功一定会走到 {@code GuideTriggerHandler.onPlace}。
 * {@code DisplayLinkBlock#getStateForPlacement} 把 {@code DirectionalBlock.FACING} 设为
 * {@code context.getClickedFace()}，所以被连接的方块位于 {@code FACING} 的反方向。</p>
 */
public final class GuideTriggerRules {
    public static final String DISPLAY_LINK_ID = "create:display_link";
    public static final String PHYSICS_BOGEY_ID = "simurail:physics_bogey";
    public static final String FROGPORT_GRAPPLE_ID = "creatorsword:frogport_grapple";
    public static final String CAPTURE_BOX_ID = "creatorsword:capture_box";
    public static final String ANDESITE_PROPELLER_ID = "aeronautics:andesite_propeller";
    public static final String THRUSTER_ID = "createpropulsion:thruster";

    public static final String FROGPORT_GRAPPLE_CRITERION = "frogport_grapple";
    public static final String CAPTURE_BOX_CRITERION = "capture_box";

    /** 显式列出的储存方块 id（Container / ItemHandler 能力在运行期另外判定）。 */
    public static final Set<String> STORAGE_BLOCK_IDS = Set.of(
            "create:item_vault",
            "create_connected:item_silo",
            "dimblend_blocks:train_ender_chest");

    public static final List<String> CARRY_ANIMAL_CRITERIA = List.of(
            FROGPORT_GRAPPLE_CRITERION, CAPTURE_BOX_CRITERION);

    private GuideTriggerRules() {
    }

    /** 显示连接器附着的方块坐标：FACING 指向点击的面，被附着方块在 FACING 的反方向。 */
    public static BlockPos attachedPos(BlockPos linkPos, Direction facing) {
        return linkPos.relative(facing.getOpposite());
    }

    public static boolean isPhysicsBogey(@Nullable String blockId) {
        return PHYSICS_BOGEY_ID.equals(blockId);
    }

    public static boolean isStorageBlockId(@Nullable String blockId) {
        return blockId != null && STORAGE_BLOCK_IDS.contains(blockId);
    }

    /** 背包扫描到的物品 → carry_animals 的判据名；非目标物品返回 null。 */
    @Nullable
    public static String carryAnimalCriterion(@Nullable String itemId) {
        if (FROGPORT_GRAPPLE_ID.equals(itemId)) {
            return FROGPORT_GRAPPLE_CRITERION;
        }
        if (CAPTURE_BOX_ID.equals(itemId)) {
            return CAPTURE_BOX_CRITERION;
        }
        return null;
    }

    /** 背包扫描到的物品 → 直接授予的 power 卡片 slug；非目标物品返回 null。 */
    @Nullable
    public static String powerItemCardSlug(@Nullable String itemId) {
        if (ANDESITE_PROPELLER_ID.equals(itemId)) {
            return "airflow_propulsion";
        }
        if (THRUSTER_ID.equals(itemId)) {
            return "rocket_power";
        }
        return null;
    }
}