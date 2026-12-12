package dimblend.experience.compat.curios;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;

import io.netty.buffer.Unpooled;
import net.mcreator.hardcorenvg.network.HardcoreNvgModVariables;
import net.mcreator.hardcorenvg.world.inventory.NvgGuiMenu;

/**
 * 创造模式白色夜视仪的「电量钉子」与右键 HUD 设置界面。
 *
 * <p><b>为什么需要钉电量</b>：hardcore_nvg 的 {@code NvgEquippedTickProcedure} 才是唯一写
 * {@code Damage / Fraction / Percent} 的地方（把数值从 {@code ItemStack} 重算：
 * {@code maxDamage - damageValue} / 除以 {@code maxDamage} / 再乘 100，连发三次 sync），
 * 也是唯一 {@code hurtAndBreak(1, …)} 的地方，创造版不跑那段逻辑。
 * 而本仓 {@code NvgBatteryFadeLayer} 会在
 * {@code NightVision == true} 时按 {@code Percent} 叠黑幕，且 {@code percent <= 0} 直接返回
 * {@code 1.0f}（整屏全黑）——{@code Percent} 的附件默认值正是 0。所以创造版必须自己把三个
 * 字段钉满，且只在值不对时同步一次，避免每 tick 发包。</p>
 *
 * <p><b>右键界面</b>：按 {@code NvgRightclickedProcedure} 的字节码复刻——该 procedure 只在
 * 潜行时动作，先把 8 个颜色的 {@code *NvgRightClicked} 按「主手是不是该色」逐个重写
 * （白色命中、其余清掉），再设 {@code DepletedNvgRightClicked}，最后对 {@link ServerPlayer}
 * 以玩家坐标 {@code BlockPos.containing(x, y, z)} 打开 {@link NvgGuiMenu}。
 * 原版 1.1.2 调的是 {@code ServerPlayer#openMenu(MenuProvider, BlockPos)}，
 * 而 NeoForge 21.1.249 的 {@code ServerPlayer} <b>没有</b>这个重载（{@code javap -p} 只有
 * {@code openMenu(MenuProvider)} 与 {@code openMenu(MenuProvider, Consumer<RegistryFriendlyByteBuf>)}），
 * 所以真品这条分支实际会在潜行右键时抛 {@code NoSuchMethodError}。这里改用 1.21.1 的正确写法
 * {@code openMenu(provider, buf -> buf.writeBlockPos(pos))}，落到同一条
 * {@code AdvancedOpenScreenPayload} 通道，客户端 {@code NvgGuiMenu} 照样从缓冲里读回坐标。</p>
 *
 * <p><b>类加载隔离</b>：所有 hardcore_nvg 类型只出现在私有的 {@link NvgState} 里，
 * 本类自身零第三方引用——单测可以直接调 {@link #needsRefresh(double, double, double)}
 * 而不需要 hardcore_nvg 在测试 classpath 上。</p>
 */
public final class CreativeNvgBattery {

    /** 真品满耐久值（{@code WhiteNvgItem} 构造里的 {@code durability(36000)}）。 */
    static final double FULL_DAMAGE = 36000.0;

    /** 满耐久对应的剩余比例。 */
    static final double FULL_FRACTION = 1.0;

    /** 满耐久对应的百分比（{@code NvgBatteryFadeLayer} 只消费这一个）。 */
    static final double FULL_PERCENT = 100.0;

    /**
     * 三个电量字段是否还需要重写：任一不等于满值即需要。
     *
     * <p>浮点直接比相等是刻意的——写入端与判定端用的是同一组常量，
     * 只要没人动过就一定是位相等的。</p>
     */
    public static boolean needsRefresh(double damage, double fraction, double percent) {
        return damage != FULL_DAMAGE || fraction != FULL_FRACTION || percent != FULL_PERCENT;
    }

    /** 把玩家的夜视仪电量钉满（服务端调用；已满时不发包）。 */
    public static void keepFull(Player player) {
        NvgState.keepFull(player);
    }

    /** 以 hardcore_nvg 真品的 HUD 设置界面打开 {@link NvgGuiMenu}（仅服务端生效）。 */
    public static void openHudSettings(Player player) {
        NvgState.openHudSettings(player);
    }

    private CreativeNvgBattery() {
    }

    /**
     * 第三方类型隔离层：hardcore_nvg 缺席时本类不会被初始化，
     * 外层 {@link CreativeNvgBattery} 也就不会因为类加载失败而崩。
     */
    private static final class NvgState {

        private static void keepFull(Player player) {
            HardcoreNvgModVariables.PlayerVariables vars =
                    player.getData(HardcoreNvgModVariables.PLAYER_VARIABLES);
            if (!needsRefresh(vars.Damage, vars.Fraction, vars.Percent)) {
                return;
            }
            vars.Damage = FULL_DAMAGE;
            vars.Fraction = FULL_FRACTION;
            vars.Percent = FULL_PERCENT;
            vars.syncPlayerVariables(player);
        }

        private static void openHudSettings(Player player) {
            if (!(player instanceof ServerPlayer serverPlayer)) {
                return;
            }
            HardcoreNvgModVariables.PlayerVariables vars =
                    player.getData(HardcoreNvgModVariables.PLAYER_VARIABLES);
            boolean changed = false;
            if (!vars.WhiteNvgRightClicked) {
                vars.WhiteNvgRightClicked = true;
                changed = true;
            }
            // 复刻 8 色循环：主手是白色，其余 7 色的「右键过」标记全部清零，
            // 免得上一次右键别的颜色把界面停在那块面板上。
            changed |= vars.BlueNvgRightClicked;
            vars.BlueNvgRightClicked = false;
            changed |= vars.OrangeNvgRightClicked;
            vars.OrangeNvgRightClicked = false;
            changed |= vars.PinkNvgRightClicked;
            vars.PinkNvgRightClicked = false;
            changed |= vars.PurpleNvgRightClicked;
            vars.PurpleNvgRightClicked = false;
            changed |= vars.RedNvgRightClicked;
            vars.RedNvgRightClicked = false;
            changed |= vars.YellowNvgRightClicked;
            vars.YellowNvgRightClicked = false;
            changed |= vars.DepletedNvgRightClicked;
            vars.DepletedNvgRightClicked = false;
            if (changed) {
                vars.syncPlayerVariables(player);
            }
            BlockPos pos = player.blockPosition();
            serverPlayer.openMenu(new NvgMenuProvider(pos), buf -> buf.writeBlockPos(pos));
        }
    }

    /**
     * 与 {@code NvgRightclickedProcedure$1} 逐项对齐的菜单提供者：
     * 标题恒为 {@code "NvgGui"}、不触发客户端容器关闭、{@code createMenu} 里现造一个
     * 只写了 {@link BlockPos} 的 {@link FriendlyByteBuf} 交给 {@link NvgGuiMenu}。
     */
    private record NvgMenuProvider(BlockPos pos) implements MenuProvider {

        @Override
        public Component getDisplayName() {
            return Component.literal("NvgGui");
        }

        @Override
        public boolean shouldTriggerClientSideContainerClosingOnOpen() {
            return false;
        }

        @Override
        public AbstractContainerMenu createMenu(int containerId, Inventory inventory, Player player) {
            FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
            buffer.writeBlockPos(pos);
            return new NvgGuiMenu(containerId, inventory, buffer);
        }
    }
}
