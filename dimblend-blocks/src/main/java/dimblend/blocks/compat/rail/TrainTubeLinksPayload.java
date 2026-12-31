package dimblend.blocks.compat.rail;

import java.util.ArrayList;
import java.util.List;

import org.jetbrains.annotations.Nullable;

import dimblend.blocks.DimBlendBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * 跨车厢连接表 + 各管道节点液池的服务端 → 客户端同步包。
 *
 * <p>只发"当前维度的全部连接 + 全部非空液池 + 收件人自己的挂起选择"这一份快照（连接表最多几十条，
 * 液池条目是分量内节点数），客户端收到后整体替换，因此不需要增量协议，也不存在乱序问题。登录、重生、换维度、
 * 建/断连接、选中/取消端点、切走扳手、液池<b>流体身份</b>变化时各推一次。</p>
 *
 * <p><b>液池为什么按"节点键"逐个发</b>：池的规范锚点是分量内字典序最小的节点，玩家戴护目镜看的可能是
 * 管道中段。服务端在构造快照时把一个分量里的每个节点都用同一份流体登记进来（{@link PoolEntry}），
 * 客户端按 {@link TrainTubeNetworkManager#nodeKey} 直接查表——不需要客户端重做 BFS。</p>
 *
 * <p><b>为什么发"流体类型"而不是完整 FluidStack</b>：护目镜只显示流体名，不显示量/容量，
 * 组件（如纯度）也不进弹窗。因此条目只携带注册表流体 ID（{@code FluidStack#getFluid} 的键），
 * 客户端按 {@code BuiltInRegistries.FLUID} 还原成 1 mB 的栈再取 hover name。这样泵每 tick 改变 mB
 * 量时天然不会产生任何包（量不在载荷里）。</p>
 *
 * <p>维度键<b>放在载荷里</b>而不是让客户端在收包时读 {@code Minecraft#level}：这个包在 Netty 线程落地，
 * 读客户端字段既不是线程安全的，也可能在 {@code ClientLevel} 就位前拿到 {@code null}——那一份快照会被永久判成
 * "不是本维度"而整根线缆不画（旧实现正是这个坑）。</p>
 */
public record TrainTubeLinksPayload(ResourceKey<Level> dimension, List<TrainTubeLink> links,
        List<PoolEntry> pools, List<ClimateEntry> climates, List<TrainTubeActiveVent> activeVents,
        @Nullable TrainTubeSelection selection) implements CustomPacketPayload {

    /**
     * 一个管道节点的液池内容：{@code nodeKey} = 子层级 UUID + plot 坐标（{@link TrainTubeNetworkManager#nodeKey}），
     * {@code fluid} 只按流体类型传输（见类注释）。
     */
    public record PoolEntry(String nodeKey, FluidStack fluid) {

        public PoolEntry {
            nodeKey = nodeKey == null ? "" : nodeKey;
            fluid = fluid == null ? FluidStack.EMPTY : fluid.copy();
        }
    }

    /** 一个管道节点的集中温控状态（热气 / 冷气 / 中和 + 出风口供应计数）。 */
    public record ClimateEntry(String nodeKey, TrainTubeClimateStatus status) {

        public ClimateEntry {
            nodeKey = nodeKey == null ? "" : nodeKey;
            status = status == null ? TrainTubeClimateStatus.NONE : status;
        }
    }

    /** 载荷协议版本：v3 新增同步整条管网烟囱总量 {@code totalVents}，供护目镜显示「启动/总数/供应」。 */
    public static final String PROTOCOL_VERSION = "3";

    public static final Type<TrainTubeLinksPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(DimBlendBlocks.MODID, "train_tube_links_v3"));

    public static final StreamCodec<FriendlyByteBuf, TrainTubeLinksPayload> STREAM_CODEC =
            StreamCodec.of(TrainTubeLinksPayload::encode, TrainTubeLinksPayload::decode);

    public TrainTubeLinksPayload {
        links = links == null ? List.of() : List.copyOf(links);
        pools = pools == null ? List.of() : List.copyOf(pools);
        climates = climates == null ? List.of() : List.copyOf(climates);
        activeVents = activeVents == null ? List.of() : List.copyOf(activeVents);
    }

    public static TrainTubeLinksPayload of(ResourceKey<Level> dimension, List<TrainTubeLink> links,
            List<PoolEntry> pools, @Nullable TrainTubeSelection selection) {
        return new TrainTubeLinksPayload(dimension, List.copyOf(links), List.copyOf(pools),
                List.of(), List.of(), selection);
    }

    public static TrainTubeLinksPayload of(ResourceKey<Level> dimension, List<TrainTubeLink> links,
            List<PoolEntry> pools, List<ClimateEntry> climates, List<TrainTubeActiveVent> activeVents,
            @Nullable TrainTubeSelection selection) {
        return new TrainTubeLinksPayload(dimension, List.copyOf(links), List.copyOf(pools),
                List.copyOf(climates), List.copyOf(activeVents), selection);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    private static void encode(FriendlyByteBuf buffer, TrainTubeLinksPayload payload) {
        buffer.writeResourceLocation(payload.dimension.location());
        buffer.writeVarInt(payload.links.size());
        for (TrainTubeLink link : payload.links) {
            buffer.writeUUID(link.subA());
            buffer.writeBlockPos(link.posA());
            buffer.writeUUID(link.subB());
            buffer.writeBlockPos(link.posB());
        }
        buffer.writeVarInt(payload.pools.size());
        for (PoolEntry entry : payload.pools) {
            buffer.writeUtf(entry.nodeKey());
            buffer.writeBoolean(!entry.fluid().isEmpty());
            if (!entry.fluid().isEmpty()) {
                buffer.writeResourceLocation(BuiltInRegistries.FLUID.getKey(entry.fluid().getFluid()));
            }
        }
        buffer.writeVarInt(payload.climates.size());
        for (ClimateEntry entry : payload.climates) {
            buffer.writeUtf(entry.nodeKey());
            buffer.writeByte(entry.status().mode().wireId());
            buffer.writeVarInt(entry.status().activeVents());
            buffer.writeVarInt(entry.status().totalVents());
            buffer.writeVarInt(entry.status().totalCapacity());
        }
        buffer.writeVarInt(payload.activeVents.size());
        for (TrainTubeActiveVent vent : payload.activeVents) {
            buffer.writeBlockPos(vent.smokestackPos());
            buffer.writeByte(vent.outletFace().get3DDataValue());
            buffer.writeByte(vent.mode().wireId());
        }
        TrainTubeSelection selection = payload.selection;
        buffer.writeBoolean(selection != null);
        if (selection != null) {
            buffer.writeUUID(selection.subLevel());
            buffer.writeBlockPos(selection.pos());
        }
    }

    private static TrainTubeLinksPayload decode(FriendlyByteBuf buffer) {
        ResourceKey<Level> dimension =
                ResourceKey.create(Registries.DIMENSION, buffer.readResourceLocation());
        int size = buffer.readVarInt();
        List<TrainTubeLink> links = new ArrayList<>(size);
        for (int index = 0; index < size; index++) {
            links.add(new TrainTubeLink(buffer.readUUID(), buffer.readBlockPos(),
                    buffer.readUUID(), buffer.readBlockPos()));
        }
        int poolCount = buffer.readVarInt();
        List<PoolEntry> pools = new ArrayList<>(poolCount);
        for (int index = 0; index < poolCount; index++) {
            String nodeKey = buffer.readUtf();
            FluidStack fluid = FluidStack.EMPTY;
            if (buffer.readBoolean()) {
                Fluid fluidType = BuiltInRegistries.FLUID.get(buffer.readResourceLocation());
                if (fluidType != null) {
                    fluid = new FluidStack(fluidType, 1);
                }
            }
            pools.add(new PoolEntry(nodeKey, fluid));
        }
        int climateCount = buffer.readVarInt();
        List<ClimateEntry> climates = new ArrayList<>(climateCount);
        for (int index = 0; index < climateCount; index++) {
            String nodeKey = buffer.readUtf();
            TrainTubeClimateMode mode = TrainTubeClimateMode.fromWireId(buffer.readByte());
            int activeVents = buffer.readVarInt();
            int totalVents = buffer.readVarInt();
            int totalCapacity = buffer.readVarInt();
            climates.add(new ClimateEntry(nodeKey,
                    new TrainTubeClimateStatus(mode, activeVents, totalVents, totalCapacity)));
        }
        int ventCount = buffer.readVarInt();
        List<TrainTubeActiveVent> activeVents = new ArrayList<>(ventCount);
        for (int index = 0; index < ventCount; index++) {
            BlockPos smokestackPos = buffer.readBlockPos();
            Direction face = Direction.from3DDataValue(buffer.readByte());
            TrainTubeClimateMode mode = TrainTubeClimateMode.fromWireId(buffer.readByte());
            activeVents.add(new TrainTubeActiveVent(smokestackPos, face, smokestackPos.relative(face), mode));
        }
        TrainTubeSelection selection = null;
        if (buffer.readBoolean()) {
            selection = new TrainTubeSelection(buffer.readUUID(), buffer.readBlockPos());
        }
        return new TrainTubeLinksPayload(dimension, List.copyOf(links), List.copyOf(pools),
                List.copyOf(climates), List.copyOf(activeVents), selection);
    }

    private static void handle(TrainTubeLinksPayload payload, IPayloadContext context) {
        // 客户端状态只能在主线程改：渲染线程每帧都在读这份表
        context.enqueueWork(() -> TrainTubeClientBridge.receive(payload));
    }

    // ------------------------------------------------------------------ 注册

    public static void register(IEventBus modEventBus) {
        modEventBus.addListener(TrainTubeLinksPayload::onRegisterPayloads);
    }

    private static void onRegisterPayloads(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar(PROTOCOL_VERSION);
        registrar.playToClient(TYPE, STREAM_CODEC, TrainTubeLinksPayload::handle);
    }
}
