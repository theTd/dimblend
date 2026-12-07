package dimblend.experience.mixin.compat.cdg;

import com.jesz.createdieselgenerators.content.diesel_engine.huge.HugeDieselEngineBlock;
import com.jesz.createdieselgenerators.content.diesel_engine.huge.PoweredEngineShaftBlockEntity;

import java.util.ArrayList;
import java.util.List;

import net.createmod.catnip.data.Couple;
import net.createmod.catnip.data.Pair;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import dimblend.experience.compat.cdg.HugeEngineShaftOwnership;

/**
 * 巨型柴油机「同一格曲轴最多 1 台出力」的曲轴侧硬不变量（2026-12-07 需求）。
 *
 * <p><b>上游病灶</b>（CDG 1.21.1-1.3.15 反编译核实）：{@code PoweredEngineShaftBlockEntity}
 * 对 {@code engines} 里每一台机取转速最大值，{@code calculateAddedStressCapacity()} 把各机容量
 * <b>求和</b>（应力凭空翻倍），每台机在各自 {@code tick} 里扣油、渲染端每台都画连杆。
 * 同格曲轴叠 2–4 台 = 超线性产能 + 重复油耗。</p>
 *
 * <p><b>本 mixin 做四件事，全部围绕「登记表恒 ≤ 1 条」</b>：
 * <ol>
 * <li>{@code update(...)} 入口：登记表里有有效 owner 时只认它；顺手把陈旧/多余条目裁掉，
 * 而不是静默拒绝——旧存档 2–4 台共轴的脏数据在第一次 update/tick 就归一。</li>
 * <li>{@code read(...)} 尾部：读档与客户端同步时把登记表截到第一条，消除「首 tick 之前
 * 容量按 2–4 台求和」的窗口。CDG 的 {@code write} 无条件把 {@code Engines} 写进
 * save 与 clientPacket 两种 tag（{@code write} 内没有 clientPacket 分支），
 * 所以客户端进服/区块重载拿到的就是裁剪后的表。</li>
 * <li>{@code tick()} 尾部：服务端清理陈旧条目（机器拆掉、扳手转走、跨区块定位不到），
 * 空表时把残留转速/方向归零——否则 owner 拆掉后曲轴会按旧 GeneratedSpeed 一直自转。</li>
 * <li>容量：登记表恒 ≤ 1 条后 {@code calculateAddedStressCapacity} 的求和只剩一项，
 * 天然封顶 1 台，因此不再额外拦 {@code calculateAddedStressCapacity}（少一个注入点）。</li>
 * </ol></p>
 *
 * <p><b>为什么引擎侧还要再拦一次</b>：{@code HugeDieselEngineBlockEntity#tick} 拿到 shaft 后
 * 直接调 {@code shaft.update(...)}，引擎侧 {@code getShaft()} 返回 null 是「不接线」的第一道闸；
 * 本类是不信任调用方的第二道闸，同时兜住旧存档与第三方 {@code setBlock} 绕过 {@code getShaft()} 的情况。</p>
 *
 * <p><b>客户端</b>：{@code update()} 入口只做只读判定与拒绝，不改列表、不改转速；
 * 客户端的登记表与 GeneratedSpeed 一律以服务端同步为准，避免区块到达顺序不同把本地转速清零。
 * 客户端侧的多余条目由下一次 {@code read(clientPacket=true)} 覆盖。</p>
 *
 * <p>三个 {@code @Shadow} 都是目标类<b>自声明</b>字段（{@code float speed} /
 * {@code int movementDirection} 在 {@code PoweredEngineShaftBlockEntity} 里，与
 * {@code KineticBlockEntity.speed} 是两个不同的字段，CDG 用它存自身产出转速），
 * 所以 {@code findAliasedField} 可解析；{@code reActivateSource} 是父类 public 字段，直接经实例访问。</p>
 */
@Mixin(PoweredEngineShaftBlockEntity.class)
public abstract class PoweredEngineShaftSingleEngineMixin {

    @Shadow(remap = false)
    private float speed;

    @Shadow(remap = false)
    private int movementDirection;

    /**
     * 登记入口：已有有效 owner 时拒绝第二台；同时把「第一条有效之外」的条目裁掉。
     * 只在服务端落盘（改列表/改转速/发同步包），客户端只做拒绝判定。
     */
    @Inject(
            method = "update(Lnet/minecraft/core/BlockPos;IFF)V",
            at = @At("HEAD"),
            cancellable = true,
            require = 1,
            allow = 1,
            remap = false)
    private void dimblend$keepSingleEngine(BlockPos sourcePos, int direction, float stress, float generatedSpeed,
            CallbackInfo ci) {
        PoweredEngineShaftBlockEntity self = (PoweredEngineShaftBlockEntity) (Object) this;
        List<Pair<BlockPos, Couple<Float>>> engines = self.engines;
        if (engines == null || engines.isEmpty()) {
            return;
        }

        int keep = HugeEngineShaftOwnership.firstValidOwnerIndex(
                dimblend$ownerPositions(engines), pos -> dimblend$isValidOwner(self, pos));
        boolean server = self.getLevel() != null && !self.getLevel().isClientSide;

        if (keep < 0) {
            // 全是陈旧条目：等价于空表，放行本次登记，顺手清掉残留转速。
            if (server) {
                this.dimblend$trimTo(null);
            }
            return;
        }

        BlockPos ownerPos = engines.get(keep).getFirst();
        if (server && (keep != 0 || engines.size() > HugeEngineShaftOwnership.MAX_OWNERS)) {
            this.dimblend$trimTo(engines.get(keep));
        }
        if (!ownerPos.equals(sourcePos)) {
            ci.cancel();
        }
    }

