package dimblend.experience.compat.starlight.alloyfurnace.network;

import dimblend.experience.DimBlend;
import dimblend.experience.compat.starlight.alloyfurnace.AlloyFurnaceAutoRules;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * 合金炉自动模式状态同步（S2C）：按 {@code pos + containerId} 与当前打开的菜单匹配，
 * 携带开关、停机冷却状态（{@code stopped} + 暂停的剩余/总燃烧 tick，供 BER 蓝焰与 UI 蓝色燃料条使用）
 * 与 9 格幽灵过滤（每格至多 1 件）。
 */
public record AlloyFurnaceAutoSyncPayload(BlockPos pos, int containerId, boolean autoMode, FuelPause pause,
        List<ItemStack> filters) implements CustomPacketPayload {

    public static final int FILTER_COUNT = AlloyFurnaceAutoRules.GRID_COUNT;

    /** 停机冷却状态：{@code stopped} 与暂停的剩余/总燃烧 tick（{@code litTicks / totalLitTicks}）。 */
    public record FuelPause(boolean stopped, int litTicks, int totalLitTicks) {
        public static final FuelPause NONE = new FuelPause(false, 0, 0);

        public static final StreamCodec<RegistryFriendlyByteBuf, FuelPause> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.BOOL,
                FuelPause::stopped,
                ByteBufCodecs.VAR_INT,
                FuelPause::litTicks,
                ByteBufCodecs.VAR_INT,
                FuelPause::totalLitTicks,
                FuelPause::new);

        public FuelPause {
            litTicks = Math.max(0, litTicks);
            totalLitTicks = Math.max(litTicks, totalLitTicks);
        }
    }

    public static final Type<AlloyFurnaceAutoSyncPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(DimBlend.MODID, "alloy_furnace_auto_sync"));

    public static final StreamCodec<RegistryFriendlyByteBuf, AlloyFurnaceAutoSyncPayload> STREAM_CODEC =
            StreamCodec.composite(
                    BlockPos.STREAM_CODEC,
                    AlloyFurnaceAutoSyncPayload::pos,
                    ByteBufCodecs.VAR_INT,
                    AlloyFurnaceAutoSyncPayload::containerId,
                    ByteBufCodecs.BOOL,
                    AlloyFurnaceAutoSyncPayload::autoMode,
                    FuelPause.STREAM_CODEC,
                    AlloyFurnaceAutoSyncPayload::pause,
                    ItemStack.OPTIONAL_STREAM_CODEC.apply(ByteBufCodecs.list(FILTER_COUNT)),
                    AlloyFurnaceAutoSyncPayload::filters,
                    AlloyFurnaceAutoSyncPayload::new);

    public AlloyFurnaceAutoSyncPayload {
        pause = pause != null ? pause : FuelPause.NONE;
        List<ItemStack> normalized = new ArrayList<>(FILTER_COUNT);
        for (int i = 0; i < FILTER_COUNT; i++) {
            ItemStack stack = filters != null && i < filters.size() ? filters.get(i) : null;
            normalized.add(stack == null || stack.isEmpty() ? ItemStack.EMPTY : stack.copyWithCount(1));
        }
        filters = List.copyOf(normalized);
    }

    /** 是否处于自动模式停机冷却。 */
    public boolean stopped() {
        return pause.stopped();
    }

    /** 停机时暂停的剩余燃烧 tick。 */
    public int pausedLitTicks() {
        return pause.litTicks();
    }

    /** 停机时暂停的总燃烧 tick。 */
    public int pausedTotalLitTicks() {
        return pause.totalLitTicks();
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(AlloyFurnaceAutoSyncPayload payload, IPayloadContext context) {
        AlloyFurnaceAutoPayloads.SYNC_RECEIVER.handle(payload, context);
    }
}