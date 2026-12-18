package dimblend.blocks.compat.create.redstonelink;

/**
 * Duck interface merged into Create's {@code RedstoneLinkBlockEntity} by
 * {@code RedstoneLinkBlockEntityMiniTorchMixin}. It exposes whether the wireless redstone link carries a
 * miniature redstone torch, which turns a receiver into a NOT gate.
 */
public interface MiniTorchCarrier {

    boolean dimblend$hasMiniTorch();

    void dimblend$setMiniTorch(boolean value);
}
