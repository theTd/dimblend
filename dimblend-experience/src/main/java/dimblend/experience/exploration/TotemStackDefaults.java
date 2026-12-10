package dimblend.experience.exploration;

import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.event.ModifyDefaultComponentsEvent;

/**
 * 不死图腾的原版默认只叠 1 个；这里在物品原型定型期把 {@code MAX_STACK_SIZE} 改成 16。
 *
 * <p>图腾没有 {@code MAX_DAMAGE}/{@code DAMAGE} 组件，{@code MAX_STACK_SIZE > 1} 不会触发
 * {@code ItemStack#validateComponents} 的「耐久与堆叠互斥」检查。Curios {@code charm} 槽
 * 的物品上限取 {@code min(getMaxStackSize(), 99)}，因此护符栏里同样按 16 叠。</p>
 *
 * <p>{@link ModifyDefaultComponentsEvent} 是 {@code IModBusEvent}，只能挂在 MOD bus 上；
 * 且 {@code Items.TOTEM_OF_UNDYING} 是原版物品，注册不需要任何 {@code ModList} 门控。</p>
 */
public final class TotemStackDefaults {

    /** 图腾的新堆叠上限；{@link #onModifyDefaultComponents} 把它写进物品原型。 */
    public static final int MAX_STACK_SIZE = 16;
    static final String NAME_KEY = "item.dimblend_experience.safe_totem";

    /** MOD-bus handler for {@link ModifyDefaultComponentsEvent}. */
    public static void onModifyDefaultComponents(ModifyDefaultComponentsEvent event) {
        event.modify(Items.TOTEM_OF_UNDYING, TotemStackDefaults::applyDefaults);
    }

    static void applyDefaults(DataComponentPatch.Builder builder) {
        builder.set(DataComponents.MAX_STACK_SIZE, MAX_STACK_SIZE);
        builder.set(DataComponents.ITEM_NAME, Component.translatable(NAME_KEY));
    }

    private TotemStackDefaults() {
    }
}
