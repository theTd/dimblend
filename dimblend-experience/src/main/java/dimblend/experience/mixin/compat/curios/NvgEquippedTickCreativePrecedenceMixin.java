package dimblend.experience.mixin.compat.curios;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import dimblend.experience.compat.curios.CreativeNvgIds;
import dimblend.experience.item.creative.CreativeNvgItems;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.LevelAccessor;
import top.theillusivec4.curios.api.CuriosApi;

/**
 * 双夜视仪同时上身时，把 hardcore_nvg 的「每 tick 用电量」让位给创造模式白色夜视仪（P2）。
 *
 * <h2>问题</h2>
 * <p>{@code Damage / Fraction / Percent} 是挂在玩家 {@code PlayerVariables} 上的<b>单份</b>共享电池，
 * 而 {@code NvgEquippedTickProcedure} 由<b>每一件</b>装备中的夜视仪各自调用一次。多槽 Curios 组合
 * （创造白色 + 任意一件真品）下每 tick 发生的是：真品写入自己的真实耐久 → 三次
 * {@code syncPlayerVariables}（每次都是一发 {@code PlayerVariablesSyncMessage}，该方法<b>没有</b>
 * 脏值判断，见下方字节码），随后 {@code CreativeWhiteNvgItem#curioTick} 发现三个字段不对、写回
 * 100% 再同步一次。结果是 HUD 电量条每 tick 抖动、每 tick 4 发包（真品 3 + 创造 1），
 * 而且客户端本地那份 {@code PlayerVariables} 也会被真品的 {@code curioTick} 直接改写
 * （{@code execute} 的双端都会跑，客户端那侧的 sync 因为不是 {@code ServerPlayer} 而空转）。</p>
 *
 * <h2>为什么一处 HEAD 取消就够</h2>
 * <p>{@code javap -p -c} 复核 {@code hardcore_nvg-1.1.2-neoforge-1.21.1.jar}：</p>
 * <ul>
 *   <li>唯一调用者是 9 个夜视仪物品的 {@code curioTick}——
 *       {@code NvgItem#curioTick} 与 {@code WhiteNvgItem#curioTick} 的字节码都是
 *       {@code slotContext.entity().level()} + {@code slotContext.entity()} + {@code stack}
 *       直接转调 {@code NvgEquippedTickProcedure.execute}，没有任何前置判定。</li>
 *   <li>{@code execute(LevelAccessor, Entity, ItemStack)V} 的全部动作，按字节码顺序：
 *       {@code entity == null} 直接返回；{@code vars.Damage = stack.getMaxDamage() - stack.getDamageValue()}
 *       → sync；{@code vars.Fraction = vars.Damage / stack.getMaxDamage()} → sync；
 *       {@code vars.Percent = vars.Fraction * 100} → sync；
 *       然后 {@code maxDamage == damage + 1}（真品「镜片报废」）时
 *       {@code removeEffect(NIGHT_VISION)} 并把 {@code NightVision} 与 7 个 {@code *Overlay}
 *       逐个置 false（每个字段一次 sync）；否则在「有夜视效果且当前是 {@code ServerLevel}」时
 *       {@code stack.hurtAndBreak(1, level, null, item -> {})}。</li>
 *   <li>整个 jar 里写这三个字段的地方只有两处：上面这个 procedure，以及
 *       {@code HardcoreNvgModVariables$EventBusVariableHandlers} 的登录 / 重生 / 换维度 / clone
 *       四个一次性事件（不是每 tick）。所以拦掉 {@code execute} 就<b>完整</b>覆盖了每 tick 竞争。</li>
 *   <li>{@code PlayerVariables#syncPlayerVariables(Entity)} 只有在 {@code entity instanceof ServerPlayer}
 *       时才发 {@code PlayerVariablesSyncMessage}，且<b>无条件</b>发——不比对旧值。</li>
 * </ul>
 *
 * <h2>语义代价（明确接受，不是遗漏）</h2>
 * <p>创造模式白色夜视仪装备期间，其余夜视仪的 {@code execute} 整段被跳过，因此它们
 * <b>既不扣耐久、也不会走到「镜片报废」清理</b>。这是刻意的：</p>
 * <ul>
 *   <li>共享电池只有一份，显示口径已经由创造版钉在 100%，让真品继续往下扣只会造成
 *       上面那种抖动，且扣到报废时会把 {@code NightVision} 关掉——而下一 tick
 *       {@code NvgEquippedCheckProcedure} 又因为「白色夜视仪在身」把它加回来，形成每 tick
 *       加/减特效的二次闪烁；</li>
 *   <li>创造版本身就是创造模式专属物品，玩家既然戴着一台无限续航的机器，让旁边那台真品
 *       继续磨损对玩法没有正向意义。摘下创造版后，真品下一 tick 就会把自己真实耐久写回去，
 *       自愈，不需要任何额外状态。</li>
 * </ul>
 *
 * <p>夜视效果本身<b>不</b>依赖本 procedure：{@code NvgEquippedCheckProcedure} 每 tick 按 8 种颜色
 * 逐个 {@code findEquippedCurio} 决定 {@code addEffect / removeEffect(NIGHT_VISION)}
 * （白色那一支在字节码 offset 993），而「问 white_nvg」已经被
 * {@link CuriosHelperCreativeNvgMixin} 改判到创造版上，所以取消本 procedure 不会掉夜视。</p>
 *
 * <h2>门控与接线</h2>
 * <p>{@code @Pseudo} + 全限定 {@code targets} + {@code remap = false}；必须由
 * {@code DimBlendMixinPlugin} 在「curios 与 hardcore_nvg 都在场、且目标类字节码存在」时放行，
 * 并同时登记进 {@code dimblend_experience.mixins.json} 的 {@code mixins} 数组——
 * <b>两处缺一，本 mixin 静默不生效</b>（{@code required: true} 的配置不会因此报错，因为类没被引用）。</p>
 */
@Pseudo
@Mixin(targets = "net.mcreator.hardcorenvg.procedures.NvgEquippedTickProcedure", remap = false)
public abstract class NvgEquippedTickCreativePrecedenceMixin {

    /**
     * 创造版在身时整段跳过 {@code execute}。
     *
     * <p>目标方法是 {@code static}，所以本 handler 也必须是 {@code static}（Mixin 对静态目标
     * 只接受静态回调）；{@code private static} 不会被 merge 进目标类。</p>
     */
    @SuppressWarnings({"deprecation", "removal"}) // Curios 9.x 把 getCuriosHelper 标了 forRemoval，仍是同一实例的唯一稳定入口
    @Inject(
            method = "execute(Lnet/minecraft/world/level/LevelAccessor;Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/item/ItemStack;)V",
            at = @At("HEAD"),
            cancellable = true,
            remap = false,
            require = 1,
            allow = 1)
    private static void dimblend$skipForeignBatteryTickWhenCreativeEquipped(
            LevelAccessor level, Entity entity, ItemStack stack, CallbackInfo ci) {
        // 物品没注册（缺 Curios / hardcore_nvg）时 CreativeNvgIds 恒 false，这里提前返回省掉一次饰品扫描。
        if (CreativeNvgItems.CREATIVE_WHITE_NVG == null || !(entity instanceof LivingEntity living)) {
            return;
        }
        if (CuriosApi.getCuriosHelper()
                .findEquippedCurio(CreativeNvgIds::isCreativeWhiteNvg, living)
                .isPresent()) {
            ci.cancel();
        }
    }
}
