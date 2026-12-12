package dimblend.experience.compat.tavern;

import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;

/**
 * 「所有 区域特调 的饮品 和可以放入雪克杯的酒」→ 固定 {@code 微醺 lvl 0 / 30 秒}。
 *
 * <p>挂点选 {@link LivingEntityUseItemEvent.Finish} 而不是 mixin 进某个
 * {@code finishUsingItem}：NeoForge 在 {@code LivingEntity#updateUsingItem} 里先调
 * {@code useItem.finishUsingItem(...)}（森罗酒馆的 {@code addDrinkEffect} 就在里面，会按泡制等级
 * 给出例如 45 秒 / lvl 2 的微醺），再拿“喝之前的副本”发事件
 * （{@code EventHooks#onItemUseFinish(entity, copy, ticks, result)}）——所以事件里
 * {@code event.getItem()} 是消费前的原始栈（带泡制等级/口味组件），而我们天然跑在
 * 酒馆自己加效果之后。</p>
 *
 * <p>正因为跑在后面，“固定 30 秒 lvl 0”必须先把酒馆刚加的微醺删掉再加一次，否则
 * 一瓶高等级酒会留下 45 秒 / lvl 2。删除-重加也是幂等口径：同一瓶酒连喝两口仍然是
 * 600 tick，不会累加到 1200。</p>
 *
 * <p>限定条件只有两个：服务端 {@link ServerPlayer}（客户端副本由服务端同步），以及森罗酒馆在场。
 * 后者由 {@code DimBlend} 的注册门控保证（本类 import 了酒馆类的只有
 * {@link RegionalCocktailEvents#isEligibleCocktail} 那一层转发，本类自身不解析任何酒馆类型），
 * 这里再叠一道 {@link ModList} 守卫，避免被误无条件注册时踩到没装酒馆的安装。</p>
 */
public final class SlightlyTipsyEvents {
    /** 只在森罗酒馆在场时由 {@code DimBlend} 构造器调用（不要改成 {@code @EventBusSubscriber}）。 */
    public static void register() {
        if (!ModList.get().isLoaded("kaleidoscope_tavern")) {
            return;
        }
        NeoForge.EVENT_BUS.addListener(SlightlyTipsyEvents::onDrinkFinished);
    }

    private static void onDrinkFinished(LivingEntityUseItemEvent.Finish event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        ItemStack stack = event.getItem();
        if (!qualifies(stack)) {
            return;
        }
        Holder<MobEffect> tipsy = SlightlyTipsyRules.tipsyEffect();
        if (tipsy == null) {
            return;
        }
        applyFixedTipsy(player, tipsy);
    }

    /**
     * 该栈是否属于「区域特调饮品 或 可入雪克杯的酒」。
     *
     * <p>两条判定都复用现成实现，不复制一份：区域特调走
     * {@link RegionalCocktailEvents#isEligibleCocktail}（同一段
     * {@code CocktailBlockItem} + {@code mystery_cocktail}/{@code molotov} 排除），
     * 雪克杯走 {@link SlightlyTipsyRules#COCKTAIL_INGREDIENT} 再叠
     * {@link ShakerPotionRules#isBlockedPotion}（{@code #cocktail_ingredient_white} 里含
     * {@code minecraft:potion}，不叠这一层会把治疗药水也算成酒）。</p>
     */
    static boolean qualifies(ItemStack stack) {
        if (stack.isEmpty()) {
            return false;
        }
        return SlightlyTipsyRules.qualifies(
                RegionalCocktailEvents.isEligibleCocktail(stack),
                stack.is(SlightlyTipsyRules.COCKTAIL_INGREDIENT),
                ShakerPotionRules.isBlockedPotion(stack));
    }

    /** 归一化：先把酒馆按泡制等级加上的微醺删干净，再写 600 tick / amplifier 0。 */
    private static void applyFixedTipsy(ServerPlayer player, Holder<MobEffect> tipsy) {
        if (player.hasEffect(tipsy)) {
            player.removeEffect(tipsy);
        }
        player.addEffect(new MobEffectInstance(tipsy,
                SlightlyTipsyRules.TIPSY_DURATION_TICKS, SlightlyTipsyRules.TIPSY_AMPLIFIER));
    }

    private SlightlyTipsyEvents() {
    }
}
