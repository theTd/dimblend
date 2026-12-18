package dimblend.experience.compat.tacz.killfeed;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.netty.buffer.Unpooled;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.connection.ConnectionType;
import org.junit.jupiter.api.Test;

/**
 * Round-trips {@link KillFeedBroadcastPayload} through its hand-written {@code StreamCodec.of}
 * (the buffered type is {@link RegistryFriendlyByteBuf} because {@code ComponentSerialization}
 * needs registry access) and checks every field survives both directions verbatim.
 */
class KillFeedBroadcastPayloadTest {

    @Test
    void streamCodecRoundTripsEveryField() {
        KillFeedBroadcastPayload original = new KillFeedBroadcastPayload(
                UUID.fromString("0b7f4a9c-2d7e-4c1a-9f53-3f7c2f1b8a10"),
                Component.literal("Alice"),
                Component.translatable("entity.minecraft.creeper"),
                true,
                ResourceLocation.fromNamespaceAndPath("tacz", "ak47"),
                37,
                false);

        RegistryFriendlyByteBuf buf = newBuf();
        try {
            KillFeedBroadcastPayload.STREAM_CODEC.encode(buf, original);
            assertTrue(buf.readableBytes() > 0);
            KillFeedBroadcastPayload decoded = KillFeedBroadcastPayload.STREAM_CODEC.decode(buf);
            assertEquals(0, buf.readableBytes(), "codec must consume exactly what encode wrote");

            assertEquals(original.attackerUuid(), decoded.attackerUuid());
            assertEquals(original.attackerName(), decoded.attackerName());
            assertEquals(original.victimName(), decoded.victimName());
            assertEquals(original.headshot(), decoded.headshot());
            assertEquals(original.gunId(), decoded.gunId());
            assertEquals(original.distance(), decoded.distance());
            assertEquals(original.victimIsPlayer(), decoded.victimIsPlayer());
        } finally {
            buf.release();
        }
    }

    @Test
    void streamCodecPreservesStylingAndPlayerVictimFlag() {
        KillFeedBroadcastPayload original = new KillFeedBroadcastPayload(
                new UUID(0L, 7L),
                Component.literal("Bob").withStyle(style -> style.withBold(true)),
                Component.literal("Carol"),
                false,
                ResourceLocation.parse("tacz:deagle"),
                0,
                true);

        RegistryFriendlyByteBuf buf = newBuf();
        try {
            KillFeedBroadcastPayload.STREAM_CODEC.encode(buf, original);
            KillFeedBroadcastPayload decoded = KillFeedBroadcastPayload.STREAM_CODEC.decode(buf);

            assertEquals(original, decoded);
            assertTrue(decoded.attackerName().getStyle().isBold());
            assertFalse(decoded.headshot());
            assertEquals(0, decoded.distance());
            assertTrue(decoded.victimIsPlayer());
        } finally {
            buf.release();
        }
    }

    private static RegistryFriendlyByteBuf newBuf() {
        return new RegistryFriendlyByteBuf(Unpooled.buffer(), syncedRegistryAccess(), ConnectionType.NEOFORGE);
    }

    /** Same proxy pattern as StockKeeperOrderDraftCodecTest: registries report {@code doesSync() == true}. */
    private static RegistryAccess syncedRegistryAccess() {
        RegistryAccess base = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        return new RegistryAccess() {
            @Override
            @SuppressWarnings("unchecked")
            public <E> Optional<Registry<E>> registry(
                    net.minecraft.resources.ResourceKey<? extends Registry<? extends E>> registryKey) {
                return base.registry(registryKey).map(registry -> (Registry<E>) syncedRegistry(registry));
            }

            @Override
            public Stream<RegistryAccess.RegistryEntry<?>> registries() {
                return base.registries().map(KillFeedBroadcastPayloadTest::syncedEntry);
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