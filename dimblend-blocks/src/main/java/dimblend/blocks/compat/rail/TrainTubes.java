package dimblend.blocks.compat.rail;

import org.jetbrains.annotations.Nullable;

import com.simibubi.create.content.decoration.bracket.BracketBlockItem;
import dimblend.blocks.DimBlendBlocks;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.material.MapColor;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * 列车加压管道（{@code dimblend_blocks:train_pressured_tube}）总注册入口。
 *
 * <p>只在 {@code create && sable} 双在场时由 {@link DimBlendBlocks} 触达（本包内所有类都硬引用
 * Sable / Create 类型）。</p>
 *
 * <p>流体接口只在「朝高压水泵的那一面」暴露：普通机械泵看到的永远是 closed end，
 * 于是 Create 的 {@code FluidNetwork} 不会把它当管道、也不会喷粒子。</p>
 */
public final class TrainTubes {

    /** 唯一允许灌入/泵出的泵：消防模组的高压水泵。 */
    public static final ResourceLocation HIGH_PRESSURE_PUMP =
            ResourceLocation.fromNamespaceAndPath("createfirefightingadd", "high_pressure_pump");

    /** Cold Sweat 烟囱与本模组铜机壳烟囱（可接入加压管道排放热气/冷气）。 */
    public static final ResourceLocation COLD_SWEAT_SMOKESTACK =
            ResourceLocation.fromNamespaceAndPath("cold_sweat", "smokestack");
    public static final ResourceLocation COPPER_ENCASED_SMOKESTACK =
            ResourceLocation.fromNamespaceAndPath(DimBlendBlocks.MODID, "copper_encased_smokestack");

    /** 创造模式玩家是否同样受「仅能放置于 Sable 上」限制（与末影物流箱同口径）。 */
    public static final boolean STRICT_SABLE_IN_CREATIVE = true;

