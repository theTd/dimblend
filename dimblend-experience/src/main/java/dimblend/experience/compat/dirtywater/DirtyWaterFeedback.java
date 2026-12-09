package dimblend.experience.compat.dirtywater;

import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;

public final class DirtyWaterFeedback {

    public static final String MESSAGE_KEY = "message.dimblend_experience.dirty_water_rejected";

    public static void notifyNow(Player player) {
        player.displayClientMessage(Component.translatable(MESSAGE_KEY), true);
    }

    private DirtyWaterFeedback() {
    }
}
