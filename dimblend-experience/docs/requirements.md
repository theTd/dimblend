# DimBlend Experience 需求清单

> 2026-09-19 核对结论：除行内注明的排除项外，代码层面已全部实现，剩余为待实机验证；本清单状态统一为“待实测”。规格冲突以 `docs/requirements-spec.md` 为准。
>
> 2026-03-22 增量核对：按实测反馈回写状态（未实现 / 未测试 / 更改 / 回退 / 新条目）；`create:diesel_generator` CLEAR。
>
> 2026-09-20 对齐核对：逐条对照 `docs/requirements-spec.md`（冲突以 spec 为准）与当前代码；已实现但标签滞后的改为“待实测”，被 spec/新方案替代的标“作废”并注明去向，唯一真缺实现的是 z16 隐藏数字。
>
> 2026-09-21 合并核对（以 spec 为主）：逐条比对本次粘贴增量 × 三文档 × 代码实现——粘贴增量无新需求，全部已在三文档覆盖且 spec 口径更新（折返僵持/回程分段强制0/组装器 EntityPlaceEvent/刹车 0.5）；z16 隐藏数字代码已实现（`ZProgressHud`），清单“未实现”属文档滞后，已订正为“待实测”。
>
> 2026-09-22 粘贴增量同步：照用户粘贴原样回写状态（未实现 / 未测试 / 新条目），与 spec/代码口径冲突处行内注明“与现口径冲突、待拍板”，不直接改 spec。
>
> 2026-09-22 拍板结果：折返回血按严格口径（只认128）实施；进度条按同日晚补充的锁存口径实施（归0%锁存、回128/向前跨段解除，z256-bar §3.2/§4 已同步）；轨道低端按 0.5、刹车按音阶 1、马达加 3 秒延迟实施；组装器维持取消放置方案、实机验证。
> 新条目拍板（2026-09-22）：一律仅 rotating 维度；水按松版（只看相邻两格）；传送门下界/末地在内全禁、折跃门留块禁传；村民大师=完整大师交易（流浪商人除外）；床拦使用不拦破坏、创造豁免；宽轨粒子纯客户端。
> 第二批口径（2026-09-22 全票开工）：见 spec v1.5 + 板块 G（G1–G4）/ E6；回家通道不管。
> 2026-09-23 组装器拍板更新：取消方案实测物品消失不返还（客户端预测扣减得不到服务端槽位纠正），改「放行放置+破坏自身返还」实施，spec F1 已同步。
> 2026-09-23 深夜批次：D4 用户回标"未实现"成立（客户端 active 永不同步的根因已修，判据改同步 speed）；新条目 D5 交流发电机 <16rpm FE 流失、D6 马达护目镜应力量/已使用能量改实际转速，均已实施待实测，spec v1.7。
> 实测反馈修订：z256 进度条回程锁存口径作废，改为回程瞬时归零（转头前进即恢复，无记忆），`ZProgressHud` 去锁存记忆，三文档已同步，待实测。
> 2026-09-29 dimblend-blocks 批次：洁净伪装板/半砖、伪装板/半砖隐藏、创造传动杆/齿轮四条均已实施待实测（spec §3 C4/C5 + §12 板块 K）；传动杆口径经用户拍板澄清——只有创造能放置，生存只能套壳/扳手拆壳/扳手在齿轮⇄传动杆间互转，不调方向、不拆除、不接入蒸汽引擎。
> 2026-10-05 A1/A2 重写（spec v1.13）：死亡保留物品/床遗失改道重生取消（旧快照实机会丢失饰品栏物品），改为按比率清空经验（deathExpClearRatio，无视 keepInventory，经验球不掉落），下两条已同步。

## 探索限制与魔改

### 探索限制 mod

- [ ] 待实测｜死后需要清空经验条 不能找回（v1.13 重写为比率制：`deathExpClearRatio` 默认 1.00 全清、无视 keepInventory、经验球不掉落，见 spec A1；待实测）
- [ ] 作废｜玩家死后绝对不能在原点重生 如果床遗失 则在死亡位置x相同 y66 z5位置附近重生（v1.13 起取消，重生落点走原版逻辑，见 spec A2；走廊落点算法保留供 E7 使用）
- [ ] 待实测｜玩家z值绝对值每跨越256时 生命值在当前上限-25% 并播放angry_villager粒子效果
- [ ] 待实测｜玩家回到z128以内后完全恢复生命上限 并播放 happy_villager 粒子效果（原“未实现”，开发侧已实现，待实测）
- [ ] 待实测｜玩家折返往回走时 除非回到128以内 否则不恢复任何已扣除的生命值上限（2026-09-22 拍板严格口径已实施：`DepthCurse` 取 max、仅 0 清零，见 spec A4；待实测）
- [ ] 作废｜进度条折返瞬间归零、转头前进即恢复正常（2026-09-30 被计数器方案取代，见下一条）
- [ ] 待实测｜进度条按 scoreboard 计数器口径：进度 = (|z| − 256×已满次数)/256，为负显示 0%；每满一次上限 -25%；回到 128 以内清零重新开始（2026-09-30 用户口径；`ZProgressHud` 读远行诅咒层级、S2C 同步，方向判定删除，见 z256-bar §3/§4；待实测）
- [ ] 待实测｜虚空区域也有扣除生命值上限的机制 注意别冲突 或者把虚空的去掉（已按共存方案实现，各用各的 modifier，叠加效果待实测）
- [ ] 待实测｜每次跨越前才有提示 返回则没有 也不会恢复已被扣除的部份生命值 必须回到128以内才完全恢复（提示时机已由 z256 常驻条替代，滞后恢复逻辑待实测）
- [ ] 待实测｜每次远行惩罚导致生命值上限减少时 对玩家发送一次「远行 生命值上限 -25%」（2026-10-31 新条目已实施：`DepthCurse` 在「层级上升且 `depthCurse` 开」分支发一条快捷栏消息，一次跨多级只发 1 条，关闭开关或恢复上限不发；lang 键 `message.dimblend_experience.depth_curse.max_health`；待实测）
- [ ] 待实测｜提示条放在原本dimblend的位置 也改用进度条 最好根据接近程度更改颜色 数字显示为z绝对值（后半句“原本的dimblend进度条放到快捷栏左边的位置”已拍板忽略，不做）
- [ ] 作废｜玩家折返往回走时进度条锁0（旧“过0%回100%倒计”、2026-09-22 回程锁存、回程瞬时归零口径均已作废；现行计数器口径见 `docs/z256-bar-requirement.md` §3）
- [ ] 待实测｜玩家位于z16以内时 隐藏进度条数字显示 仅保留进度条（2026-09-21 核对：代码已实现 `ZProgressHud.NUMBER_HIDE_RADIUS=16`，`absZ>16` 才绘制数字；文档滞后订正，待实测）
- [ ] 待实测｜阻止z64 z-64以内的所有生物生成（已收敛为仅拦自然生成，玩家/机器间接生成放行）
- [ ] 待实测｜信标提供的效果全图生效（2026-12-06 收敛：只有车载（Sable 子层级）信标全图，地面信标回原版半径；`globalBeacon` 总开关；见 spec A7）
- [ ] 待实测｜可以一键给背包里的物品或者面朝的砖块等起昵称 昵称会直接和物品id绑定 替代原本的名称显示 但完全不影响原本的任何属性（已收敛为 `/dbx nickname` 命令版：主手优先、空手取注视方块；2026-09-20 核对：命令+显示层代码在案，仅缺实跑；2026-09-22 用户回标未测试，状态不变）
- [ ] 待实测｜所有村民初次获得职业时 级别均为大师 但每个条目只能交易一次 且不会补货 职业方块丢失后也不会丢失职业（2026-09-22 口径已实施：`VillagerMasterRules` 收编+`VillagerMasterMixin` 拦补货/掉职业，见 spec G1；2026-10-02 新口径：无业新生保持无业、首次获得职业时收编（随机指派已删除），自带职业新生由 `FinalizeSpawnEvent` 打戳收编，存量不追溯，傻子/婴儿/流浪商人跳过；待实测）
- [ ] 待实测｜只有位于 sable 结构上的床才可交互（2026-09-22 口径已实施：`StructureBedGuard` 右键拦截，见 spec G2；待实测）
- [ ] 待玩家实测｜原版主世界与 rotating 的床全天可休息、不跳到早晨；rotating 仍仅结构床可用。躺下第 1 tick 即给生命恢复 X（amplifier 9）共 160 tick（8 秒），爱心从第 1 tick 起每 20 tick 在床尾播 3 颗；第 80 tick（4 秒）服务端自动让玩家起身（回血效果仍按 8 秒自然跑完）；恢复原版闭眼变黑遮罩；原版「起床」按钮隐藏但 ESC 仍可提前起。睡眠暂停饥饿/饱和度/口渴及消耗，起床后恢复消耗并重置等待时间，即刻重新入睡也须重新等待（2026-10-31 用户改版；2026-12-07 批次 1207 自动起身 160→80 tick；见 spec G2 配套；单测通过，客户端 mixin 与画面待实机）。
- [ ] 待实测｜仅限天然生成的水源有无限水特点 任何人为或机器放置的水都不具有无限水特点（2026-09-29 旧口径已删除；2026-09-30 新口径已实施：每次写入源水由 8 格内最近非旁观玩家决定——创造不检测，其余情况数四邻源水/三种冰 ≥2 保留、否则降为 water7；2026-12-07 批次 1207 解除冰放置禁令，冰/浮冰/蓝冰的生存玩家与机械手均可放置，见 spec G3；待实测）
- [ ] 待实测｜禁止所有形式的纬度传送门生成 禁止折跃门传送功能（2026-09-22 口径已实施：`PortalBan` 生成禁+离境禁+`WarpGateBlockMixin` 掐折跃门，见 spec G4；待实测）
- [ ] 待实测｜怪物密度感觉翻倍了（2026-10-21 新条目；2026-10-26 扩展为一个百分比缩放旋转维度全部受控怪物生成：自然刷怪保留全局上限缩放（70×p 向上取整×可刷区块数/289）并按 p 保留每次生成，试炼刷怪笼/结构/区块生成/巡逻队/增援按 1-p 取消；**2026-10-31 起普通刷怪笼移出压制集合、恢复原版产率（R18），试炼刷怪笼仍受控**；BOSS 与玩家侧生成永不压制；配置键 `rotatingMonsterCapMultiplier` 默认 0.5 范围 0-1，面板 0-100%；`/dbx mobcensus [radius]` 现场统计；见 spec A12；待实测）

