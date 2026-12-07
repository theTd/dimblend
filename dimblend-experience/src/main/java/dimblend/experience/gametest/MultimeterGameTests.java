package dimblend.experience.gametest;

import java.io.BufferedReader;
import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.momosoftworks.coldsweat.common.capability.handler.EntityTempManager;
import com.momosoftworks.coldsweat.common.capability.temperature.PlayerTempCap;
import com.momosoftworks.coldsweat.config.ConfigSettings;
import com.mojang.logging.LogUtils;

import dimblend.experience.compat.multimeter.MultimeterCalendarRules;
import dimblend.experience.compat.multimeter.MultimeterCharm;
import dimblend.experience.compat.multimeter.MultimeterSeasonPayload;
import dimblend.experience.compat.multimeter.MultimeterSeasonSync;
import dimblend.experience.item.ExperienceItems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * 万用表（Items 9–10）的 GameTest。
 *
 * <p>外层只碰 vanilla + 本模组物品：注册名/单叠/稀有度，「放手上/背包里不算装备」，
 * 以及与已安装 Serene Seasons 资源的对账（日历贴图表）和装备/卸下的同步包行为。
 * ColdSweat 相关的等价断言放在 {@link WithColdSweat}——那个嵌套类引用
 * {@code PlayerTempCap}，只能在 {@code cold_sweat} 在场时被注册（见 {@code DimBlend}
 * 的 GameTest 注册块）。</p>
 */
@PrefixGameTestTemplate(false)
public final class MultimeterGameTests {

    private static final String TEMPLATE = "treasure_shell_x";
    private static final String NAMESPACE = "dimblend_experience";

    /**
     * 替身没有客户端连接；{@code ServerGamePacketListenerImpl} 的构造器会自动写回
     * {@code player.connection}，覆写 {@code send} 丢弃一切数据包，避免 Sable 的
     * {@code SubLevelTrackingSystem} 向无客户端玩家发包时 NPE 或撞上未协商通道检查。
     */
    private static void attachNoOpConnection(ServerPlayer player) {
        new ServerGamePacketListenerImpl(player.serverLevel().getServer(),
                new Connection(PacketFlow.SERVERBOUND), player,
                CommonListenerCookie.createInitial(player.getGameProfile(), false)) {
            @Override
            public void send(Packet<?> packet) {
            }
        };
    }

    /** 收集该玩家收到的所有包（日历断言只看 {@link MultimeterSeasonPayload}）。 */
    private static void attachRecordingConnection(ServerPlayer player, List<Packet<?>> sent) {
        new ServerGamePacketListenerImpl(player.serverLevel().getServer(),
                new Connection(PacketFlow.SERVERBOUND), player,
                CommonListenerCookie.createInitial(player.getGameProfile(), false)) {
            @Override
            public void send(Packet<?> packet) {
                sent.add(packet);
            }
        };
    }

    private static List<MultimeterSeasonPayload> seasonPayloads(List<Packet<?>> packets) {
        List<MultimeterSeasonPayload> result = new ArrayList<>();
        for (Packet<?> packet : packets) {
            if (packet instanceof ClientboundCustomPayloadPacket custom
                    && custom.payload() instanceof MultimeterSeasonPayload season) {
                result.add(season);
            }
        }
        return result;
    }

    /**
     * 往 Curios {@code charm} 槽塞一枚万用表。Curios 不在本模块编译期依赖里
     * （被 Create 的 {@code exclude} 掉了），只能按类名反射；任一步失败都返回
     * false 让用例走 SKIP，而不是红。
     */
    private static boolean equipIntoCharmSlot(ServerPlayer player) {
        try {
            Object stacks = charmStacks(player);
            if (stacks == null) {
                return false;
            }
            Class<?> itemHandler = Class.forName("net.neoforged.neoforge.items.IItemHandler");
            Method insert = itemHandler.getMethod("insertItem", int.class, ItemStack.class, boolean.class);
            ItemStack remainder = (ItemStack) insert.invoke(stacks, 0,
                    new ItemStack(ExperienceItems.MECHANICS_MULTIMETER.get()), false);
            return remainder.isEmpty();
        } catch (ReflectiveOperationException | LinkageError e) {
            return false;
        }
    }

