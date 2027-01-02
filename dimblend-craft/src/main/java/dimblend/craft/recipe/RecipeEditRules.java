package dimblend.craft.recipe;

import java.util.List;
import java.util.Map;
import java.util.Set;

import net.minecraft.resources.ResourceLocation;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import com.google.common.collect.ImmutableSet;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;

/**
 * 配方编辑规则表：与 docs/配方修改需求.md 第 3 节修改总表逐行对应。
 *
 * <p>槽位编号见需求文档第 2 节（3×3 网格行优先 1-9）；
 * 「替换 / 添加」统一表示为写入对应槽位（空槽位即新增）。
 * 匹配基准已按整合包配方文件核实：</p>
 *
 * <ul>
 *   <li>蓄电池的可合成产物实为 {@code createaddition:modular_accumulator}
 *       （{@code createaddition:accumulator} 为已弃用方块，无任何配方），
 *       两个 ID 一并匹配以保持与文档一致；</li>
 *   <li>TACZ 弹药装配台配方产物是 {@code tacz:workbench_a} + custom_data，
 *       只能按配方 ID {@code tacz:ammo_workbench} 删除；</li>
 *   <li>植物油在全整合包范围内的获取配方只有 CDG 的 Create 压缩配方
 *       {@code createdieselgenerators:compacting/plant_oil}（决议 3），
 *       植物油桶无任何配方，仅作防御性删除；</li>
 *   <li>Steam 'n' Rails 自有铁轨即 {@code railways:track_*} 物品族，
 *       按产物前缀删除其合成台配方与序列组装配方（类型键
 *       {@code create:sequenced_assembly}，其产物即结果池首个产物）；
 *       原版 {@code minecraft:rail} 不受影响（其产物 ID 不以该前缀开头）。
 *       经整合包配方文件核实：该前缀产物的配方仅有 {@code minecraft:crafting_shaped}
 *      （3 条：track_coupler、两种 track_switch）与 {@code create:sequenced_assembly}
 *       两种类型；</li>
 *   <li>Propulsion 的固体燃烧器、液体燃烧器、斯特林引擎（2026-09-22 修订）
 *       均为 {@code minecraft:crafting_shaped}，按产物精确删除其合成台配方。</li>
 *   <li>铂系（2026-10-05 修订）：全整合包产出铂锭的烧炼/高炉配方只有
 *       Propulsion 的 4 条 smelting + 2 条 blasting（已逐 jar 枚举核实），
 *       Create 风扇批量熔炼走同一组配方；粉碎粗铂洗涤配方的输入物品
 *       {@code create:crushed_raw_platinum} 由 Create 本体注册；</li>
 *   <li>下界合金（2026-10-05 修订）：原版合成配方 ID 为 {@code minecraft:netherite_ingot}；
 *       合金炉（Eternal Starlight {@code eternal_starlight:alloy}）配方输入列表
 *       经其 Serializer 校验上限为 9 个，4 金锭 + 4 碎片共 8 个输入可行。</li>
 *   <li>黄铜两版并存（2026-10-31 用户新口径，取代同一天早些时候的「仅超级加热」方案）：
 *       口径原话「保留两者 不更改优先度 普通加热配方改为 8铜粒+8锌粒=1黄铜锭」。
 *       加热版 {@code create:mixing/brass_ingot} 保留，材料整段改写为 8 个铜粒 + 8 个锌粒标签、
 *       产物数量改为 1；超热版 {@code dimblend_craft:brass_ingot_from_superheated_mixing}
 *       （铜锭 + 锌锭 =&gt; x2）原样不动；两版之间不加任何排序规则。
 *       两版靠<b>材料</b>自然区分，不靠顺序：{@code BasinOperatingBlockEntity#getMatchingRecipes}
 *       按材料数降序稳定排序（16 条 vs 2 条），且 8+8 铜/锌粒的配方在只有 2 个锭时根本
 *       不满足材料条件，2 个锭的配方在只有粒时同样不满足 —— 任一条都不会被另一条遮住。
 *       注意 Create 的 {@code ProcessingRecipeParams} 用 {@code Codec.either(SIZED_FLUID_INGREDIENT,
 *       Ingredient.CODEC).listOf()} 表示 material 列表，物品 {@code Ingredient} 本身不带数量，
 *       所以「8 个」只能靠标签条目重复 8 次表达（Create 自带 {@code mixing/cardboard_pulp}
 *       就是同一标签写 4 次 = 消耗 4 个）。</li>
 *   <li>细雪熔水与火药（2026-10-10 修订）：细雪熔水配方实为 Create Fluid 的
 *       {@code fluid:mixing/powder_snow_melt}（细雪流体 {@code fluid:powder_snow}
 *       1000mB 加热 =&gt; 水 1000mB，整合包配方文件核实，Create 本体无此配方）；
 *       TACZ 火药无序合成配方 ID 为 {@code tacz:gunpowder}。新搅拌配方的硝石粉来自
 *       Eternal Starlight（{@code eternal_starlight:saltpeter_powder}）、硫磺石来自
 *       Biomes O' Plenty（{@code biomesoplenty:brimstone}，中文名「硫磺石」）；
 *       Create 搅拌配方的材料/产物列表经其 Codec 均支持物品与流体混排
 *       （ProcessingRecipeParams 核实）。</li>
 *   <li>森罗厨房石磨与哨兵机械臂切削（2026-10-14 修订）：石磨燧石磨火药为普通数据包
 *       配方 {@code kaleidoscope_cookery:millstone/gunpowder_from_flint}，按配方 ID 删除；
 *       哨兵机械臂的弹药切削配方（{@code create:cutting}，铜板 =&gt; 待加工弹壳）不在
 *       数据包中，由上游在 {@code ServerAboutToStartEvent} 按 TACZ 弹药表动态注入
 *       （通过 {@code RecipeManager.replaceRecipes} 写入，配方 ID 形如
 *       {@code sentrymechanicalarm:ammo_cutting/<弹药路径>}，数量随弹药表变化，
 *       2026-10-14 实例日志核实当前 30 条），故经 {@link RecipeEdit.ModifyRecipeFieldsByIdPrefix}
 *       前缀匹配放进 {@link #lateEdits()}，启动与 /reload 都在动态配方就绪后
 *       把材料 {@code ingredients.0.item} 改写为黄铜板 {@code create:brass_sheet}。</li>
 *   <li>列车机壳原料删除（2026-10-31 修订）：删除所有以 {@code create:railway_casing}
 *       为原料的配方，但按配方 ID 豁免列车门 {@code create:crafting/kinetics/train_door}
 *       与列车活板门 {@code create:crafting/kinetics/train_trapdoor}。
 *       经整合包配方文件逐 jar 枚举，当前以机壳为原料的配方共 9 条
 *       （Create 6.0.10 七条 + Steam 'n' Rails 0.2.0-beta.2 两条），豁免后仍删除 7 条；
 *       上游以后新增的机壳原料配方不在豁免集合内，会被自动删除，规则未命中时仍告警。</li>
 *   <li>重名物品断源与替换（2026-10-31 R12 用户逐条确认）：暮色 3 条铜粒产出配方保留、产物改成
 *       Create 铜粒（暮色铜粒不再有产出），直接引用暮色铜粒的材料改成 Create 铜粒；次元酒窖 pepsi
 *       删除唯一产出配方（带加载条件，属防御性）；森罗面粉的
 *       材料（物品与 c:flour 标签两种写法）改成 c:flours/wheat、唯一产出改成 create:wheat_flour。
 *       规则实现为「全配方 JSON 内容替换」原语（{@link RecipeEdit.ReplaceIngredient} /
 *       {@link RecipeEdit.ReplaceResultId}），与配方类型无关。</li>
 *   <li>2026-11-03 批次 M1（拆解台 / 生面团 / 疣猪兽皮 / 末影袋 / 经验泵）：
 *       暮色 4.8.3345 的 3 条特殊拆解配方按 ID 删除；森罗厨房的 8 条
 *       {@code minecraft:flour_from_*_wheat}（均为 crafting_shapeless）按产物
 *       {@code kaleidoscope_cookery:raw_dough} 删除；森罗下界 1.1.2 的 5 条以
 *       {@code kaleidoscope_nether:hoglin_hide} 为材料的配方（皮革转换、石磨、三口锅）
 *       改成 {@code cold_sweat:hoglin_hide}。末影袋只改 {@code enderstorage:ender_pouch}
 *       的 {@code key.P}，经验泵只改 {@code sophisticatedbackpacks:xp_pump_upgrade} 的
 *       槽位 2 与 8 —— 两者都<b>禁止</b>用全局材料替换：末影珍珠 / 末影之眼是全包常见材料，
 *       全局替换会波及大量无关配方。</li>
 *   <li>末影存储标准合成（2026-11-11 批次，2026-11-14 修订）：EnderStorage 2.13.0.191 的
 *       {@code enderstorage:ender_tank} 与 {@code enderstorage:ender_chest} 都由
 *       {@code codechicken.enderstorage.recipe.CreateRecipe extends ShapedRecipe} 承载
 *       （配方类型 {@code enderstorage:create_recipe}，pattern 均为 {@code BWB/OCO/BPB}，
 *       其 serializer 的 Codec 由 {@code ShapedRecipePattern.MAP_CODEC} 编码
 *       {@code key} + {@code pattern} + {@code result}）。因此材料替换只能改 JSON
 *       {@code key} 里对应的符号：水缸与末影箱均改 {@code key.P}（末影珍珠位）为虚空核心
 *       {@code voidscape:machine_core}，二者四角烈焰棒（{@code key.B}）均保持上游原样
 *       （2026-11-14 用户需求：恢复末影箱原始合成配方中的烈焰棒，并将末影珍珠改为虚空核心）。
 *       <b>禁止</b>用 {@link RecipeEdit.ModifyShapedGrid}：
 *       {@code ShapedGridEditor} 重建的是普通 {@code ShapedRecipe}，会丢掉 CreateRecipe
 *       按羊毛颜色生成 Frequency 的 {@code assemble} 行为，也丢掉子类 serializer；
 *       同样<b>禁止</b>全局 {@link RecipeEdit.ReplaceIngredient}（末影珍珠 / 烈焰棒是全包常见材料）。
 *       另注意 {@code enderstorage:recolour_ender_tank} / {@code ..._ender_chest} 与标准合成
 *       共享同一个输出物品，按产物匹配的删除或网格规则会误伤，二者必须保留。</li>
 *   <li>蓝冰与浮冰原拆解粉碎配方（2026-11-14 补删）：玩家端 PCL 整合包安装了
 *       {@code Create Recycle Everything (Continued) 1.1}（{@code create_recycle_everything}，
 *       本机开发实例 {@code TrainTripWorld/mods} 未安装该 jar），其随包自带两条 {@code 1 -> 9}
 *       的 {@code create:crushing} 拆解配方
 *       {@code create_recycle_everything:crushing/vanilla/scrap_blue_ice} 与
 *       {@code create_recycle_everything:crushing/vanilla/scrap_packed_ice}（1.0.x 移植版同源 ID 为
 *       {@code create:crushing/misc/scrap_blue_ice} / {@code scrap_packed_ice}），与随包的
 *       {@code dimblend_craft:blue_ice_crushing} / {@code packed_ice_crushing}（{@code 1 -> 3}）并存冲突。
 *       按精确配方 ID 标 {@code defensive = true} 删除：装有该附属时命中删除，未装该附属的开发实例
 *       按预期降级为 {@code INFO} 不刷假 {@code WARN}。随包的 {@code 1 -> 3} 配方（2026-11-18 用户要求）
 *       已从 {@code dimblend_craft} 资源里移除，原版/Create 洗涤冰配方保留不动。</li>
 *   <li>2026-11-25 批次（决议 9/10/11/14/21）：
 *       <ul>
 *         <li>冰升级断源：只删 {@code minecraft:packed_ice}、{@code minecraft:blue_ice}、
 *             {@code create:splashing/ice} 三条，10 条 1:1 冷冻配方（fluid /
 *             create_dragons_plus / dndesires / kaleidoscope_chinesefood / aether 各 2 条）
 *             全部保留 —— 这也是必须按配方 ID 而不能按产物 ID 删除的原因；</li>
 *         <li>动力合成器产量 3 -> 1；</li>
 *         <li>电动马达（{@code create:mechanical_crafting}，图案 4 行 5 列）的 key.A
 *             安山合金 -> 琥珀金锭：图案超 3×3，网格规则会拒绝且会丢掉
 *             {@code create:mechanical_crafting} 类型，只能改符号表；</li>
 *         <li>铂机壳 {@code item_application} 与 {@code deploying} 两条都把第二个材料
 *             铂锭改铂粒（{@code asDeploying} 只在 JEI 展示时生效，删 deploying 那条
 *             会让机械臂失效）；</li>
 *         <li>幽匿酒桶配方追加啤酒花；硬核夜视仪 8 色合成第 2 格皮革改工程师护目镜。</li>
 *       </ul>
 *       TACZ 枪械工作台（66 条枪械配方追加精密构件）不在这张表里：产物在重载阶段
 *       还未初始化（{@code GunSmithTableResult.encode} 还会抛异常），只能反射改写，
 *       见 {@link TaczGunRecipeEditor}。</li>
 *   <li>2026-12-03 批次（需求 2 / 4 / 5 / 6 / 10）：
 *       <ul>
 *         <li>线缆 {@code createpropulsion:crafting/cable} 的铂板位改琥珀金粒、产量 4 -&gt; 8。
 *             材料与产量写在<b>同一条</b> {@code FieldModify}：执行器命中第一条字段规则后
 *             直接 continue，拆成两条会让后面的规则永远看不到这条配方；
 *             （2026-12-28 批次 1228 已撤销：线缆与线缆中继器改为整条删除，见文末批次。）</li>
 *         <li>推进器 {@code createpropulsion:crafting/thruster} 的黄铜机壳位改铂流体储罐
 *             （黄铜机壳是全包 38 条配方的原料，禁止全局材料替换）；</li>
 *         <li>腌菜罐：删除 4 槽 × 4 蜘蛛眼的 16 连配方；另外三条蜘蛛眼配方追加一格
 *             {@code c:salt} 并把 {@code fermentTime} 3600 -&gt; 12000 tick（600 秒），
 *             世纪蛋 / 酸菜 / 咸蛋只改时间。盐与时间也必须合并在同一条规则里；</li>
 *         <li>圆石搅拌岩浆 {@code create:mixing/lava_from_cobble} 产量 50 -&gt; 100 mB；
 *             CDG 的 {@code bulk_fermenting/lava} 是另一台机器，不在需求内。</li>
 *       </ul>
 *       需求 9（岩浆塑形圆石 75 -&gt; 100 mB）改的是随包配方资源，不是规则；
 *       需求 8（伪装方块切石机互转）由 {@link StonecutterInterchange} 在重载阶段
 *       运行期生成，也不在规则表里。</li>
 *   <li>2026-12-04 批次（需求 11 / 12）：
 *       <ul>
 *         <li>两种矢量推进器 {@code createpropulsion:crafting/vector_thruster} /
 *             {@code .../liquid_vector_thruster} 按配方 ID 删除；普通
 *             {@code createpropulsion:crafting/thruster} 是另一条配方，保留。</li>
 *         <li>魂火灯 {@code cold_sweat:soulspring_lamp} 的 G/H/C/I 四个符号改成单物品，
 *             四样物品来自 Aether / 暮色森林 / Deeper and Darker / 永恒星光；
 *             规则声明 {@code requiredItems}，缺任一 mod 时执行器只跳过本规则并保留原配方
 *             （否则写进不存在的物品 ID 会让整条配方解码失败）。</li>
 *       </ul>
 *       魂火灯的容量与工具提示属 experience 侧（{@code compat.coldsweat}），不在本模块；
 *       本模块只改配方。</li>
 *   <li>2026-12-07 批次（需求 3 / 7b / 10 / 14）：
 *       <ul>
 *         <li>填充地图 → 空地图是随包资源配方
 *             {@code data/dimblend_craft/recipe/empty_map_from_filled_map.json}
 *             （1 张 filled_map 无序合成 1 张空地图），不在规则表里；</li>
 *         <li>脆冰全量替换由 {@link FragileIceRecipeSwap} 在规则表跑完后对存活配方做深度改写，
 *             不在这张表里（它需要逐条编码 JSON、且必须在所有删除规则之后执行）；</li>
 *         <li>抽油机井口（{@code createdieselgenerators:crafting/pumpjack_hole}）：图案
 *             {@code " P " / "cCc" / " P "} → {@code "cSc" / "cCc" / "cPc"}，新增 key.S
 *             为坚固板，四角与两侧锁链；铜机壳与流体管道位不变；</li>
 *         <li>动力桥接器不再由本表无条件删除，改与剪切销 / 过应力离合器共用
 *             {@code shearPinRecipes} 开关，见 {@link ShearPinRecipeGate}
 *             （2026-12-28 批次 1228 门控扩至五项，新增离心离合器 / 飞轮离合器）。</li>
 *       </ul>
 *       冰升级三条删除规则（3.23.1）保持不变；脆冰替换只改引用了 {@code minecraft:ice}
 *       的位置，{@code packed_ice} / {@code blue_ice} / 标签与流体 ID 一律不碰。</li>
 *   <li>2026-12-10 批次（打火石 / 沥青块 / 沥青地板）：
 *       <ul>
 *         <li>打火石 {@code minecraft:flint_and_steel}（原版 1.21.1 的
 *             {@code minecraft:crafting_shapeless}，材料 {@code minecraft:iron_ingot} +
 *             {@code minecraft:flint}，产物 1 个）的材料铁锭改铁粒：只按该配方 ID 整段重写
 *             {@code ingredients}，产物字段一个不动。<b>禁止</b>全局材料替换 ——
 *             铁锭是全包最常用的材料之一；</li>
 *         <li>沥青块工作台配方 {@code createdieselgenerators:crafting/asphalt_block}
 *             （{@code crafting_shaped}，3 沙 + 3 砾 + 1 原油桶 =&gt; 8 块）按配方 ID 删除。
 *             同产物的 {@code create:mixing} 搅拌配方是另一台机器，按配方 ID 隔离、不受影响；</li>
 *         <li>沥青块搅拌配方 {@code createdieselgenerators:mixing/asphalt_block} 追加木屑
 *             {@code createdieselgenerators:wood_chip} x1：原 2 砾 + 2 沙 + 100mB
 *             {@code c:crude_oil} 流体条目原样保留、{@code heatRequirement: "heated"} 与
 *             4 块产物不动，材料表整段重写（字段编辑没有「数组尾部追加」语义）；</li>
 *         <li>沥青地板两条随包配方资源
 *             {@code data/dimblend_craft/recipe/asphalt_floor_from_asphalt_block_stonecutting.json}
 *             （石切机）与 {@code ..._cutting.json}（{@code create:cutting} 动力切割）：
 *             输入 {@code createdieselgenerators:asphalt_block}、产物
 *             {@code dimblend_blocks:asphalt_floor} x4，各带 {@code neoforge:mod_loaded}
 *             条件，不在本规则表里（与 {@code filter_frame_from_spout} 同属静态配方）。</li>
 *       </ul></li>
 *   <li>2026-12-28 批次 1228（线缆 / 珂拉尔流体删除、燃料电池配方、离合器门控扩容）：
 *       <ul>
 *         <li>线缆 {@code createpropulsion:crafting/cable} 与线缆中继器
 *             {@code createpropulsion:crafting/cable_relay} 按配方 ID 删除；2026-12-03 的
 *             3.25.1「线缆改琥珀金粒并增产」同步撤销（同一条配方不能既改又删，否则字段规则永远空转）；</li>
 *         <li>珂拉尔流体唯一产线 {@code createpropulsion:mixing/coral} 按配方 ID 删除；</li>
 *         <li>燃料电池（上游方块 {@code createpropulsion:coral_generator}，显示名由
 *             {@code lang_overrides} 覆盖为「燃料电池」）配方 {@code PSP/TWT/PSP}：
 *             {@code key.W} 存量转信器 → 蓄电池（{@code createaddition:modular_accumulator}）、
 *             {@code key.S} 对接连接器 → 铂机壳（{@code createpropulsion:platinum_casing}），
 *             声明 {@code requiredItems}：缺 createaddition 时整条规则跳过、保留上游原配方；</li>
 *         <li>{@link ShearPinRecipeGate} 扩至五项（新增 {@code create_connected:crafting/kinetics/centrifugal_clutch}
 *             与 {@code .../freewheel_clutch} 两条上游配方，共用 {@code shearPinRecipes} 开关，
 *             默认关时五条一起不可合成）。</li>
 *       </ul></li>
 * </ul>
 */
