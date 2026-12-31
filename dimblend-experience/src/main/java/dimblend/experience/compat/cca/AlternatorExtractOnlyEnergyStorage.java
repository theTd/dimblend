package dimblend.experience.compat.cca;

import java.util.Objects;
import net.neoforged.neoforge.energy.IEnergyStorage;

/**
 * 交流发电机对外暴露的严格只读/只输出 {@link IEnergyStorage} 包装：
 * <ul>
 *   <li>{@link #canReceive()} 恒返回 {@code false}，{@link #receiveEnergy(int, boolean)} 恒返回 {@code 0}；</li>
 *   <li>不继承 {@code EnergyStorage} 或 CCA {@code InternalEnergyStorage}，杜绝任何外部模组通过强转绕过
 *       {@code receiveEnergy} 调用 {@code internalProduceEnergy} / {@code setEnergy} 注入电力；</li>
 *   <li>所有能量提取与存量查询原样委托给内部储电对象，确保交流发电机只能通过转速自行产生并存储电力。</li>
 * </ul>
 */
public final class AlternatorExtractOnlyEnergyStorage implements IEnergyStorage {

    private final IEnergyStorage delegate;

    public AlternatorExtractOnlyEnergyStorage(IEnergyStorage delegate) {
        this.delegate = Objects.requireNonNull(delegate, "delegate");
    }

    @Override
    public int receiveEnergy(int toReceive, boolean simulate) {
        return 0;
    }

    @Override
    public int extractEnergy(int toExtract, boolean simulate) {
        return delegate.extractEnergy(toExtract, simulate);
    }

    @Override
    public int getEnergyStored() {
        return delegate.getEnergyStored();
    }

    @Override
    public int getMaxEnergyStored() {
        return delegate.getMaxEnergyStored();
    }

    @Override
    public boolean canExtract() {
        return delegate.canExtract();
    }

    @Override
    public boolean canReceive() {
        return false;
    }
}