    /**
     * 读档/客户端同步：登记表截到第一条。
     *
     * <p>旧存档 2–4 台共轴时 {@code GeneratedSpeed} 存的是 4 台里的最大值、容量逐台求和；
     * 截到 1 条并把 GeneratedSpeed 改成保留下来的那台的转速，首 tick 之前就不会出现
     * 「2–4 台叠加应力」。{@code read} 期间 level 可能还没赋值，所以这里不发同步包。</p>
     */
    @Inject(
            method = "read(Lnet/minecraft/nbt/CompoundTag;Lnet/minecraft/core/HolderLookup$Provider;Z)V",
            at = @At("RETURN"),
            require = 1,
            allow = 1,
            remap = false)
    private void dimblend$capOnRead(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket,
            CallbackInfo ci) {
        PoweredEngineShaftBlockEntity self = (PoweredEngineShaftBlockEntity) (Object) this;
        List<Pair<BlockPos, Couple<Float>>> engines = self.engines;
        if (engines == null || engines.size() <= HugeEngineShaftOwnership.MAX_OWNERS) {
            return;
        }
        this.dimblend$trimTo(engines.get(0));
    }

    /**
     * 服务端每 tick 收口：清理陈旧/重复条目；空表时把残留的 GeneratedSpeed 归零。
     * 客户端不裁剪（列表与转速由服务端 {@code write} 同步覆盖）。
     */
    @Inject(method = "tick()V", at = @At("RETURN"), require = 1, allow = 1, remap = false)
    private void dimblend$trimAfterTick(CallbackInfo ci) {
        PoweredEngineShaftBlockEntity self = (PoweredEngineShaftBlockEntity) (Object) this;
        Level level = self.getLevel();
        if (level == null || level.isClientSide) {
            return;
        }
        List<Pair<BlockPos, Couple<Float>>> engines = self.engines;
        if (engines == null || engines.isEmpty()) {
            if (this.movementDirection != 0 || this.speed != 0.0F) {
                this.dimblend$trimTo(null);
            }
            return;
        }
        int keep = HugeEngineShaftOwnership.firstValidOwnerIndex(
                dimblend$ownerPositions(engines), pos -> dimblend$isValidOwner(self, pos));
        if (keep < 0) {
            this.dimblend$trimTo(null);
            return;
        }
        if (keep != 0 || engines.size() > HugeEngineShaftOwnership.MAX_OWNERS) {
            this.dimblend$trimTo(engines.get(keep));
        }
    }

    /**
     * 把登记表收敛成至多一条，并同步自身 GeneratedSpeed。
     *
     * @param kept {@code null} = 空表（转速/方向归零，与上游 {@code removeGenerator} 同口径）
     */
    private void dimblend$trimTo(@Nullable Pair<BlockPos, Couple<Float>> kept) {
        PoweredEngineShaftBlockEntity self = (PoweredEngineShaftBlockEntity) (Object) this;
        List<Pair<BlockPos, Couple<Float>>> trimmed = new ArrayList<>(1);
        float newSpeed = 0.0F;
        if (kept != null) {
            trimmed.add(kept);
            Couple<Float> status = kept.getSecond();
            newSpeed = status == null ? 0.0F : status.getSecond();
        } else {
            this.movementDirection = 0;
        }
        self.engines = trimmed;
        this.speed = newSpeed;
        self.reActivateSource = true;
        self.setChanged();
        Level level = self.getLevel();
        if (level != null && !level.isClientSide) {
            self.sendData();
        }
    }

    /** 登记表的坐标视图（条目可能为 null，保留占位以维持下标对齐）。 */
    private static List<BlockPos> dimblend$ownerPositions(List<Pair<BlockPos, Couple<Float>>> engines) {
        List<BlockPos> owners = new ArrayList<>(engines.size());
        for (Pair<BlockPos, Couple<Float>> engine : engines) {
            owners.add(engine == null ? null : engine.getFirst());
        }
        return owners;
    }

    /**
     * 登记位是否仍是「朝向本格曲轴」的巨型机。
     *
     * <p>按方块状态而不是 BE 判：{@code remove()} 里 BE 已经 {@code setRemoved}，
     * 方块也可能刚换成空气；以 {@code FACING} 是否仍指向本格为准即可。
     * {@code level == null}（读档极早期）无法核实，按有效保留，交给 tick 裁剪。</p>
     */
    private static boolean dimblend$isValidOwner(PoweredEngineShaftBlockEntity shaft, @Nullable BlockPos ownerPos) {
        if (ownerPos == null) {
            return false;
        }
        Level level = shaft.getLevel();
        if (level == null) {
            return true;
        }
        BlockState state = level.getBlockState(ownerPos);
        if (!(state.getBlock() instanceof HugeDieselEngineBlock)) {
            return false;
        }
        return ownerPos.relative(state.getValue(HugeDieselEngineBlock.FACING), 2).equals(shaft.getBlockPos());
    }
}