public final class RecipeEditRules {

    /**
     * 「列车机壳参与的配方」规则的豁免集合（2026-10-31 需求 R10）：列车门与列车活板门
     * 的合成台配方以机壳为原料，需要恢复；其余以机壳为原料的配方照旧删除。
     */
    private static final ImmutableSet<ResourceLocation> CASING_EXEMPT_RECIPE_IDS = ImmutableSet.of(
            ResourceLocation.parse("create:crafting/kinetics/train_door"),
            ResourceLocation.parse("create:crafting/kinetics/train_trapdoor"),
            // 2026-11-01 (R6 实机): 底盘系统交付的车不含驾驶台（驾驶台只用于生成底盘），
            // 而 Create 要求每列车的车上有列车驾驶台才能开动。这条配方被机壳规则删掉后，
            // 预置底盘就永远无法驾驶，所以一并豁免。
            ResourceLocation.parse("create:crafting/kinetics/controls"));

    private RecipeEditRules() {
    }

    public static List<RecipeEdit> edits() {
        ImmutableList.Builder<RecipeEdit> edits = ImmutableList.builder();

        // —— 3.1 Create（本体） ——
        edits.add(modify("扇叶", "create:propeller")
                .slot(5, RecipeIngredient.item("create:brass_ingot"))
                .build());
        edits.add(modify("动力冲压机", "create:mechanical_press")
                .slots(Set.of(4, 6), RecipeIngredient.item("minecraft:redstone"))
                .build());
        edits.add(modify("动力搅拌器", "create:mechanical_mixer")
                .slots(Set.of(4, 6), RecipeIngredient.item("minecraft:redstone"))
                .build());
        // 2026-11-25：动力合成器一次产出 3 个改为 1 个（配方 B/C/R 三格竖排，只改产量）。
        edits.add(modify("动力合成器", "create:mechanical_crafter")
                .resultCount(1)
                .build());

        // —— 3.2 Create Addon（Create Crafts & Additions） ——
        edits.add(modify("蓄电池", "createaddition:accumulator", "createaddition:modular_accumulator")
                .slot(5, RecipeIngredient.tag("c:shulker_boxes"))
                .slots(Set.of(1, 3, 7, 9), RecipeIngredient.item("createaddition:electrum_ingot"))
                .build());
        edits.add(modify("电容", "createaddition:capacitor")
                .slots(Set.of(4, 6), RecipeIngredient.item("eternal_starlight:deepsilver_ingot"))
                .build());
        // 2026-11-25：电动马达（create:mechanical_crafting，图案 4 行 5 列）的
        // 安山合金（key.A）改琥珀金锭。图案超出 3×3，ShapedGridEditor 会直接拒绝，
        // 且它会重建成普通 ShapedRecipe 丢掉 create:mechanical_crafting 类型
        // （机械动力合成台只匹配 MechanicalCraftingRecipe），所以只能改 key 符号表。
        edits.add(modifyFields("电动马达安山合金改琥珀金锭",
                "createaddition:mechanical_crafting/electric_motor")
                .setJson("key.A", "{\"item\": \"createaddition:electrum_ingot\"}")
                .build());

        // —— 3.3 Create Connected ——
        // 2026-12-07（需求 14）：动力桥接器不再在这里无条件删除，改由 ShearPinRecipeGate 与
        // 剪切销 / 过应力离合器共用 shearPinRecipes 开关（默认关时五条一起不可合成：剪切销、
        // 过应力离合器、动力桥接器、离心离合器、飞轮离合器；2026-12-28 批次 1228 扩至五项）。
        edits.add(modify("动力电池", "create_connected:kinetic_battery")
                .resultCount(1)
                .build());

        // —— 3.4 Create Steam 'n' Rails ——
        // 合成台配方 + 序列组装配方都删（2026-09-22 修订，决议 2）；
        // 原版 minecraft:rail 配方因产物前缀不同不受影响。
        edits.add(new RecipeEdit.DeleteByResultId("Steam 'n' Rails 自有铁轨",
                ResultIdFilter.prefixed("railways:track_"),
                Set.of(ResourceLocation.parse("create:sequenced_assembly")), false));

        // —— 3.5 Create Diesel Generators ——
        // 2026-12-07：巨型柴油机合成里两格黄铜板改原版活塞（需求）。
        // 上游 data/createdieselgenerators/recipe/crafting/huge_diesel_engine.json 已从 jar 逐字核实：
        // pattern "AFA"/"SES"/"PBP"，key.S = {"tag": "c:plates/brass"}（图案里两处 S：第 4、6 槽），
        // 其余 E=create:steam_engine、F=minecraft:flint_and_steel、A=create:andesite_alloy、
        // P=create:fluid_pipe、B={"tag": "c:storage_blocks/brass"}（黄铜块，不在本次需求内）。
        // 写成互斥的 {"item": "..."} 整值覆盖，tag 字段不残留。
        //
        // 必须与既有「A 位改格金锭」（原网格规则 slots 1、3，即两处 key.A）合并成同一条字段规则：
        // RecipeEditApplicator 先匹配字段规则、命中即 continue，网格规则永远看不到这条配方
        //（与 3.25.4 腌菜罐「盐与时间合并」同一原因）。拆成两条会让旧的 A 规则静默失效，且规则表自检不允许这种矛盾。
        //
        // 走字段规则而不是 ModifyShapedGrid，是为了不重建成普通 ShapedRecipe 而丢掉额外字段
        //（与 3.2 电动马达同理）。材料含可选 mod 的格金锭，声明 requiredItems：
        // 开发实例缺 eternal_starlight 时整条规则跳过、保留上游配方，零解码错误。
        edits.add(modifyFields("大型柴油引擎黄铜板改活塞",
                "createdieselgenerators:crafting/huge_diesel_engine")
                .setJson("key.A", "{\"item\": \"eternal_starlight:golem_steel_ingot\"}")
                .setJson("key.S", "{\"item\": \"minecraft:piston\"}")
                .requireItems("eternal_starlight:golem_steel_ingot")
                .build());
        edits.add(modify("可控燃烧室", "createdieselgenerators:burner")
                .slots(Set.of(7, 9), RecipeIngredient.item("eternal_starlight:golem_steel_ingot"))
                .build());
        // 2026-12-07（需求 10）：抽油机井口「配重改造」。上游
        // data/createdieselgenerators/recipe/crafting/pumpjack_hole.json（CDG 1.3.15 jar 逐字核实）：
        // pattern " P " / "cCc" / " P "，key.C = create:copper_casing、key.c = minecraft:chain、
        // key.P = create:fluid_pipe。新图案 cSc / cCc / cPc：四角 + 两侧共 6 格锁链（c），
        // 上中换坚固板（S，create:sturdy_sheet），中中铜机壳、下中流体管道保持不变。
        //
        // 走字段规则而不是 ModifyShapedGrid：图案与符号表一起换，网格规则只能在既有符号上
        // 改材料，无法新增 key.S；字段规则能一次写 pattern + key 四项，并保留 crafting_shaped
        // 的 serializer 与 result 数量（与 3.2 电动马达同理）。
        // requiredItems 守卫：四样物品任一缺席（CDG / Create 未装或换材料）只跳过本规则、
        // 保留上游原配方，不把不存在的 ID 写进 JSON。
        edits.add(modifyFields("抽油机井口配重改造",
                "createdieselgenerators:crafting/pumpjack_hole")
                .setJson("pattern", "[\"cSc\", \"cCc\", \"cPc\"]")
                .setJson("key.c", "{\"item\": \"minecraft:chain\"}")
                .setJson("key.S", "{\"item\": \"create:sturdy_sheet\"}")
                .setJson("key.C", "{\"item\": \"create:copper_casing\"}")
                .setJson("key.P", "{\"item\": \"create:fluid_pipe\"}")
                .requireItems("minecraft:chain", "create:sturdy_sheet",
                        "create:copper_casing", "create:fluid_pipe")
                .build());
        edits.add(new RecipeEdit.DeleteByRecipeId("植物油获取途径",
                Set.of(ResourceLocation.parse("createdieselgenerators:compacting/plant_oil"))));
        // 防御性规则：经全整合包枚举，植物油桶当前无任何配方（决议 3 要求覆盖），
        // 若上游更新后出现桶配方则被自动删除；未命中属预期，告警降级为 INFO。
        edits.add(new RecipeEdit.DeleteByResultId("植物油桶",
                ResultIdFilter.exact("createdieselgenerators:plant_oil_bucket"), Set.of(), true));

        // —— 3.6 Create: Propulsion ——
        // 2026-09-22 修订：三者均由网格修改改为删除合成台配方。
        edits.add(new RecipeEdit.DeleteByResultId("固体燃烧器",
                ResultIdFilter.exact("createpropulsion:solid_burner"), Set.of(), false));
        edits.add(new RecipeEdit.DeleteByResultId("液体燃烧器",
                ResultIdFilter.exact("createpropulsion:liquid_burner"), Set.of(), false));
        edits.add(new RecipeEdit.DeleteByResultId("斯特林引擎",
                ResultIdFilter.exact("createpropulsion:stirling_engine"), Set.of(), false));

        // —— 3.7 Create Fluid ——
        // 铜水槽中央水桶改为空桶；无限水仍由 experience 的 /dbx 开关控制。
        edits.add(modify("铜水槽", "fluid:copper_sink")
                .slot(5, RecipeIngredient.item("minecraft:bucket"))
                .build());
        // 红石阀门（2026-11-18）：普通无序合成，原为 #c:dusts/redstone + create:fluid_pipe；
        // 整合包里该标签只解析为红石粉，材料整段改成 电子管 + 流体管道。
        // 消费红石阀门的三通阀 fluid:redstone_triple_valve 不在本次需求内，不得一起改写。
        edits.add(modifyFields("红石阀门电子管替换", "fluid:redstone_valve")
                .setJson("ingredients", "["
                        + "{\"item\": \"create:electron_tube\"},"
                        + "{\"item\": \"create:fluid_pipe\"}"
                        + "]")
                .build());

        // —— 3.8 TACZ ——
        edits.add(new RecipeEdit.DeleteByRecipeId("弹药装配台",
                Set.of(ResourceLocation.parse("tacz:ammo_workbench"))));

        // —— 3.9 Create 机器配方（2026-10-31 用户新口径） ——
        // 「保留两者 不更改优先度 普通加热配方改为 8铜粒+8锌粒=1黄铜锭」：
        // 加热版 create:mixing/brass_ingot 保留，材料与产物数量按新口径改写；
        // 超热版 dimblend_craft:brass_ingot_from_superheated_mixing（铜锭 + 锌锭 => x2）原样不动；
        // 两版之间不加排序规则。两版靠材料自然区分，顺序对命中没有影响：
        // 16 条材料的加热版在只有 2 个锭时不满足条件，2 条材料的超热版在只有粒时也不满足。
        //
        // 材料用标签而不是写死物品 ID：c:nuggets/copper 与 c:nuggets/zinc 由 Create 6.0.10
        // 随包定义（data/c/tags/item/nuggets/copper.json、nuggets/zinc.json），
        // 暮色森林的 twilightforest:copper_nugget 与 Steam 'n' Rails 的 create:zinc_nugget
        // 各自追加进这两个标签；写死 create:copper_nugget 会把暮色森林的铜粒排除在外。
        //
        // 为什么是 16 条而不是 2 条带 count 的条目：Create 的 ProcessingRecipeParams
        // 用 Codec.either(SIZED_FLUID_INGREDIENT, Ingredient.CODEC).listOf() 表示材料列表
        //（Create 6.0.10 ProcessingRecipeParams.java:57），带 count 的只有流体那一侧，
        // 物品 Ingredient 不携带数量；NeoForge 也没有带数量的物品 ingredient 类型
        //（Ingredient 只认 item / tag / compound / difference / intersection / block_tag /
        // data_component）。Create 自带的 mixing/cardboard_pulp.json 同样是把
        // create:pulpifiable 写 4 次表示消耗 4 个，与此一致。
        edits.add(modifyFields("黄铜锭加热搅拌（8 铜粒 + 8 锌粒 => 1）", "create:mixing/brass_ingot")
                .setJson("ingredients", "["
                        + repeatedTagEntries("c:nuggets/copper", 8) + ","
                        + repeatedTagEntries("c:nuggets/zinc", 8)
                        + "]")
                .set("results.0.count", 1)
                .build());
        // 安山合金搅拌 无需加热 -> 加热（铁粒版与锌粒版）
        edits.add(modifyFields("安山合金混合搅拌需加热",
                "create:mixing/andesite_alloy", "create:mixing/andesite_alloy_from_zinc")
                .set("heat_requirement", "heated")
                .build());

        // —— 3.10 Create: Propulsion 铂系（2026-10-05 修订） ——
        // 铂锭/铂粒的合成台互转删除（自动压缩、自动合成随之一并失效），
        // 改由随包配方提供 塑形（超热 9 -> 1）与 混合搅拌（加热 1 -> 8）
        edits.add(new RecipeEdit.DeleteByRecipeId("铂锭与铂粒的合成互转",
                Set.of(ResourceLocation.parse("createpropulsion:crafting/platinum_ingot_from_nugget"),
                        ResourceLocation.parse("createpropulsion:crafting/platinum_nugget_from_ingot"))));
        // 粉碎粗铂洗涤：铂粒 9 -> 2，金粒概率 50% -> 25%（经验颗粒 x4 50% 不变）
        edits.add(modifyFields("粉碎粗铂洗涤产物", "createpropulsion:splashing/crushed_raw_platinum")
                .set("results.0.count", 2)
                .set("results.2.chance", 0.25)
                .build());
        // 2026-11-25：铂机壳的第二个材料 铂锭 -> 铂粒。
        // 两条配方是同一件事的两条执行路径，必须一起改：
        //   createpropulsion:item_application/platinum_casing —— 玩家手持右键涂覆；
        //   createpropulsion:deploying/platinum_casing       —— 机械臂/部署器自动涂覆。
        // Create 6.0.10 的 ManualApplicationRecipe#asDeploying 只在 JEI 展示时把前者
        // 转成 deploying 配方（CreateJEI.java:265 是它唯一的调用点，运行期不会生效），
        // 所以删掉 deploying 那条等于让机械臂再也做不出铂机壳 —— 两条都改。
        // 用按配方 ID 的字段改写而不是全局材料替换：铂锭是全包常见材料。
        edits.add(modifyFields("铂机壳铂锭改铂粒",
                "createpropulsion:item_application/platinum_casing",
                "createpropulsion:deploying/platinum_casing")
                .setJson("ingredients.1", "{\"item\": \"createpropulsion:platinum_nugget\"}")
                .build());
        // 铂矿及其变种、粗铂、粉碎粗铂的烧炼/高炉产物 铂锭 x1 -> 铂粒 x2（批量熔炼走同一配方）
        edits.add(modifyFields("铂烧炼产物改铂粒",
                "createpropulsion:blasting/platinum_ingot_from_deepslate_platinum_ore",
                "createpropulsion:blasting/platinum_ingot_from_platinum_ore",
                "createpropulsion:smelting/platinum_ingot_from_crushed_raw_platinum",
                "createpropulsion:smelting/platinum_ingot_from_deepslate_platinum_ore",
                "createpropulsion:smelting/platinum_ingot_from_platinum_ore",
                "createpropulsion:smelting/platinum_ingot_from_raw_platinum")
                .set("result.id", "createpropulsion:platinum_nugget")
                .set("result.count", 2)
                .build());

        // —— 3.11 Create Diesel Generators 分馏（2026-10-05 修订） ——
        // 删除加热档（原油 100 -> 汽油 50 + 柴油 50）；超级加热档改为 柴油 75 -> 60、汽油 75 -> 40
        edits.add(new RecipeEdit.DeleteByRecipeId("原油分馏（加热）",
                Set.of(ResourceLocation.parse("createdieselgenerators:distillation/crude_oil"))));
        edits.add(modifyFields("原油分馏（超级加热）产物量",
                "createdieselgenerators:distillation/superheated_crude_oil")
                .set("results.0.amount", 60)
                .set("results.1.amount", 40)
                .build());

        // —— 3.12 下界合金获取（2026-10-05 修订） ——
        // 删除原版 碎片 x4 + 金锭 x4 合成（自动搅拌随之一并失效），
        // 改由随包配方提供 混合搅拌（超级加热）；合金炉配方碎片 2 -> 4
        edits.add(new RecipeEdit.DeleteByRecipeId("下界合金锭原版合成",
                Set.of(ResourceLocation.parse("minecraft:netherite_ingot"))));
        edits.add(modifyFields("下界合金合金炉配方", "eternal_starlight:alloy/netherite")
                .setJson("ingredients", "["
                        + "{\"tag\": \"c:ingots/gold\"},"
                        + "{\"tag\": \"c:ingots/gold\"},"
                        + "{\"tag\": \"c:ingots/gold\"},"
                        + "{\"tag\": \"c:ingots/gold\"},"
                        + "{\"item\": \"minecraft:netherite_scrap\"},"
                        + "{\"item\": \"minecraft:netherite_scrap\"},"
                        + "{\"item\": \"minecraft:netherite_scrap\"},"
                        + "{\"item\": \"minecraft:netherite_scrap\"}"
                        + "]")
                .build());

        // —— 3.13 细雪熔水与 TACZ 火药（2026-10-10 修订） ——
        // 删除 Create Fluid 的加热细雪熔水，改由随包配方提供 混合搅拌（无需加热）：
        // 细雪 1000mB + 烈焰粉 x1 => 水 1000mB + 烈焰粉 x1（烈焰粉作催化剂返还）
        edits.add(new RecipeEdit.DeleteByRecipeId("细雪熔水（加热）",
                Set.of(ResourceLocation.parse("fluid:mixing/powder_snow_melt"))));
        // 删除 TACZ 火药无序合成（合成台 / 自动搅拌一并失效），
        // 改由随包配方提供 混合搅拌（加热）：木炭 x3 + 硝石粉 x1 + 硫磺石 x2 => 火药 x3
        edits.add(new RecipeEdit.DeleteByRecipeId("TACZ 火药合成",
                Set.of(ResourceLocation.parse("tacz:gunpowder"))));

        // —— 3.14 森罗物语：厨房（2026-10-14 修订） ——
        // 删除石磨 燧石 => 火药（类型 kaleidoscope_cookery:millstone 的数据包配方）
        edits.add(new RecipeEdit.DeleteByRecipeId("石磨燧石磨火药",
                Set.of(ResourceLocation.parse("kaleidoscope_cookery:millstone/gunpowder_from_flint"))));

        // —— 3.16 YAT 净水链重做（2026-10-16 确认） ——
        // 删除旧瓶/桶/碗净化及堵塞滤芯再生，保留滤芯制造、过滤器功能与新配方。
        edits.add(new RecipeEdit.DeleteByRecipeId("旧净水与堵塞滤芯清洗配方",
                Set.of(
                        ResourceLocation.parse("yet_another_thirst:carbon_filter_core_from_campfire_cooking"),
                        ResourceLocation.parse("yet_another_thirst:carbon_filter_core_from_smelting"),
                        ResourceLocation.parse("yet_another_thirst:clean_fabric_filter"),
                        ResourceLocation.parse("yet_another_thirst:terracotta_water_bowl_from_campfire_cooking_acceptable_purity_1"),
                        ResourceLocation.parse("yet_another_thirst:terracotta_water_bowl_from_campfire_cooking_purified_purity_2"),
                        ResourceLocation.parse("yet_another_thirst:terracotta_water_bowl_from_campfire_cooking_slightly_dirty_purity_-1"),
                        ResourceLocation.parse("yet_another_thirst:terracotta_water_bowl_from_campfire_cooking_slightly_dirty_purity_0"),
                        ResourceLocation.parse("yet_another_thirst:terracotta_water_bowl_from_smelting_acceptable_purity_-1"),
                        ResourceLocation.parse("yet_another_thirst:terracotta_water_bowl_from_smelting_acceptable_purity_0"),
                        ResourceLocation.parse("yet_another_thirst:terracotta_water_bowl_from_smelting_purified_purity_1"),
                        ResourceLocation.parse("yet_another_thirst:terracotta_water_bowl_from_smelting_purified_purity_2"),
                        ResourceLocation.parse("yet_another_thirst:water_bottle_from_campfire_cooking_acceptable_purity_1"),
                        ResourceLocation.parse("yet_another_thirst:water_bottle_from_campfire_cooking_purified_purity_2"),
                        ResourceLocation.parse("yet_another_thirst:water_bottle_from_campfire_cooking_slightly_dirty_purity_-1"),
                        ResourceLocation.parse("yet_another_thirst:water_bottle_from_campfire_cooking_slightly_dirty_purity_0"),
                        ResourceLocation.parse("yet_another_thirst:water_bottle_from_smelting_acceptable_purity_-1"),
                        ResourceLocation.parse("yet_another_thirst:water_bottle_from_smelting_acceptable_purity_0"),
                        ResourceLocation.parse("yet_another_thirst:water_bottle_from_smelting_purified_purity_1"),
                        ResourceLocation.parse("yet_another_thirst:water_bottle_from_smelting_purified_purity_2"),
                        ResourceLocation.parse("yet_another_thirst:water_bucket_from_campfire_cooking_acceptable_purity_1"),
                        ResourceLocation.parse("yet_another_thirst:water_bucket_from_campfire_cooking_slight_dirty_purity_-1"),
                        ResourceLocation.parse("yet_another_thirst:water_bucket_from_campfire_cooking_slight_dirty_purity_0"),
                        ResourceLocation.parse("yet_another_thirst:water_bucket_from_campfire_purified_purity_2"),
                        ResourceLocation.parse("yet_another_thirst:water_bucket_from_smelting_acceptable_purity_-1"),
                        ResourceLocation.parse("yet_another_thirst:water_bucket_from_smelting_acceptable_purity_0"),
                        ResourceLocation.parse("yet_another_thirst:water_bucket_from_smelting_purfied_purity_1"),
                        ResourceLocation.parse("yet_another_thirst:water_bucket_from_smelting_purfied_purity_2"))));

        // —— 3.17 重名物品的断源与替换（2026-10-31 用户逐条确认 R12） ——
        // dup-04 铜粒（2026-10-31 改口径：「断掉一方，但是将原本 tf 铜粒参与的配方换成 create 的」）：
        // 暮色 3 条产出配方保留，只把产物 id 换成 create:copper_nugget，数量原样
        // （熔炼/高炉 铜浆果 -> 1 铜粒、无序合成 1 铜锭 -> 9 铜粒）；全包枚举里只有这 3 条产出
        // twilightforest:copper_nugget，替换后该物品不再有任何产出（注册与贴图保留，成为遗留物）。
        // 铜浆果 twilightforest:copper_berry 仍有用途（熔炼成 Create 铜粒），不会变成孤儿；
        // Create 一侧 6 条产出配方原样。
        edits.add(new RecipeEdit.ReplaceResultId("暮色铜粒产出改 Create 铜粒",
                ResourceLocation.parse("twilightforest:copper_nugget"),
                ResourceLocation.parse("create:copper_nugget"), false));
        // 材料替换方向：按「只改名 = 改非主 mod 一侧」的约定推断为保留 Create（任务书标注为推断）。
        // 只替换直接写 twilightforest:copper_nugget 的材料对象；c:nuggets/copper 标签虽然内含
        // 该物品也不替换（换成单个物品会改变配方对其余铜粒的接受范围）。
        // 全整合包 11734 条配方（188 主 jar + 82 嵌套 jar）枚举结果：当前没有任何配方直接以
        // 该物品为材料，规则标防御性，上游以后新增直接引用时自动生效。
        edits.add(new RecipeEdit.ReplaceIngredient("暮色森林铜粒材料改 Create 铜粒",
                RecipeEdit.IngredientTarget.item("twilightforest:copper_nugget"),
                RecipeEdit.IngredientTarget.item("create:copper_nugget"), true));

        // dup-06 可乐：kaleidoscope_dim_wine:pepsi 与 kaleidoscope_world_liquor:cola 同名。
        // 方向（按同一约定推断：保留主 mod「世界名酒」）：只删次元酒窖产出 pepsi 的唯一配方
        // （kaleidoscope_tavern:barrel，产物 pepsi；带 the_bumblezone 加载条件，本包未装该 mod，
        // 该配方当前不加载 -> 防御性规则）。物品保留，世界名酒 cola 的配方与材料一条不碰。
        edits.add(new RecipeEdit.DeleteByRecipeId("次元酒窖可乐产出",
                Set.of(ResourceLocation.parse("kaleidoscope_dim_wine:barrel/pepsi")), true));

        // dup-11 / dup-11b 面粉（2026-10-31 追加）：森罗 kaleidoscope_cookery:flour 与
        // Create create:wheat_flour 分属互不相认的 c:flour / c:flours 标签，用户要求不合并标签、
        // 把森罗那边所有涉及面粉的配方改用 Create 小麦粉。
        // 全整合包枚举：材料侧 23 条配方共 59 处（物品形式 38 处 + c:flour 标签形式 21 处），
        // 集中在森罗厨房/国味/末地/暮色/下界五个 jar（含其代其它 mod 命名空间出的配方）；
        // 产物侧只有 1 条（kaleidoscope_cookery:millstone/flour_from_wheat，小麦 -> 面粉）。
        // 两条材料规则分别处理「直接写物品」与「写 c:flour 标签」两种写法，产物规则只改产物 id，
        // 数量原样；三者都幂等。执行后森罗面粉既无产出也无消费者（用户接受，物品注册与贴图保留）。
        edits.add(new RecipeEdit.ReplaceIngredient("森罗面粉材料改 Create 小麦面粉（物品形式）",
                RecipeEdit.IngredientTarget.item("kaleidoscope_cookery:flour"),
                RecipeEdit.IngredientTarget.tag("c:flours/wheat"), false));
        edits.add(new RecipeEdit.ReplaceIngredient("森罗面粉材料改 Create 小麦面粉（c:flour 标签）",
                RecipeEdit.IngredientTarget.tag("c:flour"),
                RecipeEdit.IngredientTarget.tag("c:flours/wheat"), false));
        edits.add(new RecipeEdit.ReplaceResultId("森罗面粉产物改 Create 小麦面粉",
                ResourceLocation.parse("kaleidoscope_cookery:flour"),
                ResourceLocation.parse("create:wheat_flour"), false));

        // —— 3.18 2026-11-03 批次 M1：拆解台 / 生面团 / 疣猪兽皮 / 末影袋 / 经验泵 ——
        // 3.18.1 暮色拆解台的特殊拆解配方（1.21.1-4.8.3345 实测正好 3 条，全包无其它 mod 追加）：
        // 反推清单已由整合包配置关闭，这 3 条是数据包配方、不受该开关影响，只能按 ID 删除。
        edits.add(new RecipeEdit.DeleteByRecipeId("暮色拆解台特殊配方",
                Set.of(ResourceLocation.parse("twilightforest:uncrafting/tipped_arrow"),
                        ResourceLocation.parse("twilightforest:uncrafting/written_book"),
                        ResourceLocation.parse("twilightforest:relinquish_keepsakes")),
                false));

        // 3.18.2 森罗生面团：8 条 minecraft:flour_from_1_wheat … _8_wheat 均为 crafting_shapeless，
        // 产物 kaleidoscope_cookery:raw_dough（create:dough 是「面团」，不在需求内）。
        // DeleteByResultId 的默认合成台通道即覆盖全部 8 条，无需指定额外配方类型。
        edits.add(new RecipeEdit.DeleteByResultId("森罗生面团",
                ResultIdFilter.exact("kaleidoscope_cookery:raw_dough"), Set.of(), false));

        // 3.18.3 森罗疣猪兽皮改冷汗疣猪兽皮：森罗下界 1.1.2 的 5 条配方直接写物品 ID
        // （hoglin_hide_to_leather、millstone/hoglin_hide、pot/oil_from_hoglin_hide_1..3），
        // 内容级替换与配方类型无关，磨石/锅两种自定义类型同样命中；当前 5 条都在，非防御性。
        edits.add(new RecipeEdit.ReplaceIngredient("森罗疣猪兽皮改冷汗疣猪兽皮",
                RecipeEdit.IngredientTarget.item("kaleidoscope_nether:hoglin_hide"),
                RecipeEdit.IngredientTarget.item("cold_sweat:hoglin_hide"), false));

        // 3.19.1 疣猪兽皮制皮革两条全删（用户 2026-11-04）：全包扫描确认「材料含
        // hoglin_hide 且产物含 leather」的配方正好两条，与用户说的「两个」一致：
        //   kaleidoscope_nether:hoglin_hide_to_leather  crafting_shapeless，1 皮 -> 3 皮革
        //   kaleidoscope_nether:millstone/hoglin_hide   石磨，1 皮 -> 5 皮革
        // 恶魂皮那条（ghast_hide_to_leather）不在需求内：那是恶魂皮不是疣猪兽皮。
        // 上面 3.18.3 把这两条的材料换成了 cold_sweat:hoglin_hide，但本次是整条删除，
        // 所以那两条不再有实体被改写——3.18.3 仍会命中剩下 3 条 pot 榨油配方，不会变成空规则。
        edits.add(new RecipeEdit.DeleteByRecipeId("疣猪兽皮制皮革",
                Set.of(ResourceLocation.parse("kaleidoscope_nether:hoglin_hide_to_leather"),
                        ResourceLocation.parse("kaleidoscope_nether:millstone/hoglin_hide")),
                false));

        // 3.19.2 森罗生面团全面换成 create 面团（用户 2026-11-04「所有森罗生面团参与的配方
        // 改为 create 面团」）。生产侧 3.18.2 已删掉 8 条面粉+水配方，所以生面团此后不可获得，
        // 需要改的是**还引用它**的配方。全包扫描（所有 mod jar 的 recipe JSON）只有两条引用：
        //   kaleidoscope_cookery:chopping_board/raw_noodles_from_raw_dough 材料是标签 c:dough，
        //     而 create:dough 经 c:foods/dough 已在 c:dough 内（实测标签文件），本来就吃面团，
        //     无需改；它的 model_id 只是显示模型，不动。
        //   kaleidoscope_cookery:raw_dough_steamer 四个材料**和**产物 NBT
        //     （block_entity_data.Items[].id）都写死生面团，所以必须用深度替换，
        //     否则玩家会做出一个装着已不可获得物品的蒸笼。用 ReplaceItemIdDeep 而不是
        //     ReplaceIngredient 正是为了覆盖后者明确不碰的产物 NBT。
        edits.add(new RecipeEdit.ReplaceItemIdDeep("森罗生面团换 create 面团",
                ResourceLocation.parse("kaleidoscope_cookery:raw_dough"),
                ResourceLocation.parse("create:dough"), false));

        // 3.18.4 末影袋珍珠改虚空核心：EnderStorage 2.13.0.191 的 enderstorage:ender_pouch
        //（type enderstorage:create_recipe，pattern BLB/LPL/BWB）里珍珠是正中心的 key.P，
        // 写法为 {"tag":"c:ender_pearls"}。只按配方 ID 改写这一个字段：
        // 全局 ReplaceIngredient 会把全包所有用到末影珍珠的配方一起改掉（用户明确禁止）。
        edits.add(modifyFields("末影袋珍珠改虚空核心", "enderstorage:ender_pouch")
                .setJson("key.P", "{\"item\": \"voidscape:machine_core\"}")
                .build());

        // 3.18.5 经验泵末影之眼改虚空核心：sophisticatedbackpacks 3.25.44.1736 的
        // sophisticatedbackpacks:xp_pump_upgrade（minecraft:crafting_shaped，pattern RER/CPC/RER，
        // key.E = minecraft:ender_eye）。行优先槽位中 E 落在 2 与 8；只改这两个槽位，产物数量不动。
        // 全局替换末影之眼同样被用户明确禁止。
        edits.add(modify("经验泵末影之眼改虚空核心", "sophisticatedbackpacks:xp_pump_upgrade")
                .slots(Set.of(2, 8), RecipeIngredient.item("voidscape:machine_core"))
                .build());

        // —— 3.21 Create Connected 过载离合器（2026-12-20 批次 1220 修订：恢复上游原配方） ——
        // 2026-11-11 曾在这里按配方 ID 无条件删除上游的
        // create_connected:crafting/kinetics/overstress_clutch（4 材料无序合成：安山机壳 +
        // 传动杆 + 铁板 + 电子管 => 1），改由随包配方 dimblend_craft:overstress_clutch_from_deepsilver
        // 提供「再加 2 个深银锭」的 6 材料版本。批次 1220 需求「恢复 过应力离合器 原本的配方
        // （能否合成依然受 tune 限制）」：随包 6 材料配方已移除，这里不再删除上游配方；
        // 能否合成改由 {@link ShearPinRecipeGate} 按 tune 开关 shearPinRecipes 门控——
        // 开关关闭（默认）时门控移除 create_connected:crafting/kinetics/overstress_clutch，
        // 开启时原样放行（上游配方外层有 create_connected:feature_enabled 条件包住）。
        // 2026-12-28 批次 1228：门控扩至五项，同一开关还管剪切销、动力桥接器、离心离合器、飞轮离合器。

        // —— 3.20 EnderStorage 标准合成（2026-11-11 批次） ——
        // 两个配方都是 codechicken.enderstorage.recipe.CreateRecipe（extends ShapedRecipe），
        // 配方类型 enderstorage:create_recipe，pattern 均为 BWB/OCO/BPB，材料写在 JSON 的
        // key 符号表里。它的 Serializer.codec() 用 ShapedRecipePattern.MAP_CODEC 编码
        // key + pattern + result（CFR 反编译 CreateRecipe$Serializer 核实），所以
        // 「换材料」在数据层就是改 key 里对应的符号，pattern 本身不动。
        //
        // 不能用 ModifyShapedGrid：ShapedGridEditor 会把配方重建成普通 ShapedRecipe，
        // 丢失 CreateRecipe#assemble 的羊毛颜色 -> Frequency 行为，也丢掉专用 serializer。
        // 不能用 ReplaceIngredient：它扫描全部配方，末影珍珠 / 烈焰棒是全包常见材料。
        //
        // 3.20.1 末影水缸：P 只在第三行中间出现一次（BWB/OCO/BPB 的第三行 BPB），
        // 珍珠位 key.P 换成虚空核心；四角 key.B（烈焰棒）与 C/O/W 原样。
        edits.add(modifyFields("末影水缸珍珠改虚空核心", "enderstorage:ender_tank")
                .setJson("key.P", "{\"item\": \"voidscape:machine_core\"}")
                .build());

        // 3.20.2 末影箱（2026-11-14 修订）：恢复原始合成配方中的四角烈焰棒（key.B 不再改写），
        // 并将第三行中间（BWB/OCO/BPB）的末影珍珠位 key.P 改为虚空核心；B/C/O/W 原样。
        edits.add(modifyFields("末影箱珍珠改虚空核心", "enderstorage:ender_chest")
                .setJson("key.P", "{\"item\": \"voidscape:machine_core\"}")
                .build());

        // —— 3.21 哨戒动力臂（2026-11-13 追加） ——
        // 原无序合成：动力臂 x1 + 精密构件 x1 -> 哨戒动力臂 x1；追加 电子管 x1 + 深渊之心 x1。
        // 反向拆解配方 sentrymechanicalarm:mechanical_arm_from_sentry 不动。
        edits.add(modifyFields("哨戒动力臂", "sentrymechanicalarm:sentry_mechanical_arm")
                .setJson("ingredients", "["
                        + "{\"item\": \"create:mechanical_arm\"},"
                        + "{\"item\": \"create:precision_mechanism\"},"
                        + "{\"item\": \"create:electron_tube\"},"
                        + "{\"item\": \"deeperdarker:heart_of_the_deep\"}"
                        + "]")
                .build());

        // —— 3.22 蓝冰与浮冰原拆解粉碎配方（2026-11-14 补删） ——
        // 玩家端 PCL 实例安装了 Create Recycle Everything (Continued) 1.1（create_recycle_everything），
        // 自带 1 蓝冰 -> 9 浮冰、1 浮冰 -> 9 冰（100 tick）的粉碎拆解配方；一并覆盖 1.0.x
        // 同源移植版的 create:crushing/misc/scrap_*_ice 两条 ID。随包 1 -> 3 粉碎配方已于
        // 2026-11-18 按用户要求移除（资源文件删除），本规则只负责上游 1 -> 9 的防御性删除。
        // 本机开发实例未安装该附属，标 defensive = true 避免空转假 WARN。
        edits.add(new RecipeEdit.DeleteByRecipeId("蓝冰与浮冰原拆解粉碎配方",
                Set.of(ResourceLocation.parse("create_recycle_everything:crushing/vanilla/scrap_blue_ice"),
                        ResourceLocation.parse("create_recycle_everything:crushing/vanilla/scrap_packed_ice"),
                        ResourceLocation.parse("create:crushing/misc/scrap_blue_ice"),
                        ResourceLocation.parse("create:crushing/misc/scrap_packed_ice")),
                true));

        // —— 3.23 2026-11-25 批次：冰升级断源 / 幽匿酒桶加啤酒花 / 硬核夜视仪护目镜 ——
        // 3.23.1 冰升级断源（决议 10「只删这三条」）：删掉浮冰/蓝冰的原版 9 -> 1 压缩合成
        // 与 Create 的洗涤升级（冰 -> 浮冰）。10 条「1:1 冷冻（鼓风机细雪 / 冰柜 / 冷冻机）」
        // 配方全部保留（fluid / create_dragons_plus / dndesires / kaleidoscope_chinesefood /
        // aether 各 2 条），所以本规则<b>只能按配方 ID</b>：按产物 ID 的删除会把那 10 条一起杀掉。
        // 三条都随本体提供，不属于防御性规则。
        edits.add(new RecipeEdit.DeleteByRecipeId("冰升级（压缩 / 洗涤）配方",
                Set.of(ResourceLocation.parse("minecraft:packed_ice"),
                        ResourceLocation.parse("minecraft:blue_ice"),
                        ResourceLocation.parse("create:splashing/ice"))));

        // 3.23.2 幽匿酒桶加啤酒花（kaleidoscope_tavern:barrel，材料本只有幽匿块 1 条）：
        // 追加啤酒花 #c:hops 唯一成员 kaleidoscope_dim_wine:hop 作为第二个材料槽
        //（酒桶 1 格材料 = 16 个，与上游桶装量一致）。材料列表要整段重写：字段编辑没有
        //「往数组尾部追加」语义（RecipeJsonEditor 的下标写入要求下标已存在）。
        edits.add(modifyFields("幽匿酒桶加啤酒花", "kaleidoscope_sculk:barrel/sculk_brew")
                .setJson("ingredients", "["
                        + "{\"item\": \"minecraft:sculk\"},"
                        + "{\"item\": \"kaleidoscope_dim_wine:hop\"}"
                        + "]")
                .build());

        // 3.23.3 硬核夜视仪 8 种颜色：图案统一为 aba/cdc/b b（a 红石、b 皮革、c 玻璃板、
        // d 紫水晶碎片），第 2 格（第 1 行中间）的皮革改工程师护目镜。
        // 规则按产物 ID 匹配：8 条 *_repair 修复配方是 crafting_shapeless，不是 ShapedRecipe，
        // 执行器只在 ShapedRecipe 上应用网格规则，因此不会被这 8 个产物 ID 波及
        //（它们在 JSON 里同样产出 hardcore_nvg:<颜色>）。
        edits.add(modify("硬核夜视仪护目镜",
                "hardcore_nvg:nvg",
                "hardcore_nvg:blue_nvg",
                "hardcore_nvg:orange_nvg",
                "hardcore_nvg:pink_nvg",
                "hardcore_nvg:purple_nvg",
                "hardcore_nvg:red_nvg",
                "hardcore_nvg:white_nvg",
                "hardcore_nvg:yellow_nvg")
                .slot(2, RecipeIngredient.item("create:goggles"))
                .build());

        // —— 3.24 浮空混合物 ——
        edits.add(new RecipeEdit.DeleteByRecipeId("浮空混合物原加热配方",
                Set.of(ResourceLocation.parse("aeronautics:mixing/levitite_blend"))));

        // 链条有序合成：中心传动杆外侧的八格全部使用铁粒；并删除原锁链机械手配方。
        edits.add(modify("链条", "createtransmission:transmission_chain")
                .slots(Set.of(1, 2, 3, 4, 6, 7, 8, 9), RecipeIngredient.item("minecraft:iron_nugget"))
                .build());
        edits.add(new RecipeEdit.DeleteByRecipeId("链条锁链机械手配方",
                Set.of(ResourceLocation.parse("createtransmission:transmission_chain_deployer"))));

        // —— 3.25 2026-12-03 批次：线缆 / 推进器 / 腌菜罐 / 圆石岩浆 ——
        // 3.25.1 线缆（需求 2）已于 2026-12-28 撤销：原来把图案 PR/DN 的铂板位 key.P 改琥珀金粒、
        // 产量 4 -> 8，现改为整条删除 createpropulsion:crafting/cable 与 cable_relay（见文末 3.27）。
        // 同一条配方不能既被删除又被字段规则改写（执行器命中删除规则即 continue，字段规则永远空转）。

        // 3.25.2 推进器（需求 4）：图案 IFI/PBP/ICI 的黄铜机壳位 key.B 改铂流体储罐。
        // result 没有 count 字段（隐式 1），只改这一处；create:brass_casing 被全包
        // 38 条配方当原料，绝对不能做全局替换。
        edits.add(modifyFields("推进器黄铜机壳改铂流体储罐", "createpropulsion:crafting/thruster")
                .setJson("key.B", "{\"item\": \"createpropulsion:platinum_fluid_tank\"}")
                .build());

        // 3.25.3 腌菜罐四槽蜘蛛眼配方（需求 5）：该配方每条只用一种材料、占满 4 个槽，
        // 一次吃掉 4 槽 × 4 个 = 16 个蜘蛛眼、只出 4 个发酵蜘蛛眼且不吃盐，与「加盐 + 600 秒」
        // 的新口径冲突，整条删除。国味 1.1.10 随包提供，非防御性；发酵蜘蛛眼另有 CDG 发酵桶等来源，
        // 删这条不断源。
        edits.add(new RecipeEdit.DeleteByRecipeId("腌菜罐蜘蛛眼16连配方",
                Set.of(ResourceLocation.parse("kaleidoscope_chinesefood:pickle_jar/fermented_spider_eye3")),
                false));

        // 3.25.4–3.25.6 腌菜罐蜘蛛眼配方（需求 5 + 6）：每条追加一格盐
        //（标签 c:salt，唯一成员是 kaleidoscope_chinesefood:salt），并把 fermentTime
        // 3600 -> 12000 tick（600 秒）。盐条目不带数量：PickleJarRecipe.matches 要求每个
        // 占用槽恰好 4 个，一格 4 个盐由交互上限保证；JEI 秒数 = tick / 20。
        //
        // 盐与时间必须合并在同一条规则里：同一条配方在一次 apply 中只会被第一条命中的
        // FieldModify 改写（RecipeEditApplicator#matchingFieldModify），拆成两条会让第二条
        // 静默漏改、连 WARN 都不会出。材料列表整段重写：字段编辑没有「数组尾部追加」语义。
        edits.add(modifyFields("腌菜罐发酵蜘蛛眼1加盐并延长发酵",
                "kaleidoscope_chinesefood:pickle_jar/fermented_spider_eye")
                .setJson("ingredients", "["
                        + "{\"item\": \"minecraft:spider_eye\"},"
                        + "{\"tag\": \"c:salt\"}"
                        + "]")
                .set("fermentTime", 12000)
                .build());
        edits.add(modifyFields("腌菜罐发酵蜘蛛眼2加盐并延长发酵",
                "kaleidoscope_chinesefood:pickle_jar/fermented_spider_eye1")
                .setJson("ingredients", "["
                        + "{\"item\": \"minecraft:spider_eye\"},"
                        + "{\"item\": \"minecraft:spider_eye\"},"
                        + "{\"tag\": \"c:salt\"}"
                        + "]")
                .set("fermentTime", 12000)
                .build());
        edits.add(modifyFields("腌菜罐发酵蜘蛛眼3加盐并延长发酵",
                "kaleidoscope_chinesefood:pickle_jar/fermented_spider_eye2")
                .setJson("ingredients", "["
                        + "{\"item\": \"minecraft:spider_eye\"},"
                        + "{\"item\": \"minecraft:spider_eye\"},"
                        + "{\"item\": \"minecraft:spider_eye\"},"
                        + "{\"tag\": \"c:salt\"}"
                        + "]")
                .set("fermentTime", 12000)
                .build());

        // 3.25.7 腌菜罐其余三条（需求 6）：世纪蛋 / 东北酸菜 / 咸鸭蛋只改发酵时间，
        // 材料（c:eggs / 木炭 / c:salt 等）与产物原样。
        edits.add(modifyFields("腌菜罐三条特殊配方延长发酵",
                "kaleidoscope_chinesefood:pickle_jar/century_egg",
                "kaleidoscope_chinesefood:pickle_jar/chinese_sauerkraut",
                "kaleidoscope_chinesefood:pickle_jar/salted_egg")
                .set("fermentTime", 12000)
                .build());

        // 3.25.8 圆石搅拌岩浆（需求 10）：产物 50 -> 100 mB，材料标签 #c:cobblestones、
        // superheated 热度与其它字段保持原样。CDG 的 createdieselgenerators:bulk_fermenting/lava
        // 是另一台机器（发酵桶、加热、900 tick），本次需求只提混合搅拌，不连带。
        edits.add(modifyFields("圆石搅拌岩浆产量", "create:mixing/lava_from_cobble")
                .set("results.0.amount", 100)
                .build());

        // —— 3.26 2026-12-04 批次：矢量推进器删除 / 魂火灯配方 ——
        // 3.26.1 两种矢量推进器的合成配方整条删除（需求 11）。createpropulsion-1.1.4 里产出
        // createpropulsion:vector_thruster / createpropulsion:liquid_vector_thruster 的配方各只有
        // 一条（data/createpropulsion/recipe/crafting/{vector_thruster,liquid_vector_thruster}.json），
        // 按配方 ID 删掉即可；同族 createpropulsion:creative_vector_thruster 是创造专属，
        // 全包枚举本来就没有配方，不需处理。普通 createpropulsion:crafting/thruster 是另一条配方，
        // 必须保留（3.25.2 只改写它的 key.B）。
        edits.add(new RecipeEdit.DeleteByRecipeId("矢量推进器合成配方",
                Set.of(ResourceLocation.parse("createpropulsion:crafting/vector_thruster"),
                        ResourceLocation.parse("createpropulsion:crafting/liquid_vector_thruster"))));

        // 3.26.2 魂火灯四样新材料（需求 12）：ColdSweat-2.4.2 的
        // data/cold_sweat/recipe/soulspring_lamp.json 是 crafting_shaped " G "/"IHI"/" C "，
        // 原 G=c:nuggets/gold、H=minecraft:heart_of_the_sea、C=c:chains、I=c:ingots/iron。
        // 四个符号整份改成单物品 {"item": ...}（互斥写法，不保留标签）：
        //   G 寒冰吊坠 aether:ice_pendant、H 玻璃罐 twilightforest:mason_jar、
        //   C 灵魂粉尘 deeperdarker:soul_dust、I 永冻石碎片 eternal_starlight:glacite_shard
        //（I 在图案里出现两格，一份 key 条目同时覆盖）。
        //
        // 四样物品分别来自四个可选 mod。开发实例缺任何一项时，把不存在的物品 ID 写进配方 JSON
        // 会让整条配方解码失败（RecipeJsonEditor 保留原配方并打 ERROR），所以本规则声明
        // requiredItems：执行器在 BuiltInRegistries.ITEM 里先核对四项，任一缺席就只跳过本规则、
        // 保留上游原配方，零解码错误。整合包里四项齐备时正常改写。
        edits.add(modifyFields("魂火灯四样新材料", "cold_sweat:soulspring_lamp")
                .setJson("key.G", "{\"item\": \"aether:ice_pendant\"}")
                .setJson("key.H", "{\"item\": \"twilightforest:mason_jar\"}")
                .setJson("key.C", "{\"item\": \"deeperdarker:soul_dust\"}")
                .setJson("key.I", "{\"item\": \"eternal_starlight:glacite_shard\"}")
                .requireItems("aether:ice_pendant", "twilightforest:mason_jar",
                        "deeperdarker:soul_dust", "eternal_starlight:glacite_shard")
                .build());

        // Batch 1210: use the four cardinal slots for each filter core.
        edits.add(modifyFields("织物滤芯", "yet_another_thirst:fabric_filter_core")
                .setJson("pattern", "[\" S \",\"SWS\",\" S \"]")
                .setJson("key", "{\"S\":{\"item\":\"minecraft:string\"},\"W\":{\"tag\":\"minecraft:wool\"}}")
                .set("result.count", 1)
                .requireItems("yet_another_thirst:fabric_filter_core")
                .build());
        edits.add(modifyFields("沙子滤芯", "yet_another_thirst:sand_filter_core")
                .setJson("pattern", "[\" S \",\"GFG\",\" S \"]")
                .setJson("key", """
                        {"S":{"tag":"c:sands"},"G":{"tag":"c:gravels"},"F":{"item":"yet_another_thirst:fabric_filter_core"}}
                        """)
                .set("result.count", 1)
                .requireItems("yet_another_thirst:sand_filter_core", "yet_another_thirst:fabric_filter_core")
                .build());

        // Batch 1210 Part 3: 黏土碗（yet_another_thirst:clay_bowl）产物 4 -> 1。
        // 上游唯一产出配方 data/yet_another_thirst/recipe/clay_bowl.json（YAT 1.5.2 逐字核实）：
        // crafting_shaped，pattern ["# #", " # "]、key # = minecraft:clay_ball、
        // result = {"id": "yet_another_thirst:clay_bowl", "count": 4}（3 粘土球 => 4 碗）。
        // 只写 result.count：RecipeJsonEditor.writePath 的中间段必须已存在、末段是「键存在则覆盖、
        // 不存在则新增」，所以 result 整个对象（含 id）与 pattern / key 全部原样保留。
        //（全包枚举：产出 clay_bowl 的配方只有这一条；它也不在任何删除规则里，
        // 与 terracotta_bowl 的熔炼/营火配方无关。）
        edits.add(modifyFields("黏土碗产量", "yet_another_thirst:clay_bowl")
                .set("result.count", 1)
                .requireItems("yet_another_thirst:clay_bowl")
                .build());

        edits.add(modifyFields("坚固附魔书五圈组装", "creatorsword:sequenced_assembly/sturdy")
                .setJson("loops", "5")
                .requireItems("creatorsword:incomplete_sturdy_book")
                .build());

        // —— 2026-12-10 批次：打火石 / 沥青块工作台配方 / 沥青块搅拌 / 沥青地板 ——
        // 4.1 打火石（minecraft:flint_and_steel，需求「合成配方中 铁锭改为铁粒 产物1份」）：
        // 原版 1.21.1（versions/1.21.1/1.21.1.jar，data/minecraft/recipe/flint_and_steel.json
        // 逐字核实）是 crafting_shapeless，category=equipment，
        // ingredients = [minecraft:iron_ingot, minecraft:flint]，result count = 1。
        // 无序合成没有槽位概念，只能整段重写材料表：铁锭 -> 铁粒，燧石原样，产物字段不动
        //（count 本来就是 1，「产物 1 份」无需改写）。全整合包枚举没有第二条配方产出
        // flint_and_steel（产物侧只剩这条原版配方），改这一条即覆盖全部合成途径。
        //
        // 禁止全局 ReplaceIngredient：铁锭是全包最常用的材料之一，全局替换会改写上千条
        // 无关配方（与 3.17 末影珍珠 / 3.20 烈焰棒同一纪律）。
        edits.add(modifyFields("打火石铁锭改铁粒", "minecraft:flint_and_steel")
                .setJson("ingredients", "["
                        + "{\"item\": \"minecraft:iron_nugget\"},"
                        + "{\"item\": \"minecraft:flint\"}"
                        + "]")
                .build());

        // 4.2 取消沥青块的工作台配方（需求「取消沥青块的工作台配方」）：
        // CDG 1.21.1-1.3.15 的 data/createdieselgenerators/recipe/crafting/asphalt_block.json
        // 是 crafting_shaped，图案 SSS/SCG/GGG（3 沙 + 3 砾 + 1 原油桶 => 8 沥青块），按配方 ID 删除。
        // 只能按配方 ID：同产物还有一条 create:mixing 搅拌配方（4.3 要改写它），
        // 按产物删除会把搅拌路径一起杀掉，沥青块就彻底不可获得。
        edits.add(new RecipeEdit.DeleteByRecipeId("沥青块工作台配方",
                Set.of(ResourceLocation.parse("createdieselgenerators:crafting/asphalt_block"))));

        // 4.3 沥青块混合搅拌加木屑（需求「为 沥青块 混合搅拌配方添加原料 木屑x1」）：
        // 上游 data/createdieselgenerators/recipe/mixing/asphalt_block.json（CDG 1.3.15 逐字核实）：
        // ingredients = 2 砾 + 2 沙 + 100mB 原油流体标签 c:crude_oil，
        // heatRequirement = heated，results = 4 块沥青块。全部原样保留，材料表末尾追加
        // 1 个 createdieselgenerators:wood_chip（CDG 本体物品，assets 模型与 lang 键均已核实）。
        //
        // 材料表整段重写：字段编辑没有「数组尾部追加」语义（RecipeJsonEditor 的下标写入要求
        // 下标已存在），与 3.23.2 幽匿酒桶加啤酒花同理。流体条目沿用上游写法
        //（type=fluid_tag / fluid_tag=c:crude_oil / amount=100）—— 该写法在本包实机加载时
        // 没有任何解析错误（2026-12-09 客户端日志无 createdieselgenerators 配方解析错误），
        // 解码器认这一种写法；热档与产物字段一律不碰。
        edits.add(modifyFields("沥青块混合搅拌加木屑", "createdieselgenerators:mixing/asphalt_block")
                .setJson("ingredients", "["
                        + "{\"item\": \"minecraft:gravel\"},"
                        + "{\"item\": \"minecraft:gravel\"},"
                        + "{\"item\": \"minecraft:sand\"},"
                        + "{\"item\": \"minecraft:sand\"},"
                        + "{\"type\": \"fluid_tag\", \"fluid_tag\": \"c:crude_oil\", \"amount\": 100},"
                        + "{\"item\": \"createdieselgenerators:wood_chip\"}"
                        + "]")
                .build());

        // 4.4 沥青地板（需求「配方 沥青块=>切石机/动力切割=>沥青地板x4」）是两条随包配方资源，
        // 不是规则行：规则只能改/删上游配方，无法凭空新增配方（与 3.x 的随包配方同理）：
        //   data/dimblend_craft/recipe/asphalt_floor_from_asphalt_block_stonecutting.json
        //   data/dimblend_craft/recipe/asphalt_floor_from_asphalt_block_cutting.json
        // 两者输入都是 createdieselgenerators:asphalt_block、产物都是
        // dimblend_blocks:asphalt_floor x4，并各自带 neoforge:mod_loaded 条件
        //（缺任一来源 mod 时整条不加载，不留下引用不存在物品的死配方）。

        // —— 2026-12-20 批次 1220（R1-E-2 / R1-E-3） ——
        // 5.1 取消傀儡钢板条箱的合成配方（需求「取消 傀儡钢板条箱 的合成配方」）：
        // 全整合包枚举（含嵌套 JAR）产出 eternal_starlight:golem_steel_crate 的配方只有一条——
        // eternalstarlight-0.9.0 的 data/eternal_starlight/recipe/golem_steel_crate.json
        // （crafting_shaped，pattern SGS/SCS/SGS，S=deepsilver_ingot、G=oxidized_golem_steel_ingot、
        // C=minecraft:chest，count 1），且没有其它配方拿它当材料。按配方 ID 无条件删除（硬删，
        // 不挂 tune 开关）；用 ID 而不是按产物删，避免波及其它碰巧产出同名物品的条目。
        edits.add(new RecipeEdit.DeleteByRecipeId("傀儡钢板条箱合成配方",
                Set.of(ResourceLocation.parse("eternal_starlight:golem_steel_crate"))));

        // 5.2 弹簧制作配方铁粒改铁棒（需求「将弹簧的制作配方中 铁粒 改为 铁棒」）：
        // simulated（create-aeronautics-bundled-1.21.1-1.3.0 嵌套的 simulated-neoforge-1.21.1-1.3.0）
        // 的 data/simulated/recipe/spring.json 是 crafting_shaped，pattern ["S", "N", "S"]，
        // key.S = create:iron_sheet、key.N = minecraft:iron_nugget（铁粒），
        // result = {count: 2, id: simulated:spring}。只把铁粒位 key.N 换成铁棒
        // createaddition:iron_rod：pattern、key.S 与产物数量 2 全部原样保留（字段规则只写
        // key.N，RecipeJsonEditor.writePath 覆盖已有符号、其余字段不动）。
        // 铁棒来自可选 mod createaddition，声明 requiredItems：开发实例缺它时只跳过本规则、
        // 保留上游原配方，不会把不存在的物品 ID 写进 JSON 导致解码失败（SKILL §4.3）。
        edits.add(modifyFields("弹簧制作铁粒改铁棒", "simulated:spring")
                .setJson("key.N", "{\"item\": \"createaddition:iron_rod\"}")
                .requireItems("createaddition:iron_rod")
                .build());

        // —— 2026-12-28 批次 1228（3.27）：线缆 / 线缆中继器 / 珂拉尔流体删除 + 燃料电池配方 ——
        // 3.27.1 线缆与线缆中继器（需求「删除线缆、删除线缆继电器」）：
        // 全包唯一产出配方分别是 createpropulsion:crafting/cable（PR/DN => 4 个）与
        // createpropulsion:crafting/cable_relay（NCN/CDC/NCN => 1 个），均随 createpropulsion 1.1.4 提供，
        // 非防御性。2026-12-03 的 3.25.1「线缆改琥珀金粒并增产」已撤销（同一条配方不能既改又删）；
        // 按配方 ID 而不是产物 ID 删除，避免波及其它碰巧产出同名物品的条目。
        edits.add(new RecipeEdit.DeleteByRecipeId("线缆与线缆中继器合成配方",
                Set.of(ResourceLocation.parse("createpropulsion:crafting/cable"),
                        ResourceLocation.parse("createpropulsion:crafting/cable_relay"))));

        // 3.27.2 珂拉尔流体（需求「删除珂拉尔流体配方」）：createpropulsion-1.1.4 逐字核实，
        // createpropulsion:mixing/coral 是全包唯一产出 createpropulsion:coral 的配方
        // （create:mixing，superheated，500 mB 治疗药水 + 红石 + 烈焰粉 => 500 mB 珂拉尔流体），
        // 随包提供、非防御性，按配方 ID 删除。
        edits.add(new RecipeEdit.DeleteByRecipeId("珂拉尔流体混合配方",
                Set.of(ResourceLocation.parse("createpropulsion:mixing/coral"))));

        // 3.27.3 燃料电池（上游方块 id 仍为 createpropulsion:coral_generator，显示名见
        // lang_overrides 的「燃料电池」；需求「配方中存量转信器和对接连接器改为蓄电池和铂机壳」）：
        // 上游 data/createpropulsion/recipe/crafting/coral_generator.json（1.1.4 逐字核实）是
        // crafting_shaped PSP/TWT/PSP：P=createpropulsion:platinum_sheet（4 格）、
        // S=simulated:docking_connector（2 格）、T=create:sturdy_sheet（2 格）、
        // W=create:stockpile_switch（1 格），产物 createpropulsion:coral_generator x1。
        // 只替换 key.W -> 蓄电池 createaddition:modular_accumulator 与
        // key.S -> 铂机壳 createpropulsion:platinum_casing（单物品写法，互斥不保留原值）；
        // pattern、key.P、key.T 与 result 原样保留。
        // 蓄电池来自可选 mod createaddition，按 SKILL §4.3 声明 requiredItems：缺它（或铂机壳
        // 未注册）时执行器只跳过本规则、保留上游原配方，不把不存在的物品 ID 写进 JSON 导致解码失败。
        edits.add(modifyFields("燃料电池配方换蓄电池与铂机壳", "createpropulsion:crafting/coral_generator")
                .setJson("key.W", "{\"item\": \"createaddition:modular_accumulator\"}")
                .setJson("key.S", "{\"item\": \"createpropulsion:platinum_casing\"}")
                .requireItems("createaddition:modular_accumulator", "createpropulsion:platinum_casing")
                .build());

        // —— 3.29 暮色森林 3 级保管符咒合成移除（2027-01-02 Batch 0102，3 级获得即自动变 4 个 2 级） ——
        edits.add(new RecipeEdit.DeleteByRecipeId(
                "暮色保管符咒 III 合成",
                Set.of(ResourceLocation.parse("twilightforest:charm_of_keeping_3")),
                true));

        // —— 3.30 森罗名酒：汤力水药水原料改为「粗制的药水」（2027-01-02 Batch 0102 玩家决策拍板） ——
        // 上游 kaleidoscope_world_liquor:tonic_water 写的是无组件限制的 {"item": "minecraft:potion"}，
        // JEI 渲染成「不可合成的药水」易误导；改用 NeoForge DataComponentIngredient 限定为粗制的药水。
        edits.add(modifyFields("汤力水药水改粗制的药水", "kaleidoscope_world_liquor:tonic_water")
                .setJson("ingredients.0",
                        "{\"type\": \"neoforge:components\", \"items\": \"minecraft:potion\", "
                                + "\"components\": {\"minecraft:potion_contents\": {\"potion\": \"minecraft:awkward\"}}}")
                .build());

        return edits.build();
    }