## create:diesel_generator

- [ ] 待实测｜放置柴油机时 网络转速必须是0 不然破坏自身掉落（2026-10-10 新条目已实施：`CdgPlacementGuard` 放行放置后下一 tick 判转速、非 0 拆毁按 loot 掉落，三类机型同口径、不豁免创造；蓝图炮/setblock 不拦，见 spec B8；待实测）
- [ ] 待实测｜柴油机应力恢复按转速比例输出（2026-10-10 拍板回退：B7「应力容量恒按额定」已撤除，总 SU 随爬梯/波动同比缩放；多台同网/下游转速控制器真过载的回归风险已确认接受，见 spec B7）
- [ ] 待实测｜读档后 5 秒内柴油机不会触发爆炸（2026-10-01 新条目已实施：开服 100 tick 内不累计过载确认、引信倒计时暂停，宽限过后重新累计；配置 dieselLoadGraceSeconds，0 关闭；三类柴油机同口径）
- [ ] 待实测｜柴油机 boost 启动（2026-10-15 窗子拍板定稿已实施，见 spec B9）：运转且未达额定期间，每次点火会话仅一次——|网络转速| > 当前阶梯转速时把 rampTicks 前推到 min(|网络转速|, 0.8×额定) 档位，之后阶梯照常爬完剩余 20%；封顶 80% 留 20% 自爬是窗子拍板；消费标志随 CdgEngineState 持久化、停机/燃尽/重新加油复位；三类机型同口径，无独立开关（随 dieselEngineBehavior）；待实测）
- [ ] 待实测｜柴油机小号（普通）和中号（组合式）燃料容量降到100mB（2026-10-15 新条目已实施：两个单目标 mixin `CdgEngineTankCapacityMixin`（普通）/`CdgModularEngineTankCapacityMixin`（组合式）@ModifyConstant 把 CDG 硬编码 1000 替换为配置值，新整数键 dieselEngineFuelTankMb 默认 100、范围 1-16000、1000 恢复 CDG 原生；大号巨型原生 100mB 不动；双端容量均经构造器定型（新放置/区块重进生效），组合式 read 重断言走客户端同步包路径防分叉；超出 100 的存量油保留烧完、不能再补到容量以上，见 spec B10；GameTest 3 例；待实测）
- [ ] 待实测｜柴油机被外部转速反拖时UI消失+断开后从16重爬（根因 2026-10-15 实锤：实例 CDG 配置模拟调速开启，拉杆信号 15 摸到引擎 → throttle=0 → HUD 应力段消失+出力归零+爬梯清零；2026-10-16 窗子拍板"改代码直接忽略红石信号吧"已实施：`EngineThrottleLockMixin` 把 IEngine#getThrottle 恒锁 1，双端一致——服务端出力与客户端 HUD 都不再受红石信号影响；燃油消耗随之恒满档；随总开关 dieselEngineBehavior，见 spec B11；待实机）
- [ ] 待实测｜柴油机护目镜 HUD 在刚放下没油时加两行提示（2026-10-16 窗子拍板已实施：油箱为空时容量行后追加"提供燃料起转 需要时间达到满功率"/"提供更高的转速以更快达到满功率"两行灰字，三类机型同口径，`CdgEngineGoggleFuelHintMixin`，i18n 双语键，见 spec B12；待实机）
- [ ] 待实测｜柴油机波动转速取整（2026-10-16 窗子"取个整吧"已实施：B3 到额定后 0.8~1.0×额定输出 Math.round 到整数 rpm，普通/组合式/巨型同口径，纯函数 `CdgFluctuationMath`+单测，见 spec B3；待实机）
- [ ] 待实测｜柴油机过载加上六秒的粒子效果 large_smoke（delta=0.2,0.2,0.2 speed=0 count=10）（2026-09-28 新条目已实施：过载确认点引信后 6 秒自毁倒计时内每 tick 在引擎中心播一次，三类机型同口径，见 spec B4；2026-10-14 修订：引信时长 6 秒→2 秒（爆炸提前 4 秒），烟雾同步只播 2 秒；警告音提前到过载确认累计首 tick 播放，点引信前解除过载即掐掉、点引信后播完；2026-10-15 修订：引信 2 秒→4 秒（FUSE_TICKS 40→80，用户"再延后两秒"，较最初 6 秒口径仍提前 2 秒），烟雾同步播 4 秒，警告音素材长 6.005 秒（≈120 tick）刚好在爆炸瞬间播完；待实测）

> CLEAR：以下条目已实测通过，归档保留。

- [x] 已完成｜柴油发动机输入燃油后 转速会先达到16rpm 然后每4秒+2rpm 直到达到额定转速
- [x] 已完成｜柴油发动机燃油烧光后会正常停机
- [x] 已完成｜柴油机达到额定转速后 会在额定转速和80%转速之间随机跳变
- [x] 已完成｜柴油机运作时若应力过载后破坏自身（已由闩锁方案改为爆机掉落，余油不返还；2026-09-29 口径：加载期不信缓存 overStressed，用实时容量/应力复核，粘住的过载位刷新后不累计，确认进度不跨存档携带；2026-09-30 补：读档后爬梯/波动触发整网重建时，已加载未 tick 成员的存档应力被 Create 重复计入且永不扣回，实时复核也判过载，已由 Create 账本修正消除，见 spec B4）
- [x] 已完成｜大型柴油引擎也要有热机时间和波动转速以及过载损坏（原“未实现”，开发侧已实现，待实测）

## create

