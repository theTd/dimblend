package dimblend.experience.compat.multimeter;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiFunction;
import java.util.function.Supplier;

import dimblend.experience.DimBlend;
import dimblend.experience.compat.sable.SableWorldPosition;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.storage.DimensionDataStorage;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * 万用表日历读数的服务端同步。
 *
 * <p><b>季节源</b>：玩家<b>真正所在</b>的维度（{@code player.serverLevel()}）。该维度在
 * {@code ModConfig.seasons.isDimensionWhitelisted(...)} 里时直接读它自己的季节；不在白名单时
 * 先用该维度的 {@code DimensionDataStorage#get(factory, "seasons")} <b>只读</b>探查是否已有
 * 既存 {@code SeasonSavedData}（{@code /season set} 或旧白名单留下的数据，零 tick 也算真实
 * 数据），有就读它；没有才回退 {@code server.overworld()}。全程不碰
 * {@code SeasonHandler#getSeasonSavedData} / {@code SeasonHelper#getSeasonState} 在非白名单
 * 维度上的自动初始化——那条路会 {@code computeIfAbsent} 新建并 {@code setDirty}，等于改
 * Serene Seasons 的存档。</p>
 *
 * <p><b>热带判定</b>：{@code SeasonHelper#usesTropicalSeasons(Holder)} 取玩家真实世界位置的
 * 群系；玩家在 Sable 子层级（列车）上时先经 {@link SableWorldPosition} 把子层级坐标投到
 * 真实世界坐标再取群系（Sable 缺席/投影失败时退回原坐标）。</p>
 *
 * <p><b>发送口径</b>：装备、换维度、帧号或图族变化各发一次；卸下/读数无效时补一包
 * {@link MultimeterSeasonPayload#NO_FRAME} 清空，然后同签名不再重发。同 tick、同 server、
 * 同季节源维度的读数按维缓存一次（{@code getTickCount} + server 身份 + 维度三重键），
 * 两个维度在同 tick 不会互相覆盖。登出清该玩家 UUID，{@code ServerStoppingEvent} /
 * {@code ServerStoppedEvent} 清空全部缓存（单人退档重进不会拿到上一个存档的帧）。</p>
 *
 * <p>Serene Seasons 是 {@code compileOnly}（经验模块的编译类路径里根本没有它），所以全部
 * 交互走一次绑定的 {@link MethodHandle}。任一绑定/调用失败按一次 WARN 限频并永久降级为
 * 「读不到 → 发清空」，绝不把异常抛进 tick 循环。未装 Serene Seasons / ColdSweat /
 * Curios 时链路在 {@link ModList} / {@link MultimeterCharm} 处短路，两端正常启动且不渲染。</p>
 */
@EventBusSubscriber(modid = DimBlend.MODID)
public final class MultimeterSeasonSync {

    private static final String MOD_SERENE_SEASONS = "sereneseasons";
    private static final String MOD_SABLE = "sable";
    private static final String SEASONS_DATA_ID = "seasons";

    /** 每个玩家上一次真正发出的签名（含清空包）；null 表示还没发过。 */
    private static final Map<UUID, Frame> SENT = new HashMap<>();
    /** 同 tick 内各维度的季节读数缓存；下一 tick 整体清空。 */
    private static final Map<ResourceKey<Level>, Clock> CLOCKS = new HashMap<>();

    private static MinecraftServer memoServer;
    private static long memoTick = Long.MIN_VALUE;
    private static boolean sableProjectionFailed;

    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        MinecraftServer server = player.getServer();
        if (server == null) {
            return;
        }
        UUID id = player.getUUID();
        Frame next = nextFrame(player, server);
        Frame previous = SENT.get(id);
        if (next.equals(previous)) {
            return;
        }
        // 从没发过任何帧（含清空）的未装备玩家不必收包，省掉每人的首 tick 空包。
        if (previous == null && next.isClear()) {
            return;
        }
        SENT.put(id, next);
        PacketDistributor.sendToPlayer(player,
                new MultimeterSeasonPayload(next.dimension(), next.tropical(), next.frame()));
    }

    @SubscribeEvent
    public static void onLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        SENT.remove(event.getEntity().getUUID());
        if (SENT.isEmpty()) {
            forgetServer();
        }
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        clearCaches();
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        clearCaches();
    }

    /** 计算该玩家本次应该拥有的签名；任何读不到都退化成清空。 */
    private static Frame nextFrame(ServerPlayer player, MinecraftServer server) {
        ResourceKey<Level> dimension = player.serverLevel().dimension();
        if (!MultimeterCharm.isEquipped(player)) {
            return Frame.clear(dimension);
        }
        Bridge bridge = Bridge.get();
        if (bridge == null) {
            return Frame.clear(dimension);
        }
        Clock clock = clockFor(server, player.serverLevel(), bridge);
        if (clock == Clock.INVALID) {
            return Frame.clear(dimension);
        }
        Boolean tropical = bridge.usesTropicalSeasons(player.serverLevel(), player);
        if (tropical == null) {
            return Frame.clear(dimension);
        }
        int frame = MultimeterCalendarRules.frameOf(
                tropical, clock.cycleTicks(), clock.subSeasonDuration());
        return frame == MultimeterSeasonPayload.NO_FRAME
                ? Frame.clear(dimension)
                : new Frame(dimension, tropical, frame);
    }

    /**
     * 按 {@code (server 身份, tick, 玩家维度)} 缓存本次解析出的【季节源】读数。
     * 同一 tick 里同维度多玩家共用；下个 tick 或换 server 整体作废。
     */
    private static Clock clockFor(MinecraftServer server, ServerLevel level, Bridge bridge) {
        long tick = server.getTickCount();
        if (server != memoServer || tick != memoTick) {
            CLOCKS.clear();
            memoServer = server;
            memoTick = tick;
        }
        ResourceKey<Level> dimension = level.dimension();
        if (CLOCKS.containsKey(dimension)) {
            return CLOCKS.get(dimension);
        }
        Clock resolved = bridge.resolveClock(server, level);
        CLOCKS.put(dimension, resolved);
        return resolved;
    }

    private static void clearCaches() {
        SENT.clear();
        CLOCKS.clear();
        forgetServer();
    }

    private static void forgetServer() {
        memoServer = null;
        memoTick = Long.MIN_VALUE;
        CLOCKS.clear();
    }

    private MultimeterSeasonSync() {
    }

    /** 一次发送的完整签名：维度 + 图族 + 帧号（{@link MultimeterSeasonPayload#NO_FRAME} 即清空）。 */
    private record Frame(ResourceKey<Level> dimension, boolean tropical, int frame) {

        static Frame clear(ResourceKey<Level> dimension) {
            return new Frame(dimension, false, MultimeterSeasonPayload.NO_FRAME);
        }

        boolean isClear() {
            return frame == MultimeterSeasonPayload.NO_FRAME;
        }
    }

    /** 一次季节读数：cycle tick + 子季节时长。 */
    private record Clock(int cycleTicks, int subSeasonDuration) {

        static final Clock INVALID = new Clock(MultimeterSeasonPayload.NO_FRAME, 0);

        static Clock of(int cycleTicks, int subSeasonDuration) {
            return subSeasonDuration <= 0 ? INVALID : new Clock(cycleTicks, subSeasonDuration);
        }
    }

    /**
     * Serene Seasons 的惰性反射桥。绑定全部对着
     * {@code SereneSeasons-neoforge-1.21.1-10.1.0.3.jar} 的公开描述符做：
     * {@code ModConfig.seasons}、{@code SeasonsConfig#isDimensionWhitelisted(ResourceKey)}、
     * {@code dayDuration}/{@code subSeasonDuration}、{@code SeasonHelper#getSeasonState(Level)}、
     * {@code ISeasonState#getSeasonCycleTicks()}/{@code getSubSeasonDuration()}、
     * {@code SeasonHelper#usesTropicalSeasons(Holder)}、{@code SeasonSavedData.load(CompoundTag, Provider)}
     * 与公开字段 {@code seasonCycleTicks}。
     */
    private static final class Bridge {

        private static Bridge instance;
        private static boolean disabled;
        private static boolean readFailureLogged;

        private final MethodHandle seasonsConfig;
        private final MethodHandle isDimensionWhitelisted;
        private final MethodHandle dayDuration;
        private final MethodHandle subSeasonDuration;
        private final MethodHandle getSeasonState;
        private final MethodHandle getSeasonCycleTicks;
        private final MethodHandle getSubSeasonDuration;
        private final MethodHandle usesTropicalSeasons;
        private final MethodHandle getSavedData;
        private final MethodHandle seasonCycleTicks;
        private final Object seasonsFactory;
        private final Class<?> seasonSavedDataClass;

        static Bridge get() {
            if (disabled) {
                return null;
            }
            Bridge cached = instance;
            if (cached != null) {
                return cached;
            }
            if (!ModList.get().isLoaded(MOD_SERENE_SEASONS)) {
                return null;
            }
            try {
                instance = new Bridge();
                return instance;
            } catch (Throwable t) {
                disabled = true;
                DimBlend.LOGGER.warn(
                        "[multimeter] 绑定 Serene Seasons 失败，日历将保持隐藏（本次启动不再重试）", t);
                return null;
            }
        }

        private Bridge() throws ReflectiveOperationException {
            MethodHandles.Lookup lookup = MethodHandles.lookup();
            ClassLoader loader = MultimeterSeasonSync.class.getClassLoader();

            Class<?> modConfigClass = Class.forName("sereneseasons.init.ModConfig", false, loader);
            Class<?> seasonsConfigClass = Class.forName("sereneseasons.config.SeasonsConfig", false, loader);
            Class<?> seasonHelperClass = Class.forName("sereneseasons.api.season.SeasonHelper", false, loader);
            Class<?> seasonStateClass = Class.forName("sereneseasons.api.season.ISeasonState", false, loader);
            seasonSavedDataClass = Class.forName("sereneseasons.season.SeasonSavedData", false, loader);

            seasonsConfig = lookup.findStaticGetter(modConfigClass, "seasons", seasonsConfigClass);
            isDimensionWhitelisted = lookup.findVirtual(seasonsConfigClass, "isDimensionWhitelisted",
                    MethodType.methodType(boolean.class, ResourceKey.class));
            dayDuration = lookup.findGetter(seasonsConfigClass, "dayDuration", int.class);
            subSeasonDuration = lookup.findGetter(seasonsConfigClass, "subSeasonDuration", int.class);

            getSeasonState = lookup.findStatic(seasonHelperClass, "getSeasonState",
                    MethodType.methodType(seasonStateClass, Level.class));
            getSeasonCycleTicks = lookup.findVirtual(seasonStateClass, "getSeasonCycleTicks",
                    MethodType.methodType(int.class));
            getSubSeasonDuration = lookup.findVirtual(seasonStateClass, "getSubSeasonDuration",
                    MethodType.methodType(int.class));
            usesTropicalSeasons = lookup.findStatic(seasonHelperClass, "usesTropicalSeasons",
                    MethodType.methodType(boolean.class, Holder.class));

            // 只读探查：DimensionDataStorage#get 读盘/读缓存，绝不 computeIfAbsent。
            // factory 的 constructor 永远不会被 get 调用，给一个立刻失败的 supplier 即可。
            MethodHandle load = lookup.findStatic(seasonSavedDataClass, "load",
                    MethodType.methodType(seasonSavedDataClass, CompoundTag.class, HolderLookup.Provider.class));
            Supplier<SavedData> neverConstructed = () -> {
                throw new IllegalStateException("read-only probe must not construct SeasonSavedData");
            };
            BiFunction<CompoundTag, HolderLookup.Provider, SavedData> deserializer = (tag, registries) -> {
                try {
                    return (SavedData) load.invokeWithArguments(tag, registries);
                } catch (Throwable t) {
                    throw new IllegalStateException("SeasonSavedData 反序列化失败", t);
                }
            };
            MethodHandle factoryConstructor = lookup.findConstructor(SavedData.Factory.class,
                    MethodType.methodType(void.class, Supplier.class, BiFunction.class, DataFixTypes.class));
            try {
                seasonsFactory = factoryConstructor.invoke(neverConstructed, deserializer, DataFixTypes.LEVEL);
            } catch (Throwable t) {
                throw new ReflectiveOperationException("构造 SavedData.Factory 失败", t);
            }

            getSavedData = lookup.findVirtual(DimensionDataStorage.class, "get",
                    MethodType.methodType(SavedData.class, SavedData.Factory.class, String.class));
            seasonCycleTicks = lookup.findGetter(seasonSavedDataClass, "seasonCycleTicks", int.class);
        }

        /**
         * 玩家维度白名单 → 读它；否则读既存 {@code seasons} 数据；都没有 → 回退主世界。
         * 主世界也读不到时返回 {@link Clock#INVALID}（日历隐藏）。
         */
        Clock resolveClock(MinecraftServer server, ServerLevel level) {
            Boolean whitelisted = isWhitelisted(level.dimension());
            if (whitelisted == null) {
                return Clock.INVALID;
            }
            Integer probed = whitelisted ? null : probeCycleTicks(level);
            boolean playerDimensionActive = whitelisted || probed != null;
            MultimeterCalendarRules.SeasonSource source =
                    MultimeterCalendarRules.selectSource(playerDimensionActive);
            if (source == MultimeterCalendarRules.SeasonSource.PLAYER_DIMENSION) {
                return whitelisted ? readClock(level) : Clock.of(probed, subSeasonDuration());
            }

            ServerLevel overworld = server.overworld();
            Boolean overworldWhitelisted = isWhitelisted(overworld.dimension());
            if (overworldWhitelisted == null) {
                return Clock.INVALID;
            }
            if (overworldWhitelisted) {
                return readClock(overworld);
            }
            Integer overworldTicks = probeCycleTicks(overworld);
            return overworldTicks == null ? Clock.INVALID : Clock.of(overworldTicks, subSeasonDuration());
        }

        /** {@code ModConfig.seasons.isDimensionWhitelisted(dim)}；配置尚未加载时返回 null。 */
        private Boolean isWhitelisted(ResourceKey<Level> dimension) {
            try {
                Object config = seasonsConfig.invokeWithArguments();
                if (config == null) {
                    return null;
                }
                return (boolean) isDimensionWhitelisted.invokeWithArguments(config, dimension);
            } catch (Throwable t) {
                readFailure("[multimeter] 读取 Serene Seasons 维度白名单失败", t);
                return null;
            }
        }

        /** 白名单维度走 Serene Seasons 自己的服务端季节状态。 */
        private Clock readClock(ServerLevel level) {
            try {
                Object state = getSeasonState.invokeWithArguments(level);
                if (state == null) {
                    return Clock.INVALID;
                }
                int ticks = (int) getSeasonCycleTicks.invokeWithArguments(state);
                int duration = (int) getSubSeasonDuration.invokeWithArguments(state);
                return Clock.of(ticks, duration);
            } catch (Throwable t) {
                readFailure("[multimeter] 读取 Serene Seasons 季节状态失败", t);
                return Clock.INVALID;
            }
        }

        /**
         * 非白名单维度的只读探查：该维度已有 {@code seasons.dat}/{@code SeasonSavedData}
         * 才返回 tick，否则 null（表示"没有真实数据"，交给主世界回退）。
         */
        private Integer probeCycleTicks(ServerLevel level) {
            try {
                DimensionDataStorage storage = level.getChunkSource().getDataStorage();
                Object data = getSavedData.invokeWithArguments(storage, seasonsFactory, SEASONS_DATA_ID);
                if (!seasonSavedDataClass.isInstance(data)) {
                    return null;
                }
                return (int) seasonCycleTicks.invokeWithArguments(data);
            } catch (Throwable t) {
                readFailure("[multimeter] 只读探查 Serene Seasons 维度数据失败", t);
                return null;
            }
        }

        /** {@code ModConfig.seasons.dayDuration * subSeasonDuration}；非法配置返回 0。 */
        private int subSeasonDuration() {
            try {
                Object config = seasonsConfig.invokeWithArguments();
                if (config == null) {
                    return 0;
                }
                int day = (int) dayDuration.invokeWithArguments(config);
                int seasons = (int) subSeasonDuration.invokeWithArguments(config);
                long total = (long) day * seasons;
                return total > 0L && total <= Integer.MAX_VALUE ? (int) total : 0;
            } catch (Throwable t) {
                readFailure("[multimeter] 读取 Serene Seasons 子季节时长失败", t);
                return 0;
            }
        }

        /** 玩家真实世界位置的群系是否属于热带；投影失败退回原始坐标。 */
        Boolean usesTropicalSeasons(ServerLevel level, ServerPlayer player) {
            try {
                return (boolean) usesTropicalSeasons.invokeWithArguments(
                        level.getBiome(realBlockPos(level, player)));
            } catch (Throwable t) {
                readFailure("[multimeter] 读取热带群系判定失败", t);
                return null;
            }
        }

        private static BlockPos realBlockPos(ServerLevel level, ServerPlayer player) {
            Vec3 position = player.position();
            if (ModList.get().isLoaded(MOD_SABLE) && !sableProjectionFailed) {
                try {
                    position = SableWorldPosition.project(level, position);
                } catch (Throwable t) {
                    sableProjectionFailed = true;
                    DimBlend.LOGGER.warn(
                            "[multimeter] Sable 子层级坐标投影失败，改按玩家原始坐标读取群系", t);
                }
            }
            return BlockPos.containing(position);
        }

        /**
         * 运行期读失败只影响本次读数（隐藏日历、下一 tick 重试），日志限频一次；
         * 与绑定失败（永久停用）分开，避免一次瞬时异常让整个会话都不再尝试。
         */
        private static void readFailure(String message, Throwable cause) {
            if (!readFailureLogged) {
                readFailureLogged = true;
                DimBlend.LOGGER.warn(message + "，日历本次隐藏（后续 tick 仍会重试）", cause);
            }
        }
    }
}
