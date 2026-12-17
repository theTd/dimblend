package dimblend.experience.mixin;

import java.util.Optional;
import net.minecraft.world.item.trading.ItemCost;
import net.minecraft.world.item.trading.MerchantOffer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * G1 单次交易：{@code MerchantOffer.maxUses} 为 final，收编时经此改写为 1，
 * 用完即永久锁死（配合补货拦截）。
 *
 * <p>只收绿宝石（{@link MerchantOfferEmeraldOnlyMixin}）：{@code baseCostA} / {@code costB}
 * 同为 final，构造返回时经此把第二件非绿宝石清空、或把绿宝石从第二件提到首选。
 * 字段名与 {@code neoforge-21.1.249-merged.jar} 的 {@code MerchantOffer} 字节码一致。</p>
 */
@Mixin(MerchantOffer.class)
public interface MerchantOfferAccessor {

    @Mutable
    @Accessor("maxUses")
    void dimblend$setMaxUses(int maxUses);

    @Mutable
    @Accessor("baseCostA")
    void dimblend$setBaseCostA(ItemCost baseCostA);

    @Mutable
    @Accessor("costB")
    void dimblend$setCostB(Optional<ItemCost> costB);
}