    private static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, DimBlendBlocks.MODID);

    public static final DeferredBlock<TrainPressuredTubeBlock> TUBE =
            DimBlendBlocks.BLOCKS.register("train_pressured_tube",
                    () -> new TrainPressuredTubeBlock(tubeProperties()));

    public static final DeferredItem<TrainPressuredTubeItem> TUBE_ITEM =
            DimBlendBlocks.ITEMS.register("train_pressured_tube",
                    () -> new TrainPressuredTubeItem(TUBE.get(), new Item.Properties()));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<TrainPressuredTubeBlockEntity>> TUBE_BE =
            BLOCK_ENTITIES.register("train_pressured_tube",
                    () -> BlockEntityType.Builder.of(TrainPressuredTubeBlockEntity::new, TUBE.get()).build(null));

    private static net.minecraft.world.level.block.state.BlockBehaviour.Properties tubeProperties() {
        return net.minecraft.world.level.block.state.BlockBehaviour.Properties.of()
                .mapColor(MapColor.COLOR_BLACK)
                .sound(SoundType.NETHERITE_BLOCK)
                .strength(2.0f, 6.0f)
                .noOcclusion();
    }

    public static void register(IEventBus modEventBus) {
        BLOCK_ENTITIES.register(modEventBus);
        modEventBus.addListener(TrainTubes::onRegisterCapabilities);
        TrainTubeLinksPayload.register(modEventBus);

        NeoForge.EVENT_BUS.addListener(TrainTubeNetworkManager::onLevelTickPost);
        NeoForge.EVENT_BUS.addListener(TrainTubeNetworkManager::onLevelUnload);
        NeoForge.EVENT_BUS.addListener(TrainTubeNetworkManager::onServerStopping);
        NeoForge.EVENT_BUS.addListener(TrainTubeLinkInteraction::onLevelTickPost);
        NeoForge.EVENT_BUS.addListener(TrainTubeLinkInteraction::onPlayerLoggedOut);
        NeoForge.EVENT_BUS.addListener(TrainTubePlacementGuard::onEntityPlace);
        NeoForge.EVENT_BUS.addListener(TrainTubePlacementGuard::onServerTickPost);
        NeoForge.EVENT_BUS.addListener(TrainTubePlacementGuard::onLevelUnload);
        NeoForge.EVENT_BUS.addListener(TrainTubePlacementGuard::onServerStopping);
        NeoForge.EVENT_BUS.addListener(TrainTubeNetworkManager::onPlayerLoggedIn);
        NeoForge.EVENT_BUS.addListener(TrainTubeNetworkManager::onPlayerRespawn);
        NeoForge.EVENT_BUS.addListener(TrainTubeNetworkManager::onPlayerChangedDimension);
        NeoForge.EVENT_BUS.addListener(TrainTubes::onSneakRightClickBracket);
    }

    /** 潜行右键会跳过 {@code Block#useItemOn} 直达 {@code BracketBlockItem#useOn}，在此补接。 */
    private static void onSneakRightClickBracket(PlayerInteractEvent.RightClickBlock event) {
        if (!event.getEntity().isSecondaryUseActive()) {
            return;
        }
        ItemStack stack = event.getItemStack();
        if (!(stack.getItem() instanceof BracketBlockItem)) {
            return;
        }
        BlockState state = event.getLevel().getBlockState(event.getPos());
        if (!isTube(state)) {
            return;
        }
        Direction face = event.getFace();
        if (face == null) {
            return;
        }
        ItemInteractionResult result = TrainPressuredTubeBlock.tryInstallBracket(
                stack, state, event.getLevel(), event.getPos(), event.getEntity(), face);
        if (result != ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION) {
            event.setCanceled(true);
            event.setCancellationResult(result == ItemInteractionResult.SUCCESS
                    ? InteractionResult.sidedSuccess(event.getLevel().isClientSide)
                    : InteractionResult.FAIL);
        }
    }

    private static void onRegisterCapabilities(RegisterCapabilitiesEvent event) {
        event.registerBlockEntity(Capabilities.FluidHandler.BLOCK, TUBE_BE.get(),
                (be, side) -> be.fluidHandlerFor(side));
    }

    /**
     * 该方块状态是否是我们认的高压水泵，且它的朝向轴与连接方向同轴。
     *
     * <p>按 {@link BlockStateProperties#FACING} 判定（{@code createfirefightingadd} 的
     * {@code HighPressurePumpBlock} 继承 Create 的 {@code PumpBlock}，用的是同一个属性实例）。</p>
     */
    public static boolean isHighPressurePump(BlockState state, Direction.Axis axis) {
        if (state == null || !state.hasProperty(BlockStateProperties.FACING)) {
            return false;
        }
        ResourceLocation id = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        return HIGH_PRESSURE_PUMP.equals(id) && state.getValue(BlockStateProperties.FACING).getAxis() == axis;
    }

    public static boolean isTube(BlockState state) {
        return state != null && state.is(TUBE.get());
    }

    public static boolean isSmokestack(@Nullable BlockState state) {
        if (state == null) {
            return false;
        }
        ResourceLocation id = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        return COLD_SWEAT_SMOKESTACK.equals(id) || COPPER_ENCASED_SMOKESTACK.equals(id);
    }

    public static boolean isSmokestackBend(@Nullable BlockState state) {
        if (!isSmokestack(state)) {
            return false;
        }
        String facing = dimblend.blocks.compat.create.smokestack.CopperEncasedSmokestackBlock
                .readPropertySerializedName(state, "facing");
        return "bend".equals(facing);
    }

    @org.jetbrains.annotations.Nullable
    public static Direction smokestackFacing(@Nullable BlockState state) {
        if (!isSmokestack(state)) {
            return null;
        }
        if (state.hasProperty(BlockStateProperties.FACING)) {
            return state.getValue(BlockStateProperties.FACING);
        }
        String facing = dimblend.blocks.compat.create.smokestack.CopperEncasedSmokestackBlock
                .readPropertySerializedName(state, "facing");
        if (facing == null || "bend".equals(facing)) {
            return null;
        }
        return Direction.byName(facing);
    }

    /** 烟囱在该方向上是否与邻方块（管道或其他烟囱）连通。 */
    public static boolean smokestackConnectsAlong(@Nullable BlockState state, Direction.Axis axis) {
        if (!isSmokestack(state)) {
            return false;
        }
        if (isSmokestackBend(state)) {
            return true;
        }
        Direction facing = smokestackFacing(state);
        return facing != null && facing.getAxis() == axis;
    }

    private TrainTubes() {
    }
}
