package dimblend.experience.compat.bowls;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo;

public final class MovingBowlData {
    private static final String KEY = "dimblend_experience_ceramic_bowl";

    private MovingBowlData() {}

    public static boolean isCeramic(StructureBlockInfo info) {
        return info != null && info.nbt() != null && info.nbt().getBoolean(KEY);
    }

    public static StructureBlockInfo withBowl(StructureBlockInfo info, boolean ceramic) {
        if (ceramic == isCeramic(info)) {
            return info;
        }
        CompoundTag tag = info.nbt() == null ? new CompoundTag() : info.nbt().copy();
        if (ceramic) {
            tag.putBoolean(KEY, true);
        } else {
            tag.remove(KEY);
        }
        return new StructureBlockInfo(info.pos(), info.state(), tag.isEmpty() ? null : tag);
    }
}