    /** 原料删除依赖本轮标签，统一在服务端标签绑定后执行。 */
    public static List<RecipeEdit> ingredientEdits() {
        return List.of(trainCasingRule());
    }

    /**
     * 动态配方就绪后应用的规则。初次启动由 ServerStartedEvent 触发，
     * /reload 在全服 OnDatapackSyncEvent 中补齐动态配方后、向玩家发配方包前执行。
     */
    public static List<RecipeEdit> lateEdits() {
        // —— 3.15 哨兵机械臂弹药切削（2026-10-14 修订） ——
        // 切削材料 铜板 -> 黄铜板：上游按 TACZ 弹药表动态注入 sentrymechanicalarm:ammo_cutting/*
        //（create:cutting，铜板 => 待加工弹壳），前缀匹配覆盖全部弹药种类
        return List.of(trainCasingRule(),
                new RecipeEdit.ModifyRecipeFieldsByIdPrefix("弹药切削铜板改黄铜板",
                "sentrymechanicalarm:ammo_cutting/",
                Map.of("ingredients.0.item", new JsonPrimitive("create:brass_sheet"))));
    }

    /**
     * 列车机壳原料删除规则（豁免列车门 / 列车活板门）。重载阶段与服务器启动后阶段
     * 共用同一份规则，避免两处豁免集合漂移：启动后阶段若退化为不豁免，
     * 会把重载阶段刚保留的两条配方删掉。
     */
    private static RecipeEdit trainCasingRule() {
        return new RecipeEdit.DeleteByIngredientId("列车机壳参与的配方",
                ResourceLocation.parse("create:railway_casing"), CASING_EXEMPT_RECIPE_IDS);
    }

