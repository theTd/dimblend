package dimblend.experience.compat.jade;

import dimblend.experience.DimBlend;
import dimblend.experience.compat.grapes.GrapeRegionRules;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import snownee.jade.api.BlockAccessor;
import snownee.jade.api.IBlockComponentProvider;
import snownee.jade.api.IServerDataProvider;
import snownee.jade.api.ITooltip;
import snownee.jade.api.config.IPluginConfig;

public final class GrapeRegionJadeProvider implements IServerDataProvider<BlockAccessor>, IBlockComponentProvider {

    public static final GrapeRegionJadeProvider INSTANCE = new GrapeRegionJadeProvider();

    private static final ResourceLocation UID = ResourceLocation.fromNamespaceAndPath(DimBlend.MODID, "grape_region");
    private static final String TAG_UNSUITABLE = "DimBlendGrapeRegionUnsuitable";

    private GrapeRegionJadeProvider() {
    }

    @Override
    public boolean shouldRequestData(BlockAccessor accessor) {
        return GrapeRegionRules.showsJadeHint(BuiltInRegistries.BLOCK.getKey(accessor.getBlock()));
    }

    @Override
    public void appendServerData(CompoundTag data, BlockAccessor accessor) {
        if (accessor.getLevel() instanceof ServerLevel level && shouldRequestData(accessor)
                && GrapeRegionRules.isUnsuitable(level, accessor.getPosition(), accessor.getBlockState())) {
            data.putBoolean(TAG_UNSUITABLE, true);
        }
    }

    @Override
    public void appendTooltip(ITooltip tooltip, BlockAccessor accessor, IPluginConfig config) {
        if (accessor.getServerData().getBoolean(TAG_UNSUITABLE) && shouldRequestData(accessor)) {
            tooltip.add(Component.translatable("jade.dimblend_experience.region_unsuitable")
                    .withStyle(ChatFormatting.RED));
        }
    }

    @Override
    public ResourceLocation getUid() {
        return UID;
    }
}
