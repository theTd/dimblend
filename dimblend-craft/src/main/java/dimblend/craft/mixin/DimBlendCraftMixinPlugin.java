package dimblend.craft.mixin;

import java.util.List;
import java.util.Set;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/**
 * {@code dimblend_craft.mixins.json} 的总门控。
 *
 * <p>一个 mixin 配置只能声明一个 {@code plugin}，而本模块原本用它挂
 * {@link MillstoneRecipeMixinPlugin}（森罗兼容）。拆解台那条新增的暮色森林兼容
 * 需要自己的在场性判断，于是把入口收叙到这里：本类负责「整份配置」的门控，
 * 森罗部分原样转交给 {@link MillstoneRecipeMixinPlugin}，避免同一套规则写两份后漂移。
 *
 * <p>两个约束要知道：
 * <ul>
 *   <li>本类在 mixin 的 {@code package} 内，但它不是 mixin 类（没有 {@code @Mixin}），
 *       所以不适用「成员一律 private / 实例方法」的限制 —— 同包的
 *       {@link MillstoneRecipeMixinPlugin} 也用 {@code private static final} 字段。</li>
 *   <li>转交是组合而不是继承：{@link MillstoneRecipeMixinPlugin} 是 {@code final} 的。</li>
 * </ul>
 */
public final class DimBlendCraftMixinPlugin implements IMixinConfigPlugin {

    /** 魔咒拆解台界面中文化 mixin（client 段）；目标类不在编译依赖里，按资源是否存在门控。 */
    static final String DISENCHANTING_MENU_MIXIN =
            "dimblend.craft.mixin.client.DisenchantingMenuScreenMixin";
    /** 目标类资源路径（{@code disenchanting_table-merged-1.21.1-5.0.2.jar}）。 */
    static final String DISENCHANTING_MENU_SCREEN_RESOURCE =
            "neoforge/com/cursee/disenchanting_table/client/gui/screens/DisenchantingMenuScreen.class";

    /** 森罗侧门控的唯一来源；本类只做跳转，不复制它的规则。 */
    private final MillstoneRecipeMixinPlugin kaleidoscope = new MillstoneRecipeMixinPlugin();

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        // 魔咒拆解台（disenchanting_table）不是本模块的编译依赖，缺席时目标类不存在，mixin 必须
        // 不应用。按 §8.32 口径只用 ClassLoader#getResource 查目标类资源：不定义类、不触发
        // Mixin 转换器；严禁 Class.forName / getClassNode(..., false)（配置期会抛 LinkageError
        // 或 IllegalArgumentException 导致静默跳过）。
        if (DISENCHANTING_MENU_MIXIN.equals(mixinClassName)) {
            return classPresent(DISENCHANTING_MENU_SCREEN_RESOURCE);
        }
        // 暮色森林兼容（拆解台清单 + 配方查看器分类）只对 TF 有意义。TF 缺席时目标类不存在，
        // mixin 必须不应用，否则类加载即失败（本模块不声明 TF 依赖，任何整合包都可能没有它）。
        // 按整包判断而不是逐个类名：2026-11-03 新增第二个 TF mixin 时，逐个点名漏一个就会
        // 让它落进下面的森罗分支，被错误地按 kaleidoscope 在场与否决定。
        if (mixinClassName.contains(".compat.twilightforest.")) {
            return isLoaded("twilightforest");
        }
        // 灌注瓶水质（I 组）：目标是 Create 的 FillingBySpout，纯度语义来自 YAT，两者缺一
        // 都必须整包跳过。这条必须在下面的森罗转交之前——森罗门控只问 tavern/cookery，
        // 落进去会被错误地按「森罗在场与否」决定。
        if (mixinClassName.contains("FillingBySpoutPurityMixin")) {
            return isLoaded("create") && isLoaded("yet_another_thirst");
        }
        return kaleidoscope.shouldApplyMixin(targetClassName, mixinClassName);
    }

    /**
     * 目标类资源是否在当前类加载器可见（不加载类）。{@code resourcePath} 形如
     * {@code a/b/C.class}；包内/单测可见以便验证。
     */
    public static boolean classPresent(String resourcePath) {
        return DimBlendCraftMixinPlugin.class.getClassLoader().getResource(resourcePath) != null;
    }

    private static boolean isLoaded(String modId) {
        var modList = net.neoforged.fml.loading.FMLLoader.getLoadingModList();
        return modList != null && modList.getModFileById(modId) != null;
    }

    @Override
    public void onLoad(String mixinPackage) {
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
    }

    @Override
    public List<String> getMixins() {
        return null;
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }
}