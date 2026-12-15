package dimblend.mixin.sable;

import java.util.List;
import java.util.Set;
import net.neoforged.fml.loading.FMLLoader;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/**
 * Optional gate for Sable accessors and attack-push mixins so {@code dimblend} still boots
 * cleanly without Sable. The TACZ explosion scope mixin additionally requires TACZ's
 * {@code ExplodeUtil} class to exist, so a pack without TACZ never targets a missing class.
 * Uses {@link ClassLoader#getResource} instead of {@code Class.forName} or ASM bytecode
 * loading to avoid premature class definition or ModLauncher transformer exceptions.
 */
public final class SableMixinPlugin implements IMixinConfigPlugin {
    private static final String PROBE_CLASS_RESOURCE = "dev/ryanhcode/sable/sublevel/ServerSubLevel.class";
    private static final String TACZ_EXPLODE_MIXIN =
            "dimblend.mixin.sable.TaczExplodeUtilAttackPushMixin";
    private static final String TACZ_EXPLODE_RESOURCE = "com/tacz/guns/util/ExplodeUtil.class";
    private static final boolean SABLE_PRESENT = detectSable();
    private static final boolean TACZ_EXPLODE_PRESENT = SABLE_PRESENT && probe(TACZ_EXPLODE_RESOURCE);

    private static boolean detectSable() {
        if (FMLLoader.getLoadingModList() == null
                || FMLLoader.getLoadingModList().getModFileById("sable") == null) {
            return false;
        }
        return probe(PROBE_CLASS_RESOURCE);
    }

    private static boolean probe(String classResource) {
        ClassLoader contextLoader = Thread.currentThread().getContextClassLoader();
        if (contextLoader != null && contextLoader.getResource(classResource) != null) {
            return true;
        }
        ClassLoader pluginLoader = SableMixinPlugin.class.getClassLoader();
        return pluginLoader != null
                && pluginLoader != contextLoader
                && pluginLoader.getResource(classResource) != null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (!SABLE_PRESENT) {
            return false;
        }
        if (TACZ_EXPLODE_MIXIN.equals(mixinClassName)) {
            return TACZ_EXPLODE_PRESENT;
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
