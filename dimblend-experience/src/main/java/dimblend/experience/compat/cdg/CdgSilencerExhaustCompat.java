package dimblend.experience.compat.cdg;

import com.jesz.createdieselgenerators.content.diesel_engine.EngineUpgrades;
import com.jesz.createdieselgenerators.content.diesel_engine.IEngine;
import com.jesz.createdieselgenerators.content.diesel_engine.huge.HugeDieselEngineBlockEntity;
import com.jesz.createdieselgenerators.content.diesel_engine.modular.ModularDieselEngineBlockEntity;
import com.jesz.createdieselgenerators.content.diesel_engine.normal.DieselEngineBlockEntity;
import com.simibubi.create.foundation.blockEntity.SmartBlockEntity;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * 消音器「排气受阻」的 CDG 运行时桥接（仅在 {@code createdieselgenerators} 在场时解析）：
 * <ul>
 *   <li>判断小型 / 模块化柴油机是否装有消音器；</li>
 *   <li>读写同步客户端护目镜所需的 {@code DimBlendExhaustBlocked} NBT 字段；</li>
 *   <li>向 {@code KineticWrenchGuard} 判定「非潜行扳手右键是否仅用于卸下引擎升级件（不旋转方块）」，
 *       确保停在 16 RPM 的排气受阻柴油机可直接用扳手手动拆下消音器恢复正常。</li>
 * </ul>
 */
public final class CdgSilencerExhaustCompat {

    public static boolean hasSilencer(IEngine engine) {
        return engine != null && engine.getUpgrade() == EngineUpgrades.SILENCER;
    }

    public static boolean supportsExhaustBlock(Object be) {
        return be instanceof DieselEngineBlockEntity || be instanceof ModularDieselEngineBlockEntity;
    }

    public static void writeNbt(SmartBlockEntity be, CompoundTag tag) {
        if (supportsExhaustBlock(be)) {
            tag.putBoolean(
                    CdgSilencerExhaustRules.EXHAUST_BLOCKED_NBT_KEY,
                    be.getData(CdgAttachments.ENGINE_STATE).exhaustBlocked);
        }
    }

    public static void readNbt(SmartBlockEntity be, CompoundTag tag, boolean clientPacket) {
        if (!supportsExhaustBlock(be)) {
            return;
        }
        if (clientPacket || tag.contains(CdgSilencerExhaustRules.EXHAUST_BLOCKED_NBT_KEY)) {
            be.getData(CdgAttachments.ENGINE_STATE).exhaustBlocked =
                    tag.getBoolean(CdgSilencerExhaustRules.EXHAUST_BLOCKED_NBT_KEY);
        }
    }

    /**
     * 非潜行扳手点击柴油机时，若该次点击只会卸下已安装的引擎升级件（如消音器 / 涡轮增压器）
     * 而不会旋转方块本身，则返回 {@code true} 让 {@code KineticWrenchGuard} 放行。
     *
     * <p>口径核自 CDG 1.3.15 源码：{@code DieselEngineBlock#onWrenched} 任意面均仅卸升级件；
     * {@code ModularDieselEngineBlock#onWrenched} 点击 {@code UP} 面切管段，其它面仅卸 controller 的升级件。</p>
     */
    public static boolean willRemoveEngineUpgrade(BlockEntity be, Direction clickedFace) {
        if (be instanceof DieselEngineBlockEntity normal) {
            return normal.getUpgrade() != EngineUpgrades.EMPTY;
        }
        if (be instanceof ModularDieselEngineBlockEntity modular) {
            if (clickedFace == Direction.UP) {
                return false;
            }
            ModularDieselEngineBlockEntity controller = modular.getControllerBE();
            return controller != null && controller.getUpgrade() != EngineUpgrades.EMPTY;
        }
        if (be instanceof HugeDieselEngineBlockEntity huge) {
            return huge.getUpgrade() != EngineUpgrades.EMPTY;
        }
        return false;
    }

    private CdgSilencerExhaustCompat() {
    }
}
