package dimblend.experience.compat.sodiumdynamiclights;

import java.util.Optional;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModList;
import top.theillusivec4.curios.api.CuriosApi;
import top.theillusivec4.curios.api.type.inventory.ICurioStacksHandler;
import top.theillusivec4.curios.api.type.inventory.IDynamicStackHandler;

/**
 * Curios {@code charm} 槽里那件"会发光的东西"给的动态光照亮度值。
 *
 * <p><b>为什么需要这个类：</b>整合包的 {@code sodiumdynamiclights-client.toml} 是
 * {@code entities = false} / {@code self = true}，所以 {@code DynamicLightHandlers.getLuminanceFrom}
 * 对任何实体恒返回 0；玩家身上的动态光只剩 Sodium Dynamic Lights 自己那条
 * {@code SodiumDynamicLights#getLivingEntityLuminanceFromItems(LivingEntity)}（{@code public static}，
 * 见 {@code sodiumdynamiclights-neoforge-1.0.10-1.21.1.jar} 字节码偏移 0..60），而它只遍历
 * {@code LivingEntity#getAllSlots()}——主手、副手、盔甲、马鞍——<b>看不到 Curios 槽</b>。
 * 于是"把灯笼挂成护符"在原版行为下完全不发光，只有 {@link #merge} 这条补丁能让它亮。</p>
 *
 * <p><b>亮度口径：</b></p>
 * <ul>
 *   <li>普通灯笼（{@code minecraft:lantern}）= <b>12</b>。挂成护符比拿在手里暗一档，
 *       让"手持 15"仍然是更强的那一档，玩家没有理由为了省一只手而永远挂着。</li>
 *   <li>机械师万用表（{@code dimblend_experience:mechanics_multimeter}）= <b>15</b>，与
 *       {@code assets/dimblend_experience/dynamiclights/item/mechanics_multimeter.json}
 *       写的手持亮度完全一致——它是"以灯笼为材料做出来的仪器"，亮度不该因为换了槽位就掉档。</li>
 * </ul>
 *
 * <p><b>绝不要给 {@code minecraft:lantern} 注册一个 12 的 {@code StaticItemLightSource}</b>：
 * 原版灯笼走 {@code BlockItemLightSource}，亮度直接取方块 {@code minecraft:lantern} 的
 * {@code getLightEmission() = 15}。给物品注册静态光源会把它从 15 压到 12，手持灯笼当场变暗，
 * 而护符槽要的只是"额外补一条"，两者不能共用一个数。</p>
 *
 * <p><b>水下：</b>SDL 的 {@code getLivingEntityLuminanceFromItems} 会先算一个 {@code waterSensitive}
 * 再传给 {@code ItemLightSources.getLuminance(stack, waterSensitive)}，命中
 * {@code water_sensitive: true} 的物品在水下直接 0。护符槽必须跟着一起灭——否则玩家潜到水里，
 * 手里那盏灯笼灭了、胸前挂的那盏还亮着。判定本身由 mixin 侧复刻（见
 * {@code CuriosCharmDynamicLightMixin}），本类只接收结论。</p>
 *
 * <p><b>类加载纪律：</b>Curios 类型只出现在私有内部类 {@link CharmSlot} 的实现里，本类自己的字段与
 * 方法签名上没有任何 Curios / SDL 类型，所以缺 Curios 时它照样能加载，
 * {@code CuriosCharmDynamicLightTest} 也能直接跑纯函数 {@link #luminanceFor} 与
 * {@link #merge} 的空实体分支。</p>
 */
public final class CuriosCharmDynamicLight {

    /** 普通灯笼挂成护符时的亮度（手持仍是原版的 15，不要动）。 */
    public static final int LANTERN_LUMINANCE = 12;

    /** 机械师万用表挂成护符时的亮度，与手持资源 JSON 的 15 对齐。 */
    public static final int MULTIMETER_LUMINANCE = 15;

    /**
     * 只认普通灯笼；灵魂灯笼挂在护符槽里不发光（与"只放普通灯笼"的标签口径一致）。
     *
     * <p>登记名写成 {@code String} 而不是 {@code ResourceLocation}，理由见 {@link #MULTIMETER_ID}。</p>
     */
    public static final String LANTERN_ID = "minecraft:lantern";

    /**
     * 万用表的注册名。
     *
     * <p><b>为什么是 {@code String} 而不是 {@code ResourceLocation}：</b>一是本类刻意不引用模组主类
     * （{@code DimBlend.MODID}），好让它连同单元测试被单独编译/加载；二是更硬的原因——
     * {@code ResourceLocation.<clinit>} 会走到 {@code Component.translatable}，最终摸到
     * {@code FMLEnvironment.dist}，在没有 modlauncher 的纯 JVM 里直接 {@code NoClassDefFoundError}。
     * 亮度规则只是比对注册名，用字符串就够了，测试也不必养一整套启动期依赖。</p>
     */
    public static final String MULTIMETER_ID = "dimblend_experience:mechanics_multimeter";

    /** Curios 的护符槽标识（原版没有这个槽，由 Curios 的 slot 定义提供）。 */
    public static final String CHARM_SLOT = "charm";

    private CuriosCharmDynamicLight() {
    }

    /**
     * 纯规则：某件物品在护符槽里贡献多少亮度。
     *
     * @param itemId         槽内物品的注册名（{@code namespace:path} 形式），{@code null} 视为空
     * @param waterSensitive SDL 本次判定的"水下熄灯"结论（受 {@code water_sensitive_check} 配置与眼部流体影响）
     */
    public static int luminanceFor(String itemId, boolean waterSensitive) {
        if (itemId == null || waterSensitive) {
            return 0;
        }
        if (LANTERN_ID.equals(itemId)) {
            return LANTERN_LUMINANCE;
        }
        if (MULTIMETER_ID.equals(itemId)) {
            return MULTIMETER_LUMINANCE;
        }
        return 0;
    }

    /**
     * 把护符槽的亮度并进 SDL 已经算好的物品亮度（取 {@code max}，护符不会盖掉手里更亮的那件）。
     *
     * <p>只在 {@code toni.sodiumdynamiclights.SodiumDynamicLights#getLivingEntityLuminanceFromItems}
     * 的 {@code RETURN} 里被调用；Curios 缺席时立刻返回原值，内部类不会被加载。</p>
     */
    public static int merge(int current, LivingEntity entity, boolean waterSensitive) {
        if (entity == null || !ModList.get().isLoaded("curios")) {
            return current;
        }
        return Math.max(current, CharmSlot.luminance(entity, waterSensitive));
    }

    /** 护符槽读值：Curios 类型只在这里解析（惰性加载，Curios 缺席时永不触发）。 */
    private static final class CharmSlot {

        private CharmSlot() {
        }

        static int luminance(LivingEntity entity, boolean waterSensitive) {
            Optional<ICurioStacksHandler> charm = CuriosApi.getCuriosInventory(entity)
                    .flatMap(handler -> handler.getStacksHandler(CHARM_SLOT));
            if (charm.isEmpty()) {
                return 0;
            }
            IDynamicStackHandler equipped = charm.get().getStacks();
            if (equipped == null) {
                return 0;
            }
            int best = 0;
            for (int index = 0; index < equipped.getSlots(); index++) {
                ItemStack worn = equipped.getStackInSlot(index);
                if (worn == null || worn.isEmpty()) {
                    continue;
                }
                best = Math.max(best, luminanceFor(itemIdOf(worn), waterSensitive));
            }
            return best;
        }

        private static String itemIdOf(ItemStack stack) {
            return BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        }
    }
}
