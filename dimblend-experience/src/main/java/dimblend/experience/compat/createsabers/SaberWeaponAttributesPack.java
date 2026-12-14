package dimblend.experience.compat.createsabers;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

import net.minecraft.network.chat.Component;
import net.minecraft.server.packs.PackLocationInfo;
import net.minecraft.server.packs.PackSelectionConfig;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.PathPackResources;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackSource;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.event.AddPackFindersEvent;
import net.neoforged.neoforgespi.language.IModFileInfo;

/**
 * 把 {@code saber_weapon_attributes} 作为内置<b>服务端数据包</b>塞到最高优先级：
 * 我们的 {@code data/create_sabers/weapon_attributes/saber_active.json} 与
 * {@code double_saber_active.json} 只把三段/两段攻击的 {@code swing_sound} 换成
 * {@code dimblend_experience:saber_swing_1/2/3}（q4_hit_sfx = NEW），
 * 其余字段（射程、双手、姿态、命中盒、伤害倍率、角度、上挥、动画）逐字照抄原包。
 *
 * <h2>优先级契约（P1-4，已按 1.21.1 源码逐条核对）</h2>
 * <p>本包的生命周期全部由下面三个 {@code PackSelectionConfig} 位与注册时机决定，
 * 改任何一个都会破坏「永远压过 create_sabers」这条承诺：</p>
 * <ol>
 *   <li><b>{@code required = true}</b>：不需要玩家在数据包界面勾选。
 *       {@code PackRepository#rebuildSelected} 对每个 {@code isRequired()} 且不在选择列表里的包
 *       都会重新 {@code insert(...)}（源码 85-90 行），所以
 *       <b>新建世界、老存档（{@code level.dat} 里没记过这个 id）、专用服务器</b>三种情形
 *       都会在每次启动时把这个包补回选择列表——不依赖「玩家上次手工启用过」。</li>
 *   <li><b>{@code fixedPosition = true} + {@link Pack.Position#TOP}</b>：
 *       钉在包栈顶端（{@code Pack.Position#insert(..., flipPosition=false)} 跳过尾部固定 TOP 区后插入），
 *       数据包界面里<b>不能拖动、不能关掉</b>（固定位的条目是不可跨越的屏障）。
 *       注意界面的上下关系是反的：{@code PackSelectionModel} 用
 *       {@code Collections.reverse(repository.getSelectedPacks())} 建列表，
 *       所以<b>列表最上面那行 = {@code selected} 的最后一个元素</b>，
 *       而 {@code FallbackResourceManager} 解析资源时又是从 {@code fallbacks} 末尾往前找
 *       （{@code MultiPackResourceManager} 按 {@code selected} 顺序 push）
 *       ——{@code selected} 里<b>越靠后优先级越高</b>。</li>
 *   <li><b>注册时机在 {@code mod_data} 之后</b>：NeoForge 先建 {@code mod_data}
 *       （{@code ResourcePackLoader#makePack}，{@code PackSelectionConfig(true, TOP, false)}，
 *       各模组 jar 是它的 hidden children），<b>然后</b>才
 *       {@code ModLoader.postEvent(new AddPackFindersEvent(...))}（同文件 74 行）。
 *       {@code rebuildSelected} 按 {@code available}（{@code LinkedHashMap}，即 source 登记顺序）
 *       逐个把 required 但不在列表里的包<b>追加到尾部</b>（源码 85-90 行），
 *       于是我们这份排在 {@code mod_data} 之后 = 在 {@code selected} 里更靠后 = 同路径解析时后者让位。</li>
 * </ol>
 *
 * <p><b>净效果</b>：{@code data/create_sabers/weapon_attributes/*.json} 这两个路径正常情况下
 * 由本包提供，不会掉回 {@code create_sabers} jar 里的 {@code bettercombat:claymore_*} 挥砍声；
 * 新建世界、老存档（{@code level.dat} 没记过这个 id）与专用服务器都一样。</p>
 *
 * <p><b>有意的例外（不去抢的边界）</b>：管理员事后显式启用的数据包<b>可以</b>压过本包，
 * 但我们自己不为此加任何 mixin 去打架。{@code DataPackCommand} 的 enable 有几个落位分支，
 * 最常被拿来覆盖的两条结果并不一样（源码 73、110 行）：</p>
 * <ul>
 *   <li>不带位置的 {@code /datapack enable &lt;pack&gt;}：走
 *       {@code pack.getDefaultPosition().insert(list, pack, Pack::selectionConfig, false)}，
 *       即按被启用包自己的 {@code defaultPosition} 落位。对 {@code TOP} 而言，
 *       {@code Position.insert}（{@code Pack.java} 170-180 行）是从 {@code selected} 尾部<b>倒着</b>扫，
 *       跳过连续「{@code fixedPosition = true} 且 {@code defaultPosition = TOP}」的条目，
 *       再在<b>第一个不是固定 TOP 的条目之后</b>（{@code i + 1}）插入。
 *       <b>注意这个「连续」是必要条件</b>：只有当本包<b>位于 {@code selected} 尾部那段连续固定 TOP 区里</b>
 *       才会被跳过、命令也只插到本包<b>前面</b>；一旦本包后面还有任何非固定 TOP 的条目
 *       （别的模组的非固定包、或管理员先前用 {@code last} 追加过的包），倒扫会在那个条目处停下，
 *       新包插在<b>它之后</b>，于是照样排在本包<b>后面</b>、优先级高于本包。
 *       换言之这条命令保不住本包的优先级是<b>有前提的</b>，不是无条件成立。</li>
 *   <li>{@code /datapack enable &lt;pack&gt; last}：走 {@code List::add}，直接追加到
 *       {@code selected} 尾部，于是该包比本包更靠后、优先级更高——这才是那个口子。</li>
 * </ul>
 * <p>这是刻意留的：世界作者要改光剑的挥砍声，用 {@code last}（或 {@code after} 到本包之后）
 * 覆盖是<b>正当需求</b>，拦下来只会制造「改不动、还查不出为什么」的黑箱。
 * 本包只声明那两个 JSON 路径，其余 {@code data/} 内容（包括 {@code create_sabers}
 * 自己的配方、掉落表）一概不碰。</p>
 *
 * <p><b>为什么必须独立数据包而不是直接往 {@code data/} 根下放文件</b>：多个模组包里出现
 * 同一个 {@code data/&lt;ns&gt;/…} 路径时只有一份生效，而模组自带数据包（NeoForge 的
 * "mod_data"）的优先级取决于 mod 加载顺序——直接把同名文件放本模块的 {@code data/} 里会变成
 * 「谁先加载谁说了算」的掷骰子。独立包 + {@code fixedPosition} 才把这条路径变成确定的。</p>
 *
 * <p><b>为什么不用 {@code "parent": "bettercombat:claymore"}</b>：Better Combat 2.3.2 的
 * {@code claymore.json} 是 {@code range_bonus: 0.25}，而 {@code create_sabers} 2.0.1 的
 * {@code saber_active.json} 是 {@code range_bonus: 0}。用 parent 继承会把光剑的触及距离偷偷
 * 加长 0.25 格——那是行为改动，不在本需求范围内。所以这里写完整显式 {@code attributes}，
 * 只替换 {@code swing_sound} 三个对象。</p>
 *
 * <p><b>为什么挂在 common 的 {@code DimBlend} 构造器而不是客户端入口</b>：专用服务器同样要
 * 发 {@code AddPackFindersEvent(SERVER_DATA)}，只有挂在 mod 总线的公共入口上才能在服务端生效
 * （光剑的挥砍声由服务端 {@code SoundHelper#playSound} 广播给周围玩家）。
 * 本类同时要求 {@code create_sabers} 与 {@code bettercombat} 都在场：缺席时连包都不注册，
 * 免得在不需要它的整合包里多出一个空转的数据包。</p>
 *
 * <p><b>{@code pack.mcmeta} 的 {@code pack_format} 必须是 48</b>（1.21.1 的 SERVER_DATA 格式）。
 * 对不上会被判 {@code INCOMPATIBLE}：required 包仍会被塞进栈里，但日志每次启动都会刷警告，
 * 且 {@code Pack.Metadata} 走的是「强制兼容」分支之外的路径。</p>
 */
