package dimblend.experience.compat.jade;

import dimblend.experience.DimBlend;
import dimblend.experience.compat.cookery.SteamerCampfireBlockEntity;
import dimblend.experience.compat.cookery.SteamerCampfireRules;
import dimblend.experience.compat.cookery.StoveFuelTracker;
import dimblend.experience.compat.cookery.StoveSmolderProperty;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import snownee.jade.api.BlockAccessor;
import snownee.jade.api.IBlockComponentProvider;
import snownee.jade.api.IServerDataProvider;
import snownee.jade.api.ITooltip;
import snownee.jade.api.config.IPluginConfig;

public final class StoveFuelJadeProvider implements IServerDataProvider<BlockAccessor>, IBlockComponentProvider {

    public static final StoveFuelJadeProvider INSTANCE = new StoveFuelJadeProvider();

    public static final ResourceLocation UID = ResourceLocation.fromNamespaceAndPath(DimBlend.MODID, "stove_fuel");
    public static final String TAG_REMAINING_TICKS = "DimBlendStoveFuelTicks";
    public static final String TAG_WATER_MB = "DimBlendSteamerWaterMb";
    public static final String KEY_FUEL_REMAINING = "jade.dimblend_experience.stove.fuel_remaining";
    public static final String KEY_SMOLDERING = "jade.dimblend_experience.stove.smoldering";

    private StoveFuelJadeProvider() {
    }

    @Override
    public boolean shouldRequestData(BlockAccessor accessor) {
        ResourceLocation id = BuiltInRegistries.BLOCK.getKey(accessor.getBlock());
        return StoveSmolderProperty.isStoveId(id) || StoveSmolderProperty.isSteamerCampfireId(id);
    }

    @Override
    public void appendServerData(CompoundTag data, BlockAccessor accessor) {
        if (!(accessor.getLevel() instanceof ServerLevel level) || !shouldRequestData(accessor)) {
            return;
        }
        int remaining = StoveFuelTracker.getRemainingTicks(level, accessor.getPosition());
        if (remaining <= 0 && StoveSmolderProperty.isLit(accessor.getBlockState())) {
            StoveFuelTracker.trackIfLit(level, accessor.getPosition());
        }
        data.putInt(TAG_REMAINING_TICKS, remaining);
        if (isSteamerCampfire(accessor)) {
            int waterMb = level.getBlockEntity(accessor.getPosition()) instanceof SteamerCampfireBlockEntity be
                    ? be.getWaterMb()
                    : 0;
            data.putInt(TAG_WATER_MB, waterMb);
        }
    }

    @Override
    public void appendTooltip(ITooltip tooltip, BlockAccessor accessor, IPluginConfig config) {
        if (!shouldRequestData(accessor)) {
            return;
        }
        BlockState state = accessor.getBlockState();
        if (StoveSmolderProperty.isLit(state)) {
            int remaining = accessor.getServerData().getInt(TAG_REMAINING_TICKS);
            if (remaining > 0) {
                tooltip.add(Component.translatable(KEY_FUEL_REMAINING, StoveJadeFormat.formatRemainingTime(remaining))
                        .withStyle(ChatFormatting.GOLD));
            }
        } else if (StoveSmolderProperty.isSmoldering(state)) {
            tooltip.add(Component.translatable(KEY_SMOLDERING).withStyle(ChatFormatting.YELLOW));
        }
        if (isSteamerCampfire(accessor)) {
            int waterMb = accessor.getServerData().getInt(TAG_WATER_MB);
            if (SteamerCampfireRules.isWaterLineEmpty(waterMb)) {
                tooltip.add(Component.translatable(SteamerCampfireRules.KEY_WATER_EMPTY).withStyle(ChatFormatting.AQUA));
            } else {
                tooltip.add(Component.translatable(SteamerCampfireRules.KEY_WATER, waterMb,
                                SteamerCampfireRules.WATER_CAPACITY_MB)
                        .withStyle(ChatFormatting.AQUA));
            }
        }
    }

    private static boolean isSteamerCampfire(BlockAccessor accessor) {
        return StoveSmolderProperty.isSteamerCampfireId(BuiltInRegistries.BLOCK.getKey(accessor.getBlock()));
    }

    @Override
    public ResourceLocation getUid() {
        return UID;
    }
}