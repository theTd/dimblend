package dimblend.compat.voidscape;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;

/**
 * Server-wide player reach for Voidscape's Defuser.
 *
 * <p>The mod's {@code DefuserBlockEntity#tick} defuses — decrements {@code Insanity#getInfusion()}
 * by 1 per tick, fires the defuser advancement and queues the end-rod particle — every entity in a
 * 32-block box around the block. Mobs keep exactly that radius; players do not, because a player
 * who walked away from the machine still carries the corrosion it is supposed to shield against.
 * The mixin therefore widens only the candidate list: the 32-block entities stay untouched and every
 * online {@link ServerPlayer} on the server (all levels, this one included) is appended once.
 *
 * <p>Everything else is Voidscape's own loop, so the per-tick decrement rate, the advancement and
 * the particle stay identical to the mod; nothing here reads or writes insanity itself.
 */
public final class VoidscapeGlobalDefuser {

    private VoidscapeGlobalDefuser() {
    }

    /**
     * @param level  the level the defuser lives in (its {@code getEntities} result is {@code nearby})
     * @param nearby the untouched 32-block candidate list from {@code Level#getEntities}
     * @return {@code nearby} plus every online player not already in it, in server order
     */
    public static List<Entity> withAllOnlinePlayers(Level level, List<Entity> nearby) {
        MinecraftServer server = level.getServer();
        if (server == null || server.getPlayerList() == null || server.getPlayerList().getPlayerCount() == 0) {
            return nearby;
        }
        List<Entity> merged = new ArrayList<>(nearby.size() + server.getPlayerList().getPlayerCount());
        merged.addAll(nearby);
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (!containsSameInstance(nearby, player)) {
                merged.add(player);
            }
        }
        return merged;
    }

    /** Identity, not {@code equals}: two players must never collapse into one defuse application. */
    private static boolean containsSameInstance(List<Entity> entities, Entity target) {
        for (Entity entity : entities) {
            if (entity == target) {
                return true;
            }
        }
        return false;
    }
}
