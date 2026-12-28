package dimblend.blocks.power.solar;

import org.jetbrains.annotations.Nullable;

import dimblend.blocks.DimBlendBlocks;
import dimblend.blocks.power.PowerCompat;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * 光伏发电板（{@code dimblend_blocks:solar_panel}）的注册点。
 *
 * <p>方块本体不引用 Create 类型（独立运行不崩）；Create 在场时注册
 * {@link WrenchableSolarPanelBlock} 实现 {@code IWrenchable}，扳手潜行右键直接走
 * {@code onSneakWrenched}；同模块 {@code data/create/tags/block/wrench_pickup.json}
 * （{@code replace:false}，只追加本模块方块）负责把面板挂进 {@code create:wrench_pickup}。
 * BlockEntity 同理：Create 在场时创建带护目镜信息的子类，缺 Create 时回落到普通 BE。</p>
 */
public final class SolarPanels {
    private static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, DimBlendBlocks.MODID);

    public static final DeferredBlock<SolarPanelBlock> SOLAR_PANEL =
            DimBlendBlocks.BLOCKS.register("solar_panel",
                    () -> PowerCompat.createLoaded()
                            ? new dimblend.blocks.compat.create.power.WrenchableSolarPanelBlock(solarPanelProperties())
                            : new SolarPanelBlock(solarPanelProperties()));

    public static final DeferredItem<BlockItem> SOLAR_PANEL_ITEM =
            DimBlendBlocks.ITEMS.register("solar_panel",
                    () -> new SolarPanelItem(SOLAR_PANEL.get(), new Item.Properties()));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<SolarPanelBlockEntity>> SOLAR_PANEL_BE =
            BLOCK_ENTITIES.register("solar_panel",
                    () -> BlockEntityType.Builder.of(SolarPanels::newSolarPanelBlockEntity, SOLAR_PANEL.get()).build(null));

    /** 生产属性；单测可直接复用，避免测试替身与真实注册漂移。 */
    public static BlockBehaviour.Properties solarPanelProperties() {
        return BlockBehaviour.Properties.of()
                .mapColor(MapColor.METAL)
                .strength(3.5F, 3.0F)
                .sound(SoundType.METAL)
                .noOcclusion()
                .requiresCorrectToolForDrops()
                .pushReaction(PushReaction.BLOCK)
                .isViewBlocking((state, getter, pos) -> false);
    }

    /** BE 工厂：Create 在场时用带护目镜信息的子类（仅此方法体在 Create 在场时触达该子类）。 */
    public static SolarPanelBlockEntity newSolarPanelBlockEntity(BlockPos pos, BlockState state) {
        if (PowerCompat.createLoaded()) {
            return new dimblend.blocks.compat.create.power.SolarPanelGoggleBlockEntity(pos, state);
        }
        return new SolarPanelBlockEntity(pos, state);
    }

    public static void register(IEventBus modEventBus) {
        BLOCK_ENTITIES.register(modEventBus);
        modEventBus.addListener(SolarPanels::onRegisterCapabilities);
    }

    private static void onRegisterCapabilities(RegisterCapabilitiesEvent event) {
        // 仅底面（Direction.DOWN）暴露储能；side == null 的内部查询一律不给。
        event.registerBlockEntity(Capabilities.EnergyStorage.BLOCK, SOLAR_PANEL_BE.get(),
                (be, side) -> side == Direction.DOWN ? be.energyStorage() : null);
    }

    /** 触发类加载（BLOCKS/ITEMS 为主类静态字段，注册发生在类初始化时）。 */
    public static void init() {
    }

    private SolarPanels() {
    }
}