- [ ] 待实机｜观察者烈焰人下方坐垫换橙色（2026-11-02 用户口径：只换颜色、高度不动；2026-10-31 已落回坐垫顶面，烈焰人底 0.5、火苗基线 1.075–1.375、望远镜中心 1.5，贴图改 `top_orange`/`side_orange`，见 spec G11）
- [ ] 待实测｜伪装方块硬度=黑曜石
- [ ] 待实测｜基于 伪装板 再添加一个变体“创造模式伪装板” 不可制作 仅能创造模式破坏和放置 且仅能用扳手移除材质不能用扳手拆卸（用于制作车架；2026-09-20 核对：代码已实现，见 spec C3）
- [ ] 待实测｜蒸汽笛六面邻接引擎方块时 不管储罐有无热源 红石信号上升沿起播对应列车汽笛音效、**断电立即停并发停止包**（2026-10-31 用户改版「沿开始、电平结束」，推翻 10-26 的「锁满整段、断电不打断」；锁收窄为 1 tick 去抖，播完需先断电才有下一次上升沿），特殊模式期间不发 Create 原生汽笛声（2026-10-21 已实施、2026-10-24 修订，见 spec 板块 L：蒸汽引擎→train_horn_steam、CDG 三种柴油引擎→train_horn_diesel、CCA 电动马达/模块化电池→train_horn_elec；播放期间张嘴+音符粒子向前冲出；多引擎按方向优先级 前→后→左→右→上→下；距离 256 格全音量→512 格衰减至零、立体声方向性、无视遮挡；2026-10-31 起音源分类改为 RECORDS，与 Create 原生汽笛一致；2026-10-26 音高改版：撤销 9 键配置，每支汽笛自带音高 v（0.0–2.0，步进 0.1，整数十分位存 BE NBT），特殊模式下非潜行扳手逐格 **−0.1、0.0 后回 2.0**（2026-12-14 用户拍板把方向反过来：1.0→0.9→…→0.0→2.0→1.9→…→1.1→1.0，原「+0.1、2.0 后回 0.0」作废）且不发声、动作栏回显；进入特殊模式 v=1.0 且尺寸 MEDIUM，尺寸随档位 0.0–0.6 小 / 0.7–1.3 中 / 1.4–2.0 大；播放音高 2^(v−1)（1.0 原声、0.0 低八度、2.0 高八度）；特殊模式护目镜追加「当前处于特殊工作模式『列车汽笛』」与「<蒸汽/柴油/电动>：音高=1.2」两行；Sable 结构按当前世界位置路由；不考虑 Create: Sound of Steam）

## create:copycat

- [ ] 待实测｜伪装方块硬度=黑曜石
- [ ] 待实测｜基于 伪装半砖及其上半/下半/双砖变体 再添加一个变体“创造模式伪装半砖” 不可制作 仅能创造模式破坏和放置 且仅能用扳手移除材质不能用扳手拆卸（用于制作车架；2026-09-20 核对：代码已实现，见 spec C1）
- [ ] 待实测｜基于 伪装粱 添加一个变体“创造模式伪装粱” 不可制作 仅能创造模式破坏和放置 且仅能用扳手移除材质不不能用扳手拆卸（用于制作车勾；2026-09-20 核对：代码已实现，见 spec C2）

## dimblend-blocks

- [ ] 待实测｜新建：创造模式洁净伪装板/半砖 同创造模式伪装板/半砖（给个别 carwash 正常洗车时玩家够不到的死角使用；2026-09-29 已实施：独立注册名+独立洁净 BE 类型，天然非车架永不积脏，见 spec §3 C4）
- [ ] 待实测｜更改：创造模式伪装板/半砖 未贴材质时空手右键隐藏、手持扳手时暂时显现、扳手右键恢复正常、隐藏期间 dirty 值不增长（2026-09-29 已实施：BE 级 CreativeHidden 标记（不走方块状态，Sable 无物理扰动）+ 持扳手幽灵显现 + changeDirt 增长总闸，见 spec §3 C5；2026-10-22 拍板修订：隐藏/恢复放开生存（原仅创造，放置/破坏仍仅创造），幽灵显现加冷蓝着色与未贴材质普通伪装块区分；GameTest 6 条（-PwithCopycats））
- [ ] 待实测｜新建：创造模式传动杆 同 create 传动杆但不可挖掘/生存扳手不可拆卸、可套壳、潜行扳手拆壳、不会与蒸汽引擎连接（2026-09-29 已实施；蒸汽引擎侧零代码——连接判定全是注册身份判定，自定义轴天然不被认领，见 spec §12 板块 K；2026-09-29 两轮拍板：扳手按模式分派——创造=原版旋转+潜行拆卸不掉落、生存=互转禁拆；乌木齿轮+黑铁杆识别色）
- [ ] 待实测｜新建：创造模式齿轮 同 create:cogwheel 但不可挖掘/生存扳手不可拆卸、可套壳、潜行扳手拆壳、生存裸齿轮扳手右键变成创造模式传动杆（2026-09-29 已实施，仅小号，见 spec §12 板块 K；模式分派与识别色同上条）

## create:aeronautics

- [ ] 待实测｜生存模式禁止摆放物理组装器：通过破坏自身阻止（2026-09-23 已实施「放行放置+tick 末拆除返还」：真人直回背包（无提示）、机器放置掉落，见 spec F1。取消方案实测物品消失不返还已作废——根因为客户端预测已扣物品而服务端物品净变化为零不再纠正；旧破坏自身的鬼影系事件回调内当场拆除、与放置事务的快照应用/回滚竞争所致，新实现延迟到 tick 末拆除；待实机验证）
- [ ] 待实测｜便携引擎（16 色全算同类）同一动力网络只能有一台，网络不必转起来、零转速静置也生效（2026-09-27 修订：原实现只查放置瞬间与自身起转，传动杆事后接通/机械手放置/蓝图炮等可绕过——改为任何动力块接入即按连通扫描（与转速无关），实体放置的后来者自毁、其余情况随机留一台；通电离合器隔开的两侧不算同网；见 spec F2；待实测）

## create:addon

