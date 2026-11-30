package dimblend.experience.client;

import dimblend.experience.compat.accessories.AccessoriesSurvivalRules;
import io.wispforest.owo.ui.layers.Layer;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;

public final class AccessoriesClientSurvivalRules {
    public static boolean isClientSurvival() {
        Minecraft minecraft = Minecraft.getInstance();
        return minecraft.gameMode != null
                && AccessoriesSurvivalRules.isSurvivalMode(minecraft.gameMode.getPlayerMode());
    }

    public static final class InventoryLayer {
        public static Consumer<Layer<?, ?>.Instance> wrapLayerInitializer(
                Consumer<Layer<?, ?>.Instance> upstreamInitializer) {
            return instance -> {
                if (instance.screen instanceof InventoryScreen && isClientSurvival()) {
                    return;
                }
                upstreamInitializer.accept(instance);
            };
        }

        private InventoryLayer() {
        }
    }

    private AccessoriesClientSurvivalRules() {
    }
}
