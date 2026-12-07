package dimblend.craft.mixin;

import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NumericTag;
import net.minecraft.nbt.Tag;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.fluids.FluidStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Create 注液口（spout）灌水瓶的纯度透传。
 *
 * <p>四条精确 {@code water_bottle_purity_N_from_filling} 已合并成一条只按流体类型匹配的
 * {@code water_bottle_from_filling}（{@code neoforge:single} + {@code minecraft:water} + 250mB），
 * 但配方 JSON 无法把源水的 {@code Purity} 动态写进结果。本 mixin 在 Create 6.0.10 的
 * {@code FillingBySpout}（targets 字符串，无编译期 Create 依赖）上做两件事：</p>
 * <ul>
 *   <li>{@code fillItem} RETURN：仅限「玻璃瓶 + 水 + 250mB + 成功的水瓶产物」时，把源水的
 *       显式 0/1/2/3 原样写进结果（保留结果自身的其它组件与额外 {@code custom_data} 键）；
 *       源水无 {@code Purity} 时什么都不写——<b>无标签保持无标签</b>。</li>
 *   <li>{@code getRequiredAmountForItem}/{@code fillItem} HEAD：显式但非法（类型错/越界）的
 *       {@code Purity} 拒绝灌注并返回 -1 / 空栈，<b>绝不 clamp 成可用档位</b>。</li>
 * </ul>
 *
 * <p>与 YAT 1.5.2 {@code MixinFillingBySpout} 的组合：它在本方法 HEAD 捕获、RETURN 给缺失
 * Purity 的结果补写（合法值 clamp 0..3）。两个 RETURN 注入对显式 0/1/2/3 写的是同一个值，
 * 谁先谁后结果一致；显式 0 不会被 YAT 的 clamp 改档。无标签时两者都不写。</p>
 *
 * <p>配方仍由 {@code neoforge:conditions} 要求 Create + YAT 在场；本 mixin 只碰原版/NeoForge
 * 类型，无客户端引用，Dedicated Server 安全。</p>
 *
 * <p>为什么是 {@code @Pseudo} + {@code priority = 900}：目标是字符串 targets，缺 Create 时
 * 必须能被静默跳过（@Pseudo）；而 YAT 自带 {@code MixinFillingBySpout} 在 HEAD 用可取消的
 * 注入做 ThreadLocal 捕获，若本 mixin 的 RETURN 回调插在它的 HEAD
 * 之前（即本 mixin 优先级低于 YAT），捕获栈可能残留。900 保证本 mixin 先应用、注入点在
 * 外层，YAT 的 HEAD/RETURN 成对内层完成。</p>
 */
@Pseudo
@Mixin(targets = "com.simibubi.create.content.fluids.spout.FillingBySpout", remap = false, priority = 900)
public abstract class FillingBySpoutPurityMixin {

    /** 源水没有 {@code Purity} 键。 */
    @Unique
    private static final int dimblend$UNTAGGED = -1;
    /** 源水的 {@code Purity} 类型非法或越界（不 clamp）。 */
    @Unique
    private static final int dimblend$INVALID = -2;
    /** 与原四条灌注配方一致的剂量。 */
    @Unique
    private static final int dimblend$WATER_BOTTLE_AMOUNT = 250;
    @Unique
    private static final int dimblend$MIN_PURITY = 0;
    @Unique
    private static final int dimblend$MAX_PURITY = 3;
    @Unique
    private static final String dimblend$PURITY_KEY = "Purity";

    /** 非法纯度不进入"能否灌注"的判定：返回 -1，注液口直接 PASS，不抽液、不动瓶。 */
    @Inject(
            method = "getRequiredAmountForItem(Lnet/minecraft/world/level/Level;"
                    + "Lnet/minecraft/world/item/ItemStack;"
                    + "Lnet/neoforged/neoforge/fluids/FluidStack;)I",
            at = @At("HEAD"),
            cancellable = true,
            remap = false,
            require = 1,
            allow = 1
    )
    private static void dimblend$rejectInvalidPurityAmount(Level level, ItemStack stack, FluidStack availableFluid,
            CallbackInfoReturnable<Integer> cir) {
        if (dimblend$isFullWaterBottle(stack, availableFluid)
                && dimblend$readPurity(availableFluid) == dimblend$INVALID) {
            cir.setReturnValue(-1);
        }
    }

    /** 防御性兜底：绕过 getRequiredAmount 直接调用时也不产出被 clamp 的瓶子。 */
    @Inject(
            method = "fillItem(Lnet/minecraft/world/level/Level;I"
                    + "Lnet/minecraft/world/item/ItemStack;"
                    + "Lnet/neoforged/neoforge/fluids/FluidStack;)"
                    + "Lnet/minecraft/world/item/ItemStack;",
            at = @At("HEAD"),
            cancellable = true,
            remap = false,
            require = 1,
            allow = 1
    )
    private static void dimblend$rejectInvalidPurityFill(Level level, int requiredAmount, ItemStack stack,
            FluidStack availableFluid, CallbackInfoReturnable<ItemStack> cir) {
        if (requiredAmount == dimblend$WATER_BOTTLE_AMOUNT && dimblend$isFullWaterBottle(stack, availableFluid)
                && dimblend$readPurity(availableFluid) == dimblend$INVALID) {
            cir.setReturnValue(ItemStack.EMPTY);
        }
    }