    private static GridRuleBuilder modify(String label, String... resultTargets) {
        return new GridRuleBuilder(label, resultTargets);
    }

    private static FieldRuleBuilder modifyFields(String label, String... recipeIds) {
        return new FieldRuleBuilder(label, recipeIds);
    }

    /**
     * 生成 {@code count} 个相同标签材料条目并拼成 JSON 数组片段（不含方括号）。
     *
     * <p>Create 的物品材料 {@code Ingredient} 不携带数量（见 3.9 段注释），
     * 表达「消耗 N 个」的唯一约定写法就是把同一标签写 N 次。</p>
     */
    private static String repeatedTagEntries(String tag, int count) {
        StringBuilder json = new StringBuilder();
        for (int i = 0; i < count; i++) {
            if (i > 0) {
                json.append(',');
            }
            json.append("{\"tag\": \"").append(tag).append("\"}");
        }
        return json.toString();
    }

    /** 机器配方字段修改规则的可读构造器。 */
    private static final class FieldRuleBuilder {
        private final String label;
        private final ImmutableSet.Builder<ResourceLocation> recipeIds = ImmutableSet.builder();
        private final ImmutableMap.Builder<String, JsonElement> fieldEdits = ImmutableMap.builder();
        private final ImmutableSet.Builder<ResourceLocation> requiredItems = ImmutableSet.builder();