- [ ] 待实测｜电动马达改为接收到红石信号才开始工作
- [ ] 待实测｜马达收到的红石信号从1-15作为其额定转速的转速比率 1为4rpm 15为额定转速 实时更新（原“仅检测输入时的强度 没有随动”已改为每服务端 tick 随动）
- [ ] 待实测｜电动马达低于4的额定转速所消耗能量与4相同
- [ ] 待实测｜电动马达耗电量基于实际转速而不是设定最高转速（2026-09-20 核对：代码已实现纯线性+4rpm钳定，见 spec D3）
- [ ] 待实测｜电动马达在设定转速高于64rpm时 会在收到任意强度的信号后播放运转声音（播放启动音效，三秒后持续播放运转音效）并在信号结束后播放停机音效（2026-09-23 用户回标"未实现"成立：原实现运转判据读 CCA `active` 字段，但 CCA 1.5.10 只在 writeSafe 写该键、不覆写 write，客户端同步包内永无 "active" → 客户端恒 false、三态机永不触发；已改判据为同步的 `speed`（"Speed" 标签=映射后实际转速），见 spec D4 v1.7；2026-09-23 用户追加：三处音效音量减半、可听范围约 16 格；2026-09-24 用户回标复查：loop/startup 素材为立体声，OpenAL 对立体声源不做距离衰减，16 格范围与线性衰减实际未生效——已降混为单声道（L/R 平均、峰值归一 -1dBFS、采样数不变保循环无缝）；2026-09-24 用户指定运转音素材换 `motor_running (1)`（1.32 秒），播放方式改为运转期间起单次音、忽略素材时长，代码不加淡入淡出、素材不裁剪，降混单声道以保 16 格衰减；实测反馈的淡入淡出为素材自带包络；2026-09-24 用户定：素材不变、间隔改每 5 tick、素材增益 +11dB（峰值 -3.8dBFS），待实机听音验证）
- [ ] 待实测｜交流发电机储存的电能FE 只在无有效转速输入（本 tick 不产电）时自行减少 约每秒减5000FE（2026-09-23 新条目已实施，2026-09-25 用户回标收敛：此前 |rpm|<16 口径有输入也净减少；现 `AlternatorIdleDrainMixin` 判据取产能门精确取反、有输入产电时不扣，每 tick 扣 250 FE、扣到 0 止，2026-09-25 用户改量 1000→5000/s，新开关 alternatorIdleDrain，见 spec D5；待实测）
- [ ] 待实测｜电动马达显示中的 应力量 和 已使用能量 改为实际转速下的响应数值（2026-09-23 新条目已实施：能耗行入参改 |speed|（D3 钳定同步生效、无信号显示 0）；应力量行原版因客户端 getGeneratedSpeed 恒 0 恒显示 0 su，现折算读数改 speed → MAX_STRESS/256×|实际映射转速|；两处挂 electricMotorBehavior，见 spec D6；待实测）
- [ ] 待实测｜电动马达过载锁存（2026-09-26 新条目已实施，见 spec D7）：kinetic 过载且|面板|>64且运转中→记录红石强度并冻结输出（信号/面板/CC 全丢弃、撤信号不停转）、耗电×2、服务端每 tick 中心 enchanted_hit×5 + 每秒 motor_overstress（音量 0.5，与 D4 叠加）；过载恢复或 FE 耗尽（active=false）任一重置；护目镜能耗行锁存期×2；待实测
- [ ] 待实测｜交流发电机过载解列锁存（2026-10-14 新条目已实施，见 spec D8）：发电机应力需求随转速变化落到网络账本上有迟滞（Create 只在拓扑变化时重算应力，转速传播不触发）——改为 kinetic 过载且被驱动中→本机需求应力强制归零并锁定（网络即时解负），服务端每 tick 中心 enchanted_hit×5 + 每 20 tick motor_overstress（音量 0.5，与 D7 同素材）；锁存期 FE 产出也锁 0（2026-10-15 用户需求变更，原"照常空转产 FE"作废；只锁产出、不锁输出，buffer 存量继续流出直至放空，护目镜产能行同步显示 0）；理论转速与锁存时不同即恢复（2026-10-15 拍板改口径，原"归零才恢复"作废；含停机归零，频繁解锁→重锁为接受项）；护目镜应力段锁存期整段隐藏（锁存标志经同步包进客户端）；纯内存不写磁盘 NBT，新开关 alternatorOverstressLatch；待实测
- [ ] 待实测｜蒸汽引擎过载 8 秒内每秒播放 steam_overstress.ogg、在砖块（引擎本体）位置每 2 tick 播 minecraft:cloud（delta=0,0,0 speed=0.05 count=1），解除过载即停（2026-11-26 调整恢复为 8 秒，见 spec H1，开关 steamEngineOverload；待实测）
- [ ] 待实测｜蒸汽引擎过载满 8 秒破坏其传动杆（仍是 powered_shaft 才破、掉落 create:shaft，引擎保留）、播 steam_exhaust.ogg 1 次、在砖块位置每 2 tick 播 minecraft:cloud（delta=0,0,0 speed=0.1 count=5）持续 32 秒且期间引擎为等同岩浆的高温热源，过载解除不中断（2026-11-26 更新，见 spec H2；待实测）


## create:simrail

- [ ] 待实测｜所有砖块内容 防爆防拆 仅限创造模式编辑
- [ ] 待实测｜取消车钩收到红石信号解锁的机制
- [ ] 待实测｜所有列车车钩类型强制为詹式车钩，扳手右键改为充能/取消充能（不再换类型），扳手充能的车钩散发红石粒子（2026-11-02 用户口径已实施，见 spec E10；新开关 `couplerChargeParticles`）
- [ ] 待实测｜扳手充能的车钩在断钩且附近 2 格内没有其他 sable 车钩后自动取消充能（2026-11-02 用户口径已实施，见 spec E11）
- （已确认：列车以 sable 子层级为单位整体运作，音效按转向架粒度播放——见 requirements-spec §E0）
- [ ] 待玩家实测｜生存模式可右键物理转向架（车架），打开原生参数和外观设置；仍不可破坏或用潜行扳手拆卸，冒险/旁观保持限制（2026-10-20 用户反馈原实现未放行，修复 `SimurailBlockGuard`；169 项单测、13 项底盘 GameTest 全通过，包含 `SimurailBogeyInteractionGameTests` 的 4 项：普通/倒置转向架及双手/潜行交互、Sable 组装载具、扳手与破坏防护、模式与车钩开关隔离；客户端界面操作待玩家回归）。
- [ ] 待实测｜增大列车行进声音音量（约目前基础的三倍；2026-09-23 用户条目行进声减半：`BogeyTrackSound.FULL_VOLUME` 3.0→1.5，见 spec E2）
- [ ] 待实测｜整列列车在有速度的时候按速度产生如下动态声音（整车单循环，见下条）
- [ ] 待实测｜所有列车车架会依照行进速度播放行进音效 标准10m/s 音阶1 最低2m/s 音阶0.5 最高16m/s 音阶1.5 淡入5秒、停播淡出1秒；素材为短促单次音、整车 leader 每秒起一条（间隔不随音调拉伸）（2026-09-22 拍板口径已实施：`BogeyTrackSound.LOW_PITCH=0.5`，见 spec E2；2026-09-23 根因修复：淡入起播零音量被 `SoundEngine` 跳过（"Skipped playing sound, volume was zero"），`canStartSilent` 已恒返 true，否则全车架无声；2026-09-24 实测失败收敛：30架各播一条30秒循环叠成混乱声，改整车单源（`TrainLoopLeader` 同子层级/25m车钩邻接连锁选leader、按集群最大速度驱动；车场内60m开外他车链不上，不抢播），停播淡出改为1秒+孤儿看门狗；2026-09-24 改 `motor_running` 短音、播放时机改为 1 秒一次；2026-09-24 用户回标：`motor_running` 是马达素材，换为列车素材 `train-running (2)`（1.14 秒短音），仍每秒一条、音调随速度，停播逻辑不变；待实测）
- [ ] 待实测｜刹车音效 音阶1 音量减半（2026-09-22 拍板音阶 1.0；2026-09-23 用户条目音量减半已实施：`TrainBrakeSoundInstance.BASE_VOLUME=0.5`，松闸维持 1.0）。**批次 1204 重做（取代 v1.8/v1.19 的单架速度门）**：普通施闸声改为真实联挂编组级一次性持续声——有效信号 ON（任一车架 `getBrakeStrength()>1e-6`）且编组最大速度严格 >4 m/s 起播一个单调 epoch（最多 48 条车架声源，近邻 4m 同网格合并），<2 m/s、真实松闸、末影锁存或 `trainSounds` 关闭时同一 epoch 发 STOP，客户端 20 tick 线性淡出；素材自然播完不重播，只有真实信号 OFF 才重置下一轮。`trainBrakeSoundSpeedThreshold` 键与 /dbx 面板项已移除（spec E3）。2026-12-05 用户交付两支定稿素材：普通施闸声改用 `train_break_normal.ogg`（10.01 秒单声道、事件 `train_brake`），末影刹车改用 `train_break_ender.ogg`（5.01 秒立体声、事件 `ender_brake`），末影刹车音调由 0.5 调回 1.0；旧 `train_brake.ogg` 只保留给 `brake_car_couple` 的钩挂播报
- [ ] 待实测｜解除刹车时会播放泄气阀音效（spec E4 口径维持原参数：音量 1.0、音阶 1.0；批次 1204 未改动）
- [ ] 待实测｜刹车和解除刹车音效 所有车架都会播放（2026-09-22 用户回标未实现；2026-09-23 根因修复：① 服务端播音须先 `projectOutOfSubLevel` 投影到世界坐标（车勾同型），此前播局部坐标、声音落在 plot 区车旁听不见；② 触发从 `sable$physicsTick` 移到服务端 `tick()`，静置/休眠列车不断沿；2026-09-24 实测失败收敛：沿只能在受电单架上看到，改沿触发整车补播（`TrainBrakeBroadcast` 半径120m+速度窗1.5m/s，单次上限48，同速邻车误播为接受项）；**批次 1204**：普通施闸声不再以单架沿广播，而是每 `ServerLevel` 每 tick 聚合真实联挂编组后由服务端唯一地 START/STOP 一次性实例，按编组每车架定向声源（客户端 Sable 位姿逐 tick 跟随）；松闸 E4 仍走原 120m/1.5m/s/48 补播。同速并排邻车不再误播（编组按自动车钩真实 partner 拓扑，与无人值守刹车同口径）；待实测）
- [ ] 待实测｜位于幻纱宽轨上面的车架 会在其 y-1 3x3 范围生成下落的末地烛粒子 密度和末地烛相近即可（2026-09-22 口径已实施：`PhysicsBogeyWideGaugeParticleMixin` 纯客户端，见 spec E6；2026-09-23 用户条目：仅 `railways:track_phantom_wide` 精确匹配、其他宽轨不播；2026-10-15 用户拍板修订：范围 3x3→5x5、密度 0.2→0.4 翻倍，E7 锁存 portal 粒子同参数同步改；待实测）
- [ ] 待实测｜无人值守刹车锁存：编组在动（存在 >4 m/s 车架）且编组上没有任何活着的非旁观玩家经 Sable 挂载站在/乘在该编组任一车厢上，连续保持 `trainDeadmanGraceSeconds` 秒（默认 8.0，0-30 经 /dbx 面板、步进 0.1；0=首次扫描即触发）后，仅该编组全列满刹锁存。宽限期完全静默（无动作栏、无预警音）；玩家回到车上 / 编组降到 ≤4 m/s / 任意车架原始红石等级发生变化（通电、断电、正强度间变化）都清零重计；已锁存不受宽限影响，解除仍只由红石等级变化触发，其他编组不受影响。2026-12-07 批次 1205 起值守口径为纯 Sable 挂载（2026-10-15 的距离半径 `trainDeadmanRadius` 删除：全仓没有检测代码读它），见 spec E7'；锁存期间仅锁存车厢播 portal 粒子。2026-10-15 窗子拍板追加：锁存期间强制驱动网络过载（按网络容量 ×1.5 反算转向架 impact，无网络兜底 65536），让"掉下车=事故"触发动力源柴油机 B6 过载惩罚；抢救窗口 = 过载确认 2 秒（红石脉冲解锁/断网）。末影龙龙息幕墙的末影刹车不受宽限影响、始终立即锁存。编译及局部测试通过（含宽限 0 秒/150 tick/160 tick/回到车上重计/降速清零/红石清零/合入 Math.max/已锁存不重开八条边界），实机待测。
- [ ] 待实测｜车架速度大于 4 m/s 时按每个 Sable 结构（`ServerSubLevel`）统一计时：每固定 1.0 秒（可调，范围 0.2-32.0s，配置键 `trainShakeDrawIntervalSeconds`）从该结构所有 &gt;4 m/s 启用车架中仅随机挑选 1 个抽取一次，以（速度值/20×100%）的概率仅对该选中车架施加默认 100 pN（范围 0-1000，配置键 `trainAdditionalLateralForcePn`）的横向力，方向垂直车架方向、随机左右、持续 10 tick（2026-09-24 新条目，v1.9 初版逐车架 1200 pN；2026-11-13 修订为默认 100 pN、范围 0-1000、默认抽签间隔 1.0s、范围 0.2-32.0s、每轮每 Sable 仅随机挑 1 个车架抽取，见 `TrainLateralShakeScheduler` + `PhysicsBogeyLateralForceMixin`，开关 `trainLateralForce`，spec E8；待实测手感）
- [ ] 待实测｜转向架红石信号强度上限：不高于上限的信号原样生效，超过上限统一压到上限（2026-10-10 旧口径为任意强度一律按 1 级计；2026-10-12 已实施：`PhysicsBogeyBrakeSignalCapMixin` 在 `getControlStrength()D` RETURN 把超过 上限/15 的强度压到 上限/15，刹车力度与应力同按修正后强度，上限经 /dbx 面板可调 `trainBrakeSignalCap` 默认 1，见 spec E9；待实测刹车手感）