    /** 成功产出水瓶后把源水显式纯度原样写入；无标签不写，其余产物不碰。 */
    @Inject(
            method = "fillItem(Lnet/minecraft/world/level/Level;I"
                    + "Lnet/minecraft/world/item/ItemStack;"
                    + "Lnet/neoforged/neoforge/fluids/FluidStack;)"
                    + "Lnet/minecraft/world/item/ItemStack;",
            at = @At("RETURN"),
            remap = false,
            // Create 6.0.10 的 fillItem 有两条 areturn（bytecode 130 配方路径、138 GenericItemFilling 兜底），
            // 单个 @At("RETURN") 会同时命中两个注入点，allow 必须是 2（写 1 会在首次调用时
            // 抛 "2 succeeded of 1 allowed"）。两条都改才保证走兜底分支的灌注也能带上纯度。
            require = 1,
            allow = 2
    )
    private static void dimblend$copyWaterPurity(Level level, int requiredAmount, ItemStack stack,
            FluidStack availableFluid, CallbackInfoReturnable<ItemStack> cir) {
        // RETURN 时 Create 已把输入瓶 shrink(1)：单瓶栈直接变成 minecraft:air/0（实测
        // stack=minecraft:air/0/empty=true），不再是 GLASS_BOTTLE，所以这里只能接受
        // "已空" 或 "还有剩余玻璃瓶"；剩下的 250mB 水 + 水瓶产物两条判定足以锁定这条配方。
        if (requiredAmount != dimblend$WATER_BOTTLE_AMOUNT || !dimblend$wasBottleFill(stack, availableFluid)) {
            return;
        }
        int purity = dimblend$readPurity(availableFluid);
        if (purity < dimblend$MIN_PURITY) {
            return;
        }
        ItemStack result = cir.getReturnValue();
        if (result == null || result.isEmpty() || !result.is(Items.POTION)) {
            return;
        }
        PotionContents contents = result.get(DataComponents.POTION_CONTENTS);
        if (contents == null || !contents.is(Potions.WATER)) {
            return;
        }
        CustomData.update(DataComponents.CUSTOM_DATA, result, tag -> tag.putInt(dimblend$PURITY_KEY, purity));
    }

    /** 本方法只处理"玻璃瓶装水"这一条灌注，桶/碗/其它配方一概不碰。 */
    @Unique
    private static boolean dimblend$isFullWaterBottle(ItemStack stack, FluidStack fluid) {
        return stack != null && !stack.isEmpty() && stack.is(Items.GLASS_BOTTLE)
                && fluid != null && !fluid.isEmpty() && fluid.is(FluidTags.WATER);
    }

    /**
     * RETURN 视角：输入瓶可能已经被 shrink 成空栈（{@code getItem()} 变 air），
     * 也可能还剩若干玻璃瓶；两种情况都算"这一发是瓶子灌注"。
     */
    @Unique
    private static boolean dimblend$wasBottleFill(ItemStack stack, FluidStack fluid) {
        return stack != null && (stack.isEmpty() || stack.is(Items.GLASS_BOTTLE))
                && fluid != null && fluid.is(FluidTags.WATER);
    }

    /**
     * 读源水的 {@code Purity}：返回 0..3（显式合法）、{@link #dimblend$UNTAGGED} 或
     * {@link #dimblend$INVALID}。非整数或越界一律 INVALID——不 clamp。
     */
    @Unique
    private static int dimblend$readPurity(FluidStack fluid) {
        // 不判 isEmpty：fillItem RETURN 时源水可能正好被抽到 0mB，组件仍留在栈上；
        // 真正无组件（FluidStack.EMPTY）时 get 返回 null，自然落 UNTAGGED。
        if (fluid == null) {
            return dimblend$UNTAGGED;
        }
        CustomData data = fluid.get(DataComponents.CUSTOM_DATA);
        if (data == null) {
            return dimblend$UNTAGGED;
        }
        CompoundTag tag = data.copyTag();
        if (!tag.contains(dimblend$PURITY_KEY)) {
            return dimblend$UNTAGGED;
        }
        Tag value = tag.get(dimblend$PURITY_KEY);
        if (!(value instanceof NumericTag numeric)) {
            return dimblend$INVALID;
        }
        Number number = numeric.getAsNumber();
        if (!(number instanceof Byte || number instanceof Short || number instanceof Integer || number instanceof Long)) {
            return dimblend$INVALID;
        }
        long raw = number.longValue();
        if (raw < dimblend$MIN_PURITY || raw > dimblend$MAX_PURITY) {
            return dimblend$INVALID;
        }
        return (int) raw;
    }
}