        private FieldRuleBuilder(String label, String... recipeIds) {
            this.label = label;
            for (String recipeId : recipeIds) {
                this.recipeIds.add(ResourceLocation.parse(recipeId));
            }
        }

        private FieldRuleBuilder set(String path, int value) {
            fieldEdits.put(path, new JsonPrimitive(value));
            return this;
        }

        private FieldRuleBuilder set(String path, double value) {
            fieldEdits.put(path, new JsonPrimitive(value));
            return this;
        }

        private FieldRuleBuilder set(String path, String value) {
            fieldEdits.put(path, new JsonPrimitive(value));
            return this;
        }

        /** 写入数组/对象等复合值，以原始 JSON 文本声明（如合金炉配方整段材料表）。 */
        private FieldRuleBuilder setJson(String path, String rawJson) {
            fieldEdits.put(path, JsonParser.parseString(rawJson));
            return this;
        }

        /**
         * 声明本规则写入的物品必须已存在于物品注册表；任一缺席时执行器只跳过本规则。
         *
         * <p>用于「字段值直接引用可选 mod 的物品」的规则：dev 实例没装对应 mod 时，
         * 把不存在的 ID 写进 JSON 会让整条配方解码失败，而不是安静地不生效。</p>
         */
        private FieldRuleBuilder requireItems(String... itemIds) {
            for (String itemId : itemIds) {
                requiredItems.add(ResourceLocation.parse(itemId));
            }
            return this;
        }

