package dimblend.experience.item.creative;

import dimblend.experience.compat.curios.CreativeNvgBattery;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.level.Level;
import net.neoforged.fml.ModList;
import top.theillusivec4.curios.api.SlotContext;
import top.theillusivec4.curios.api.type.capability.ICurioItem;

/**
 * 创造模式白色夜视仪：外观、槽位、夜视效果与 V/B/C 快捷键与 hardcore_nvg 的
 * {@code white_nvg} 完全一致，唯独<b>不消耗耐久</b>。
 *
 * <p><b>为什么这里没有 {@code durability(...)}</b>：真品是
 * {@code new Item.Properties().durability(36000).rarity(COMMON)}，扣耐久写在它自己的
 * {@code curioTick → NvgEquippedTickProcedure} 里。本类覆写 {@code curioTick} 且<b>不调用</b>
 * 那段 procedure，因此不需要耐久；不写 durability 还顺带解决两件事：</p>
 * <ul>
 *   <li>{@code maxDamage == 0}，{@code NvgOffProcedure} 的
 *       {@code maxDamage == damage + 1} 恒假 → 永远不会切「镜片报废」模型；</li>
 *   <li>{@code WhiteNvgRenderer} 的 {@code depleted.png} 分支同样恒假 → 永远画白贴图。</li>
 * </ul>
 *
 * <p><b>为什么 implements {@link ICurioItem}</b>：{@code white_nvg} 是纯 {@code Item}，玩家
 * 装不进原版头盔槽，唯一穿戴路径是 Curios 的 {@code head} 饰品槽；而 Curios 只为
 * {@code instanceof ICurioItem} 的物品发 {@code CurioCapability.ITEM}。hardcore_nvg 认物品
 * 用的是 {@code CuriosApi#findEquippedCurio(Item, LivingEntity)} 的实例身份判定，所以
 * 光能装进槽还不够——那一步由 {@code mixin.compat.curios.CuriosHelperCreativeNvgMixin}
 * 把「问 white_nvg」改判到本物品上。</p>
 *
 * <p><b>为什么覆写 curioTick 也不丢夜视</b>：夜视效果<b>不是</b>由装备 tick 给的，而是
 * {@code NvgEquippedCheckProcedure} 每 tick 按 8 种颜色逐个
 * {@code findEquippedCurio(该色夜视仪, player)} 是否命中来决定
 * {@code addEffect / removeEffect(NIGHT_VISION)}（字节码核实：该 procedure 只有这一处门控，
 * 没有任何 {@code instanceof}）。V 键的 {@code NightVisionVariableProcedure} 同样只走
 * {@code findEquippedCurio}。所以只要别名 Mixin 让「问 white_nvg」命中本物品，夜视与快捷键
 * 就全部可用；而 {@code NvgEquippedTickProcedure} 只做两件事——把
 * {@code Damage / Fraction / Percent} 从 {@code ItemStack} 重算一遍（本物品 {@code maxDamage == 0}
 * 会算出 {@code 0/0 = NaN}）、以及在夜视生效时 {@code hurtAndBreak(1, …)}。跳过它正是「无限续航」的来源，
 * 电量则由 {@link CreativeNvgBattery#keepFull(Player)} 钉死在 36000 / 1.0 / 100。</p>
 *
 * <p><b>右键</b>：真品 {@code use} 会调 {@code NvgRightclickedProcedure}，而该 procedure 只在
 * 潜行时动作（否则整段直接返回）。这里复刻同一语义：潜行右键打开 HUD 设置界面
 * （{@link CreativeNvgBattery#openHudSettings(Player)}），不潜行则什么都不做。
 * <b>不复刻</b> {@code useOn} 的方块放置分支——那条路会 {@code setCount(0)}，对创造模式物品
 * 没有意义；本物品也<b>不进</b> {@code #hardcore_nvg:nvgs} 标签。没有合成配方（创造物品）。</p>
 *
 * <p><b>多槽组合</b>：同时戴着创造版和任意一件真品时，真品那条 {@code NvgEquippedTickProcedure}
 * 会被 {@code mixin.compat.curios.NvgEquippedTickCreativePrecedenceMixin} 整段跳过（HEAD 取消），
 * 共享电池只由 {@link CreativeNvgBattery#keepFull(Player)} 钉住，不再出现两边互相改写 + 每 tick
 * 多发包的抖动。所以本类的 {@code curioTick} 不需要（也不应该）去「抢回」这三个字段。</p>
 *
 * <p>本类注定带 Curios 类型引用，因此由 {@link CreativeNvgItems} 做条件注册、
 * 构造走 {@link CreativeWhiteNvgFactory}（把本类的加载推迟到前置守卫之后）：
 * 缺 Curios 或 hardcore_nvg 时整件物品不存在，不会有「类加载即炸」的路径。</p>
 */
public class CreativeWhiteNvgItem extends Item implements ICurioItem {

    public CreativeWhiteNvgItem() {
        // 不写 durability：无耐久条、不可损坏（maxDamage == 0）。
        super(new Item.Properties().stacksTo(1).rarity(Rarity.COMMON));
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        // 与 NvgRightclickedProcedure 一致：只有潜行才开界面，其余情况安静地放过。
        if (player.isShiftKeyDown()) {
            CreativeNvgBattery.openHudSettings(player);
        }
        return InteractionResultHolder.pass(player.getItemInHand(hand));
    }

    @Override
    public void curioTick(SlotContext slotContext, ItemStack stack) {
        if (!(slotContext.entity() instanceof Player player) || player.level().isClientSide()) {
            return;
        }
        // 只钉电量（防 NvgBatteryFadeLayer 全黑），绝不走 NvgEquippedTickProcedure / hurtAndBreak。
        if (ModList.get().isLoaded("hardcore_nvg")) {
            CreativeNvgBattery.keepFull(player);
        }
    }
}
