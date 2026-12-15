package dimblend.experience.mixin.compat.firefighting;

import java.util.List;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.simibubi.create.content.fluids.FluidTransportBehaviour;
import com.simibubi.create.content.kinetics.KineticNetwork;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import com.simibubi.create.foundation.blockEntity.SmartBlockEntity;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;
import dimblend.experience.client.compat.firefighting.WaterIntakeVoidClient;
import dimblend.experience.compat.firefighting.WaterIntakeVoidAccess;
import dimblend.experience.compat.firefighting.WaterIntakeVoidPipes;
import dimblend.experience.compat.firefighting.WaterIntakeVoidRules;
import dimblend.experience.exploration.VoidGrowthRules;
import dimblend.experience.mixin.compat.create.KineticBlockEntityStressAccessor;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import org.jetbrains.annotations.Nullable;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 虚空区的消防抽水机超频（R4，R6 修完审计项后的最终口径）。
 *
 * <h2>做法：改表达式值，不取消 tick</h2>
 * <p>{@code WaterIntakeBlockEntity#tick()} 是"一串提前返回"的形状：{@code level==null} →
 * 客户端返回 → 面向格无红石信号返回 → {@code getSpeed()==0} 返回 →
 * {@code !nearInfiniteWater} 返回 → {@code fillInternalTank} → {@code tryOutputFluid}。
 * 四个守卫各自只有一处判定指令，所以用 MixinExtras {@code @ModifyExpressionValue}
 * 把这四处判定值改掉，比 {@code @Inject(cancel = true)} 稳妥：既不用 {@code @Shadow}
 * 私有方法，也不会在 HEAD 就掐掉整段（那样连 Create 自己在 {@code super.tick()} 里的
 * lazy tick / 电网维护都一起跳过了）。</p>
 *
 * <p>四处判定与超频口径一一对应：</p>
 * <ul>
 *   <li>{@code Level#hasSignal} → {@code true}：不看红石；</li>
 *   <li>{@code getSpeed()} → {@link WaterIntakeVoidRules#VOID_OVERDRIVE_RPM}：不看实际转速；</li>
 *   <li>{@code getPumpRate()} → {@link WaterIntakeVoidRules#VOID_PUMP_RATE}：产水量钉死
 *       （{@code getPumpRate()} 内部读的是<b>未</b>被改写的 {@code getSpeed()}，
 *       这一处必须单独改，不能指望上一处带出来）；</li>
 *   <li>{@code nearInfiniteWater} → {@code true}：不扫水源。</li>
 * </ul>
 *
 * <h2>扫描必须"不跑"，不是"跑完再改结果"（R6 P1-2）</h2>
 * <p>原写法是在 {@code GETFIELD nearInfiniteWater} 上把读到的值强制成 {@code true}。
 * 语义上够用（守卫不再提前返回），但 {@code scanForInfiniteWater()} 照样每 tick 真跑：
 * 它按 {@code getPumpRate()} 决定扫描格数、对每一格调 {@code level.getBlockState}，
 * 而超频时 {@code getPumpRate()} 已经被抬到 128 mB/t——<b>扫描范围被我们自己按 32 倍放大</b>，
 * 主线程上每 tick 白扫一大片区块。虚空区里本来就扫不到无限水，这一整趟纯属浪费。</p>
 *
 * <p>改为 {@code @WrapWithCondition} 把这次调用整个短路：超频时根本不进扫描方法；
 * 不超频时行为与原版逐字节一致。同时<b>保留</b> {@code FIELD/GETFIELD} 那处改写——
 * 短路意味着 {@code nearInfiniteWater} 会停在旧值 {@code false}，守卫还需要这一处兜底。
 * 两处注入点各自 {@code require = 1, allow = 1}，字节码证据：
 * {@code tick} 里 {@code invokevirtual scanForInfiniteWater()V} 只有一处（偏移 88），
 * {@code getfield nearInfiniteWater:Z} 也只有一处（偏移 92）。</p>
 *
 * <h2>压力分流要改<b>两处</b>，端点搜索一处也没有（R6 P0-1 / P0-2）</h2>
 * <p>{@code javap -c} 实数（createfirefightingadd-0.2.1-beta.jar）：</p>
 * <ul>
 *   <li>{@code distributePressureTo} 里 {@code getSpeed()} 出现<b>两次</b>（偏移 1 与 690）——
 *       一次在入口算总压力，一次在递归给邻接段分配；只改第一处会让下游管网按 0 rpm 收压力，
 *       表现是"泵在转、管网不动"。所以 {@code require = 2, allow = 2}。</li>
 *   <li>{@code searchForEndpointRecursively} 里 {@code getSpeed()} 出现<b>零次</b>
 *       （它走的是 {@code endpoint} 已保存的 {@code pressure}，不回头读转速）。
 *       原来那条 {@code require = 1} 的注入之所以没炸，是因为 {@code @Pseudo} 目标 + 该模组
 *       恒在场，注入器在 apply 期直接抛错才会暴露；它从来没命中过，删掉。</li>
 *   <li>{@code tick} 里 {@code getSpeed()} 一次（偏移 57）、{@code getPumpRate()} 一次
 *       （偏移 104）；{@code getPumpRate()} 自身体内另有一次 {@code getSpeed()}（偏移 2），
 *       两处 {@code require = 1, allow = 1} 都正确。</li>
 * </ul>
 *
 * <h2>零应力：字段与返回值<b>都</b>要理成 0（R6 P1-1）</h2>
 * <p>{@code calculateStressApplied()} 的字节码是 {@code ldc 4.0f} → {@code fstore_1} →
 * {@code putfield lastStressApplied} → {@code fload_1} → {@code freturn}。
 * 只改返回值的话，字段会一直停在 4.0，而它被 {@code KineticBlockEntity#write} 存成
 * {@code "AddedStress"}、被 {@code #initialize} 交给 {@code KineticNetwork#addSilently}
 * 补账——区块一卸载再加载，这 4.0 就会重新灌回网络，超频反而变成新的应力来源。
 * 所以返回值改成 0 的同时，用 {@link KineticBlockEntityStressAccessor} 把字段也写 0
 * （父类字段不能本类 {@code @Shadow}，理由见该访问器文档）。</p>
 *
 * <p>翻转的那一刻还要主动刷一次网络账本：{@code KineticBlockEntity} 只在网络重建/成员重加时
 * 重读 {@code calculateStressApplied()}，网络稳定时不会自己发现我们变了。做法与
 * {@code AlternatorOverstressLatchMixin} 一致：{@code members} 里已经有自己才动账本
 * （{@code updateStressFor} 会无条件 {@code put}，乱写会把没入网的表塞进别人的网络），
 * 然后 {@code updateStressFor} + {@code updateStress}。
 * 已核对 {@code updateStressFor(be, stress)} 内部自己就调了 {@code updateStress()}
 * 与 {@code sync()}，后面那次 {@code updateStress()} 是幂等兜底，只多一遍 O(成员数) 的加总。</p>
 *
 * <h2>喷空气 = 真的排掉（R6 P1-3）</h2>
 * <p>原版 {@code tryOutputFluid} 三条落点（炼药锅 / 流体 capability / 流体管道）都不成立时，
 * 水就<b>留在内部罐里</b>：机器照常每 tick 产 128 mB，罐子满了就永久卡在"满了"，
 * 既没有喷出去的视觉，也没有任何产出消耗。现在超频且判定为"喷空气"时，
 * 在 {@code tick} 的 TAIL（唯一一条走完 {@code tryOutputFluid} 的出口，偏移 118）
 * 把刚产出的那一份从内部罐里抽掉，语义上等于"喷到虚空里"。</p>
 *
 * <p>{@code spraysIntoOpenAir} 也补了第四道门（R6 P1-3 后半）：三条落点都不成立、
 * 但出口正对一堵石墙时不算"喷到空气"——否则粒子穿墙飞、机器却什么都不排，两边都假。
 * 判据是出口格 {@code isAir()} 或碰撞形状为空（草、火把、水这类不挡水的方块）。</p>
 *
 * <h2>状态同步</h2>
 * <p>两个对外状态位（{@code voidOverdrive} / {@code voidSpraying}）只在服务端算，
 * 经 {@code SyncedBlockEntity} 的 {@code getUpdateTag → writeClient → write(..., true)}
 * 下发，所以 {@code write}/{@code read} 的 TAIL 一处注入即可同时覆盖"存档"与"更新包"。
 * 状态翻转时主动 {@code sendBlockUpdated(..., UPDATE_CLIENTS)} 推一帧，
 * 否则要等下一次自然同步（最多 10 tick）客户端才换挡。</p>
 *
 * <h2>为什么不做"256 rpm 轴飞转"的视觉</h2>
 * <p>该方块的 blockstate 是六向静态模型
 * （{@code assets/createfirefightingadd/blockstates/water_intake.json} 里只有
 * {@code model} 与 {@code y}/{@code x} 旋转，没有 {@code rotated=true} 的轴），
 * 本体没有 BER、也没有 {@code getRenderShape} 覆写——轴是烘进静态区块网格的。
 * 要让它转就得新增 BER/Flywheel 视觉<b>并</b>关掉原静态渲染，会与 Sodium 的
 * 区块网格缓存打架并重影。粒子 + 嗡鸣已足够读作"超载"，故视觉只做这两样。</p>
 */
@Pseudo
@Mixin(targets = "com.mikoalopex.createfirefightingadd.content.fluids.water_intake.WaterIntakeBlockEntity", remap = false)
public abstract class WaterIntakeVoidMixin implements WaterIntakeVoidAccess {

    @Unique
    private static final String DIMBLEND_OVERDRIVE_KEY = "DimBlendVoidOverdrive";

    @Unique
    private static final String DIMBLEND_SPRAYING_KEY = "DimBlendVoidSpraying";

    @Unique
    private static final String DIMBLEND_VOID_PIPES_KEY = "DimBlendVoidPipeApplied";

    @Unique
    private boolean dimblend$voidOverdrive;

    @Unique
    private boolean dimblend$voidSpraying;

    @Unique
    private int dimblend$voidTicks;

    @Unique
    private Object dimblend$voidHum;

    @Unique
    private final WaterIntakeVoidPipes.PressureTracker dimblend$voidPipes =
            new WaterIntakeVoidPipes.PressureTracker();

    /** 目标类自声明（{@code public}），直接 shadow 方法，不碰任何字段。 */
    @Shadow
    public abstract IFluidHandler getTankCapability();

    @Override
    public boolean dimblend$isVoidOverdrive() {
        return this.dimblend$voidOverdrive;
    }

    @Override
    public boolean dimblend$isVoidSpraying() {
        return this.dimblend$voidSpraying;
    }

    @Override
    public Object dimblend$voidHum() {
        return this.dimblend$voidHum;
    }

    @Override
    public void dimblend$setVoidHum(Object hum) {
        this.dimblend$voidHum = hum;
    }

    @Override
    public void dimblend$releaseVoidPipePressure(ServerLevel level, @Nullable LevelChunk hintChunk) {
        BlockEntity self = (BlockEntity) (Object) this;
        if (WaterIntakeVoidPipes.releasePressure(level, self.getBlockPos(), this.dimblend$voidPipes, hintChunk)) {
            self.setChanged();
        }
    }

    /**
     * 拆除与区块卸载都会经 {@code SmartBlockEntity#setRemoved → invalidate} 回调 behaviours 的
     * {@code unload()}；把释放钩子挂进目标类自己声明的 {@code addBehaviours}（require/allow 钉死）。
     * 此时仍在父类构造器内，钩子只保存引用，不读本 mixin 尚未初始化的字段。
     */
    @Inject(method = "addBehaviours(Ljava/util/List;)V", at = @At("TAIL"), require = 1, allow = 1)
    private void dimblend$voidRegisterUnloadHook(List<BlockEntityBehaviour> behaviours, CallbackInfo ci) {
        Object self = this;
        behaviours.add(new WaterIntakeVoidPipes.UnloadHook(
                (SmartBlockEntity) self, (WaterIntakeVoidAccess) self));
    }

    @Inject(method = "tick", at = @At("HEAD"))
    private void dimblend$voidTickHead(CallbackInfo ci) {
        BlockEntity self = (BlockEntity) (Object) this;
        Level level = self.getLevel();
        if (level == null) {
            return;
        }
        int tick = this.dimblend$voidTicks++;
        if (level.isClientSide()) {
            // 客户端只用同步下来的两个状态位驱动粒子与嗡鸣，不重算区带。
            Direction facing = dimblend$facingOf(self.getBlockState());
            WaterIntakeVoidClient.tick(self, facing == null ? null : facing.getOpposite(),
                    this.dimblend$voidOverdrive, this.dimblend$voidSpraying, tick);
            return;
        }
        if (!(level instanceof ServerLevel serverLevel)) {
            return;
        }
        if (!this.dimblend$voidOverdrive && this.dimblend$voidPipes.hasApplied()) {
            if (WaterIntakeVoidPipes.releasePressure(serverLevel, self.getBlockPos(), this.dimblend$voidPipes)) {
                self.setChanged();
            }
        }
        if (!WaterIntakeVoidRules.needsRegionRefresh(tick)) {
            return;
        }
        BlockState state = self.getBlockState();
        BlockPos pos = self.getBlockPos();
        boolean overdrive = VoidGrowthRules.isVoidRegion(serverLevel, pos);
        boolean flipped = overdrive != this.dimblend$voidOverdrive;
        boolean changed = flipped;
        this.dimblend$voidOverdrive = overdrive;
        if (!overdrive) {
            if (WaterIntakeVoidPipes.releasePressure(serverLevel, pos, this.dimblend$voidPipes)) {
                self.setChanged();
            }
        }
        boolean spraying = overdrive && dimblend$spraysIntoOpenAir(serverLevel, state, pos);
        if (spraying != this.dimblend$voidSpraying) {
            this.dimblend$voidSpraying = spraying;
            changed = true;
        }
        if (changed) {
            self.setChanged();
            serverLevel.sendBlockUpdated(pos, state, state, Block.UPDATE_CLIENTS);
            if (flipped) {
                dimblend$refreshNetworkStress(self);
            }
        }
    }

    /**
     * 应力位翻转时让所在动力网络立刻重算（护目镜/断轴判定读的是账本里的值，不是本方法）。
     *
     * <p>三点纪律：</p>
     * <ol>
     *   <li>没有网络（{@code hasNetwork() == false}）就不碰：独立轴上的机器本来就没账本；</li>
     *   <li>{@code members} 里没有自己就不碰：{@code updateStressFor} 会无条件
     *       {@code members.put(be, stress)}，往别人的网络里塞一条 0 是污染；</li>
     *   <li>{@code calculateStressApplied()} 用<b>现在</b>的 {@code voidOverdrive}
     *       重算（调用点在状态位写完之后），所以进入时得 0、退出时得 4.0。</li>
     * </ol>
     */
    @Unique
    private static void dimblend$refreshNetworkStress(BlockEntity be) {
        if (!(be instanceof KineticBlockEntity kinetic) || !kinetic.hasNetwork()) {
            return;
        }
        KineticNetwork network = kinetic.getOrCreateNetwork();
        if (network == null || !network.members.containsKey(kinetic)) {
            return;
        }
        network.updateStressFor(kinetic, kinetic.calculateStressApplied());
        // updateStressFor 内部已 updateStress()（含 sync）；这一句是幂等兜底，不改结果。
        network.updateStress();
    }

    /**
     * 输出面是否对着空气——镜像 {@code tryOutputFluid} 的三条落点：灌锅 → 流体 capability → 流体管道，
     * 再叠一条"出口格本身不挡水"。
     */
    @Unique
    private static boolean dimblend$spraysIntoOpenAir(ServerLevel level, BlockState state, BlockPos pos) {
        Direction facing = dimblend$facingOf(state);
        if (facing == null) {
            return false;
        }
        Direction outFace = facing.getOpposite();
        BlockPos out = pos.relative(outFace);
        if (!level.isLoaded(out)) {
            return false;
        }
        BlockState outState = level.getBlockState(out);
        boolean cauldron = outState.is(Blocks.CAULDRON) || outState.is(Blocks.WATER_CAULDRON);
        boolean hasHandler = false;
        if (!cauldron) {
            IFluidHandler handler = level.getCapability(Capabilities.FluidHandler.BLOCK, out, outFace.getOpposite());
            hasHandler = handler != null;
        }
        boolean pipeFlow = false;
        if (!cauldron && !hasHandler) {
            pipeFlow = BlockEntityBehaviour.get(level, out, FluidTransportBehaviour.TYPE) instanceof FluidTransportBehaviour pipe
                    && pipe.canHaveFlowToward(outState, outFace.getOpposite());
        }
        // 第四道门：撞墙（尤其玻璃/阶梯）不算喷空气。草、火把、水这类无碰撞方块仍算空域。
        boolean openSpace = outState.isAir() || outState.getCollisionShape(level, out).isEmpty();
        return WaterIntakeVoidRules.spraysIntoOpenAir(hasHandler, pipeFlow, cauldron, openSpace);
    }

    /**
     * 取 {@code facing}。{@code WaterIntakeBlock.FACING} 继承自
     * {@code DirectionalKineticBlock}，其值就是 {@code BlockStateProperties.FACING}，
     * 这里按实例取；万一哪天换了 property 实例，退回按名字找，避免 {@code getValue} 抛参数异常。
     */
    @Unique
    private static Direction dimblend$facingOf(BlockState state) {
        DirectionProperty facing = BlockStateProperties.FACING;
        if (state.hasProperty(facing)) {
            return state.getValue(facing);
        }
        for (Property<?> property : state.getProperties()) {
            if (property instanceof DirectionProperty directional && "facing".equals(directional.getName())) {
                return state.getValue(directional);
            }
        }
        return null;
    }

    @ModifyExpressionValue(method = "tick",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/world/level/Level;hasSignal(Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Direction;)Z"),
            require = 1, allow = 1)
    private boolean dimblend$voidIgnoreRedstone(boolean original) {
        return this.dimblend$voidOverdrive || original;
    }

    @ModifyExpressionValue(method = "tick",
            at = @At(value = "INVOKE",
                    target = "Lcom/mikoalopex/createfirefightingadd/content/fluids/water_intake/WaterIntakeBlockEntity;getSpeed()F"),
            require = 1, allow = 1)
    private float dimblend$voidIgnoreSpeed(float original) {
        return this.dimblend$voidOverdrive ? WaterIntakeVoidRules.VOID_OVERDRIVE_RPM : original;
    }

    /**
     * 超频时整段短路水源扫描（R6 P1-2）。返回值是"是否照常执行被包裹的调用"。
     *
     * <p>{@code scanForInfiniteWater()} 按 {@code getPumpRate()} 决定扫多少格，而超频时
     * {@code getPumpRate()} 已被抬到 128——不短路就是每 tick 白扫 32 倍范围。</p>
     *
     * <p><b>第一个形参必须是调用接收者（R2 P0-1）。</b>这里包的是 {@code invokevirtual}，
     * MixinExtras 0.5.x 的 {@code @WrapWithCondition} 给 handler 的实参表 =
     * 接收者 + 原方法实参（本方法是零实参，所以恰好只有一个）。漏掉它，注入器会去抓一个
     * 不存在的局部变量，apply 期直接抛错。类型写 {@code @Coerce Object} 而不是
     * {@code WaterIntakeBlockEntity}：本 mixin 目标是 {@code @Pseudo} 的第三方类，
     * 编译期不一定有它的字节码，{@code Object + @Coerce} 在"有/无 compileOnly 依赖"两种
     * 构建下都能编过（仓内 {@code BowlRackBlockMixin} 包零实参 {@code addBowl()} 即是同款）。</p>
     */
    @WrapWithCondition(method = "tick",
            at = @At(value = "INVOKE",
                    target = "Lcom/mikoalopex/createfirefightingadd/content/fluids/water_intake/WaterIntakeBlockEntity;scanForInfiniteWater()V"),
            require = 1, allow = 1)
    private boolean dimblend$voidSkipWaterScan(@Coerce Object instance) {
        return !this.dimblend$voidOverdrive;
    }

    /**
     * 短路之后 {@code nearInfiniteWater} 会停在旧值 {@code false}，守卫还需要这一处兜底：
     * 超频时把读到的值强制成 {@code true}，tick 才走得下去。
     *
     * <p><b>注入点写 {@code FIELD + opcode = GETFIELD}（R2 P0-2）。</b>Sponge Mixin 0.8.7 的
     * {@code @At} 只有 {@code FIELD} 这一种字段注入点，读/写方向靠 {@code opcode} 区分；
     * 把方向写进 value（{@code @At("GETFIELD")}）会被当成未知注入点，apply 期报错。</p>
     */
    @ModifyExpressionValue(method = "tick",
            at = @At(value = "FIELD", opcode = Opcodes.GETFIELD,
                    target = "Lcom/mikoalopex/createfirefightingadd/content/fluids/water_intake/WaterIntakeBlockEntity;nearInfiniteWater:Z"),
            require = 1, allow = 1)
    private boolean dimblend$voidSkipWaterScanFlag(boolean original) {
        return this.dimblend$voidOverdrive || original;
    }

    @ModifyExpressionValue(method = "tick",
            at = @At(value = "INVOKE",
                    target = "Lcom/mikoalopex/createfirefightingadd/content/fluids/water_intake/WaterIntakeBlockEntity;getPumpRate()I"),
            require = 1, allow = 1)
    private int dimblend$voidPumpRate(int original) {
        return this.dimblend$voidOverdrive ? WaterIntakeVoidRules.VOID_PUMP_RATE : original;
    }

    /**
     * 超频时接管整个管网布压（不跑 addon 那套带缺陷的 BFS），由
     * {@link WaterIntakeVoidPipes} 做幂等压力同步；不超频时照原逻辑走。
     */
    @Inject(method = "distributePressureTo", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$voidDistributePressure(Direction outFace, CallbackInfo ci) {
        if (!this.dimblend$voidOverdrive) {
            return;
        }
        BlockEntity self = (BlockEntity) (Object) this;
        if (self.getLevel() instanceof ServerLevel serverLevel) {
            if (WaterIntakeVoidPipes.maintainPressure(
                    serverLevel, self.getBlockPos(), outFace, this.dimblend$voidPipes)) {
                self.setChanged();
            }
        }
        ci.cancel();
    }

    /**
     * 零应力：返回值置 0，并把 {@code lastStressApplied} 字段一起写 0（R6 P1-1）。
     *
     * <p>字段必须同步，否则 {@code write("AddedStress")} / {@code initialize(addSilently)}
     * 会把 4.0 带回网络账本，超频就成了应力来源。翻转时的账本刷新见
     * {@link #dimblend$voidTickHead} 里的 {@code dimblend$refreshNetworkStress}。</p>
     */
    @ModifyReturnValue(method = "calculateStressApplied()F", at = @At("RETURN"), require = 1, allow = 1)
    private float dimblend$voidZeroStress(float original) {
        if (!this.dimblend$voidOverdrive) {
            return original;
        }
        ((KineticBlockEntityStressAccessor) (Object) this).dimblend$setLastStressApplied(0.0F);
        return 0.0F;
    }

    /**
     * 喷空气时把"刚产出、没送出去"的那一份从内部罐里抽掉（R6 P1-3）。
     *
     * <p>与原版对应关系：{@code tick} 的 TAIL 是唯一走完 {@code tryOutputFluid} 的出口
     * （偏移 118 的 {@code return}，其余四条提前返回都在它之前）。{@code fillInternalTank}
     * 已经在它之前产了水，所以这里抽的正是"本该喷到外面"的量——128 mB/tick。
     * 罐里同时还有以往存下的水时，抽的上限仍是 {@link WaterIntakeVoidRules#VOID_PUMP_RATE}，
     * 行为表现为"喷出去的速度等于产出的速度"，而不是把存量一次抽干。</p>
     *
     * <p><b>出口在不在，每次都在这里现算一遍（R2 P2-2）。</b>HEAD 里的
     * {@code dimblend$voidSpraying} 每 {@link WaterIntakeVoidRules#REGION_RECHECK_TICKS} tick
     * 才重算一次，而"在出口前放一块石头 / 接一根管道"是一 tick 内就能发生的事：那最多 10 tick
     * 里我们会一边照旧排水、一边对外报"在喷"——管道已经把水接走了（凭空蒸发），或者反过来
     * 对着石墙继续喷。所以排水前用 HEAD 的同一份判据现算 {@code liveSpraying}；
     * 与缓存位不一致就立刻回写并推一帧给客户端，让"排水"和"客户端在喷"始终是同一 tick 的
     * 同一个答案。</p>
     *
     * <p>只在服务端、只在"超频 + 现场判定为喷空气"同时成立时抽：接收方（管道/储罐/炼药锅）
     * 会自己把这口水拿走，再抽就是凭空蒸发。</p>
     */
    @Inject(method = "tick", at = @At("TAIL"))
    private void dimblend$voidDrainSprayedWater(CallbackInfo ci) {
        if (!this.dimblend$voidOverdrive) {
            return;
        }
        BlockEntity self = (BlockEntity) (Object) this;
        if (!(self.getLevel() instanceof ServerLevel serverLevel)) {
            return;
        }
        BlockState state = self.getBlockState();
        BlockPos pos = self.getBlockPos();
        if (this.dimblend$voidPipes.hasApplied()) {
            Direction facing = dimblend$facingOf(state);
            Direction outFace = facing == null ? null : facing.getOpposite();
            BlockPos pipePos = outFace == null ? null : pos.relative(outFace);
            boolean connected = outFace != null
                    && outFace == this.dimblend$voidPipes.lastOutFace()
                    && serverLevel.isLoaded(pipePos)
                    && BlockEntityBehaviour.get(serverLevel, pipePos, FluidTransportBehaviour.TYPE)
                            instanceof FluidTransportBehaviour pipe
                    && pipe.canHaveFlowToward(serverLevel.getBlockState(pipePos), outFace.getOpposite());
            if (!connected) {
                if (WaterIntakeVoidPipes.releasePressure(serverLevel, pos, this.dimblend$voidPipes)) {
                    self.setChanged();
                }
            }
        }
        boolean liveSpraying = dimblend$spraysIntoOpenAir(serverLevel, state, pos);
        if (liveSpraying != this.dimblend$voidSpraying) {
            this.dimblend$voidSpraying = liveSpraying;
            self.setChanged();
            serverLevel.sendBlockUpdated(pos, state, state, Block.UPDATE_CLIENTS);
        }
        if (!liveSpraying) {
            return;
        }
        IFluidHandler tank = this.getTankCapability();
        if (tank == null) {
            return;
        }
        tank.drain(WaterIntakeVoidRules.VOID_PUMP_RATE, IFluidHandler.FluidAction.EXECUTE);
    }

    @Inject(method = "write(Lnet/minecraft/nbt/CompoundTag;Lnet/minecraft/core/HolderLookup$Provider;Z)V",
            at = @At("TAIL"))
    private void dimblend$writeVoidState(CompoundTag tag, HolderLookup.Provider provider, boolean clientPacket,
            CallbackInfo ci) {
        tag.putBoolean(DIMBLEND_OVERDRIVE_KEY, this.dimblend$voidOverdrive);
        tag.putBoolean(DIMBLEND_SPRAYING_KEY, this.dimblend$voidSpraying);
        if (!clientPacket) {
            CompoundTag pipes = this.dimblend$voidPipes.saveToTag();
            if (!pipes.isEmpty()) {
                tag.put(DIMBLEND_VOID_PIPES_KEY, pipes);
            } else {
                tag.remove(DIMBLEND_VOID_PIPES_KEY);
            }
        }
    }

    @Inject(method = "read(Lnet/minecraft/nbt/CompoundTag;Lnet/minecraft/core/HolderLookup$Provider;Z)V",
            at = @At("TAIL"))
    private void dimblend$readVoidState(CompoundTag tag, HolderLookup.Provider provider, boolean clientPacket,
            CallbackInfo ci) {
        this.dimblend$voidOverdrive = tag.getBoolean(DIMBLEND_OVERDRIVE_KEY);
        this.dimblend$voidSpraying = tag.getBoolean(DIMBLEND_SPRAYING_KEY);
        if (!clientPacket) {
            if (tag.contains(DIMBLEND_VOID_PIPES_KEY, Tag.TAG_COMPOUND)) {
                this.dimblend$voidPipes.loadFromTag(tag.getCompound(DIMBLEND_VOID_PIPES_KEY));
            } else {
                this.dimblend$voidPipes.loadFromTag(new CompoundTag());
            }
        }
    }
}
