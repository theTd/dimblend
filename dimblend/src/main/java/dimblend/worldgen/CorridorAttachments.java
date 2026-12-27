package dimblend.worldgen;

import static dimblend.worldgen.OakTrackCorridor.CORRIDOR_Z;
import static dimblend.worldgen.OakTrackCorridor.TRACK_Y;
import static dimblend.worldgen.OakTrackCorridor.VAULT_APEX_DY;
import static dimblend.worldgen.OakTrackCorridor.VAULT_RADIUS;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.ChunkAccess;

/** Only inspect Y/Z faces cut by clearVaultColumn. Both current slices contain the entire vault. */
final class CorridorAttachments {
    private static final boolean VINES = true;
    private static final boolean SIMPLE_ATTACHMENTS = true;
    static final int MAX_CHAIN = 32;
    static final int MAX_PROBES = 512;
    static final int MAX_EDITS = 128;

    record Cell(int y, int z, int faces) {
        boolean touches(Direction direction) {
            return (faces & (1 << direction.ordinal())) != 0;
        }
    }

    private static final List<Cell> NORTH = buildShell(-1);
    private static final List<Cell> SOUTH = buildShell(0);

    static List<Cell> shell(int chunkZ) {
        return switch (chunkZ) {
            case -1 -> NORTH;
            case 0 -> SOUTH;
            default -> List.of();
        };
    }

    private static List<Cell> buildShell(int chunkZ) {
        List<Cell> cells = new ArrayList<>();
        for (int dz = -VAULT_RADIUS - 1; dz <= VAULT_RADIUS + 1; dz++) {
            if (((CORRIDOR_Z + dz) >> 4) != chunkZ) {
                continue;
            }
            for (int dy = -1; dy <= VAULT_APEX_DY + 1; dy++) {
                // inVault includes the widest possible roadbed at dy=-1. It is never carved.
                if (OakTrackCorridor.inVault(dz, dy)) {
                    continue;
                }
                int faces = 0;
                for (Direction face : Direction.values()) {
                    int adjacentY = dy + face.getStepY();
                    if (face.getStepX() == 0 && adjacentY >= 0
                            && OakTrackCorridor.inVault(dz + face.getStepZ(), adjacentY)) {
                        faces |= 1 << face.ordinal();
                    }
                }
                if (faces != 0) {
                    cells.add(new Cell(TRACK_Y + dy, CORRIDOR_Z + dz, faces));
                }
            }
        }
        return List.copyOf(cells);
    }

    static int protectedColumns(RotatingChunkGenerator rotating, ChunkPos pos) {
        int minX = pos.getMinBlockX();
        int mask = !BandSeam.isFramelessSeam() && RegionBoundaryWall.ownsBoundaryColumn(rotating, minX) ? 1 : 0;
        if (rotating.hasStarterDepot() && minX == StarterDepot.WALL_X) {
            mask |= 1;
        }
        int size = rotating.bandSize();
        BandLayout layout = rotating.layout();
        for (int boundary : StationDepotGeometry.boundariesTouchingChunkX(size, minX, pos.getMaxBlockX())) {
            if (StationDepotGeometry.buildsDepot(boundary, size, r -> BandLayout.laneName(layout.delegate(r)))) {
                int first = Math.max(minX, StationDepotGeometry.writeMinBlockX(boundary));
                int last = Math.min(pos.getMaxBlockX(), StationDepotGeometry.writeMaxBlockX(boundary));
                for (int x = first; x <= last; x++) {
                    mask |= 1 << (x - minX);
                }
            }
        }
        return mask;
    }

    private final ChunkAccess chunk;
    private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
    private final BlockPos.MutableBlockPos neighbor = new BlockPos.MutableBlockPos();
    private int probes;
    private int edits;

    private CorridorAttachments(ChunkAccess chunk) {
        this.chunk = chunk;
    }

