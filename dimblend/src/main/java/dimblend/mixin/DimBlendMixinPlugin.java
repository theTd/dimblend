package dimblend.mixin;

import java.util.List;
import java.util.Set;
import net.neoforged.fml.loading.FMLLoader;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/**
 * Gate for {@code dimblend.mixins.json}.
 *
 * <p>Every other mixin in that config targets Minecraft or a hard dependency and must always apply,
 * so this plugin answers {@code true} for all of them. The {@code dimblend.mixin.voidscape.*} group
 * is the one exception: Voidscape is declared {@code required} in {@code neoforge.mods.toml}, which
 * means a missing mod is already a hard launch failure, but a Voidscape update can still move or
 * rename the block entity a mixin points at. A {@code targets = "..."} mixin whose class is gone
 * fails the whole launch, so the group is skipped when the mod is absent and the version-sensitive
 * targets (defuser / germinator block entities) additionally require their exact class.
 *
 * <p>Presence is probed with {@link ClassLoader#getResource}, never {@code Class.forName}: the mixin
 * config phase runs before mod classes are supposed to be defined, and defining one here would trip
 * ModLauncher's transformer. Same rule the Sable / Starlight / Sodium plugins follow.
 */
public final class DimBlendMixinPlugin implements IMixinConfigPlugin {
    private static final String VOIDSCAPE_MIXIN_PREFIX = "dimblend.mixin.voidscape.";
    private static final String DEFUSER_MIXIN = VOIDSCAPE_MIXIN_PREFIX + "DefuserBlockEntityMixin";
    private static final String DEFUSER_PROBE =
            "tamaized/voidscape/block/entity/DefuserBlockEntity.class";
    private static final String GERMINATOR_MIXIN =
            VOIDSCAPE_MIXIN_PREFIX + "GerminatorBlockEntityMixin";
    private static final String GERMINATOR_PROBE =
            "tamaized/voidscape/block/entity/GerminatorBlockEntity.class";
    private static final String COOP_MIXIN = VOIDSCAPE_MIXIN_PREFIX + "CoopBlockEntityMixin";
    private static final String COOP_PROBE =
            "tamaized/voidscape/block/entity/CoopBlockEntity.class";
    private static final String COOP_SLOT_MIXIN =
            VOIDSCAPE_MIXIN_PREFIX + "CoopBlockEntitySlotMixin";
    private static final String COOP_SLOT_PROBE =
            "tamaized/voidscape/block/entity/CoopBlockEntity$1.class";
    private static final boolean VOIDSCAPE_PRESENT = detectVoidscape();
    private static final boolean DEFUSER_PRESENT = VOIDSCAPE_PRESENT && probe(DEFUSER_PROBE);
    private static final boolean GERMINATOR_PRESENT = VOIDSCAPE_PRESENT && probe(GERMINATOR_PROBE);
    private static final boolean COOP_PRESENT = VOIDSCAPE_PRESENT && probe(COOP_PROBE);
    private static final boolean COOP_SLOT_PRESENT = VOIDSCAPE_PRESENT && probe(COOP_SLOT_PROBE);

    private static boolean detectVoidscape() {
        return FMLLoader.getLoadingModList() != null
                && FMLLoader.getLoadingModList().getModFileById("voidscape") != null;
    }

    private static boolean probe(String classResource) {
        ClassLoader contextLoader = Thread.currentThread().getContextClassLoader();
        if (contextLoader != null && contextLoader.getResource(classResource) != null) {
            return true;
        }
        ClassLoader pluginLoader = DimBlendMixinPlugin.class.getClassLoader();
        return pluginLoader != null
                && pluginLoader != contextLoader
                && pluginLoader.getResource(classResource) != null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (!mixinClassName.startsWith(VOIDSCAPE_MIXIN_PREFIX)) {
            return true;
        }
        if (!VOIDSCAPE_PRESENT) {
            return false;
        }
        if (DEFUSER_MIXIN.equals(mixinClassName)) {
            return DEFUSER_PRESENT;
        }
        if (GERMINATOR_MIXIN.equals(mixinClassName)) {
            return GERMINATOR_PRESENT;
        }
        if (COOP_MIXIN.equals(mixinClassName)) {
            return COOP_PRESENT;
        }
        if (COOP_SLOT_MIXIN.equals(mixinClassName)) {
            return COOP_SLOT_PRESENT;
        }
        return true;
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
