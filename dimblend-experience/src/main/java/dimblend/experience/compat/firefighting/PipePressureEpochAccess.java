package dimblend.experience.compat.firefighting;

/**
 * {@code FluidTransportBehaviour} 借 mixin 暴露的压力纪元：每次 {@code wipePressure()} 递增。
 * 虚空抽水机按纪元判断自己当初加进去的压力是否已被 Create 清掉，避免误减别的新压力源。
 */
public interface PipePressureEpochAccess {

    long dimblend$pressureEpoch();
}