public final class SaberWeaponAttributesPack {

    private static final String MOD_ID = "dimblend_experience";
    /** jar 内子目录名。 */
    public static final String PACK_PATH = "saber_weapon_attributes";
    /** 数据包界面的名字（lang 文件提供）。 */
    public static final String TITLE_KEY = "pack.dimblend_experience.saber_weapon_attributes";

    /** 挂在公共 mod 事件总线（{@code DimBlend} 构造器）上。 */
    public static void onAddPackFinders(AddPackFindersEvent event) {
        if (event.getPackType() != PackType.SERVER_DATA) {
            return;
        }
        if (!ModList.get().isLoaded("create_sabers") || !ModList.get().isLoaded("bettercombat")) {
            return;
        }

        IModFileInfo modFile = ModList.get().getModFileById(MOD_ID);
        if (modFile == null) {
            return;
        }

        Path root;
        try {
            root = modFile.getFile().findResource(PACK_PATH);
        } catch (RuntimeException missing) {
            // 旧 jar 里没有这个目录：静默跳过（挥砍声退回 bettercombat:claymore_* 与 twin_blade）。
            return;
        }
        if (root == null || !Files.isDirectory(root)) {
            return;
        }

        PackLocationInfo location = new PackLocationInfo(
                MOD_ID + ":" + PACK_PATH,
                Component.translatable(TITLE_KEY),
                PackSource.BUILT_IN,
                Optional.empty());
        Pack pack = Pack.readMetaAndCreate(
                location,
                new PathPackResources.PathResourcesSupplier(root),
                PackType.SERVER_DATA,
                new PackSelectionConfig(true, Pack.Position.TOP, true));
        if (pack == null) {
            return;
        }
        event.addRepositorySource(packConsumer -> packConsumer.accept(pack));
    }

    private SaberWeaponAttributesPack() {
    }
}