        private RecipeEdit build() {
            Map<String, JsonElement> edits = fieldEdits.build();
            if (edits.isEmpty()) {
                throw new IllegalStateException("规则[" + label + "]无任何字段编辑");
            }
            return new RecipeEdit.ModifyRecipeFields(label, recipeIds.build(), edits, requiredItems.build());
        }
    }

    /** 网格修改规则的可读构造器。 */
    private static final class GridRuleBuilder {
        private final String label;
        private final ImmutableSet.Builder<ResourceLocation> targets = ImmutableSet.builder();
        private final ImmutableMap.Builder<Integer, RecipeIngredient> slotEdits = ImmutableMap.builder();
        private Integer resultCount;

        private GridRuleBuilder(String label, String... resultTargets) {
            this.label = label;
            for (String target : resultTargets) {
                targets.add(ResourceLocation.parse(target));
            }
        }

        private GridRuleBuilder slot(int slot, RecipeIngredient ingredient) {
            if (slot < 1 || slot > 9) {
                throw new IllegalArgumentException("规则[" + label + "]槽位超出 3x3 范围: " + slot);
            }
            slotEdits.put(slot, ingredient);
            return this;
        }

        private GridRuleBuilder slots(Set<Integer> slots, RecipeIngredient ingredient) {
            for (int slot : slots) {
                slot(slot, ingredient);
            }
            return this;
        }

        private GridRuleBuilder resultCount(int count) {
            this.resultCount = count;
            return this;
        }

        private RecipeEdit build() {
            Map<Integer, RecipeIngredient> edits = slotEdits.build();
            if (edits.isEmpty() && resultCount == null) {
                throw new IllegalStateException("规则[" + label + "]既无槽位编辑也无产物数量覆盖");
            }
            return new RecipeEdit.ModifyShapedGrid(label, targets.build(), edits, resultCount);
        }
    }
}
