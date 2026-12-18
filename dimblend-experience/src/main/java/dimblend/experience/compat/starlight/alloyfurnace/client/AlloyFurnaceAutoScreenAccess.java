package dimblend.experience.compat.starlight.alloyfurnace.client;

import javax.annotation.Nullable;

/**
 * {@code AlloyFurnaceScreenMixin} 暴露给客户端覆盖层（初始化加按钮 / 每帧刷新可见性）的访问口。
 */
public interface AlloyFurnaceAutoScreenAccess {

    @Nullable
    AlloyFurnaceAutoButton dimblend$getAutoButton();

    void dimblend$setAutoButton(@Nullable AlloyFurnaceAutoButton button);
}