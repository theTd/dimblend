package dimblend.experience.mixin.compat.curios;

import java.util.Optional;

import org.apache.commons.lang3.tuple.ImmutableTriple;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import dimblend.experience.compat.curios.CreativeNvgIds;
import dimblend.experience.item.creative.CreativeNvgItems;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import top.theillusivec4.curios.api.CuriosApi;

/**
 * 让 hardcore_nvg 的「戴着白色夜视仪吗？」问句把创造模式白色夜视仪也算成真品。
 *
 * <p><b>为什么一处注入就够</b>：hardcore_nvg 的功能入口全部经由
 * {@code CuriosApi.getCuriosHelper().findEquippedCurio(Item, LivingEntity)} 判定「在不在身上」，
 * 没有任何一处用标签或 {@code instanceof}。逐个核实过的门控点：
 * {@code NvgEquippedCheckProcedure}（每 tick 决定 {@code addEffect / removeEffect(NIGHT_VISION)}）、
 * {@code NightVisionVariableProcedure}（V 键开关，同时管滤镜变量）、
 * {@code NvgRightclickedProcedure} 之外的各色快捷键 procedure——一律是「8 色 × findEquippedCurio」。
 * 因此在这一条闸门上做别名等于同时点亮全部路径，且对真品零影响
 * （没命中就不 {@code setReturnValue}，原逻辑照走）。</p>
 *
 * <p><b>字节码核实</b>（{@code curios-neoforge-9.5.1+1.21.1.jar}，{@code javap -p -c}
 * {@code top.theillusivec4.curios.common.CuriosHelper}）：</p>
 * <pre>
 * public Optional&lt;ImmutableTriple&lt;String,Integer,ItemStack&gt;&gt; findEquippedCurio(Item, LivingEntity);
 *    0: aload_0
 *    1: aload_1
 *    2: invokedynamic  #104  // test:(Lnet/minecraft/world/item/Item;)Ljava/util/function/Predicate;
 *    7: aload_2
 *    8: invokevirtual  #105  // findEquippedCurio:(Ljava/util/function/Predicate;Lnet/minecraft/world/entity/LivingEntity;)Ljava/util/Optional;
 *   11: areturn
 * </pre>
 * <p>即「物品重载」只是把 {@code stack -> stack.is(item)} 转交给谓词重载；谓词重载是另一个
 * 描述符（首参 {@code Predicate}），从 HEAD 转调它不会递归回本条注入。三元组类型是
 * {@code org.apache.commons.lang3.tuple.ImmutableTriple}（commons-lang3 随原版提供）。</p>
 *
 * <p><b>门控</b>：{@code @Pseudo} + 全限定 {@code targets} + {@code remap = false}，
 * 由 {@code DimBlendMixinPlugin} 在 {@code curios} 在场且目标类字节码存在时放行。</p>
 */
@Pseudo
@Mixin(targets = "top.theillusivec4.curios.common.CuriosHelper", remap = false)
public abstract class CuriosHelperCreativeNvgMixin {

    @SuppressWarnings({"deprecation", "removal"}) // Curios 9.x 把 getCuriosHelper 标了 forRemoval，仍是同一实例的唯一稳定入口
    @Inject(
            method = "findEquippedCurio(Lnet/minecraft/world/item/Item;Lnet/minecraft/world/entity/LivingEntity;)Ljava/util/Optional;",
            at = @At("HEAD"),
            cancellable = true,
            remap = false,
            require = 1,
            allow = 1)
    private void dimblend$aliasCreativeWhiteNvg(
            Item item, LivingEntity entity,
            CallbackInfoReturnable<Optional<ImmutableTriple<String, Integer, ItemStack>>> cir) {
        if (!CreativeNvgIds.isWhiteNvg(item) || CreativeNvgItems.CREATIVE_WHITE_NVG == null) {
            return;
        }
        Optional<ImmutableTriple<String, Integer, ItemStack>> hit =
                CuriosApi.getCuriosHelper().findEquippedCurio(CreativeNvgIds::isCreativeWhiteNvg, entity);
        if (hit.isPresent()) {
            cir.setReturnValue(hit);
        }
    }
}