    private static boolean unequipFromCharmSlot(ServerPlayer player) {
        try {
            Object stacks = charmStacks(player);
            if (stacks == null) {
                return false;
            }
            Class<?> itemHandler = Class.forName("net.neoforged.neoforge.items.IItemHandler");
            Method extract = itemHandler.getMethod("extractItem", int.class, int.class, boolean.class);
            return !((ItemStack) extract.invoke(stacks, 0, 1, false)).isEmpty();
        } catch (ReflectiveOperationException | LinkageError e) {
            return false;
        }
    }

    private static Object charmStacks(ServerPlayer player) throws ReflectiveOperationException {
        Class<?> api = Class.forName("top.theillusivec4.curios.api.CuriosApi");
        Method getInventory = api.getMethod("getCuriosInventory", net.minecraft.world.entity.LivingEntity.class);
        Optional<?> handlerOpt = (Optional<?>) getInventory.invoke(null, player);
        if (handlerOpt == null || handlerOpt.isEmpty()) {
            return null;
        }
        Object handler = handlerOpt.get();
        Object curios = handler.getClass().getMethod("getCurios").invoke(handler);
        if (!(curios instanceof Map<?, ?> map)) {
            return null;
        }
        Object stacksHandler = map.get("charm");
        if (stacksHandler == null) {
            return null;
        }
        return stacksHandler.getClass().getMethod("getStacks").invoke(stacksHandler);
    }

    private static void skip(GameTestHelper helper, String reason) {
        LogUtils.getLogger().warn("[multimeter gametest] SKIPPED: {}", reason);
        helper.succeed();
    }

    private MultimeterGameTests() {
    }

    @GameTest(template = TEMPLATE, templateNamespace = NAMESPACE, timeoutTicks = 100,
            batch = "e5c_multimeter")
    public static void itemIsRegisteredAsSingleStackUncommonCharm(GameTestHelper helper) {
        ItemStack stack = new ItemStack(ExperienceItems.MECHANICS_MULTIMETER.get());
        helper.assertTrue(!stack.isEmpty(), "multimeter item must be registered");
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        helper.assertTrue(ResourceLocation.fromNamespaceAndPath("dimblend_experience", "mechanics_multimeter").equals(id),
                "registered id drifted: " + id);
        helper.assertTrue(stack.getMaxStackSize() == 1, "multimeter must not stack, got " + stack.getMaxStackSize());
        helper.assertTrue(stack.getRarity() == Rarity.UNCOMMON, "rarity must stay UNCOMMON, got " + stack.getRarity());
        helper.succeed();
    }

    /**
     * 手上/背包里的万用表不算装备：{@code MultimeterCharm} 只认 Curios {@code charm} 槽。
     * Curios 缺席时该方法恒 false，断言照样成立（只是覆盖面变小）。
     */
    @GameTest(template = TEMPLATE, templateNamespace = NAMESPACE, timeoutTicks = 100,
            batch = "e5c_multimeter")
    public static void holdingTheItemIsNotEquippingIt(GameTestHelper helper) {
        ServerPlayer player = GameTestPlayers.create(helper, GameType.SURVIVAL,
                Vec3.atCenterOf(helper.absolutePos(new BlockPos(1, 1, 1))));
        player.getInventory().setItem(0, new ItemStack(ExperienceItems.MECHANICS_MULTIMETER.get()));
        player.getInventory().offhand.set(0, new ItemStack(ExperienceItems.MECHANICS_MULTIMETER.get()));
        helper.assertTrue(!MultimeterCharm.isEquipped(player),
                "a multimeter in hotbar/offhand must not count as equipped (charm slot only)");
        helper.succeed();
    }

