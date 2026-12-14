package dimblend.experience.loot;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;

import dimblend.experience.compat.aether.AetherInvisibilityRules;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.predicates.LootItemCondition;
import net.neoforged.neoforge.common.loot.IGlobalLootModifier;
import net.neoforged.neoforge.common.loot.LootModifier;

/**
 * 全局战利品修饰器：把生成结果里的天境隐身斗篷逐堆摘掉。
 *
 * <p>主路径是覆写 {@code aether:silver_dungeon_treasure} / {@code silver_dungeon_reward}
 * 两张表，但"能拿到斗篷"的路不止那两条：其它模组的箱子表、整合包作者自己加的表、
 * 以及 {@code silver_dungeon_reward} 里对 treasure 表的二次引用都可能把它带出来。
 * 这一层无条件对全部战利品表生效，兜住所有非直接的来源，且<b>只删不加</b>——
 * 不会把物品变成空气。</p>
 *
 * <p>JSON：{@code data/dimblend_experience/loot_modifiers/aether_invisibility_cloak.json}
 * （{@code "type": "dimblend_experience:aether_invisibility_cloak", "conditions": []}），
 * 由 {@link LootMapGlobalModifiers} 注册序列化器，并在
 * {@code data/neoforge/loot_modifiers/global_loot_modifiers.json} 登记。
 * 天境缺席时 {@code aether:invisibility_cloak} 不在物品注册表里，本修饰器空转。</p>
 */
public class AetherInvisibilityCloakLootModifier extends LootModifier {

    public static final MapCodec<AetherInvisibilityCloakLootModifier> CODEC = RecordCodecBuilder.mapCodec(
            instance -> codecStart(instance).apply(instance, AetherInvisibilityCloakLootModifier::new));

    private static final ResourceLocation CLOAK_ID = ResourceLocation.parse(AetherInvisibilityRules.CLOAK_ID);

    public AetherInvisibilityCloakLootModifier(LootItemCondition[] conditions) {
        super(conditions);
    }

    @Override
    public ObjectArrayList<ItemStack> doApply(ObjectArrayList<ItemStack> generatedLoot, LootContext context) {
        if (!BuiltInRegistries.ITEM.containsKey(CLOAK_ID)) {
            return generatedLoot;
        }
        generatedLoot.removeIf(stack -> AetherInvisibilityRules.isCloakItem(
                BuiltInRegistries.ITEM.getKey(stack.getItem()).toString()));
        return generatedLoot;
    }

    @Override
    public MapCodec<? extends IGlobalLootModifier> codec() {
        return CODEC;
    }
}
