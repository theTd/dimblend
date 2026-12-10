package dimblend.blocks.compat.create.pullswitch;

import java.util.function.Supplier;

import dimblend.blocks.DimBlendBlocks;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.material.MapColor;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class PullRingSwitches {
    public static final String ID = "pull_ring_switch";

    private static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, DimBlendBlocks.MODID);

    public static final DeferredBlock<PullRingSwitchBlock> BLOCK =
            DimBlendBlocks.BLOCKS.register(ID, () -> new PullRingSwitchBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.METAL).strength(1.5F).sound(SoundType.METAL).noOcclusion()));
    public static final DeferredItem<BlockItem> ITEM = DimBlendBlocks.ITEMS.registerSimpleBlockItem(ID, BLOCK);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<PullRingSwitchBlockEntity>> BLOCK_ENTITY =
            BLOCK_ENTITIES.register(ID, blockEntityType());

    private PullRingSwitches() {
    }

    private static Supplier<BlockEntityType<PullRingSwitchBlockEntity>> blockEntityType() {
        return () -> BlockEntityType.Builder.of(
                (pos, state) -> new PullRingSwitchBlockEntity(BLOCK_ENTITY.get(), pos, state), BLOCK.get()).build(null);
    }

    public static void register(IEventBus modEventBus) {
        BLOCK_ENTITIES.register(modEventBus);
        // 松手包：零字节 C2S，只有本模组双端在场时才注册（客户端侧用 NetworkRegistry#hasChannel 先问一次）
        PullRingSwitchReleasePayload.register(modEventBus);
        NeoForge.EVENT_BUS.addListener(PullRingSwitches::beforeChunkUnload);
        // 玩家下线/跨维度/关服时清空活跃拉环索引，避免静态表跨存档或跨维度泄漏（跨维度后原维度的方块实体不再 tick，
        // 不能等它自己 prune，必须在事件里即时摘除）
        NeoForge.EVENT_BUS.addListener(PullRingSwitches::onPlayerLoggedOut);
        NeoForge.EVENT_BUS.addListener(PullRingSwitches::onPlayerChangedDimension);
        NeoForge.EVENT_BUS.addListener(PullRingSwitches::onServerStopping);
    }

    private static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        PullRingSwitchActiveHolds.releaseAll(event.getEntity().getUUID());
    }

    private static void onPlayerChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        PullRingSwitchActiveHolds.releaseAll(event.getEntity().getUUID());
    }

    private static void onServerStopping(ServerStoppingEvent event) {
        PullRingSwitchActiveHolds.clear();
    }

    private static void beforeChunkUnload(ChunkEvent.Unload event) {
        if (!(event.getChunk() instanceof LevelChunk chunk) || chunk.getLevel().isClientSide()) {
            return;
        }
        // NeoForge fires this before serialization, while onChunkUnloaded runs after the save.
        chunk.getBlockEntities().forEach((pos, blockEntity) -> {
            if (blockEntity instanceof PullRingSwitchBlockEntity) {
                var state = chunk.getBlockState(pos);
                if (state.getBlock() instanceof PullRingSwitchBlock && state.getValue(PullRingSwitchBlock.POWERED)) {
                    chunk.setBlockState(pos, state.setValue(PullRingSwitchBlock.POWERED, false), false);
                }
            }
        });
    }
}
