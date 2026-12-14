package dimblend.experience.compat.create.stockkeeperrequest;

/**
 * 由 {@code StockKeeperRequestScreenDraftAndAddressMixin} 实现、由
 * {@code StockKeeperRequestScreenOrderMixin} 在每次 {@code revalidateOrders()} 结束后回调，
 * 用于在系统做库存夹取或宽松组件回写后同步更新草稿基线，避免把系统行为误判成玩家手改而撤掉「已加载缓存」。
 */
public interface StockKeeperRevalidateAware {

    /** 系统执行 {@code revalidateOrders()} 前回调：先识别这一 tick 内玩家是否已手动改动订单。 */
    void dimblend$beforeOrdersRevalidated();

    /** 系统执行 {@code revalidateOrders()} 后回调：仅在玩家未改动时同步刷新系统夹取/组件回写基线。 */
    void dimblend$onOrdersRevalidated();
}
