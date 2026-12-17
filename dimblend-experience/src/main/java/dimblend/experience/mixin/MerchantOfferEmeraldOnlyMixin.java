package dimblend.experience.mixin;

import dimblend.experience.exploration.VillagerTradeCostRules;
import java.util.Optional;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.trading.ItemCost;
import net.minecraft.world.item.trading.MerchantOffer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 村民交易只收绿宝石：所有走 {@code MerchantOffer} 主构造器建出来的报价（原版村民、模组职业、
 * 流浪商人、指令/数据包生成）在构造返回时统一改写价格槽。
 *
 * <p>为什么钉主构造器：其它 5 个公开构造器全部委托给它（{@code <init>(ItemCost, ItemStack, int,
 * int, float)} 等），钉这一个点就能一次覆盖全部报价来源，而不用在每个 {@code Merchant}
 * 子类里各打补丁。</p>
 *
 * <p>处置决定在纯函数 {@link VillagerTradeCostRules#decide} 里，mixin 只做字段改写：
 * {@code baseCostA} / {@code costB} 都是 final，经 {@link MerchantOfferAccessor} 的
 * {@code @Mutable @Accessor} 写回。</p>
 */
@Mixin(MerchantOffer.class)
public abstract class MerchantOfferEmeraldOnlyMixin {

    @Inject(
            method = "<init>(Lnet/minecraft/world/item/trading/ItemCost;Ljava/util/Optional;Lnet/minecraft/world/item/ItemStack;IIZIIFI)V",
            at = @At("RETURN"),
            require = 1,
            allow = 1)
    private void dimblend$emeraldOnlyCost(
            ItemCost baseCostA,
            Optional<ItemCost> costB,
            ItemStack result,
            int uses,
            int maxUses,
            boolean rewardExp,
            int specialPriceDiff,
            int demand,
            float priceMultiplier,
            int xp,
            CallbackInfo ci) {
        boolean baseIsEmerald = isEmerald(baseCostA);
        boolean hasCostB = costB != null && costB.isPresent();
        boolean costBIsEmerald = hasCostB && isEmerald(costB.get());
        switch (VillagerTradeCostRules.decide(baseIsEmerald, hasCostB, costBIsEmerald)) {
            case DROP_B -> ((MerchantOfferAccessor) this).dimblend$setCostB(Optional.empty());
            case PROMOTE_B_TO_A -> {
                MerchantOfferAccessor self = (MerchantOfferAccessor) this;
                self.dimblend$setBaseCostA(costB.get());
                self.dimblend$setCostB(Optional.empty());
            }
            case UNCHANGED -> {
            }
        }
    }

    private static boolean isEmerald(ItemCost cost) {
        return cost != null && cost.item().value() == Items.EMERALD;
    }
}