## Design n' Decor 车灯

- [ ] 待玩家实测｜直接放置的车灯没有聚光效果；手持紫水晶碎片右键后永久启用当前方块的聚光功能，不消耗碎片，首次播放一次末地传送门框填充音效和一阵红石粒子，重复右键不重播。地面和 Sable 载具均适用，仍需车灯亮起；区块重载和组装保留状态，破坏或扳手回收后的物品不带激活状态，重新放置需再次激活。Iris 在场时沿用现有渲染禁用限制（2026-10-20 新需求）。
  - 自动验证：169 项单测、5 项 `FrontlightActivationGameTests` 全通过；实际 DnDecor mixin 加载、所有前灯变体、双手/潜行、权限、存档兼容、破坏/扳手回收再放置、Sable 组装及世界位置反馈、单次粒子广播均已覆盖。地面聚光已由玩家验证，载具聚光画面的客户端回归待实测。
  - 2026-10-20 玩家复核：地面灯最初无聚光的实例尚未激活（保存状态 `lit=true, dimblend_spotlight=false`）；紫水晶碎片激活后确认聚光正常。`/dbxheadlight list` 补充索引灯数量及准星目标的完整方块状态/索引情况，便于区分未激活、未点亮及索引遗漏；本轮未改动渲染算法。
  - 跨 Sable 遮挡调查：现有代码已收集其他载具并逐个追踪网格；确认存在最多 4 个载具网格、单轴最多覆盖 64 格的限制，未找到可直接修复的双小型载具漏光根因。本轮按用户“难改就算了”保留原实现，需客户端控制场景复现后再定。

## enderstorage

- [x] 已取消（2026-11-14）｜取消末影箱（`enderstorage:ender_chest`）与末影水缸（`enderstorage:ender_tank`）的摆放限制：移除 `EnderStorageStructureGuard`、`EnderStorageBlockIds` 与配置键 `enderStorageStructureOnly`，二者恢复全地形可放置；Sable 结构专属存储职责转交 `dimblend_blocks:train_ender_chest`（列车末影物流箱）

## sable 结构空位与岩浆（G 板块配套）

- [ ] 待实测｜行驶载具内部不进水（结构空位拟合，G3 配套衍生）：拟合格不落盘、凸出部分对交互射线透明、区块加载补放走 tick 队列（2026-10-10 实施 + 2026-10-11 穿透/死锁修复 + 2026-11-13 尾迹雪球/预算饥饿/多节车厢轮转重试修复与 `structure_void ⇄ air` 物理/邻格短路，见 spec「G3 配套一」与 `docs/sable-void-fit-chunk-deadlock.md`；待实测）
- [ ] 待实测｜岩浆和岩浆流会按照砖块硬度破坏自身以及周边半径0.25以内的位于sable结构上的砖块 并使其掉落（2026-10-11 新条目已实施：速度=徒手 4 倍（徒手 16 秒的方块浇 4 秒熔毁；2026-10-14 起倍率经 sableLavaMeltSpeed 0.5-64.0 可调、/dbx 面板即时生效且已累进度不清零），硬度只定速度不设阈值、黑曜石级默认约 62.5 秒等效抗岩浆、硬度负免疫；接触中断进度清零；掉落走方块自身规则、容器内容物并入、投影位置播破坏粒子音效；熔毁进行中在方块投影位置每轮扫描播 block.fire.extinguish（持续浇淋即持续嘶声，2026-10-13 增补）；拟合只保留安全柱顶（下方仍是投影格或补的封口格）的熔岩、其余驱逐，单格柱/悬空柱顶补封口格，熔穿后投影收缩岩浆逐层推进（2026-10-26 屋顶阻断：体素化只收非空气方块、舱内空气不在投影，故封口格不可少；自然浇淋按柱顶 +1 格接触）；`#dimblend_experience:lava_melt_immune`（继承 `#create:non_breakable`）内的机械不可破坏部件（转向架/自动车钩）免疫不熔（2026-10-14 增补）；`SableLavaMelt`/`LavaMeltMath`，新开关 sableLavaMelt + 倍率 sableLavaMeltSpeed，单测 22 条 + GameTest 14 条（含 2026-12-24 需求 7：单方块熔毁硬下限 3 秒 = 60 tick，硬度 0 的红石类不再瞬熔、倍率调到 64 也突破不了，见下「2026-12-24 需求 7」节），见 spec G6；待实测）

