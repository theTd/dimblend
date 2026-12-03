package dimblend.experience.mixin.compat.sophisticated;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dimblend.experience.compat.sophisticated.AnvilUpgradeItemRules;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 铁砧升级页输入槽（{@code slotDefinition.slotIndex() == 0} 的那个匿名槽）。
 *
 * <p>两处修正：</p>
 * <ol>
 *   <li>入槽物品白名单（原有 {@code mayPlace} 注入）；</li>
 *   <li>上游 {@code setChanged} 用"wrapper 名称是否为空 != 槽是否为空"判断要不要把名称重置成
 *       物品名，同槽上任何 {@code setChanged}（物品栏刷新、客户端抢跑）都会走进重置分支，
 *       把玩家刚删空的名称重新填成物品名。这里改用本 mixin 记的真实槽变更：同槽不重置，
 *       槽真的换了（物品 / 组件 / 空↔非空）才重置。</li>
 * </ol>
 *
 * <p>快照必须存副本：槽里的 {@code ItemStack} 实例会原地 mutate（数量、损伤、自定义名），
 * 直接持有引用等于"永远同一性通过"。</p>
 */
@Pseudo
@Mixin(targets = "net.p3pp3rf1y.sophisticatedbackpacks.upgrades.anvil.AnvilUpgradeContainer$PersistableAnvilMenu$1",
        remap = false)
public abstract class AnvilUpgradeInputSlotMixin {

    /** 上一轮观察到的输入槽内容副本；{@code null} 表示还没建立快照。 */
    @Unique
    private ItemStack dimblend$lastInput;

    @Inject(
            method = "mayPlace(Lnet/minecraft/world/item/ItemStack;)Z",
            at = @At("HEAD"),
            cancellable = true,
            remap = false,
            require = 1,
            allow = 1)
    private void dimblend$rejectEnchantedBooks(ItemStack stack, CallbackInfoReturnable<Boolean> cir) {
        if (!AnvilUpgradeItemRules.isAllowedInAnvilInput(stack)) {
            cir.setReturnValue(false);
        }
    }

    /**
     * 构造末尾取初始快照：{@code setChanged} 的第一次调用可能来自界面初始化，
     * 没有快照就会把"上一位玩家留下的名称"当成新物品重置掉。
     */
    @Inject(
            method = "<init>(Lnet/p3pp3rf1y/sophisticatedbackpacks/upgrades/anvil/AnvilUpgradeContainer$PersistableAnvilMenu;"
                    + "Ljava/util/function/Supplier;III"
                    + "Lnet/minecraft/world/inventory/ItemCombinerMenuSlotDefinition$SlotDefinition;)V",
            at = @At("TAIL"),
            remap = false,
            require = 1,
            allow = 1)
    private void dimblend$captureInitialInput(CallbackInfo ci) {
        this.dimblend$lastInput = dimblend$input().copy();
    }

    /**
     * 改写 {@code setChanged()} 里 {@code wrapper.getItemName().isEmpty()} 的求值结果。
     *
     * <p>紧随其后的字节码是比较它与 {@code getItem().isEmpty()}：
     * 相等就跳过重置分支。所以同槽时返回 {@code input.isEmpty()} 让两者相等（不重置）；
     * 真实换槽时返回 {@code !input.isEmpty()} 让两者必不相等（走重置）。</p>
     */
    @ModifyExpressionValue(
            method = "setChanged()V",
            at = @At(value = "INVOKE", target = "Ljava/lang/String;isEmpty()Z"),
            remap = false,
            require = 1,
            allow = 1)
    private boolean dimblend$resetOnlyForRealInputChange(boolean original) {
        ItemStack input = dimblend$input();
        ItemStack previous = this.dimblend$lastInput;
        boolean changed = previous == null || !ItemStack.isSameItemSameComponents(previous, input);
        this.dimblend$lastInput = input.copy();
        return changed ? !input.isEmpty() : input.isEmpty();
    }

    @Unique
    private ItemStack dimblend$input() {
        return ((Slot) (Object) this).getItem();
    }
}
