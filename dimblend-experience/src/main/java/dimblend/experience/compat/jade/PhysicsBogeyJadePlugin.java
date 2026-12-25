package dimblend.experience.compat.jade;

import com.crystaelix.simurail.content.bogey.PhysicsBogeyBlock;
import snownee.jade.api.IWailaClientRegistration;
import snownee.jade.api.IWailaPlugin;
import snownee.jade.api.WailaPlugin;

/**
 * 物理转向架 Jade 状态行的插件入口。
 *
 * <p>{@code @WailaPlugin("simurail")}：只有 Simurail 在场时 Jade 才加载本类；
 * 注册的是 {@code PhysicsBogeyBlock}（普通与倒置物理转向架共用同一个方块类，倒置只是方块状态属性，
 * 所以两类转向架都命中）。</p>
 *
 * <p><b>只注册客户端组件，刻意不注册 {@code IServerDataProvider}</b>：Jade 的服务端数据请求
 * 按玩家与目标的距离截断，Sable 子层级的 plot 坐标必被丢弃；状态改由服务端
 * {@code BogeyJadeStatusSync} 按维度整包下发。</p>
 */
@WailaPlugin("simurail")
public final class PhysicsBogeyJadePlugin implements IWailaPlugin {

    @Override
    public void registerClient(IWailaClientRegistration registration) {
        registration.registerBlockComponent(PhysicsBogeyJadeProvider.INSTANCE, PhysicsBogeyBlock.class);
    }
}