## createegg-production

- [x] 已完成｜产蛋器放在 sable 结构上时 玻璃罩里面的鸡要能显示出来 孵化器本来就正常不用动（2026-10-15 v6 已实施并实机验收通过：根因是鸡几何烤在方块模型里且整块 translucent、Sable 子层级渲染不按距离排半透明 quad，玻璃先写深度把鸡剔掉；烘焙完成时把产蛋器方块模型换成按渲染层拆分的包装模型——鸡归 cutout、底座/玻璃/草留 translucent，cutout 层恒先于 translucent 层画，主世界/Sable 单块/Sable 区块化三条路径一致；`EggCollectorModelInstaller` + `EggCollectorLayerSplitModel`，无 mixin、纯客户端、无开关，见 spec G7；前三轮 BER 兜底方案实机未通过已删除，复盘见 `docs/createeggproduction-egg-collector-chicken-handover.md`）

## 2026-10-16 水处理与照片补充

- [ ] 已实施、待完整实机验收｜净水链重做、滤芯最高纯净度降低与寿命调整；删除旧净化和堵塞滤芯清洗，保留过滤器功能；详见 compat-water-2026-10-16.md。
- [ ] 已实施、待完整实机验收｜铜水槽恢复配方、/dbx 无限水开关（默认关闭）、有限储水与纯净度保留；协议 v18。
- [ ] 已实施、待完整实机验收｜铜龙头连续空滴 15 秒后每秒流失 1mB，关闭/恢复灌注/无来源复位；2026-12-06 起铜龙头**仅手动**：红石不再算输入（放置恒关闭、不排红石 tick、历史 `POWERED=true` 静默清零、点击/扳手不再被红石锁拦），见 spec 与 `compat-water-2026-10-16.md`。
- [ ] 已实施并通过客户端截图验证｜Camerapture 1.10.12 照片在普通/发光展示框内等比例满格显示。
- [ ] 已修复并通过地面/Sable验证｜动力电池放电方向与外部网络相反引发自动破坏后，旧 BE 继续写回导致方块复活；KineticBatteryLifecycleMixin 在 updateLevel 校验实例身份。外部 -32rpm / 电池 +64rpm 用例先红后绿，地面与 Sable 局部 GameTest 和完整客户端精确冲突路径均通过。普通扳手拆卸不是此问题触发。

## create:connected 无线红石与蹲姿取证（2026-10-24）

- [ ] 待实测｜linked 拉杆/按钮/模拟拉杆/油门杆频率设置、底座交互、放置与物品计数保持一致：统一使用按右键包精度量化的事件命中，避免 `COLLIDER` 穿过无碰撞 linked、支撑面误判及 Sable 双端独立射线分流；保留扳手、蜜脾/斧、蜡锁和潜行底座 `CONSUME` 语义。FakePlayer/Deployer 保留原路径，详见 spec G9。
- [ ] 待玩家取证｜车上“蹲着站不起来”：管理员执行 `/dbx linkeddiag`（权限 2 级）开启后复现；无权限玩家由管理员或 `config/dimblend_experience-client.toml` 开启。提供 `logs/latest.log` 或 `logs/debug.log` 中 `[linked-diag]` 行。日志同时包含 Shift、真实 crouch/pose、站立/蹲下/游泳适配、AABB、右键命中和 Sable 三套位姿；dedicated server 的客户端与服务端需分别开启。发射器附件无实体碰撞，本轮不先改站起逻辑。

## 2026-10-31 批次增量（R1/R2/R4/R8/R11/R19/R20）

- [ ] 待实测｜NVG 低电量遮罩按用户给定分段曲线：电量 60→25、50→35、40→45、30→55、20→75、10→85、0→95（不透明度 %，锚点间线性插值，30→20 段斜率 2），60% 以上不遮罩，负值按 0（95%）；取代「50% 起线性、85% 上限」（`NvgBatteryFadeLayer`，见 spec 板块 M）。
- [ ] 待实测｜探照灯照亮「向下流动」的岩浆：`FALLING=true` 的竖直柱即使上方是同种流体也逐格上报，`LavaBoxOutline` 相邻盒合并成竖管轮廓；观察者烈焰人触发范围随之扩大到岩浆柱（`HeadlightLavaColumn`，见 spec G10）。
- [ ] 待实测｜岩浆融毁在车顶截断：熔穿孔保留封口塞（四条守卫：世界侧仍是 structure_void、正上方 ≤3 格内是岩浆、孔比一格深、本车该柱仍有 target），接触判定「往上多收一格」只对每根世界柱最高方块生效；整舱不再被垂直岩浆柱一次灌穿（`VoidFitMeltSeal`/`LavaContactScan`，见 spec G6）。
- [ ] 待实测｜factory_blocks 风扇系列加入切石机：fan / fan_on / fan_four / fan_four_on / fan_malfunction / fan_malfunction_on 各一条「铁块×1 → 方块×4」，`medium_fan` 因碰撞箱问题保持不可制作（生存无产出途径，仅创造物品栏可见）；`runData` 在本机 dev 运行起不来，6 条 JSON 为按模板手写（见 `FactoryStonecuttingBlocks`）。
- [ ] 待实测｜绑定诅咒装备脱下 → 60 分钟「绑定诅咒」：新效果 `dimblend_experience:binding_curse`，图标为凋零图标拷贝、粒子色取凋零颜色，生命上限强制压到 2（`MAX_HEALTH` 瞬态 -18），牛奶与不死图腾解不掉，`/effect clear` 不额外拦截、死亡照常清空；重新穿上任意绑定诅咒装备即解除，切创造即解除；重复脱下刷新到 60 分钟不叠加。
- [ ] 待实测｜消失诅咒装备点击触发：每一次鼠标左/右物理按键（含 GUI 点击与空挥）上报服务端，四盔甲+双手每件带 `PREVENT_EQUIPMENT_DROP` 的装备各自独立掷 0.05%，命中清空该槽不掉落、同播 `entity.item.break` 与 `entity.evoker.prepare_wololo` + 5 粒子；创造模式不触发；概率 0.0005 为常量（不进 /dbx 面板）。

## 2026-11-12 批次（转向架交互、Y=66 平面锁、直播兼容三项、Create 单格对开门）