    static void clean(ChunkAccess chunk, int protectedColumns) {
        List<Cell> cells = shell(chunk.getPos().z);
        if (cells.isEmpty() || protectedColumns == 0xffff || !(VINES || SIMPLE_ATTACHMENTS)) {
            return;
        }
        CorridorAttachments pass = new CorridorAttachments(chunk);
        for (int dx = 0; dx < 16; dx++) {
            if ((protectedColumns & (1 << dx)) != 0) {
                continue;
            }
            int x = chunk.getPos().getMinBlockX() + dx;
            for (Cell cell : cells) {
                if (pass.edits >= MAX_EDITS) {
                    return;
                }
                pass.pos.set(x, cell.y, cell.z);
                pass.inspect(cell);
            }
        }
    }

    private void inspect(Cell cell) {
        BlockState state = chunk.getBlockState(pos);
        if (state.isAir()) {
            return;
        }
        Vine vine = VINES ? Vine.of(state.getBlock()) : null;
        if (vine != null) {
            if (cut(cell, vine.support)) {
                clearChain(vine);
            }
            return;
        }
        if (!SIMPLE_ATTACHMENTS) {
            return;
        }
        BlockState result;
        if (DecorationCleanup.multiface(state)) {
            result = DecorationCleanup.prune(chunk, pos, neighbor, state, cell.faces);
        } else {
            Direction support = support(state);
            if (support == null || !cut(cell, support) || !DecorationCleanup.dry(state)) {
                return;
            }
            result = Blocks.AIR.defaultBlockState();
        }
        if (result != state) {
            chunk.setBlockState(pos, result, false);
            edits++;
        }
    }

    private boolean cut(Cell cell, Direction support) {
        return cell.touches(support) && chunk.getBlockState(neighbor.setWithOffset(pos, support)).isAir();
    }

    private static Direction support(BlockState state) {
        if (state.is(Blocks.HANGING_ROOTS) || state.is(Blocks.SPORE_BLOSSOM)) {
            return Direction.UP;
        }
        if (state.is(Blocks.MOSS_CARPET) || state.is(Blocks.SNOW)) {
            return Direction.DOWN;
        }
        if (state.is(Blocks.LANTERN) || state.is(Blocks.SOUL_LANTERN)) {
            return state.getValue(BlockStateProperties.HANGING) ? Direction.UP : Direction.DOWN;
        }
        return null;
    }

    private enum Vine {
        CAVE(Blocks.CAVE_VINES, Blocks.CAVE_VINES_PLANT, Direction.UP),
        WEEPING(Blocks.WEEPING_VINES, Blocks.WEEPING_VINES_PLANT, Direction.UP),
        TWISTING(Blocks.TWISTING_VINES, Blocks.TWISTING_VINES_PLANT, Direction.DOWN);

        final Block head;
        final Block body;
        final Direction support;

        Vine(Block head, Block body, Direction support) {
            this.head = head;
            this.body = body;
            this.support = support;
        }

        private static final Vine[] FAMILIES = values();

        static Vine of(Block block) {
            for (Vine vine : FAMILIES) {
                if (block == vine.head || block == vine.body) {
                    return vine;
                }
            }
            return null;
        }
    }

    // Preflight the complete run. A cap must never turn one suspended chain into another.
    private void clearChain(Vine vine) {
        Direction growth = vine.support.getOpposite();
        neighbor.set(pos);
        int length = 0;
        while (!chunk.isOutsideBuildHeight(neighbor)) {
            if (probes == MAX_PROBES) {
                return;
            }
            probes++;
            BlockState next = chunk.getBlockState(neighbor);
            if (Vine.of(next.getBlock()) != vine) {
                break;
            }
            if (!DecorationCleanup.dry(next) || ++length > MAX_CHAIN || edits + length > MAX_EDITS) {
                return;
            }
            neighbor.move(growth);
        }
        for (int i = 0; i < length; i++) {
            chunk.setBlockState(pos, Blocks.AIR.defaultBlockState(), false);
            pos.move(growth);
        }
        edits += length;
    }
}
