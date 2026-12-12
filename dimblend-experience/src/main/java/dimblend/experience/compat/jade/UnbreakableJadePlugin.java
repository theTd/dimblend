package dimblend.experience.compat.jade;

import net.minecraft.world.level.block.Block;
import snownee.jade.api.IWailaClientRegistration;
import snownee.jade.api.IWailaPlugin;
import snownee.jade.api.WailaPlugin;

/**
 * Jade discovers this plugin unconditionally (no-arg {@code @WailaPlugin}, same as
 * {@code GrapeRegionJadePlugin}): the provider only needs the block state, so there is no
 * common/server data provider to register.
 */
@WailaPlugin
public final class UnbreakableJadePlugin implements IWailaPlugin {

    @Override
    public void registerClient(IWailaClientRegistration registration) {
        registration.registerBlockComponent(UnbreakableJadeProvider.INSTANCE, Block.class);
    }
}
