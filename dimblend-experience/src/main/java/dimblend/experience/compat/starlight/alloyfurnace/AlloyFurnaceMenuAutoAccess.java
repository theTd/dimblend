package dimblend.experience.compat.starlight.alloyfurnace;

import javax.annotation.Nullable;

/**
 * {@code AlloyFurnaceMenu} mixin 暴露给点击拦截 / 容器打开同步的访问口。
 */
public interface AlloyFurnaceMenuAutoAccess {

    /** 服务端菜单返回其所在合金炉方块实体（自动访问口）；客户端兜底菜单或非方块菜单返回 null。 */
    @Nullable
    AlloyFurnaceAutoAccess dimblend$getAutoFurnace();
}