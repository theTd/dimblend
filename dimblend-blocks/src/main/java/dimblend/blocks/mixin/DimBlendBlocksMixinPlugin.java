package dimblend.blocks.mixin;

import java.util.List;
import java.util.Set;

import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;

/**
 * 按目标模组存在性过滤 mixin：第三方目标类缺失时该 mixin 不应用，
 * 保证"单独安装本模组不崩"（横切约定）。映射：mixin 类名 → 必须在场的模组 id。
 * 未列出的 mixin（原版目标）无条件应用。
 */
public class DimBlendBlocksMixinPlugin implements IMixinConfigPlugin {

    /**
     * Create Propulsion 的 cable 目标类资源。{@code @Pseudo} 只保证"找不到类时不抛
     * {@code ClassNotFoundException}"，但我们的注入处理器与辅助类仍会硬引用
     * {@code FeCableBlock}/{@code FeCableBlockEntity}；光靠 mods.toml 的 optional 依赖不够——
     * jar 在场但类被裁剪/改包时会变成 {@code NoClassDefFoundError}。所以按
     * {@code ClassLoader#getResource} 再探一次目标 {@code .class}（SableMixinPlugin 的既有口径：
     * 先 TCCL 再插件自身 loader，ModLauncher 下各 mod 有独立 module classloader，只查 TCCL 会漏）。
     */
    private static final String PROPULSION_CABLE_BLOCK =
            "dev/propulsionteam/propulsionsimulated/content/cable/fe/FeCableBlock.class";
    private static final String PROPULSION_CABLE_BLOCK_ENTITY =
            "dev/propulsionteam/propulsionsimulated/content/cable/fe/FeCableBlockEntity.class";

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (mixinClassName.endsWith(".TileEnderChestNeighborMixin")
                || mixinClassName.endsWith(".TileFrequencyOwnerNeighborMixin")) {
            return isLoaded("enderstorage") && hasClassResource(targetClassName.replace('.', '/') + ".class");
        }
        if (mixinClassName.endsWith(".TrainChestTicketMixin")) {
            return isLoaded("enderstorage") && isLoaded("sable")
                    && hasClassResource(targetClassName.replace('.', '/') + ".class");
        }
        if (mixinClassName.endsWith(".TrainCouplerMixin") || mixinClassName.endsWith(".TrainCouplerAccessor")) {
            return isLoaded("enderstorage") && isLoaded("sable") && isLoaded("create") && isLoaded("simurail")
                    && hasClassResource(targetClassName.replace('.', '/') + ".class");
        }
        if (mixinClassName.endsWith(".compat.create.DumpPanelConfigurationMixin")) {
            return isLoaded("create") && isLoaded("deployer");
        }
        if (mixinClassName.endsWith(".compat.copycats.CopycatsObsidianHardnessMixin")
                || mixinClassName.endsWith(".compat.copycats.CopycatsLoadRenderMixin")) {
            return isLoaded("copycats");
        }
        if (mixinClassName.endsWith(".compat.create.SmokestackGoggleProxyMixin")) {
            return isLoaded("create") && isLoaded("sable");
        }
        if (mixinClassName.endsWith(".compat.create.CreateCopycatObsidianHardnessMixin")
                || mixinClassName.endsWith(".compat.create.CreateCopycatLoadRenderMixin")
                || mixinClassName.endsWith(".client.GameRendererPullRingSwitchMixin")
                || mixinClassName.endsWith(".compat.create.LinkHandlerPullRingSwitchMixin")
                || mixinClassName.endsWith(".compat.create.RedstoneLinkBlockEntityMiniTorchMixin")
                || mixinClassName.endsWith(".compat.create.RedstoneLinkBlockMiniTorchMixin")
                || mixinClassName.endsWith(".compat.create.BlockBehaviourMiniTorchDropsMixin")
                || mixinClassName.endsWith(".compat.create.LinkRendererMiniTorchMixin")) {
            return isLoaded("create");
        }
        if (mixinClassName.endsWith(".compat.createpropulsion.FeCableBlockEntityMixin")) {
            return isLoaded("create") && isLoaded("createpropulsion")
                    && hasClassResource(PROPULSION_CABLE_BLOCK_ENTITY);
        }
        // 扳手注入的目标是 FeCableBlock；onRemove 注入的目标虽是原版 BlockBehaviour，
        // 但处理器会调 CableBracketSupport（硬引用 FeCableBlock），因此与扳手同口径门控。
        if (mixinClassName.endsWith(".compat.createpropulsion.FeCableWrenchMixin")
                || mixinClassName.endsWith(".compat.createpropulsion.CableBlockOnRemoveMixin")) {
            return isLoaded("create") && isLoaded("createpropulsion")
                    && hasClassResource(PROPULSION_CABLE_BLOCK);
        }
        return true;
    }

    private static boolean hasClassResource(String path) {
        ClassLoader contextLoader = Thread.currentThread().getContextClassLoader();
        if (contextLoader != null && contextLoader.getResource(path) != null) {
            return true;
        }
        ClassLoader pluginLoader = DimBlendBlocksMixinPlugin.class.getClassLoader();
        return pluginLoader != null && pluginLoader != contextLoader && pluginLoader.getResource(path) != null;
    }

    private static boolean isLoaded(String modId) {
        return net.neoforged.fml.loading.FMLLoader.getLoadingModList().getModFileById(modId) != null;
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
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, org.spongepowered.asm.mixin.extensibility.IMixinInfo mixinInfo) {
    }

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, org.spongepowered.asm.mixin.extensibility.IMixinInfo mixinInfo) {
    }
}