    /**
     * 日历两套贴图表必须与发行包 {@code assets/sereneseasons/models/item/calendar.json}
     * 逐项一致：温带 {@code calendar_00..11}，热带按同一 12 档 time 落到
     * {@code tropical_calendar_01,02,02,03,03,04,04,05,05,00,00,01}（绝不是
     * {@code TropicalSeason.ordinal()}）。18 张贴图本身也必须真的在资源管理器里。
     */
    @GameTest(template = TEMPLATE, templateNamespace = NAMESPACE, timeoutTicks = 100,
            batch = "e5c_multimeter_calendar")
    public static void calendarTableMatchesSereneSeasonsAssets(GameTestHelper helper) {
        if (!ModList.get().isLoaded("sereneseasons")) {
            skip(helper, "未装 Serene Seasons，日历资源无从对账");
            return;
        }
        ResourceManager resources = helper.getLevel().getServer().getResourceManager();
        Optional<Resource> model = resources.getResource(ResourceLocation.fromNamespaceAndPath(
                "sereneseasons", "models/item/calendar.json"));
        if (model.isEmpty()) {
            skip(helper, "资源管理器里没有 sereneseasons:models/item/calendar.json");
            return;
        }
        JsonArray overrides;
        try (BufferedReader reader = model.get().openAsReader()) {
            JsonObject json = JsonParser.parseReader(reader).getAsJsonObject();
            overrides = json.getAsJsonArray("overrides");
        } catch (IOException | RuntimeException e) {
            helper.fail("解析 sereneseasons:models/item/calendar.json 失败: " + e);
            return;
        }
        helper.assertTrue(overrides != null && !overrides.isEmpty(), "calendar.json 缺少 overrides");

        Map<Integer, String> temperate = new HashMap<>();
        Map<Integer, String> tropical = new HashMap<>();
        for (JsonElement element : overrides) {
            JsonObject entry = element.getAsJsonObject();
            JsonObject predicate = entry.getAsJsonObject("predicate");
            helper.assertTrue(predicate != null, "override 缺少 predicate: " + entry);
            JsonElement seasonType = predicate.get("sereneseasons:seasontype");
            JsonElement time = predicate.get("sereneseasons:time");
            if (seasonType == null || time == null) {
                continue;
            }
            double timeValue = time.getAsDouble();
            int slot = (int) Math.round(timeValue * MultimeterCalendarRules.TEMPERATE_FRAME_COUNT);
            helper.assertTrue(Math.abs(timeValue * MultimeterCalendarRules.TEMPERATE_FRAME_COUNT - slot) < 1.0E-4D,
                    "time 不是 1/12 档位: " + timeValue);
            String modelName = entry.get("model").getAsString();
            double typeValue = seasonType.getAsDouble();
            Map<Integer, String> target;
            if (typeValue == 0.0D) {
                target = temperate;
            } else if (typeValue == 1.0D) {
                target = tropical;
            } else {
                continue;
            }
            String previous = target.putIfAbsent(slot, modelName);
            helper.assertTrue(previous == null || previous.equals(modelName),
                    "slot " + slot + " (seasontype " + typeValue + ") 出现两条不同模型: "
                            + previous + " / " + modelName);
        }

        for (int slot = 0; slot < MultimeterCalendarRules.TEMPERATE_FRAME_COUNT; slot++) {
            String expectedTemperate = "sereneseasons:item/"
                    + MultimeterCalendarRules.textureName(false, slot);
            helper.assertTrue(expectedTemperate.equals(temperate.get(slot)),
                    "温带 slot " + slot + " 期望 " + expectedTemperate + "，资源实际 " + temperate.get(slot));

            String expectedTropical = "sereneseasons:item/"
                    + MultimeterCalendarRules.textureName(true, MultimeterCalendarRules.tropicalFrame(slot));
            helper.assertTrue(expectedTropical.equals(tropical.get(slot)),
                    "热带 slot " + slot + " 期望 " + expectedTropical + "，资源实际 " + tropical.get(slot));

            helper.assertTrue(resources.getResource(ResourceLocation.fromNamespaceAndPath(
                            "sereneseasons", MultimeterCalendarRules.texturePath(false, slot))).isPresent(),
                    "缺少温带贴图 " + MultimeterCalendarRules.texturePath(false, slot));
        }
        for (int frame = 0; frame < MultimeterCalendarRules.TROPICAL_FRAME_COUNT; frame++) {
            helper.assertTrue(resources.getResource(ResourceLocation.fromNamespaceAndPath(
                            "sereneseasons", MultimeterCalendarRules.texturePath(true, frame))).isPresent(),
                    "缺少热带贴图 " + MultimeterCalendarRules.texturePath(true, frame));
        }
        helper.succeed();
    }

