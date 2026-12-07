package dimblend.experience.loot;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.predicates.LootItemCondition;
import net.neoforged.neoforge.common.loot.IGlobalLootModifier;
import net.neoforged.neoforge.common.loot.LootModifier;

/**
 * 全局战利品修饰器：把生成结果里的 {@code minecraft:ice} 逐堆替换成
 * {@code dimblend_blocks:fragile_ice}（保留数量与组件）。
 *
 * <p>自然冰本体已由空 loot table + {@code NaturalIceDropGuardMixin} 清空，但其它
 * 战利品表（结构箱、模组箱子、Cold Sweat 特殊冰表等）仍可能给出冰物品；本批次要求
 * 世界里拿到的“冰”统一是脆冰，因此这一层无条件对全部战利品表生效。浮冰/蓝冰不动。
 * 脆冰未注册（只装 experience 的服务器）时原样返回，绝不把物品变成空气。</p>
 *
 * <p>JSON：{@code data/dimblend_experience/loot_modifiers/fragile_ice_instead_of_ice.json}
 * （{@code "type": "dimblend_experience:fragile_ice_instead_of_ice", "conditions": []}），
 * 由 {@link LootMapGlobalModifiers} 注册序列化器，并在
 * {@code data/neoforge/loot_modifiers/global_loot_modifiers.json} 登记。</p>
 */
public class FragileIceInsteadOfIceLootModifier extends LootModifier {

    public static final MapCodec<FragileIceInsteadOfIceLootModifier> CODEC = RecordCodecBuilder.mapCodec(
            instance -> codecStart(instance).apply(instance, FragileIceInsteadOfIceLootModifier::new));

    public FragileIceInsteadOfIceLootModifier(LootItemCondition[] conditions) {
        super(conditions);
    }

    @Override
    public ObjectArrayList<ItemStack> doApply(ObjectArrayList<ItemStack> generatedLoot, LootContext context) {
        ResourceLocation fragileIceId = ResourceLocation.tryParse(FragileIceLootRules.FRAGILE_ICE_ID);
        boolean registered = fragileIceId != null && BuiltInRegistries.ITEM.containsKey(fragileIceId);
        if (!registered) {
            return generatedLoot;
        }
        Item fragileIce = BuiltInRegistries.ITEM.get(fragileIceId);
        if (fragileIce == null) {
            return generatedLoot;
        }
        for (int i = 0; i < generatedLoot.size(); i++) {
            ItemStack stack = generatedLoot.get(i);
            ResourceLocation itemId = BuiltInRegistries.ITEM.getKey(stack.getItem());
            if (!FragileIceLootRules.shouldReplace(itemId.toString(), true)) {
                continue;
            }
            generatedLoot.set(i, stack.transmuteCopy(fragileIce, stack.getCount()));
        }
        return generatedLoot;
    }

    @Override
    public MapCodec<? extends IGlobalLootModifier> codec() {
        return CODEC;
    }
}
