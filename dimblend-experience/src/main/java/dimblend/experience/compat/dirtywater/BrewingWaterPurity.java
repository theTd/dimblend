package dimblend.experience.compat.dirtywater;

import javax.annotation.Nullable;

import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NumericTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.item.component.CustomData;
import net.neoforged.neoforge.fluids.FluidStack;

/**
 * 药水/灌瓶窗口的水质三态判定（纯函数 + 运行期 water identity）。
 *
 * <p>口径（用户拍板）：<b>显式 Purity 0 拒收，显式 1/2/3 放行，越界或非整数一律拒绝且
 * 不 clamp</b>；经过水源/容器边界后仍<b>没有</b> Purity 键的水按"未标记"处理，只在药水与
 * 灌瓶窗口放行，并保持缺标签状态（灌瓶不凭空写 0）。</p>
 *
 * <p>为什么不能沿用 {@link DirtyWaterRules#isDirtyPurity(int)}：那套把"无标签"先折算成 0
 * 再判脏，药水/灌瓶需要把"显式 0"与"无标签"分开；两套口径并存，本类只服务药水/灌瓶窗口，
 * 食物/工业仍走 {@link BasinDirtyWaterIntent} 的原策略。</p>
 *
 * <p>本类不碰 YAT 类型、不做类初始化期注册表访问，JUnit 可直接构造
 * {@link CompoundTag} 覆盖 {@link #classifyTag(CompoundTag)} 与
 * {@link #classifyExplicitPurity(int)}；运行期 water identity 只读
 * {@link BuiltInRegistries}（Dedicated Server 安全）。</p>
 */
public final class BrewingWaterPurity {

    /** YAT {@code WaterPurity.MIN_PURITY}/{@code MAX_PURITY} 的同值常量（不引用 YAT 类型）。 */
    public static final int MIN_PURITY = 0;
    public static final int MAX_PURITY = 3;

    /** 显式纯度键名，与 YAT {@code WaterPurity}/{@code FluidPurityHelper} 一致。 */
    public static final String PURITY_KEY = "Purity";

    /** 水质三态。{@link #NOT_WATER} 与水质无关，所有窗口一律放行。 */
    public enum State {
        /** 不是水（药水/牛奶/油等）：本类不参与判定。 */
        NOT_WATER,
        /** 是水，但没有显式 {@code Purity} 键（边界之后仍未打标）。 */
        UNTAGGED,
        /** 显式 1/2/3。 */
        VALID,
        /** 显式 0（肮脏的水）。 */
        DIRTY,
        /** 显式但类型非法或越界（-1/4/…/字符串/浮点）。 */
        INVALID
    }

    /**
     * 纯判定：{@code custom_data} 里的 {@code Purity} 三态。
     *
     * @param customData 物品/流体的 {@code minecraft:custom_data}，可空
     */
    public static State classifyTag(@Nullable CompoundTag customData) {
        if (customData == null || !customData.contains(PURITY_KEY)) {
            return State.UNTAGGED;
        }
        Tag value = customData.get(PURITY_KEY);
        if (!(value instanceof NumericTag numeric)) {
            return State.INVALID;
        }
        Number number = numeric.getAsNumber();
        if (!(number instanceof Byte || number instanceof Short || number instanceof Integer || number instanceof Long)) {
            // 浮点/双精度不是合法档位：宁可拒绝也不 truncate 成可用值。
            return State.INVALID;
        }
        long raw = number.longValue();
        if (raw < MIN_PURITY || raw > MAX_PURITY) {
            return State.INVALID;
        }
        return classifyExplicitPurity((int) raw);
    }

    /** 纯判定：已确认合法的整数档位（调用方保证 0..3）。 */
    public static State classifyExplicitPurity(int purity) {
        if (purity < MIN_PURITY || purity > MAX_PURITY) {
            return State.INVALID;
        }
        return purity == 0 ? State.DIRTY : State.VALID;
    }

    /** 药水窗口是否拒收：显式 0 与非法值拒，1/2/3 与无标签放行。 */
    public static boolean rejectsBrewing(State state) {
        return state == State.DIRTY || state == State.INVALID;
    }

    /** 药水窗口是否放行（显式 1/2/3 或 untagged-after-boundary）。 */
    public static boolean allowsBrewing(State state) {
        return state == State.VALID || state == State.UNTAGGED;
    }

    /** 物品栈是否是 {@code PotionContents == Potions.WATER} 的药水（含喷溅/滞留瓶）。 */
    public static boolean isWaterPotion(ItemStack stack) {
        if (stack.isEmpty()) {
            return false;
        }
        if (!stack.is(Items.POTION) && !stack.is(Items.SPLASH_POTION) && !stack.is(Items.LINGERING_POTION)) {
            return false;
        }
        PotionContents contents = stack.get(DataComponents.POTION_CONTENTS);
        return contents != null && contents.is(Potions.WATER);
    }

    /** 流体栈是否是水（按注册名，不依赖流体标签是否加载）。 */
    public static boolean isWaterFluid(FluidStack stack) {
        return !stack.isEmpty() && DirtyWaterRules.WATER_ID.equals(BuiltInRegistries.FLUID.getKey(stack.getFluid()));
    }

    /**
     * 物品栈的药水水质三态：非 Potions.WATER 药水一律 {@link State#NOT_WATER}。
     * 只读组件，不做 YAT 在场性检查（调用方负责门控）。
     */
    public static State waterPotionState(ItemStack stack) {
        if (!isWaterPotion(stack)) {
            return State.NOT_WATER;
        }
        return classifyTag(customDataOf(stack));
    }

    /** 流体栈的水质三态：非 water 一律 {@link State#NOT_WATER}。 */
    public static State waterFluidState(FluidStack stack) {
        if (!isWaterFluid(stack)) {
            return State.NOT_WATER;
        }
        return classifyTag(customDataOf(stack));
    }

    /** 取 {@code custom_data} 的副本（空组件返回 null，供 {@link #classifyTag} 判无标签）。 */
    @Nullable
    public static CompoundTag customDataOf(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        return data == null ? null : data.copyTag();
    }

    @Nullable
    public static CompoundTag customDataOf(FluidStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        return data == null ? null : data.copyTag();
    }

    private BrewingWaterPurity() {
    }
}