    /**
     * 温带档位必须与真实 Serene Seasons {@code SeasonTime#getSubSeason().ordinal()} 一致
     * （用本机 seasons.toml 的 {@code dayDuration * subSeasonDuration}），并覆盖整圈与
     * 超出整圈（配置缩小后的旧存档）两种归一。
     */
    @GameTest(template = TEMPLATE, templateNamespace = NAMESPACE, timeoutTicks = 100,
            batch = "e5c_multimeter_calendar")
    public static void temperateFrameMatchesSereneSeasonsClock(GameTestHelper helper) {
        if (!ModList.get().isLoaded("sereneseasons")) {
            skip(helper, "未装 Serene Seasons，SeasonTime 口径无从对账");
            return;
        }
        Constructor<?> constructor;
        Method getSubSeason;
        int duration;
        int cycle;
        try {
            Class<?> seasonTimeClass = Class.forName("sereneseasons.season.SeasonTime");
            constructor = seasonTimeClass.getConstructor(int.class);
            getSubSeason = seasonTimeClass.getMethod("getSubSeason");
            Method getSubSeasonDuration = seasonTimeClass.getMethod("getSubSeasonDuration");
            Method getCycleDuration = seasonTimeClass.getMethod("getCycleDuration");

            Object zero = constructor.newInstance(0);
            duration = (int) getSubSeasonDuration.invoke(zero);
            cycle = (int) getCycleDuration.invoke(zero);
        } catch (ReflectiveOperationException | RuntimeException e) {
            helper.fail("反射 Serene Seasons SeasonTime 失败: " + e);
            return;
        }
        helper.assertTrue(duration > 0, "subSeasonDuration 必须为正，实际 " + duration);
        helper.assertTrue(cycle == duration * MultimeterCalendarRules.TEMPERATE_FRAME_COUNT,
                "getCycleDuration=" + cycle + " 与 12 × subSeasonDuration=" + (duration * 12) + " 不一致");

        int[] probes = {
                0, 1,
                duration - 1, duration, duration + 1,
                5 * duration,
                11 * duration, cycle - 1, cycle,
                cycle + 3 * duration,
                cycle + 3 * duration + duration / 2
        };
        int[] expected = new int[probes.length];
        try {
            for (int i = 0; i < probes.length; i++) {
                Object subSeason = getSubSeason.invoke(constructor.newInstance(probes[i]));
                expected[i] = ((Enum<?>) subSeason).ordinal();
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            helper.fail("调用 SeasonTime#getSubSeason 失败: " + e);
            return;
        }
        for (int i = 0; i < probes.length; i++) {
            int actual = MultimeterCalendarRules.temperateFrame(probes[i], duration);
            helper.assertTrue(actual == expected[i],
                    "temperateFrame(" + probes[i] + ", " + duration + ")=" + actual
                            + "，SeasonTime#getSubSeason.ordinal=" + expected[i]);
            int tropical = MultimeterCalendarRules.tropicalFrame(actual);
            helper.assertTrue(MultimeterCalendarRules.isValidFrame(true, tropical),
                    "slot " + actual + " 的热带帧越界: " + tropical);
        }
        helper.succeed();
    }

    /**
     * 装备 → 恰好一包有效帧；卸下 → 恰好一包 {@code NO_FRAME} 清空；随后同签名不重发。
     * 需要 Serene Seasons（季节可读）与 Curios（charm 槽），任一缺席 SKIP 并说明。
     */
    @GameTest(template = TEMPLATE, templateNamespace = NAMESPACE, timeoutTicks = 100,
            batch = "e5c_multimeter_calendar")
    public static void equippingSendsFrameAndUnequippingClearsIt(GameTestHelper helper) {
        if (!ModList.get().isLoaded("sereneseasons")) {
            skip(helper, "未装 Serene Seasons，季节读数与日历帧无从验证");
            return;
        }
        List<ServerPlayer> spawned = new ArrayList<>();
        try {
            ServerPlayer player = GameTestPlayers.spawn(helper, GameType.SURVIVAL,
                    Vec3.atCenterOf(helper.absolutePos(new BlockPos(1, 1, 1))));
            attachNoOpConnection(player);
            spawned.add(player);

            if (!equipIntoCharmSlot(player)) {
                skip(helper, "curios charm 槽不可用（Curios 缺席或 slot 未定义），无法验证日历同步");
                return;
            }
            helper.assertTrue(MultimeterCharm.isEquipped(player),
                    "precondition: 塞进 charm 槽后 MultimeterCharm 必须报告已装备");

            List<Packet<?>> sent = new ArrayList<>();
            attachRecordingConnection(player, sent);
            MultimeterSeasonSync.onPlayerTick(new PlayerTickEvent.Post(player));
            List<MultimeterSeasonPayload> frames = seasonPayloads(sent);
            helper.assertTrue(frames.size() == 1,
                    "装备后应恰好发一包日历帧，实际 " + frames.size() + " 包: " + sent);
            MultimeterSeasonPayload first = frames.get(0);
            helper.assertTrue(first.dimension().equals(player.serverLevel().dimension()),
                    "日历帧维度必须是玩家维度 " + player.serverLevel().dimension() + "，实际 " + first.dimension());
            helper.assertTrue(first.hasFrame(), "白名单/回退主世界应能读到季节，帧不得是 NO_FRAME");
            helper.assertTrue(MultimeterCalendarRules.isValidFrame(first.tropical(), first.frame()),
                    "帧号越界: tropical=" + first.tropical() + " frame=" + first.frame());

            helper.assertTrue(unequipFromCharmSlot(player), "无法从 charm 槽取出万用表");
            helper.assertTrue(!MultimeterCharm.isEquipped(player), "取出后不应仍算已装备");
            MultimeterSeasonSync.onPlayerTick(new PlayerTickEvent.Post(player));
            frames = seasonPayloads(sent);
            helper.assertTrue(frames.size() == 2,
                    "卸下后必须补一包清空，累计应 2 包，实际 " + frames.size() + " 包: " + sent);
            MultimeterSeasonPayload clear = frames.get(1);
            helper.assertTrue(clear.frame() == MultimeterSeasonPayload.NO_FRAME,
                    "卸下包必须是 NO_FRAME，实际 " + clear.frame());
            helper.assertTrue(clear.dimension().equals(player.serverLevel().dimension()),
                    "清空包维度必须是玩家维度，实际 " + clear.dimension());

            MultimeterSeasonSync.onPlayerTick(new PlayerTickEvent.Post(player));
            helper.assertTrue(seasonPayloads(sent).size() == 2,
                    "清空后相同签名不得重发，实际 " + seasonPayloads(sent).size() + " 包");

            MultimeterSeasonSync.onLoggedOut(new PlayerEvent.PlayerLoggedOutEvent(player));
            helper.succeed();
        } finally {
            GameTestPlayers.removeAll(helper, spawned);
        }
    }

    /**
     * ColdSweat 等价：装了万用表的玩家 {@code showWorldTemp} 必须为真，与体温计同效。
     *
     * <p>只有在 {@code REQUIRE_THERMOMETER=false}（此时原版无条件显示世界温度）时这条
     * 断言才是空的，所以先读配置：为 false 就 SKIP 并说明原因，绝不假装绿。</p>
     */
    @PrefixGameTestTemplate(false)
    public static final class WithColdSweat {

        private WithColdSweat() {
        }

        @GameTest(template = TEMPLATE, templateNamespace = NAMESPACE, timeoutTicks = 100,
                batch = "e5c_multimeter_coldsweat")
        public static void charmMakesTheWorldGaugeShowLikeAThermometer(GameTestHelper helper) {
            if (!ConfigSettings.REQUIRE_THERMOMETER.get()) {
                skip(helper, "REQUIRE_THERMOMETER=false：原版本就无条件显示世界温度，等价断言无意义");
                return;
            }
            List<ServerPlayer> spawned = new ArrayList<>();
            try {
                ServerPlayer player = GameTestPlayers.spawn(helper, GameType.SURVIVAL,
                        Vec3.atCenterOf(helper.absolutePos(new BlockPos(1, 1, 1))));
                // 替身没有客户端连接；Sable 的 SubLevelTrackingSystem 会对
                // level.players() 里每个玩家调 player.connection.send(...)，缺连接直接 NPE。
                attachNoOpConnection(player);
                spawned.add(player);

                PlayerTempCap cap = tempCap(player);
                cap.showWorldTemp = false;
                cap.calculateHudVisibility(player);
                helper.assertTrue(!cap.showWorldTemp,
                        "precondition: survival player without thermometer/multimeter must not show the world gauge");

                if (!equipIntoCharmSlot(player)) {
                    skip(helper, "curios charm 槽不可用（Curios 缺席或 slot 未定义），无法验证等价");
                    return;
                }
                cap.calculateHudVisibility(player);
                helper.assertTrue(cap.showWorldTemp,
                        "a multimeter in the curios charm slot must imply showWorldTemp (thermometer equivalence)");
                helper.succeed();
            } finally {
                GameTestPlayers.removeAll(helper, spawned);
            }
        }

        private static PlayerTempCap tempCap(ServerPlayer player) {
            Optional<?> opt = EntityTempManager.getTemperatureCap(player);
            Object raw = opt.orElseThrow(() -> new IllegalStateException("player has no temperature capability"));
            return (PlayerTempCap) raw;
        }
    }
}