- [x] 已完成并通过整合包实机验收｜转向架（`simurail:physics_bogey`，含正置与 `INVERTED`）右键仅限双手皆空或手持扳手（`create:wrench` / `#c:tools/wrench`）打开 `PhysicsBogeyMenu`；连创造模式的潜行+扳手也禁用（扳手永远只开菜单，绝不旋转 `onWrenched`、绝不拆毁 `onSneakWrenched`）；其余手持物品（站立/潜行、主手/副手）一律走正常放置/物品交互并跳过菜单，事件取消时服务端同步背包消除客户端预测扣数错位（`SimurailBlockGuard` / `SimurailSurvivalInteraction` / `PhysicsBogeyInteractionMixin`，见 spec §18.1 与 `docs/DECISIONS.md`）。
- [x] 已完成并通过整合包实机验收｜旋转维度车架承载力改为硬锁车底平面 `Y=66.0`（`entry.nominalHeight()`）与俯仰/翻滚：在 `dimblend:rotating` 内锁定 `{LINEAR_Y, ANGULAR_X, ANGULAR_Z}`、放开 `{LINEAR_X, LINEAR_Z, ANGULAR_Y}`（直轨、道岔、贝塞尔弯道、`ZO` 侧线通用），同时覆盖已登记底盘与未登记的带转向架车体，不触碰刚体 `MassData`（重量与牵引力参数不变），零 `RailJointLocks` 依赖（`ChassisRailLock` / `ChassisRailLockRules`，见 spec §18.2）。
- [x] 已重新定位并修复｜Loot Journal 拾取提示物品图标丢失（2026-11-10 与 2026-11-14 玩家报告「文字还在、图标不见」）：**原「ImmediatelyFast `hud_batching` 致图标丢失」归因已被实拍与玩家 spark `SOURCES` 否定**（玩家端未装 ImmediatelyFast；本机 `b689741^` 门控恒 `false` 时 `item3_loot_journal_icons_*.png` 图标正常），旧兼容层（`LootJournalHudCompat` + `GuiGraphicsBufferSourceAccessor`）已删除，仅保留默认关闭的只读诊断 `-Ddimblend.lootjournal.icon.diag=true`；**真实根因**经玩家实际 `config/obscuria/loot_journal-client.toml` 第 44 行与 `loot_journal-neoforge-1.21.1-6.2.2.jar` 字节码确认为 `elementOrder = "COUNT 4px NAME 4px ICON 4px TOTA"`（漏写末尾 `L`）使 `LayoutParser#createElement("TOTA")` 抛异常，`ConfigCache#refresh` 捕获后回退到仅含 `NAME` 的 `PickupLayout.DEFAULT`，现由 `LootJournalLayoutSanitizerMixin` + `LootJournalLayoutSanitizer` 自动修复并保留合法自定义布局（见 spec §18.3、`render-compat-diagnostics.md` §2/§3.2）。
- [x] 已完成并通过整合包实机验收｜列车/Sable 子层级上机械动力石磨（`create:millstone`）/粉碎轮（`create:crushing_wheel`）等受追踪粒子的视觉偏移：挂入 NeoForge 21.1.249 实际调用的 5 参数 `ParticleEngine#render`，把 `Tick 0`（`prevPose = logicalPose`）与 `Tick 1+`（`prevPose = lastPose`）粒子先逆变换回 plot 局部空间插值，再经 `ClientSubLevel#renderPose(partialTick)` 正变换到世界坐标；不动 `kaleidoscope_cookery:millstone`（`SableParticleEngineRenderPoseMixin` / `SableParticleRenderPoseMixin` / `SubLevelParticleRenderPose`，见 spec §18.4）。
- [x] 已完成并通过整合包实机验收｜Sodium `animate_only_visible_textures = true` 下 Sable 子层级动画贴图冻住：补齐流动水/流动岩浆与模组流体（`FluidTags` + `IClientFluidTypeExtensions`）、Copycats+ 等 `BlockEntity#getModelData()` 伪装材质 quad、`VanillaSingleSubLevelRenderData` 单方块子层级（含 `ModelData` 引用失效）、以及 `F3+T` 资源重载后的图集探针代次作废；修正 `SodiumSpriteAnimationBridge#readActive` 的 `MethodHandle.asType` 回读签名（`SubLevelAnimatedSprites` / `SableSingleBlockSpriteAnimationMixin` / `SodiumSpriteAnimationBridge`，见 spec §18.5）。
- [x] 已完成并通过整合包实机验收｜Create 四种门（`create:andesite_door` / `create:brass_door` / `create:copper_door` / `create:train_door`，不含 `framed_glass_door`）单格对开：手持同种门再次右键消耗 1 个（创造不消耗）把当前门置为 `dimblend_paired=true`（逻辑仍占 1 格，不写邻格），左合页补右扇整体左移 0.5 格、右合页补左扇整体右移 0.5 格（居中跨 `[-0.5, +1.5]`）；关门碰撞箱与选框为 `[-0.5, +1.5]`、开门碰撞箱清空并保留外移双扇选框与越界射线拾取（含地面与 Sable 子层级）；四种门全面禁用普通扳手旋转、保留潜行扳手拆除；红石充能与单门完全一致；工具或潜行扳手拆除对开门均掉 2 个同种门（含 `dimblend:rotating` `|Z|>32` 的对开列车门，未配对单扇列车门在 `|Z|>32` 仍掉 1 个火车机壳）；四种门悬浮提示追加“手持再次右键可变为单格对开”（`SlidingDoorPairing*` / `RailwayCasingRecovery`，见 spec §18.6）。

## 2026-11-12 第二批（粉碎轮粒子、特殊维度进度、CDG 原油区块、显示连接器、望远镜 64、折跃门推 Sable、列车横向抖动）

- [x] 已完成并通过单测 + 整合包部署装载验收｜Sable 子层级上的粉碎轮（`create:crushing_wheel` / `dndecor:*_crushing_wheel` / `create:crushing_wheel_controller`，不动石磨）粒子位置偏移修复：消除 `CrushingWheelControllerBlock` 16×13×16 碰撞盒触发 `ParticleMixin#sable$moveWithSubLevels` `>0.5` 格挤出与 `sable$kickFromTracking` 脱钩、`CritParticle` 构造器内预跑 `tick()` 把 plot 坐标送进帧间位姿差、以及 `RotationIndicatorParticle` 每刻硬写回 `origin` 的脱钩（`CrushingWheelParticleScope` / `SableParticleRenderPoseMixin` / `SableCritParticleInitMixin` / `CrushingWheel*Mixin`，见 spec §19.1）。
- [x] 已完成并通过单测 + TrainTripWorld 实机进档触发验收｜特殊维度进度改为进入原维度任意生物群系即可获得：新增 8 个 `#dimblend_experience:orig_dim/<dim>` 群系标签，覆盖 15 个纯进入维度进度 + 5 个整合包运行期生效的带维度锁动作进度，并为未安装蜜蜂维度的 5 个次元酒窖残留节点补齐 `neoforge:mod_loaded` 自动隐藏（实机服务端进度总数 `9446 -> 9441` 零报错，在旋转维度内切换天境/暮色/幽匿暗域/虚空/恒星之光/下界群系当场触发 `[云端之上]`/`[危机四伏的天域]`/`[暮色之门]`/`[基岩之下]`/`[虚空]`/`[万星之空]`/`[热浪扑面]`/`[勇往直下]`，见 spec §19.2）。
- [x] 已完成并通过单测 + TrainTripWorld 实机新区块生成与勘探仪验收｜CDG 含油区块仅对新生成区域取消无限油田并按 10% 折算有限储量：`ChunkEvent.Load#isNewChunk()` 记入 `CdgNewOilChunksSavedData`，对新生成区块抑制 `OIL_CHUNK_INFINITE_THRESHOLD` 升无限、基础储量乘 `10%`（向上取整保正值），并同步缩放新区块上 `OilScannerItem` 的高低油量判定阈值；已生成区块完全保持原行为（`CdgOilBalance` / `OilChunksSavedDataMixin` / `OilScannerItemMixin`，见 spec §19.3）。
- [x] 已完成并通过单测 + 整合包部署装载验收｜取消显示连接器（`create:display_link`）范围限制：`DisplayLinkUnlimitedItemMixin` 在 `DisplayLinkBlockItem#getMaxDistanceFromSelection` 返回 `Integer.MAX_VALUE`（保留同维度校验且兼容 Sable `double` 平方比较），`DisplayLinkUnlimitedTargetMixin` 在 `DisplayLinkBlockEntity#getTargetPosition` 头部直接返回 `worldPosition.offset(targetOffset)`（绕过 Sable 尾部 `range * range` 归零与 32 位平方溢出，见 spec §19.4）。
- [x] 已完成并通过单测 + 整合包部署装载验收｜望远镜最近标记距离由 128 格降至 64 格（`dimblend-spyglass` `SpyglassDistance.MIN_BLOCKS = 64.0`，见 spec §19.5）。
- [x] 已完成并通过单测 + 整合包部署装载验收｜折跃门推 Sable 改为任意模式 ≥1 名玩家在任意 Sable 子层级上即推进所有西侧进门的 Sable（含无人挂车）；0 人在任何 Sable 上时保持门内锁停防溜车（`dimblend` `WarpGateMotion` / `WarpGateSableCrossing`，见 spec §19.6）。
- [x] 已完成并通过单测 + `-PwithChassis` Rapier 真物理 GameTest（21/21）+ 整合包部署装载验收｜列车横向抖动力恢复实效（用户拍板 `sway_plus_micro_roll`：水平微晃 + 限幅 `±2.5°` 轻微侧倾）：对未开启 `allowLateralOffset` 的转向架在 `trainLateralForce` 启用时开放 `±0.12 m` `LINEAR_Z` 游隙并施加按载重缩放的水平弹簧阻尼回正（`ω=6.0 rad/s, ζ=0.65`）；`ChassisRailLock` 严守 `Y=66` 与车头零俯仰（`ANGULAR_Z=0°`），非抖动期以 `[0°, 0°]` 硬锁翻滚轴（静止偏载不歪斜），横向抖动脉冲触发时动态放开纵向翻滚轴至 `±2.5°` 并挂载弹簧阻尼电机，同时按质量与转动惯量分别归一化水平冲量与侧倾扭矩冲量（`TrainLateralForceMath` / `PhysicsBogeyLateralForceMixin` / `ChassisRailLock` / `ChassisWorldAnchorGameTests#microRollPulseAllowsCappedTwoPointFiveDegreeRollAndResettlesFlatAtDeck66`，见 spec §19.7 与 `docs/DECISIONS.md`）。

