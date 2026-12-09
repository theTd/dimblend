package dimblend.experience.compat.bowls;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

public final class PlacedBowlData extends SavedData {
    private static final Factory<PlacedBowlData> FACTORY =
            new Factory<>(PlacedBowlData::new, PlacedBowlData::load, null);
    private static final ThreadLocal<BreakSnapshot> BREAKING = new ThreadLocal<>();

    private final Map<ChunkPos, Map<BlockPos, ResourceLocation>> chunks = new HashMap<>();

    public static PlacedBowlData get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(FACTORY, "dimblend_placed_bowls");
    }

    public static PlacedBowlData load(CompoundTag tag, HolderLookup.Provider registries) {
        PlacedBowlData data = new PlacedBowlData();
        for (Tag value : tag.getList("bowls", Tag.TAG_COMPOUND)) {
            CompoundTag entry = (CompoundTag) value;
            ResourceLocation id = ResourceLocation.tryParse(entry.getString("block"));
            if (id != null && entry.contains("pos", Tag.TAG_LONG)) {
                BlockPos pos = BlockPos.of(entry.getLong("pos"));
                data.chunks.computeIfAbsent(new ChunkPos(pos), unused -> new HashMap<>()).put(pos, id);
            }
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag entries = new ListTag();
        chunks.values().forEach(bowls -> bowls.forEach((pos, id) -> {
            CompoundTag entry = new CompoundTag();
            entry.putLong("pos", pos.asLong());
            entry.putString("block", id.toString());
            entries.add(entry);
        }));
        tag.put("bowls", entries);
        return tag;
    }

    public boolean contains(BlockPos center, ResourceLocation id) {
        return id.equals(chunks.getOrDefault(new ChunkPos(center), Map.of()).get(center));
    }

    Map<BlockPos, ResourceLocation> chunk(ChunkPos pos) {
        return Map.copyOf(chunks.getOrDefault(pos, Map.of()));
    }

    public boolean set(BlockPos center, ResourceLocation id, boolean ceramic) {
        ChunkPos pos = new ChunkPos(center);
        Map<BlockPos, ResourceLocation> bowls = chunks.get(pos);
        if (bowls == null) {
            if (!ceramic) {
                return false;
            }
            bowls = new HashMap<>();
            chunks.put(pos, bowls);
        }
        ResourceLocation previous = ceramic ? bowls.put(center.immutable(), id) : bowls.remove(center);
        if (bowls.isEmpty()) {
            chunks.remove(pos);
        }
        boolean changed = ceramic ? !id.equals(previous) : previous != null;
        if (changed) {
            setDirty();
        }
        return changed;
    }

    private static final ClassValue<Boolean> DISH_CLASSES = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> blockClass) {
            for (Class<?> type = blockClass; type != null; type = type.getSuperclass()) {
                switch (type.getName()) {
                    case "com.github.ysbbbbbb.kaleidoscopecookery.block.food.FoodBiteBlock",
                            "com.github.ysbbbbbb.kaleidoscopecookery.block.decoration.PlateBlock",
                            "org.kaleidoscope_sculk.block.FoodBiteBlock":
                        return true;
                    default:
                        break;
                }
            }
            return false;
        }
    };

    public static boolean isDish(BlockState state) {
        return DISH_CLASSES.get(state.getBlock().getClass());
    }

    public static BlockPos center(BlockPos pos, BlockState state) {
        if (state.getBlock().getClass().getName().endsWith(".FoodBiteOneByTwoBlock")) {
            int half = (Integer) property(state, "position");
            Direction facing = (Direction) property(state, "facing");
            return doubleCenter(pos, facing, half);
        }
        if (state.getBlock().getClass().getName().endsWith(".FoodBiteThreeByThreeBlock")) {
            return tripleCenter(pos, ((Enum<?>) property(state, "part")).name());
        }
        return pos;
    }

    private static Comparable<?> property(BlockState state, String name) {
        return state.getValue(state.getBlock().getStateDefinition().getProperty(name));
    }

    static BlockPos doubleCenter(BlockPos pos, Direction facing, int half) {
        return half == 0 ? pos.relative(facing.getCounterClockWise()) : pos;
    }

    static BlockPos tripleCenter(BlockPos pos, String part) {
        int x = part.startsWith("LEFT") ? -1 : part.startsWith("RIGHT") ? 1 : 0;
        int z = part.endsWith("UP") ? -1 : part.endsWith("DOWN") ? 1 : 0;
        return pos.offset(-x, 0, -z);
    }

    public static ResourceLocation id(BlockState state) {
        return BuiltInRegistries.BLOCK.getKey(state.getBlock());
    }

    public static void record(Level level, BlockPos pos, BlockState state, boolean ceramic) {
        if (level instanceof ServerLevel server && isDish(state)) {
            BlockPos center = center(pos, state);
            ResourceLocation id = id(state);
            if (get(server).set(center, id, ceramic)) {
                PlacedBowlSync.changed(server, center);
            }
        }
    }

    public static void removed(Level level, BlockPos pos, BlockState oldState) {
        if (level instanceof ServerLevel server && isDish(oldState) && center(pos, oldState).equals(pos)) {
            PlacedBowlData data = get(server);
            ResourceLocation oldId = id(oldState);
            if (data.contains(pos, oldId) && data.set(pos, oldId, false)) {
                PlacedBowlSync.changed(server, pos);
            }
        }
    }

    public static boolean ceramic(LevelReader level, BlockPos pos, BlockState state) {
        if (!isDish(state)) {
            return false;
        }
        BlockPos center = center(pos, state);
        ResourceLocation id = id(state);
        if (level instanceof ServerLevel server) {
            return get(server).contains(center, id);
        }
        return level instanceof Level view && view.isClientSide() && PlacedBowlSync.isCeramic(view, center, id);
    }

    public static boolean ceramicForDrops(ServerLevel level, BlockPos pos, BlockState state) {
        BreakSnapshot broken = BREAKING.get();
        return ceramic(level, pos, state) || (broken != null && broken.level() == level
                && broken.pos().equals(center(pos, state)) && broken.id().equals(id(state)));
    }

    public static boolean breakWithSnapshot(ServerLevel level, BlockPos pos, Supplier<Boolean> action) {
        BlockState state = level.getBlockState(pos);
        if (!ceramic(level, pos, state)) {
            return action.get();
        }
        BreakSnapshot previous = BREAKING.get();
        BREAKING.set(new BreakSnapshot(level, center(pos, state), id(state)));
        try {
            return action.get();
        } finally {
            if (previous == null) {
                BREAKING.remove();
            } else {
                BREAKING.set(previous);
            }
        }
    }

    public static List<ItemStack> drops(BlockState state, List<ItemStack> original, boolean ceramic) {
        // Full plates are otherwise unpacked into servings and an empty bowl.
        if (ceramic && state.getBlock().getStateDefinition().getProperty("servings") instanceof IntegerProperty servings
                && state.getValue(servings).equals(state.getBlock().defaultBlockState().getValue(servings))) {
            return new ArrayList<>(List.of(CeramicBowls.mark(new ItemStack(state.getBlock()))));
        }
        List<ItemStack> drops = new ArrayList<>(original.size());
        boolean restored = false;
        for (ItemStack stack : original) {
            if (stack.is(Items.BOWL)) {
                if (ceramic && !restored) {
                    ItemStack bowl = CeramicBowls.emptyBowl(1);
                    if (!bowl.isEmpty()) {
                        drops.add(bowl);
                    }
                    restored = true;
                }
            } else if (!stack.isEmpty()) {
                drops.add(ceramic && stack.is(state.getBlock().asItem()) ? CeramicBowls.mark(stack) : stack);
            }
        }
        return drops;
    }

    private record BreakSnapshot(ServerLevel level, BlockPos pos, ResourceLocation id) {}
}
