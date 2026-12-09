package dimblend.experience.client.cdg;

import net.minecraft.client.Minecraft;
import net.minecraft.core.HolderLookup;

import javax.annotation.Nullable;

public final class ClientFuelRegistry {
    private ClientFuelRegistry() {}

    @Nullable
    public static HolderLookup.Provider onClientThread() {
        Minecraft client = Minecraft.getInstance();
        return client.isSameThread() && client.level != null ? client.level.registryAccess() : null;
    }
}
