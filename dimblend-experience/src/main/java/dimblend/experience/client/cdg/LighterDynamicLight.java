package dimblend.experience.client.cdg;

import com.jesz.createdieselgenerators.CDGDataComponents;
import com.jesz.createdieselgenerators.CDGItems;
import com.jesz.createdieselgenerators.content.tools.lighter.LighterState;
import dev.lambdaurora.lambdynlights.api.item.ItemLightSource;
import dev.lambdaurora.lambdynlights.api.item.ItemLightSources;
import dimblend.experience.DimBlend;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

public final class LighterDynamicLight {
    private LighterDynamicLight() {}

    public static void register() {
        Source.register();
    }

    static int luminance(LighterState state) {
        return state == LighterState.OPEN_IGNITED ? 14 : 0;
    }

    private static final class Source extends ItemLightSource {
        private Source() {
            super(ResourceLocation.fromNamespaceAndPath(DimBlend.MODID, "lighter"), CDGItems.LIGHTER.get(), true);
        }

        private static void register() {
            ItemLightSources.registerItemLightSource(new Source());
            // Sodium installs its reload listener during client setup, after the initial reload has started.
            // Populate its active sources for this first reload. Sodium handles subsequent reloads.
            ItemLightSources.load(Minecraft.getInstance().getResourceManager());
        }

        @Override
        public int getLuminance(ItemStack stack) {
            return luminance(stack.get(CDGDataComponents.LIGHTER_STATE));
        }
    }
}
