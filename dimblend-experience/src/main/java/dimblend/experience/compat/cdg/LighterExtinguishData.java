package dimblend.experience.compat.cdg;

import com.mojang.serialization.Codec;
import dimblend.experience.DimBlend;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.codec.ByteBufCodecs;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Persistent, client-synced ignition timestamp for the lit-lighter auto extinguish.
 *
 * <p>Registered from the common mod constructor just like {@link LighterSkinRecipe}; the component
 * itself only uses vanilla codecs, so it is safe to register even when CDG is absent.</p>
 */
public final class LighterExtinguishData {
    private static final DeferredRegister.DataComponents COMPONENTS =
            DeferredRegister.createDataComponents(Registries.DATA_COMPONENT_TYPE, DimBlend.MODID);

    public static final DataComponentType<Long> LIGHTER_IGNITED_AT = DataComponentType.<Long>builder()
            .persistent(Codec.LONG)
            .networkSynchronized(ByteBufCodecs.VAR_LONG)
            .build();

    static {
        COMPONENTS.register("lighter_ignited_at", () -> LIGHTER_IGNITED_AT);
    }

    public static void register(IEventBus bus) {
        COMPONENTS.register(bus);
    }

    private LighterExtinguishData() {
    }
}