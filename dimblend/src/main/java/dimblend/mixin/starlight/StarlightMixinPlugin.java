package dimblend.mixin.starlight;

import java.util.List;
import java.util.Set;
import net.neoforged.fml.loading.FMLLoader;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/**
 * Optional gate for the Eternal Starlight weather compat so {@code dimblend} still boots cleanly
 * without ES.
 *
 * <p>Uses {@link ClassLoader#getResource} instead of {@code Class.forName} or ASM bytecode loading
 * to avoid premature class definition or ModLauncher transformer exceptions — the same rule the
 * Sable plugin follows. The probe is ES's common handler class, which every ES jar ships.
 */
public final class StarlightMixinPlugin implements IMixinConfigPlugin {
    private static final String PROBE_CLASS_RESOURCE =
            "cn/leolezury/eternalstarlight/common/handler/ESCommonHandler.class";
    private static final boolean STARLIGHT_PRESENT = detectStarlight();

    private static boolean detectStarlight() {
        if (FMLLoader.getLoadingModList().getModFileById("eternal_starlight") == null) {
            return false;
        }
        ClassLoader contextLoader = Thread.currentThread().getContextClassLoader();
        if (contextLoader != null && contextLoader.getResource(PROBE_CLASS_RESOURCE) != null) {
            return true;
        }
        ClassLoader pluginLoader = StarlightMixinPlugin.class.getClassLoader();
        return pluginLoader != null
                && pluginLoader != contextLoader
                && pluginLoader.getResource(PROBE_CLASS_RESOURCE) != null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        return STARLIGHT_PRESENT;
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