## 2026-11-14 批次（显示连接器读取物品保险库存量与思索来源）

- [ ] 待实测｜显示连接器（`create:display_link`）可直接贴附于物品保险库（`create:item_vault`）、纵向物品保险库（`create_connected:item_silo`）及集装箱（`dndecor:container` 及其染色/纯色变种，共用方块实体 `dndecor:dyed_container`）任意面/任意段，读取整台拼接多结构内容：功能选项提供「读取存量-计位」（`dimblend_experience:vault_storage_groups`，总量=总格数，数量=非空格数，单件或 16/不可堆叠物品均算占据 1 组）与「读取存量-计件」（`dimblend_experience:vault_storage_items`，总量=总格数×64，数量=Σ `count×(64/maxStackSize)`，64 堆叠算 1 件、16 堆叠算 4 件、不可堆叠算 64 件）；显示选项提供「数量/总量」「进度条」「百分比」三档；并为显示连接器思索（`AllCreatePonderTags.DISPLAY_SOURCES`）补充物品保险库、纵向物品保险库、集装箱三项读取来源（`VaultDisplaySources` / `VaultStorageDisplaySource` / `VaultInventoryReader` / `VaultStorageMath` / `SupplementPonderPlugin`，6 项 JUnit + 2 项 GameTest 通过，见 spec §20）。

## 2026-11-14 粉碎轮粒子坐标精度（float → double）与 Loot Journal 布局容错

- [ ] 待实测｜Sable 子层级上的粉碎轮（`create:crushing_wheel` / `dndecor:*_crushing_wheel` / `create:crushing_wheel_controller`）粒子「位置固定偏移、挪动方块才换地方」：Create 6.0.10 用 `(float) pos.getX() + rand.nextFloat()`（`i2f / fadd / f2d`）算生成点，而 plot 坐标从 `20,480,000` 起、`float` ULP = `2.0`，抖动被整体舍掉、奇数坐标再挪满 1 格；改为在 `needsExactDouble`（`|v| >= 2^23`）时用 `(double) coordinate + jitter`，随机数消耗与阈值以下路径保持 Create 原样（`CrushingParticleMath` / `CrushingWheelControllerParticleMixin` / `CrushingWheelControllerBeParticleMixin`，见 spec §19.1.1）。
- [ ] 待实测｜Loot Journal 拾取提示图标消失修复：移除已证伪的 `ImmediatelyFast` `bufferSource` 切换兼容层，新增 `LootJournalLayoutSanitizerMixin` 在 `LayoutParser#normalize` 入口自动修复 `elementOrder` 拼写错字（如玩家配置第 44 行 `"COUNT 4px NAME 4px ICON 4px TOTA"` → `"COUNT 4px NAME 4px ICON 4px TOTAL"`），避免 `ConfigCache#refresh` 异常回退至只剩 `NAME` 的 `PickupLayout.DEFAULT`（见 spec §18.3）。

## 2026-12-06 批次（调参面板整批确认、协议版本、铜龙头仅手动、车载信标）

- [ ] 待实测｜调参面板改为「草稿 + 确认」制：每次编辑只是本地草稿，确认时发一个整批包，服务端全有或全无地应用（逐 owner 只存一次盘，任一步失败按逆序整批回滚），取消/二次 Esc 放弃草稿；`TuningOption` 52→53（新增「死亡保留物品」）；面板与 `/dbx tune` 不再要求权限等级 2（性能检查向导仍保持 2）；面板文案三语（`zh_cn` / `zh_tw` / `en_us`）；面板协议 35→36。
- [ ] 待实测｜主面板两个「仅本地」开关：既有的天空时间诊断，与新增「隔墙视觉效果」（`bandRiftVisual`，默认开、client-only；关闭后停画列车隔墙外的远景天幕/红色反向薄膜/雾过渡并停发假景请求，物理墙与传送门不受影响）。
- [ ] 待实测｜死亡保留物品：服务端配置 `keepInventory` 默认 true，作为唯一真值写入原版 `keepInventory` 游戏规则，对所有维度生效。
- [ ] 待实测｜协议版本同步：望远镜 `dimblend_spyglass` 9→10（测量进度包加整数百分比）；万用表季节 1→2（热带标志与「无帧」哨兵）。

## 2026-12-15 M3 水源分级与流水继承

- 新生成区块以 YAT 高度带为基础。整合包中 Y≤47 或 Y≥101 为过滤（1），其余为肮脏（0）。六面相连的整片源水跨高度、跨区块共计 1～3 格时，仅将其中的过滤格升为杀菌（2）。旧区块不补算。
- 水源独立锁档。开挖、连接其他水体、长出海带都不改变已有源水档位。移除后再放水只按高度分级。水平转源须至少两格有效来源、全部同档且为 0 或 1，结果继承该档。杀菌水不可复制。
- 流水取所有可达上游水源最低档，截断污染后服务端立即重算。取水和 Jade 共用结果。炼药锅保留自身数据，Sable 载具区块不参与锁档和转源限制。

## 2026-12-24 需求 7（G6 岩浆熔毁 3 秒下限）与蒸笼提示文案

- [ ] 待实测｜岩浆熔毁单方块最快 3 秒：任何方块被岩浆浇淋（含硬度 0 的红石线/红石火把/中继器等瞬破方块）单次熔毁都至少浇满 60 tick（3 秒）——每 tick 进度硬钳制 `1/60`（`LavaMeltMath.MIN_MELT_TICKS=60`、`MAX_PER_TICK_PROGRESS=1/60`）且不受 `sableLavaMeltSpeed` 倍率突破（调到上限 64.0 也压不到 60 tick 以下：铁块原始 7.8125 tick、石头原始 37.5 tick 均钳到 60）；硬度 0 不再按 `1/0` 瞬熔，与其它方块统一从 0 累计；`SableLavaMelt` 进度改 `Long2DoubleOpenHashMap` 用 double 累计（float 累加 12 轮只到 0.99999994 会多等一轮）。铁块 125 tick、黑曜石 1250 tick 等原本 >60 tick 的不受影响；首次接触后 60–70 tick 熔穿（5 tick 扫描节拍 + ≤5 tick 发现延迟）。单测 `LavaMeltMathTest` 9 条锁定（含红石线级 2.0F/不需工具→60 tick、@64 倍铁块→60 tick、黑曜石 @64 倍 78.125 tick 不受影响、负硬度免疫、11 轮 55 tick < 1.0 / 第 12 轮 60 tick ≥ 1.0）；G6 相关共 22 条单测 + 14 条 GameTest（轮询窗口与存活点已逐条复核无需改数，GameTest 本轮未实跑）；见 spec G6 第 3 条。待实测。
- [ ] 待实测｜蒸笼物品提示文案改为「篝火+汤锅+水 点火加燃料开蒸」（zh_tw「篝火+湯鍋+水 點火加燃料開蒸」/ en_us「Campfire + stockpot + water: light it, add fuel, and steam」）：三语 lang 同键替换，`CookwareTooltipHandler.STEAMER_DESCRIPTION_FALLBACK` 同步，新增 `CookwareTooltipHandlerTest` 锁定回退常量与三语 lang 一致；待实机看提示行。
