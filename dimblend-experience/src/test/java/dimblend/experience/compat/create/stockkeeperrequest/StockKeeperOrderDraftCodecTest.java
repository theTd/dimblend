package dimblend.experience.compat.create.stockkeeperrequest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.simibubi.create.content.logistics.BigItemStack;
import dimblend.experience.compat.bowls.BowlTestBootstrap;
import io.netty.buffer.Unpooled;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.network.connection.ConnectionType;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * 草稿编解码边界：>9 条蓝图订货不截断、配方条目 NBT/StreamCodec 往返回环、旧 NBT 无 recipes 字段兼容。
 */
class StockKeeperOrderDraftCodecTest {

    private static final ResourceKey<Level> OVERWORLD =
            ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse("minecraft:overworld"));
    private static final BlockPos POS = new BlockPos(120, 64, -30);
    private static final UUID FREQ = UUID.fromString("00000000-0000-0000-0000-0000000000aa");

    @BeforeAll
    static void bootstrap() {
        BowlTestBootstrap.initialize();
    }

    @Test
    void twelveEntriesAndRecipesRoundTripThroughNbt() {
        StockKeeperOrderDraft original = sampleDraft(12);
        RegistryOps<Tag> ops = nbtOps();

        Tag encoded = StockKeeperOrderDraft.CODEC.encodeStart(ops, original).getOrThrow();
        StockKeeperOrderDraft decoded = StockKeeperOrderDraft.CODEC.parse(ops, encoded).getOrThrow();

        assertEquals(original, decoded);
        assertEquals(12, decoded.entries().size(), "12 条蓝图自动填充不能被截断成 9 条");
        assertEquals(original.recipes(), decoded.recipes(), "配方条目必须随 NBT 一起恢复");
        assertEquals(12, decoded.entries().get(11).count);
        assertEquals(ResourceLocation.parse("minecraft:iron_block"), decoded.recipes().getFirst().recipeId());
        assertEquals(18, decoded.recipes().getFirst().count());
    }

    @Test
    void twelveEntriesAndRecipesRoundTripThroughStreamCodec() {
        StockKeeperOrderDraft original = sampleDraft(12);
        RegistryFriendlyByteBuf buffer = new RegistryFriendlyByteBuf(
                Unpooled.buffer(), syncedRegistryAccess(), ConnectionType.NEOFORGE);
        try {
            StockKeeperDraftSavePayload payload = new StockKeeperDraftSavePayload(POS, 7, Optional.of(FREQ),
                    original.entries(), original.recipes());
            StockKeeperDraftSavePayload.STREAM_CODEC.encode(buffer, payload);
            StockKeeperDraftSavePayload decoded = StockKeeperDraftSavePayload.STREAM_CODEC.decode(buffer);
            assertEquals(payload, decoded);
            assertEquals(12, decoded.entries().size());
            assertEquals(original.recipes(), decoded.recipes());
            assertEquals(0, buffer.readableBytes());
        } finally {
            buffer.release();
        }

        StockKeeperDraftSyncPayload syncPayload = new StockKeeperDraftSyncPayload(POS, 7, Optional.of(FREQ), true,
                original.entries(), original.recipes());
        RegistryFriendlyByteBuf syncBuffer = new RegistryFriendlyByteBuf(
                Unpooled.buffer(), syncedRegistryAccess(), ConnectionType.NEOFORGE);
        try {
            StockKeeperDraftSyncPayload.STREAM_CODEC.encode(syncBuffer, syncPayload);
            StockKeeperDraftSyncPayload decoded = StockKeeperDraftSyncPayload.STREAM_CODEC.decode(syncBuffer);
            assertEquals(syncPayload, decoded);
            assertEquals(12, decoded.entries().size());
            assertEquals(original.recipes(), decoded.recipes());
            assertEquals(0, syncBuffer.readableBytes());
        } finally {
            syncBuffer.release();
        }
    }

    @Test
    void threeHundredEntriesRoundTripWithZeroTruncation() {
        StockKeeperOrderDraft original = sampleDraft(300);
        RegistryOps<Tag> ops = nbtOps();
        Tag encoded = StockKeeperOrderDraft.CODEC.encodeStart(ops, original).getOrThrow();
        StockKeeperOrderDraft decoded = StockKeeperOrderDraft.CODEC.parse(ops, encoded).getOrThrow();
        assertEquals(original, decoded);
        assertEquals(300, decoded.entries().size(), "300 条 NBT 往返零截断（257+ 蓝图条目不再截断）");
        assertEquals(300, decoded.entries().getLast().count);
        assertEquals(original.recipes(), decoded.recipes());

        RegistryFriendlyByteBuf buffer = new RegistryFriendlyByteBuf(
                Unpooled.buffer(), syncedRegistryAccess(), ConnectionType.NEOFORGE);
        try {
            StockKeeperDraftSavePayload payload = new StockKeeperDraftSavePayload(POS, 9, Optional.of(FREQ),
                    original.entries(), original.recipes());
            StockKeeperDraftSavePayload.STREAM_CODEC.encode(buffer, payload);
            StockKeeperDraftSavePayload roundTripped = StockKeeperDraftSavePayload.STREAM_CODEC.decode(buffer);
            assertEquals(300, roundTripped.entries().size(), "300 条网络包往返零截断");
            assertEquals(300, roundTripped.entries().getLast().count);
            assertEquals(original.recipes(), roundTripped.recipes());
            assertEquals(0, buffer.readableBytes());
        } finally {
            buffer.release();
        }
        assertFalse(StockKeeperDraftRules.wasTruncated(300, 0), "300 条不应触发截断提示");
    }

    @Test
    void recipeEntryStreamCodecRoundTripsAndClampsCount() {
        StockKeeperOrderDraft.RecipeEntry entry =
                new StockKeeperOrderDraft.RecipeEntry(ResourceLocation.parse("minecraft:iron_block"), 18);
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            StockKeeperOrderDraft.RecipeEntry.STREAM_CODEC.encode(buffer, entry);
            assertEquals(entry, StockKeeperOrderDraft.RecipeEntry.STREAM_CODEC.decode(buffer));
            assertEquals(0, buffer.readableBytes());
        } finally {
            buffer.release();
        }
        assertEquals(0, new StockKeeperOrderDraft.RecipeEntry(ResourceLocation.parse("minecraft:iron_block"), -3).count());
        assertEquals(StockKeeperDraftRules.MAX_COUNT, new StockKeeperOrderDraft.RecipeEntry(
                ResourceLocation.parse("minecraft:iron_block"), StockKeeperDraftRules.MAX_COUNT + 5).count());
    }

    @Test
    void legacyNbtWithoutRecipesTagStillLoads() {
        StockKeeperOrderDraft original = new StockKeeperOrderDraft(OVERWORLD, POS, Optional.of(FREQ),
                entries(12), List.of());
        RegistryOps<Tag> ops = nbtOps();

        Tag encoded = StockKeeperOrderDraft.CODEC.encodeStart(ops, original).getOrThrow();
        assertTrue(encoded instanceof CompoundTag);
        CompoundTag legacy = ((CompoundTag) encoded).copy();
        legacy.remove("recipes");

        StockKeeperOrderDraft decoded = StockKeeperOrderDraft.CODEC.parse(ops, legacy).getOrThrow();
        assertEquals(original, decoded);
        assertTrue(decoded.recipes().isEmpty(), "旧存档没有 recipes 字段时默认空表");
        assertEquals(12, decoded.entries().size());
    }

    @Test
    void recipesOnlyDraftCountsAsNonEmptyAndNormalizationDropsInvalidEntries() {
        StockKeeperOrderDraft recipesOnly = new StockKeeperOrderDraft(OVERWORLD, POS, Optional.of(FREQ), List.of(),
                List.of(new StockKeeperOrderDraft.RecipeEntry(ResourceLocation.parse("minecraft:iron_block"), 4)));
        assertTrue(recipesOnly.hasEntries(), "只有配方条目也是非空草稿");
        assertFalse(StockKeeperOrderDraft.EMPTY.hasEntries());

        List<BigItemStack> many = new ArrayList<>();
        for (int i = 0; i < 300; i++) {
            many.add(new BigItemStack(new ItemStack(Items.IRON_INGOT), i + 1));
        }
        StockKeeperOrderDraft kept = new StockKeeperOrderDraft(OVERWORLD, POS, Optional.of(FREQ), many, List.of());
        assertEquals(300, kept.entries().size(), "257+ 条蓝图原料必须完整保留，零截断");
        assertEquals(1, kept.entries().getFirst().count);
        assertEquals(300, kept.entries().getLast().count);
        assertFalse(StockKeeperDraftRules.wasTruncated(many.size(), 0), "300 条不应触发截断提示");

        List<BigItemStack> oversized = new ArrayList<>();
        for (int i = 0; i < StockKeeperDraftRules.MAX_ENTRIES + 1; i++) {
            oversized.add(new BigItemStack(new ItemStack(Items.IRON_INGOT), 1));
        }
        StockKeeperOrderDraft capped =
                new StockKeeperOrderDraft(OVERWORLD, POS, Optional.of(FREQ), oversized, List.of());
        assertEquals(StockKeeperDraftRules.MAX_ENTRIES, capped.entries().size(), "超过 4096 条的畸形输入才夹取");
        assertTrue(StockKeeperDraftRules.wasTruncated(oversized.size(), 0), "超限时必须提示玩家而非静默截断");
    }

    private static StockKeeperOrderDraft sampleDraft(int entryCount) {
        List<StockKeeperOrderDraft.RecipeEntry> recipes = List.of(
                new StockKeeperOrderDraft.RecipeEntry(ResourceLocation.parse("minecraft:iron_block"), 18),
                new StockKeeperOrderDraft.RecipeEntry(ResourceLocation.parse("minecraft:iron_ingot"), 7));
        return new StockKeeperOrderDraft(OVERWORLD, POS, Optional.of(FREQ), entries(entryCount), recipes);
    }

    private static List<BigItemStack> entries(int count) {
        List<BigItemStack> entries = new ArrayList<>(count);
        for (int i = 1; i <= count; i++) {
            entries.add(new BigItemStack(new ItemStack(Items.IRON_INGOT), i));
        }
        return entries;
    }

    private static RegistryOps<Tag> nbtOps() {
        return RegistryOps.create(NbtOps.INSTANCE, RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY));
    }

    private static RegistryAccess syncedRegistryAccess() {
        RegistryAccess base = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        return new RegistryAccess() {
            @Override
            @SuppressWarnings("unchecked")
            public <E> Optional<Registry<E>> registry(ResourceKey<? extends Registry<? extends E>> registryKey) {
                return base.registry(registryKey).map(registry -> (Registry<E>) syncedRegistry(registry));
            }

            @Override
            public Stream<RegistryAccess.RegistryEntry<?>> registries() {
                return base.registries().map(StockKeeperOrderDraftCodecTest::syncedEntry);
            }
        };
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static RegistryAccess.RegistryEntry<?> syncedEntry(RegistryAccess.RegistryEntry<?> entry) {
        return new RegistryAccess.RegistryEntry(entry.key(), syncedRegistry(entry.value()));
    }

    @SuppressWarnings("unchecked")
    private static <T> Registry<T> syncedRegistry(Registry<T> delegate) {
        return (Registry<T>) Proxy.newProxyInstance(
                Registry.class.getClassLoader(),
                new Class<?>[] {Registry.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("doesSync") && method.getParameterCount() == 0) {
                        return Boolean.TRUE;
                    }
                    try {
                        return method.invoke(delegate, args);
                    } catch (InvocationTargetException e) {
                        throw e.getCause();
                    }
                });
    }
}
