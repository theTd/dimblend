package dimblend.craft;

import org.slf4j.Logger;

import com.mojang.logging.LogUtils;

import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.AddReloadListenerEvent;
import net.neoforged.neoforge.event.OnDatapackSyncEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

import dimblend.craft.recipe.RecipeEditReloadListener;
import dimblend.craft.recipe.LateRecipeEdits;
import dimblend.craft.recipe.RecipeEditRules;

/**
 * Dimblend Craft：TrainTripWorld 整合包专用的运行时配方调整 mod。
 *
 * <p>本 mod 不注册任何方块/物品，唯一的职责是对整合包内其他 mod 的配方按
 * docs/配方修改需求.md 的规则表做批量修改与删除。规则分两阶段应用：</p>
 *
 * <ul>
 *   <li>数据包重载阶段（初始加载与 /reload）：普通数据包配方，见
 *       {@link RecipeEditRules#edits()}；</li>
 *   <li>服务器启动后以及重载同步前：补齐上游动态配方，再应用
 *       {@link RecipeEditRules#lateEdits()}。</li>
 * </ul>
 */
@Mod(DimblendCraft.MODID)
public class DimblendCraft {
    public static final String MODID = "dimblend_craft";
    public static final Logger LOGGER = LogUtils.getLogger();
    private final LateRecipeEdits lateRecipeEdits = new LateRecipeEdits();

    public DimblendCraft(IEventBus modEventBus) {
        NeoForge.EVENT_BUS.addListener(this::onAddReloadListeners);
        NeoForge.EVENT_BUS.addListener(this::onServerStarted);
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, this::onDatapackSync);
    }

    private void onAddReloadListeners(AddReloadListenerEvent event) {
        event.addListener(new RecipeEditReloadListener(event));
        LOGGER.info("[配方] 已注册配方编辑重载监听器");
    }

    private void onServerStarted(ServerStartedEvent event) {
        var server = event.getServer();
        lateRecipeEdits.apply(server.getRecipeManager(), server.registryAccess(), false);
    }

    private void onDatapackSync(OnDatapackSyncEvent event) {
        // NeoForge posts the reload-wide event before PlayerList reads getOrderedRecipes().
        if (event.getPlayer() == null) {
            var server = event.getPlayerList().getServer();
            lateRecipeEdits.apply(server.getRecipeManager(), server.registryAccess(), true);
        }
    }
}
