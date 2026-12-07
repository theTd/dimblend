package dimblend.experience.tuning;

import dimblend.experience.Config;
import net.minecraft.gametest.framework.GameTestServer;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.GameRules;

/**
 * Projects {@link Config#KEEP_INVENTORY} onto the vanilla {@code keepInventory} game rule.
 *
 * <p>The config value stays the only source of truth: this class only pushes it after the server
 * started, after experience's own server config reloaded, and after a committed panel batch. A
 * {@link GameTestServer} is skipped on purpose: all of its levels share one static
 * {@code GameRules} instance, so a test run must not rewrite the global rule table (the same
 * reason the panel never drives game rules from a GameTest world).
 *
 * <p>Server thread only. Returns {@code true} when the rule was actually changed.
 */
public final class KeepInventoryConfigSync {
    public static boolean push(MinecraftServer server) {
        if (server == null || server instanceof GameTestServer) {
            return false;
        }
        if (!Config.isLoaded()) {
            return false;
        }
        boolean wanted = Config.KEEP_INVENTORY.get();
        GameRules.BooleanValue rule = server.getGameRules().getRule(GameRules.RULE_KEEPINVENTORY);
        if (rule.get() == wanted) {
            return false;
        }
        rule.set(wanted, server);
        return true;
    }

    private KeepInventoryConfigSync() {
    }
}
