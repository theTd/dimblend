package dimblend.experience.compat.curios;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.TriState;
import top.theillusivec4.curios.api.CuriosApi;
import top.theillusivec4.curios.api.SlotContext;
import top.theillusivec4.curios.api.event.CurioCanEquipEvent;
import top.theillusivec4.curios.api.type.capability.ICuriosItemHandler;
import top.theillusivec4.curios.api.type.inventory.ICurioStacksHandler;
import top.theillusivec4.curios.api.type.inventory.IDynamicStackHandler;

/**
 * 普通灯笼当 Curios 护符戴的"只能有一个"闸门：监听 {@link CurioCanEquipEvent}。
 *
 * <p><b>零 mixin。</b>Curios 官方事件就是"这件物品能不能进这个槽"的唯一入口：
 * {@code DynamicStackHandler#isItemValid} 先把 {@code CuriosApi.isStackValid} 与
 * {@code ICurio#canEquip} 合成一个初值，再 {@code NeoForge.EVENT_BUS.post(new CurioCanEquipEvent(...))}
 * 并只按 {@code getEquipResult() != TriState.FALSE} 放行（{@code curios-neoforge-9.5.1+1.21.1} 字节码
 * 偏移 70..122）。所以在这里置 {@code FALSE} 与"槽位本身的合法性"完全等价，右键、shift 连点、
 * 快捷移动都会经过它，而且 Curios 缺席时这个类根本不会被加载。</p>
 *
 * <p><b>不要加 {@code @EventBusSubscriber}。</b>本类 import 了 Curios 与 {@code TriState}，
 * 注解订阅者会在 Mod Construction 期被 FML 无条件加载并注册，Curios 缺席——或者即便在场——
 * 都会先炸在类解析上（§8.86 的同类事故）。由 {@code DimBlend} 在
 * {@code ModList.get().isLoaded("curios")} 里调 {@link #register()} 是唯一入口。</p>
 *
 * <p>只数<b>已装备</b>栏（{@code ICurioStacksHandler#getStacks()}）：化妆覆盖层
 * （{@code getCosmeticStacks()}）只影响渲染、不产生任何效果，把它算进"第二个灯笼"会让
 * 玩家给真护符加外观时莫名被拒。</p>
 */
public final class LanternCurioEvents {

    private LanternCurioEvents() {
    }

    /** 只在 {@code ModList.get().isLoaded("curios")} 成立时由 {@code DimBlend} 调用。 */
    public static void register() {
        NeoForge.EVENT_BUS.addListener(LanternCurioEvents::onCanEquip);
    }

    private static void onCanEquip(CurioCanEquipEvent event) {
        ItemStack stack = event.getStack();
        if (stack == null || !stack.is(Items.LANTERN)) {
            return;
        }
        SlotContext context = event.getSlotContext();
        LivingEntity wearer = event.getEntity();
        boolean equippedElsewhere = wearer != null && context != null && hasOtherEquippedLantern(wearer, context);
        if (LanternCurioRules.blocksEquip(true, stack.getCount(), equippedElsewhere)) {
            event.setEquipResult(TriState.FALSE);
        }
    }

    /** 佩戴者身上是否已装备另一件普通灯笼（"正在替换的那一格"已按 identifier + index 排除）。 */
    private static boolean hasOtherEquippedLantern(LivingEntity wearer, SlotContext target) {
        ICuriosItemHandler handler = CuriosApi.getCuriosInventory(wearer).orElse(null);
        if (handler == null) {
            return false;
        }
        for (ICurioStacksHandler slotStacks : handler.getCurios().values()) {
            if (slotStacks == null) {
                continue;
            }
            if (holdsEquippedLantern(slotStacks.getStacks(), slotStacks.getIdentifier(), target)) {
                return true;
            }
        }
        return false;
    }

    private static boolean holdsEquippedLantern(IDynamicStackHandler equipped, String identifier, SlotContext target) {
        if (equipped == null) {
            return false;
        }
        for (int index = 0; index < equipped.getSlots(); index++) {
            ItemStack worn = equipped.getStackInSlot(index);
            if (worn == null || worn.isEmpty() || !worn.is(Items.LANTERN)) {
                continue;
            }
            if (LanternCurioRules.isSameSlot(identifier, index, target.identifier(), target.index())) {
                continue;
            }
            return true;
        }
        return false;
    }
}
