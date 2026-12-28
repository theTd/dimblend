package dimblend.blocks.power.solar;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.energy.IEnergyStorage;

/**
 * 光伏发电板对外暴露的储能门面（挂在 {@code Capabilities.EnergyStorage.BLOCK}，
 * 只在 {@code Direction.DOWN} 面非 null）：不可充、可抽，抽取/查询都作用于整片联排的共享池。
 *
 * <p>能量按块存（每块 0..100 FE），所以拆掉某一块只会损失它自己那点储能，不存在控制器切换
 * 丢/复制 FE 的问题：门面只是把同一连通域内各块的存量按时序汇总与扣减。</p>
 */
public final class SolarPanelEnergyStorage implements IEnergyStorage {
    private final SolarPanelBlockEntity panel;

    SolarPanelEnergyStorage(SolarPanelBlockEntity panel) {
        this.panel = panel;
    }

    @Override
    public int receiveEnergy(int maxReceive, boolean simulate) {
        return 0;
    }

    @Override
    public int extractEnergy(int maxExtract, boolean simulate) {
        if (maxExtract <= 0 || panel.isRemoved()) {
            return 0;
        }
        Level level = panel.getLevel();
        if (!(level instanceof ServerLevel serverLevel)) {
            // 客户端/无服务端上下文：不产生权威扣减，模拟请求只按本块快照回答。
            return simulate ? Math.min(panel.getEnergyStored(), maxExtract) : 0;
        }
        return panel.extractFromGroupCapability(serverLevel, maxExtract, simulate);
    }

    @Override
    public int getEnergyStored() {
        if (panel.isRemoved()) {
            return 0;
        }
        Level level = panel.getLevel();
        if (level instanceof ServerLevel serverLevel) {
            return panel.getGroupStored(serverLevel);
        }
        return panel.getDisplayGroupStored();
    }

    @Override
    public int getMaxEnergyStored() {
        if (panel.isRemoved()) {
            return 0;
        }
        Level level = panel.getLevel();
        if (level instanceof ServerLevel serverLevel) {
            return panel.getGroupMaxStored(serverLevel);
        }
        return panel.getDisplayGroupMax();
    }

    @Override
    public boolean canExtract() {
        return true;
    }

    @Override
    public boolean canReceive() {
        return false;
    }
}