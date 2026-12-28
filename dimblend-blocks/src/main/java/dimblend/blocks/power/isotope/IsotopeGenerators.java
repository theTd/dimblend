package dimblend.blocks.power.isotope;

import org.jetbrains.annotations.Nullable;

import dimblend.blocks.DimBlendBlocks;
import dimblend.blocks.power.PowerCompat;
import dimblend.blocks.power.PowerLevelAccess;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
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
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * 同位素发电机家族注册点：
 * <ul>
 *   <li>核心 {@code isotope_generator}（有 BE、有物品、巨型 3×3×3 模型由核心 BE 渲染）；</li>
 *   <li>结构块 {@code isotope_generator_structural}（26 格占位、无 BE、不注册物品）；</li>
 *   <li>物品 {@code isotope_generator}（自定义 {@link IsotopeGeneratorBlockItem} 负责整机 3×3×3 放置）；</li>
 *   <li>能量能力：核心底面不允许抽取（只有 4 个结构块端口对外暴露）；结构端口只在
 *       「上下文方向 == 该 part 的外法向」时转发到核心的 {@link IsotopeGeneratorBlockEntity#energyStorage()}。</li>
 * </ul>
 */
public final class IsotopeGenerators {
    private static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, DimBlendBlocks.MODID);

    public static final DeferredBlock<IsotopeGeneratorBlock> ISOTOPE_GENERATOR =
            DimBlendBlocks.BLOCKS.register("isotope_generator",
                    () -> PowerCompat.createLoaded()
                            ? new dimblend.blocks.compat.create.power.WrenchableIsotopeGeneratorBlock(generatorProperties())
                            : new IsotopeGeneratorBlock(generatorProperties()));

    public static final DeferredBlock<IsotopeGeneratorStructuralBlock> ISOTOPE_GENERATOR_STRUCTURAL =
            DimBlendBlocks.BLOCKS.register("isotope_generator_structural",
                    () -> PowerCompat.createLoaded()
                            ? new dimblend.blocks.compat.create.power.WrenchableIsotopeGeneratorStructuralBlock(
                                    structuralProperties())
                            : new IsotopeGeneratorStructuralBlock(structuralProperties()));

    public static final DeferredItem<IsotopeGeneratorBlockItem> ISOTOPE_GENERATOR_ITEM =
            DimBlendBlocks.ITEMS.register("isotope_generator",
                    () -> new IsotopeGeneratorBlockItem(ISOTOPE_GENERATOR.get(), new Item.Properties()));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<IsotopeGeneratorBlockEntity>> BLOCK_ENTITY =
            BLOCK_ENTITIES.register("isotope_generator",
                    () -> BlockEntityType.Builder.of(IsotopeGenerators::newIsotopeBlockEntity, ISOTOPE_GENERATOR.get())
                            .build(null));

    /** 核心方块属性：金属、5.0/6.0 硬度、需要铁镐及以上、活塞不可推（多方块成员）。 */
    public static BlockBehaviour.Properties generatorProperties() {
        return BlockBehaviour.Properties.of()
                .mapColor(MapColor.METAL)
                .strength(5.0F, 6.0F)
                .sound(SoundType.METAL)
                .requiresCorrectToolForDrops()
                .pushReaction(PushReaction.BLOCK)
                .noOcclusion();
    }

    /** 结构块属性：与核心同硬度/音效/工具等级，活塞不可推、无遮挡。 */
    public static BlockBehaviour.Properties structuralProperties() {
        return BlockBehaviour.Properties.of()
                .mapColor(MapColor.METAL)
                .strength(5.0F, 6.0F)
                .sound(SoundType.METAL)
                .requiresCorrectToolForDrops()
                .pushReaction(PushReaction.BLOCK)
                .noOcclusion()
                .isViewBlocking((state, getter, pos) -> false)
                .isSuffocating((state, getter, pos) -> false);
    }

    /** BE 工厂：Create 在场时创建带护目镜信息的子类。 */
    public static IsotopeGeneratorBlockEntity newIsotopeBlockEntity(BlockPos pos, BlockState state) {
        if (PowerCompat.createLoaded()) {
            return new dimblend.blocks.compat.create.power.IsotopeGeneratorGoggleBlockEntity(pos, state);
        }
        return new IsotopeGeneratorBlockEntity(pos, state);
    }

    public static void register(IEventBus modEventBus) {
        BLOCK_ENTITIES.register(modEventBus);
        modEventBus.addListener(IsotopeGenerators::onRegisterCapabilities);
        NeoForge.EVENT_BUS.addListener(IsotopeGeneratorStructure::onChunkLoad);
    }

    private static void onRegisterCapabilities(RegisterCapabilitiesEvent event) {
        // 4 个结构端口：仅当上下文方向 == 该 part 的外法向时，转发到核心的储能门面。
        event.registerBlock(Capabilities.EnergyStorage.BLOCK, (level, pos, state, blockEntity, side) -> {
            if (side == null || !(state.getBlock() instanceof IsotopeGeneratorStructuralBlock)) {
                return null;
            }
            int part = state.getValue(IsotopeGeneratorStructuralBlock.PART);
            Direction outward = IsotopeGeneratorLayout.portOutward(part);
            if (outward == null || outward != side) {
                return null;
            }
            BlockPos corePos = IsotopeGeneratorLayout.corePosOf(pos, part);
            BlockState coreState = PowerLevelAccess.stateNow(level, corePos);
            if (coreState == null || !(coreState.getBlock() instanceof IsotopeGeneratorBlock)) {
                return null;
            }
            if (PowerLevelAccess.blockEntityNow(level, corePos) instanceof IsotopeGeneratorBlockEntity generator) {
                return generator.energyStorage();
            }
            return null;
        }, ISOTOPE_GENERATOR_STRUCTURAL.get());
    }

    /** 触发类加载。 */
    public static void init() {
    }

    /** 结构块当前 part 对应的端口定义；非端口返回 {@code null}。 */
    @Nullable
    public static IsotopeGeneratorLayout.Port portOf(BlockState structuralState) {
        if (!(structuralState.getBlock() instanceof IsotopeGeneratorStructuralBlock)) {
            return null;
        }
        return IsotopeGeneratorLayout.portForPart(structuralState.getValue(IsotopeGeneratorStructuralBlock.PART));
    }

    private IsotopeGenerators() {
    }
}