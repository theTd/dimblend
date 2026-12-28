package dimblend.blocks.power.isotope;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.energy.IEnergyStorage;

/**
 * 同位素发电机内部储能的统一门面（核心 BE 与 4 个结构端口共用同一个实例）。
 *
 * <p>只出不进：{@code canReceive() == false}、{@code canExtract() == true}；
 * 外部抽取上限为 {@code maxExtract} 与 {@link IsotopeGeneratorRules#MAX_EXTRACT_PER_CALL} 的较小值，
 * 实际可抽量再受当前存量约束。客户端调用（模拟/渲染路径）只按同步下来的 {@code displayEnergy} 回答，
 * 不修改任何权威状态。</p>
 */
public final class IsotopeGeneratorEnergyStorage implements IEnergyStorage {
    private final IsotopeGeneratorBlockEntity generator;

    IsotopeGeneratorEnergyStorage(IsotopeGeneratorBlockEntity generator) {
        this.generator = generator;
    }

    @Override
    public int receiveEnergy(int maxReceive, boolean simulate) {
        return 0;
    }

    @Override
    public int extractEnergy(int maxExtract, boolean simulate) {
        if (maxExtract <= 0 || generator.isRemoved()) {
            return 0;
        }
        Level level = generator.getLevel();
        if (!(level instanceof ServerLevel serverLevel)) {
            return simulate ? IsotopeGeneratorRules.extractable(generator.getDisplayEnergy(), maxExtract) : 0;
        }
        return generator.extractEnergy(serverLevel, maxExtract, simulate);
    }

    @Override
    public int getEnergyStored() {
        if (generator.isRemoved()) {
            return 0;
        }
        Level level = generator.getLevel();
        if (level instanceof ServerLevel serverLevel && !serverLevel.isClientSide) {
            return generator.getEnergyStored();
        }
        return generator.getDisplayEnergy();
    }

    @Override
    public int getMaxEnergyStored() {
        return IsotopeGeneratorRules.CAPACITY;
    }

    @Override
    public boolean canExtract() {
        return true;
    }

    @Override
    public boolean canReceive() {
        return false;
    }

    /** 本门面所属的核心 BE（测试/调试用）。 */
    public IsotopeGeneratorBlockEntity generator() {
        return generator;
    }
}