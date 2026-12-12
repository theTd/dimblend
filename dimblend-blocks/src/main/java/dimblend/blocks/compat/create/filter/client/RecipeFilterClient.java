package dimblend.blocks.compat.create.filter.client;

import dimblend.blocks.compat.create.filter.RecipeFilterItems;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;

/**
 * 只读清单屏的客户端挂载。
 *
 * <p>必须仅由 {@code DimBlendBlocks} 在 {@code create && dist.isClient()} 守卫下调用；
 * 类内硬引用 {@code net.minecraft.client.*}，误在服务端触达会直接 {@code NoClassDefFoundError}。</p>
 */
public final class RecipeFilterClient {

    public static void register(IEventBus modEventBus) {
        modEventBus.addListener(RecipeFilterClient::onRegisterScreens);
    }

    private static void onRegisterScreens(RegisterMenuScreensEvent event) {
        event.register(RecipeFilterItems.menuType(), RecipeFilterScreen::new);
    }

    private RecipeFilterClient() {
    }
}
