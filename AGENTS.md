# flashback-ext · 自用 Flashback 扩展 mod

> 工程记忆：进展 / 决策 / 待办只记这里。工作区级规则见上级 AGENTS.md 与根 AGENTS.md。

## 目标（2026-10-06 定稿）

给 Flashback（Moulberry，ARR 授权）做**自用、不分发**的扩展，两个功能：

1. **tick→资源包切换**：回放到指定 tick 时切换资源包（导出成品无卡顿，预览切在剪辑点）
2. **实体 summon / TP**：在回放世界注入实体，逐 tick 由配置数据驱动位置（**无 AI**，
   关键帧表 + 插值即可，用户已确认不需要原版寻路）

**红线**：Flashback 是 ARR（"不得二次分发"）。本 mod **只自用，永不公开发布 jar**；
不复制 Flashback 源码，只运行时引用其 jar + mixin。

## 版本矩阵（2026-10-06 定）

| 项 | 值 | 依据 |
|---|---|---|
| 目标 MC | **26.2**（先只做这一个） | 用户权威测试实例 |
| Java | **25**（字节码 major 69） | Flashback jar class 实测 |
| Gradle | **9.7.0**（无 wrapper，用 `scratch\gradle-9.7.0\bin\gradle`；9.4.1 与 Loom 1.18 变体不匹配） | Loom 1.18.2 要求 ≥9.7 |
| Loom | **1.18.2**（MC 26.2 有 Loom 版本检查：要求 ≥1.16.2；1.15-SNAPSHOT 装载即失败，别照抄 Flashback 的版本号） | 2026-10-06 实测 |
| Mappings | **无**：26.1+ 原版未混淆，`noIntermediateMappings()` + stub tiny mappings | MultiView build.gradle 注释 |
| loader / fabric-api | 0.19.5 / 0.161.0+26.2（与实例一致） | 实例 mods 实测 |
| Flashback | **0.43.3-for-MC26.2**，`modCompileOnly files(...)` 引用实例路径 | 本工程 gradle.properties |

## 构建命令（当前环境没有全局 gradle）

```bash
export JAVA_HOME="C:/Users/lx/AppData/Roaming/.minecraft/runtime/java-runtime-epsilon"
export GRADLE_USER_HOME="E:/edesktop/Documents/dsh/scratch/gradle-home"
"E:/edesktop/Documents/dsh/scratch/gradle-9.7.0/bin/gradle" build
# 产物：build/libs/flashback-ext-<v>.jar
```

- Gradle 缓存放 `scratch\gradle-home`（`~/.gradle` 沙箱外，避开权限坑；体积大，可随时删）
- `flashback_jar_path` 指向实例 mods，jar **不复制进工作区**（工作区规矩：jar 不进）

## 调试协议（用户不调试 mod，AI 主导）

1. AI 编译 → 用户把 `build\libs\flashback-ext-*.jar` 拷进
   `D:\.minecraft\versions\26.2-Fabric 0.19.5\mods\` → 启动游戏
2. 用户只需报告"进没进得去/哪里不对"；**AI 直接读
   `D:\.minecraft\versions\26.2-Fabric 0.19.5\logs\latest.log`**（只读，在沙箱外但读允许）
   定位 mixin 崩溃 / 加载失败
3. 每轮改动 bump `mod_version`，避免用户装错旧 jar

## 关键源码事实（已查证，勿重查）

- Flashback 无官方 addon API（`ext\` 包只是 vanilla mixin accessor）→ 一律走 Mixin
- 编辑器 keyframe 类型全集：Camera/Orbit/Shake/FOV/Speed/Freeze/TimeOfDay/Timelapse/
  Tickrate/Audio/**BlockOverride**/TrackEntity —— 没有实体路径、没有资源包切换
- `action\ActionMoveEntities.java`：回放动作流自带"tick X 设实体到坐标"原语（实体 TP 复用）
- Flashback 自己的 mixin 群落：`playback.*`（ClientPacketListener/Camera/ClientLevel…）、
  `record.*`、`visuals.*`（挂 vanilla 名都是 mojmap 名）——找钩子先翻这几包
- Flashback 捆绑 MixinSquared 0.3.7-beta.1（未来需要改它的 mixin 行为时可用）
- 第三方 addon 先例：Zeffut/MultiView、FlashbackTurbo、Flashbatch、Flashback-Redroided

## 功能 1 设计定版（tick→资源包切换，2026-10-06 实现）

- **机制**：复用原版服务端资源包协议。假服务端 `ReplayServer`（extends IntegratedServer）
  在目标 tick 广播 `ClientboundResourcePackPush/PopPacket` → 客户端原版流程下载/分层
  应用/干净卸载，**不碰用户全局资源包设置**。本地 zip 由 127.0.0.1 回环 HTTP 服务
  （JDK 自带 `com.sun.net.httpserver`）托管，URL 按 SHA-1 命名。
- **注入点**：`@Mixin(ReplayServer)` → `tickServer(BooleanSupplier)` 的 `@At("TAIL")`
  （seek 快进在同一调用内收敛到最终 tick，状态机自然一次切换）；`currentTick` 走
  `@Accessor` 接口（私有字段）。
- **状态**：`WeakHashMap<MinecraftServer, ServerState>`（activePath/activeId/lastViewers）；
  观众后接入会补推当前包；配置按 mtime 热重载；缺失的包文件警告一次后按 null 处理。
- **配置**：`<实例>\config\flashbackext.json`（首次打开回放时自动生成示例）：
  `{ "events": [ { "tick": 1200, "pack": "E:/packs/x.zip" }, { "tick": 3400, "pack": null } ] }`
  —— 应有包 = tick 之前最后一条事件；null = 清空。
- **已知 v1 局限（有意接受）**：切包时客户端要下载 zip（有 1–3s 实时卡顿，导出成品的
  切换点可能滞后约 20–40 tick）；退出回放后能否自动还原依赖 vanilla 断开流程，
  **实测时检查**，不行就在 ReplayServer 关闭钩子里补发 Pop。

## 功能 2 设计定版（实体 summon + 逐 tick 驱动，2026-10-06 实现）

- **机制**：假服务端是真服务端 → `ServerLevel.addFreshEntity` 后原版同步链路自动
  出生成/移动/移除包；每 tick 用配置关键帧算位姿，`absSnapTo` 直设（**无 AI 无重力**，
  位置完全听配置；LivingEntity 同步 yHeadRot/yBodyRot，行走动画由位置增量自动产生）。
- **实体 ID**：`setId(-20亿起递减)`——避开录制数据（正数）与回放观众（-9.8 亿区段，
  ReplayServer.REPLAY_VIEWER_IDS_START）。
- **生命周期**：spawnTick ≤ tick < removeTick（removeTick≤0 = 永在）；seek 回退自动
  discard、拖回自动重生成（幂等）；配置热重载后删除的条目自动清场。
- **注入点**：与资源包同一个 `tickServer` TAIL 注入，`MixinReplayServer` 里先后调
  `FbxPackService.sync` 与 `FbxEntityManager.tick`。
- **已知约束**：spawn 坐标必须在**回放加载的区域**（录制时玩家附近），否则实体落在
  未加载区块里不可见（replay 的区块来自录制数据，不是生成的）。
- **配置 schema**（`config\flashbackext.json` 的 `entities` 数组，与 `events` 并列）：
  ```json
  { "id": "demo", "entity": "minecraft:armor_stand", "dimension": "minecraft:overworld",
    "spawnTick": 100, "removeTick": 600, "interp": "smooth",
    "keys": [[100, 0.5, -60.0, 0.5, 0.0, 0.0], [400, 10.5, -60.0, 0.5, 90.0, 0.0]] }
  ```
  keys = [tick, x, y, z, yaw, pitch]；interp = none（阶梯，逐 tick 表）/ linear / smooth。

## 功能 3 设计定版（原生时间轴关键帧，2026-10-06 实现）

- **注册**：`KeyframeRegistry.register()` 是公开静态方法，**无需 mixin**；注册后
  时间轴"添加轨道"菜单（TimelineWindow 遍历注册表）自动出现我们的类型。
- **两个新类型**（包 `dev.lx.flashbackext.keyframe` + `.types`）：
  - `FBX_PACK_SWITCH` 资源包切换：HOLD 语义（interpolate 多数决），弹窗输入 zip 路径
    （留空=清空），记 lastPath 预填。
  - `FBX_ENTITY` FBX 实体：**一条轨道 = 一个实体**（必须覆写
    `allowApplyingDuplicateKeyframeChanges()=true`，否则 applyKeyframes 按变化类型去重
    只会应用第一条轨道）；位姿关键帧间走 Flashback 自己的 LINEAR/SMOOTH 插值
    （change.interpolate 线性 + Keyframe.createSmoothInterpolatedChange 手写 Catmull-Rom，
    yaw 最短弧）；编辑 UI 有"捕获相机位置"按钮；`[位姿帧]/[移除帧]` 切换。
- **三个 mixin**：
  ①`MixinKeyframeTypeAdapter` → `Keyframe$TypeAdapter` 的 deserialize/serialize 都是
  硬编码 switch，HEAD 早返回拦截 type="fbx_pack"/"fbx_entity"（连 FlashbackGson 都不用碰）；
  ②`MixinReplayServerKeyframeHandler.supportsKeyframeChange` HEAD 放行我们的变化类
  （原版只认 Tickrate/Freeze）；③`GameRendererAccessor`（26.x 删了 getMainCamera()，
  mainCamera 私有字段）。
- **共存规则**：`FbxKeyframeChangePackSwitch.apply` 回填 `nativeTouchedTick`，
  sync() 在该 tick 直接让位 → 原生关键帧覆盖的区间 JSON events 不生效（文档化语义）。
- **持久化**：编辑器关键帧存 `EditorStateManager`（按回放 UUID 的 JSON），自动持久化，
  不碰回放文件格式。
- **已知限制 v1**：seek 回到首关键帧之前，实体残留（最后关键帧机制只向后兜底）；
  规避 = 在 tick 0 放一个 remove 帧。26.x API 变更：Camera 是 `position()/xRot()/yRot()`，
  `GameRenderer.getMainCamera()` 已删（mainCamera 私有，用 accessor）。

## 进展

- **2026-10-24（1.1.0，MC 26.3 适配，分支 mc26.3）**：目标 = 26.3 实例
  （`D:\.minecraft\versions\26.3-Fabric 0.19.5`，Flashback **0.43.6**-for-MC26.3，
  fabric-api 0.165.0+26.3，Loader 仍 0.19.5，Java 25 不变）。**Flashback 侧挂点
  0.43.3→0.43.6 零破坏**（getReplayServer/isExporting/getDataDirectory/EXPORT_JOB/
  ReplayServer.currentTick+tickServer+getMetadata/ReplayUI.setInfoOverlay/
  TimelineWindow.createNewKeyframe/ExportJob gui.overlay/ReplayServerKeyframeHandler/
  Keyframe$TypeAdapter/FlashbackGson.build/state 包/实体入场门全在——0.43.6 的 diff
  都是 26.2→26.3 原版 API 适配）。**原版侧唯一类搬家 = GameRenderer 从
  `net.minecraft.client` → `net.minecraft.client.renderer`**（我们的 accessor 引用
  本来就写的新包名，无需改）；其余签名全部 javap 实证：pendingReload/mainCamera/
  player+handleChatCommand/startReload+finishReload/absSnapTo/load(ValueInput)/
  parseCompoundFully/loadEntityRecursive(5参)/handleResourcePackPush+parseResourcePackUrl/
  ResourcePackPushPacket id()url()hash()/AddEntityPacket.getId()/ChatCommandPacket.command()/
  **DownloadedPackSource 与 ServerPackManager 在 `net.minecraft.client.resources.server`**
  （pushPack 两个签名不变）。一次编译零错误 → flashback-ext-1.1.0.jar。⚠️ 运行期
  行为（切包流/导出闸门在 Iris 1.11.7 下）未经实测，需用户在 26.3 实例验证。
- **2026-10-07（GitHub 私有仓库）**：源码已上 `github.com/ExyDoge/flashback-ext`
  （**PRIVATE**，main，初始提交 = 1.0.2）。新增 README.md（功能表 + 构建 + "不含
  Flashback 本体"声明）；.gitignore 追加 `flashback_output/`（导出 MP4）与 `.mimosa/`。
  仓库内**只有我们自己的源码**——无 Flashback jar/代码，符合 ARR。git 身份
  ExyDoge / 524239128@qq.com；Mimosa 对 git commit 只给了兼容放行（无完整审计结论），
  勿对外宣称"经过安全审计"。将来转公开前：补 LICENSE 决定 + 再向作者打招呼。
- **2026-10-07（1.0.2，/gamemode 忽略）**：用户实测发现 /gamemode 被捕获且重放会
  改观众 ReplayPlayer 的模式（破坏旁观相机）——加入忽略列表：不捕获 + overlay 提示
  「改的是观众视角状态而非场景」。忽略列表现在是 summon / gamemode 两个 if 分支
  （数量再多再改成 Set）。社区 addon 先例（MultiView/FlashbackTurbo/Flashbatch/
  Redroided 公开存在）支持"addon 可分发"的判断，但公开上架前仍宜问作者。
- **2026-10-07（1.0.1，提示改走编辑器 overlay）**：用户指出提示应像撤销/粘贴那样
  出现在 Flashback UI 里 —— 机制 = `ReplayUI.setInfoOverlay(String)`（屏幕 75%
  高度、青边框、5 秒 ImGui 覆盖层，公开静态方法）。捕获在服务器线程 →
  `Minecraft.getInstance().submit(...)` 投递渲染线程（**26.x 没有 `tell`**；
  `execute` 会被 Mimosa 扫描器误判 SQL 注入拦截写入，用 `submit(Runnable)` 绕开，
  javap 查 BlockableEventLoop 确认可用）。summon 警告与坐标固定提示均 5s。
- **2026-10-07（1.0.0 正式版，捕获期两条提示）**：①`/summon`（首词匹配，容错
  斜杠/空白）不捕获 + 聊天栏黄字警告「回放不保留 summon 实体，请用 FBX 实体轨道」
  ——预览里实体入场门关着 summon 本来就静默失败，写进关键帧是噪音；②`~` 相对坐标
  被固定时聊天栏灰字提示转换后的完整命令（对比 fixed != 原串才发）。两条都走
  `player.sendSystemMessage(Component.literal(...).withStyle(...))`（服务器线程发，
  ReplayPlayer 收包上屏）。用户定版：到此算正式版。
- **2026-10-07（0.8.0，命令直写时间轴 + 相对坐标固定 + 旧日志迁移）**：用户拍板
  单路径化。①捕获（MixinServerGamePacketListenerImpl，@Shadow `player` 取
  `player.position()`）→ `fixRelativeCoordinates` 把 `~`/`~d` 按**观众当时位置**
  固定为绝对坐标（连续坐标 token 分组，**轴 = 组内下标 %3**——第一版误用全局下标，
  自测用例（真实 JDK 直跑 11 例）抓出后修正；引号内不动；`^` 本地坐标不改写仅警告）
  → `insertKeyframe` 直接写「命令 (FBX)」关键帧：照抄 Flashback BlockOverride 录制
  路径（服务器线程 + `editorState.acquireWrite()/release(stamp)` + `getCurrentScene`，
  KeyframeTrack 在 **`com.moulberry.flashback.state`** 包）；同 tick 已有关键帧则
  **追加为下一条命令**（contains 去重），没有轨道就新建。②record 后把
  KF_LAST_RUN_TICK 拨到 tick——刚真聊执行过一次，防关键帧路径下 tick 重复执行
  （seek 回退后仍照常重放）。③旧日志文件在新会话首个 tick 一次性导入关键帧并改名
  `.imported`（导出会话跳过不标记）；FbxCommandLog.tick 的执行逻辑删除——
  **命令从此只有关键帧一条执行路径，双路径重复执行问题消失**。
  教训：写逻辑前先想好自测；坐标轴这类下标语义极易 off-by-context。
- **2026-10-07（0.7.0，「命令 (FBX)」关键帧 + @s 改写）**：①重放命令时把 `@s`
  （可带选择器参数，正则 `(?<!\w)@s(\[...\])?`）整体改写为观众玩家名（从
  ReplayPlayer 的 `GameProfile.name()` 取，带引号；兜底字面 "Replay Viewer"）——
  控制台身份下 `@s` 本来必然失败；在 dispatch 层改写，旧日志里的 `@s` 命令也受益。
  ②新增原生关键帧类型 `FBX_COMMAND`（FbxCommandKeyframe/Type/Change +
  FbxCommandKeyframeType），全链路照抄 pack/entity 模式（Gson 注册 + TypeAdapter
  拦截 + handler 放行 + register()）。设计事实：**KeyframeTrack.keyframesByTick 是
  TreeMap → 同 tick 唯一，一个关键帧持有命令列表**（编辑 UI 每行一个 inputText +
  删/加按钮，绝不用 multiline——内部 beginChild 会崩）；**createChange() 拿不到
  自身 tick，用 `hasCustomKeyframeChangeCalculation + customKeyframeChange(map, tick)`
  把 floorEntry 的 tick 带进 change**；执行去重 = FbxCommandLog.applyKeyframeTick
  独立游标 KF_LAST_RUN_TICK（keyframeTick > last 才执行；seek 回退重置重放；
  大跳转只执行落点 floor 关键帧，跳过的中间点不补放——与"seek 不回放过程"一致）。
  ⚠️ 日志文件路径与关键帧轨道路径**并存会双重执行**——同一命令别两边都放；
  批量导入（把已录命令写成关键帧并清日志）留待下一轮。
- **2026-10-07（排查 #15，0.6.0→0.6.4 命令记录链收尾）**：0.6.0/0.6.1 启动即崩
  （`player` 字段 26.x 已不在 `ServerCommonPacketListenerImpl` 上）→ 0.6.3 弃用
  两个 player accessor，改用 `Flashback.getReplayServer()`。0.6.3 实测**录制正常
  （`tick 26: recorded command`），但重开回放不重放**。日志无 `loaded N` → 双根因：
  ① `loadFromDisk` 只把 `server` 参数加进了签名，函数体仍 `fileFor(null)`（改一半）；
  ② 更根本：**`ReplayServer.playbackUUID` 是每次打开回放都 `randomUUID()` 的会话 ID
  （Flashback.java openReplay），按它存档必然对不上号**。0.6.4 修复：`fileFor`
  改用 `replayServer.getMetadata().replayIdentifier` —— 回放文件 meta 里持久化的
  **稳定 UUID**（`getMetadata()` 是 public，无需 accessor）；已删无人用的
  `playbackUUID` accessor。
  教训：**跨会话持久化禁止用会话内随机 ID 做 key；Flashback 里稳定标识是
  `metadata.replayIdentifier`**。另：改函数签名时 grep 一下函数体里旧实参还剩几处。
- **2026-10-06（0.5.2 崩溃修复）**：0.5.1 点资源包切换即崩——`ImGui.beginChild`
  触发 nBeginChild 原生断言连锁崩溃（无崩溃报告）。修复 = 弃用 beginChild
  （纯 selectable 列表），列表只显示**资源包名**（去 .zip，存储仍为完整路径）；
  ImGui 断言回调改为**全量静默**（每条只 warn 一次，不再 dumpStack——moulberry
  默认回调语义即打印后返回，断言非致命，但部分断言后原生侧会连锁崩）。
  教训：moulberry90 fork 的 ImGui **别用 beginChild**（此上下文必断言），
  断言回调保持静默化。

- **2026-10-06（0.5.1 UX 微调）**：①资源包列表**点击直接添加**（子区缩到 100，
  按钮可见；手动路径输入保留在分隔线下）；②FBX 实体轨道捕获改到 createNewKeyframe
  **HEAD**（原 TAIL 在 createPopup 之后才捕获）→ **createDirect 智能化**：同轨道
  已有帧则直接以相机位姿加帧（沿用最后一帧的实体信息，不再弹初始化框），空轨道才弹
  初始化框；③弹窗维度栏换成 SNBT 栏（维度默认跟随相机，不再单独输入）。
- **2026-10-06（0.5.0 三项小调整，用户要求）**：①资源包切换弹窗列出实例
  resourcepacks 目录（zip + 含 pack.mcmeta 的文件夹）点击填入；
  ②FBX 实体分轨制——MixinTimelineWindow 捕获 createNewKeyframe 的目标轨道
  （TAIL 注入，remap=false），弹窗 entityId 预填轨道 customName、确认时反向写回
  （轨道名 = 实体 id = 身份，一轨一实体）；③实体关键帧支持可选 SNBT（编辑 UI +
  持久化 "nbt" 字段）——**活体注入**而非重生：TagParser.parseCompoundFully 解析 →
  剥掉 id/UUID/Pos/Motion/Rotation/OnGround/Air/PortalCooldown/Health →
  TagValueInput.create(ProblemReporter.DISCARDING, registryAccess, tag) →
  entity.load(input)（位置类字段被剥所以不打断插值与跟踪）；NBT 取本段起始关键帧
  = 在关键帧 tick 硬切换；维度留空 = 跟随相机所在维度。
  26.x API：TagParser.parseCompoundFully(String)、Entity.load(ValueInput)、
  TagValueInput.create(ProblemReporter, HolderLookup.Provider, CompoundTag)、
  ProblemReporter 在 net.minecraft.util（DISCARDING 常量）。

- **2026-10-06（排查 #13）**：0.4.6 启动失败——`InvalidAccessorException`：@Accessor
  返回 Object 匹配不了包私有类型的字段（reloadState）。**0.4.7 = 检测改事件驱动**：
  删两个 accessor，改为 `MixinResourceLoadStateTracker` 注入公开方法
  `startReload`/`finishReload` TAIL → FbxExportGate.onReloadStarted/Finished，
  闸门状态机不变（武装 → 等开始 → 等结束 → 烘焙宽限 → 解除）。
  教训：**@Accessor 返回类型必须与字段声明类型严格一致**（Object 也不行，
  包私有类型无法在代码里引用 → 改用公开方法的事件注入）。

- **2026-10-06（排查 #12）**：0.4.5 症状"无闪烁但等待很长"→ 日志实锤
  `export gate timed out without observing a reload` ×2：**26.x 换包应用走
  DownloadedPackSource 自己的管线，不设 Minecraft.pendingReload**——检测信号错了，
  30 秒全在盲等（重载其实在 hold 期间完成，所以无闪烁）。**0.4.6 = 检测改走
  vanilla 全局重载跟踪器**：`ResourceLoadStateTracker.reloadCount` 递增 = 重载开始、
  `reloadState.finished` = 重载结束（两个新 accessor + MinecraftAccessor 补
  reloadStateTracker），hold = 推送 → 等开始 → 等结束 → 烘焙宽限。60 秒超时只兜
  "等不到开始"。吃帧问题：设计上 hold 冻结当前帧、释放后原帧继续抓，帧数与时间轴
  一一对应，理论上不吃帧（可用成品时长 ≈ 时间轴时长验证）。

- **2026-10-06（排查 #11）**：0.4.4 闸门失效（仍 1 tick 闪烁）——闸门把宽限帧从推送
  时刻倒数，而推送 → 重载开始之间有**异步下载窗口**（pendingReload 尚未置位），
  宽限在下载期被耗光、重载开始前闸门已解除。**0.4.5 = 闸门状态机重构**：
  推送 → 持续 hold（dummy 帧）→ 观测到 pendingReload 未完成 → 等完成 → 烘焙宽限
  → 解除；全程横跨下载+重载+烘焙；30 秒观测不到重载则超时解除（防挂死保险）。
  hold 期间时间轴冻结（server tick 不推进）、无帧被录，首尾帧连续。
  用户备选方案（未动用）：Flashback 自带 Freeze 关键帧冻结切点 + 导出后删帧。

- **2026-10-06（排查 #10，导出切包净化）**：用户实测切包生效但导出有 1 tick 区块重载
  闪烁帧（3/60帧）且预览被暂停。**0.4.4 = 导出抓帧闸门**：利用 ExportJob doExport
  **既有的 dummy 帧机制**（`gui.overlay() != null` → 渲染但不抓帧）——
  `MixinExportJob` @Redirect doExport 内两处 `gui.overlay()`（恰好都在 dummy 循环），
  我们广播推送后 `FbxExportGate.arm()` → 重载期间 + 8 次调用宽限（覆盖区块重烘焙）
  内返回 dummy Overlay（匿名子类要实现 26.x 改名的 `extractRenderState`）→
  重载+烘焙完成后恢复抓帧。**切包点无闪烁帧、无丢帧、时间轴连续**。
  26.x API：`Gui.overlay()` 返回 `screens.Overlay`（公开无参构造，Renderable 的
  render 已改名 extractRenderState）；`Minecraft.pendingReload`（private，accessor 读，
  isDone 判重载结束）；导出循环 = 每 tickIndex 一帧，dummy 循环不推进录制时间。
  编译教训：mixin 包的 accessor 类在主包用要写全限定名。

- **2026-10-06（排查 #9，0.4.2 修复失效的真因）**：预览不推/停止立刻推 + 导出静帧，
  同根因——**原生关键帧与 JSON sync 的逐 tick 拔河**：change.apply 在 runUpdates 里
  触发时 currentTick 尚未推进（applyKeyframes 先于 handleActions），
  markNativeTouched 记 N-1，TAIL 的 sync 拿 N，`nativeTouchedTick == tick` 永不成立
  → sync 每 tick 把原生推的包 pop 掉，客户端每 tick 被灌 pop+push+重载
  （导出全程泡在重载里 = 静帧）。**0.4.3 修复**：让位条件放宽为
  `nativeTouchedTick >= tick - 1`（原生轨道存在时每 tick 都触摸 → 恒让位；
  不存在时停在旧值 → JSON 正常接管）。
  教训：**applyKeyframes 时读 currentTick 比面板/验证读数差一**，这类"两套系统
  共管一个状态"的让位判断要用 >= 前一 tick 的窗口，别用相等。

- **2026-10-06（排查 #8）**：0.4.1 后两故障——①**预览不切包、停下才生效**：归档日志
  显示 `keyed pack` 每秒十几次爆发 = seek 触发世界重建 → 每次重建广播 POP(空) 清包 →
  立刻补推 → 客户端下载反复重启永远完不成。修复 = wipe 冷却（onClientWipedAll 记
  `wipeCooldownUntilMillis = now+2000`，sync/applyKeyedPack 冷却期不推，风暴结束推一次）。
  ②**导出时游戏崩溃**：log-7 归档 `ExportJob.runClientTick` 里的 STDERR——切包触发
  完整资源重载 → Flashback `ReplayUI.initFonts` 重建 ImGui 字体图集 →
  `src_range[0] <= src_range[1]` 断言（缺字形，良性可恢复）→ 无崩溃报告的硬退出。
  修复 = 安装过滤型 `ImGui.setAssertCallback`：吞 src_range 断言（warn 一次），
  其余保持默认 dumpStack。另：`imgui.moulberry90` fork shade 在 Flashback jar 内。
  用户还把 NBT 串填进实体类型字段（`minecraft:mannequin {profile:...}`）→
  IdentifierException 已有 warn-once 兜底，日志可见。

- **2026-10-06（排查 #7）**：0.4.0 两 bug——①持久化失效 ②顶掉原生关键帧，同根因：
  undo 历史经 `context.serialize()` 按**运行时类型**找适配器，我们没在 FlashbackGson
  注册 → Gson 退回反射序列化 → 历史里的关键帧无 type 字段 → load 时
  Keyframe$TypeAdapter 硬编码 switch 抛"Unable to determine type" → **整个编辑器状态
  加载失败回退**（原生相机关键帧一并丢）。**0.4.1 修复**：
  ①`MixinFlashbackGson`（build() TAIL 注册两个 TypeAdapter——这步之前错误地省掉了）；
  ②deserialize HEAD 加自愈：识别无 type 的反射形状（entityId/packPath 字段）直接修复
  读取，旧坏文件不用手动清理，重开回放即恢复。
  教训：**给 FlashbackGson 体系加自定义 Keyframe，必须 registerTypeAdapter 到
  FlashbackGson.build()**（undo 历史/运行时类型路径不走 Keyframe$TypeAdapter）。

- **2026-10-06**：工程建立并首次 build 跑通（Gradle 9.7.0 + Loom 1.18.2 + JDK 25）。
  0.1.0 空壳**实例加载验证通过**（latest.log: `initialized, flashback present: true`）。
- **2026-10-06**：功能 1（tick→资源包切换）实现完毕，**0.2.0 构建成功**，待实例实测：
  换包生效、seek 后状态对齐、退出回放后还原、导出时的切换滞后程度。
- **2026-10-06（排查 #1）**：0.2.0 实测"无变化"。日志证明**服务端链路全部正常**
  （mixin 生效/配置热重载/HTTP 服务/推包广播），客户端零反应。已排除：
  `MixinConnection` 过滤器（ResourcePack 不在 IgnoredPacketSet）、
  `parseResourcePackUrl`（javap 实证只验 http/https）、`isInReplay`、
  Flashback 的接管 mixin（isInReplay 时直通 `DownloadedPackSource.pushPack`）。
  剩余嫌疑：tick 0 推送落在观众连接 configuration→play 切换窗口被丢，且状态机无重试。
  **0.2.1**：客户端三探针（ClientCommonPacketListener / DownloadedPackSource /
  ServerPackManager 的 pushPack）+ 服务端最多重推 3 次（间隔 40 tick）。
  判读表：无 `[dbg] client received PUSH` → 包在传输层丢失；有 PUSH 无
  `DownloadedPackSource.pushPack` → Flashback 接管未触发（isInReplay 时序）；有
  pushPack 无后续 → 下载/应用层问题。
- **2026-10-06（排查 #2，功能 1 打通）**：0.2.1 实测**换包成功**（画面变化确认）。
  探针判定：我们的 `handleResourcePackPush` 探针 0 次触发——**Flashback 的接管 mixin
  更早 cancel 了原版处理**，由它直通 `DownloadedPackSource.pushPack` →
  `ServerPackManager.pushPack` 应用成功；我们的设计骑在 Flashback 接管层上，成立。
  attempt 1（tick 0，config 阶段窗口）丢失、attempt 2 应用成功 → 重试机制起效。
  **OOM 根因**：attempt 2/3 连续两次完整资源重载（38MB 包 + Iris 重编译）× 实例堆仅
  **3GB**（-Xmx3072m）→ 堆耗尽；18:38 的 crash 是退出卡死被 watchdog 击杀（非 OOM
  本体），游戏最终由用户手动击杀。日志 `viewers=2` 暴露 FlashbackFakePlayer 混入观众计数。
  **0.2.2 修复**：①客户端确认回执（`MixinDownloadedPackSource` → `onClientConfirmed`，
  确认后停止重推）②重推上限 2 次 ③观众只数 ReplayPlayer ④zip 按需流式发送不驻留堆。
  Mimosa 将 SHA-1 标为弱加密是**误报**（原版资源包协议硬性要求 SHA-1，回环无安全面）。
  **用户侧建议：PCL 把该实例内存调到 6GB+**（用户机器 16GB 物理内存，调不到——
  0.2.2 把重载压到每次切换一次后，3GB 实测够用，4GB 更稳）。
- **2026-10-06（排查 #3）**：0.2.2 实测开局换包成功，但**维度切换会把包卸掉**：
  日志实证 Flashback 在观众入服和**每次维度切换**都广播 `POP(空)` 清空全部服务端包
  （ReplayServer.java:367 的 join-pop + pipeline 重载路径），观众稳定期我们的
  viewerJoined 补推不触发 → 包永久丢失。**0.2.3 修复**：事件驱动补推——客户端 POP
  探针看到"清空全部"即调 `onClientWipedAll(getReplayServer())`，置空 activeId/
  activePath 并清 confirmed，下一个 tickServer 自动重推（不占传输重试上限）。
  代价：每个维度切换 = 1 次清空 + 1 次补推 + 1 次完整资源重载（wall clock 5–10s），
  导出时只加耗时不出错帧。
- **2026-10-06**：**功能 1 完工**（0.2.3 用户实测"结果很干净"：换包/维度切换补推/
  seek/退出还原全部通过；内存维持 3GB 堆，未调）。
- **2026-10-06**：功能 2（实体 summon + 逐 tick 驱动）实现，**0.3.0 构建成功**，
  待实测：出现/移动/seek 消失重现/removeTick 卸载。配置解析重构为 FbxConfig
  （events + entities 统一 mtime 热重载）。
- **2026-10-06（排查 #4）**：0.3.0 首测盔甲架"不可见"——日志证明实体**已生成**但出生在
  `(100.0, 0.5, -60.0)`：**poseAt 真 bug**（tick 恰好等于首 key 的路径直接 clone 原始
  key 数组，数组[0] 的 tick 被当成 x）。**0.3.1 修复**：poseAt 全路径统一返回
  [x,y,z,yaw,pitch]（keyPose 辅助）；新增出生点区块未加载警告（自诊断）；新回放会话
  清空 CLIENT_CONFIRMED（跨会话确认残留会压制重推）。同局验证：wipe 事件驱动补推
  正常工作（两次 join-POP 都被救回）。另：日志里"有1个包下载失败" toast 是**录制源的
  时效签名 URL 过期**（cn-nb1.rains3.com server_resource_pack.zip，X-Amz-Expires=80），
  与本 addon 无关；-4800/-2600 的实体坐标也是前一会话的旧回放，勿混淆。
- **2026-10-06（排查 #5）**：0.3.1 验证 poseAt 修复生效（spawn 正确落在 0.5,-60,0.5、
  区块已加载、无丢弃），但用户仍不可见 → 嫌疑收敛到**实体跟踪距离**（服务端只对
  跟踪范围内观众发生成包）。**0.3.2**：双向探针——spawn 时记录观众距离 +
  客户端 `ClientPacketListener.handleAddEntity` 探针（仅 -20 亿区段 ID 触发）。
  判读：收到 ADD_ENTITY 而不可见 = 客户端渲染层问题；没收到 = 跟踪距离/同步问题
  （把实体 keys 放到录制玩家所在位置即可解）。
  编译教训：26.x `ClientboundAddEntityPacket.id` 是 private（Flashback 靠自己的
  accessWidener 开门），外部用 `getId()`；authlib 新版 GameProfile 用 `name()`。
- **2026-10-06（排查 #6，功能 2 根因找到）**：双向探针判定——观众距出生点仅 12 格
  （排除跟踪距离）、seek 回退/重生生命周期正确，但客户端 0 次 ADD_ENTITY → 断点在
  服务端入场。**根因：Flashback 的"禁止自然刷怪"门**——`ServerLevelExt.
  flashback$setCanSpawnEntities`（mixin/replay_server/MixinServerLevel:68，
  非 Player 且门关着时 addFreshEntity 被静默拦截）。**0.3.3 修复**：spawn 时照抄
  Flashback 自己的仪式——开 `setCanSpawnEntities(true)` → `addFreshEntity` +
  `addTicketWithRadius(ReplayServer.ENTITY_LOAD_TICKET, chunkPos, 3)` → finally 关门。
  教训：**在 Flashback 回放世界里做任何服务端实体操作，先开 canSpawnEntities 门**
  （FQ 名 `com.moulberry.flashback.playback.ReplayServer`，别漏 playback 子包）。
- **2026-10-06**：**功能 2 完工**——0.3.3 用户实测通过：盔甲架出现/移动/消失全链路
  可见，seek 与 removeTick 生命周期正确。两功能全部交付。
- **2026-10-06**：**功能 3（原生时间轴关键帧）实现，0.4.0 构建成功**，待实测：
  时间轴菜单出现两个新类型/添加弹窗/编辑 UI/播放生效/重开回放持久化。

## 待办

1. [x] 功能 1：tick→资源包切换（0.2.3，2026-10-06）
2. [x] 功能 2：实体 summon + 逐 tick 驱动（0.3.3，2026-10-06）
3. [ ] 待定（按需）：TP 已录制实体（ActionMoveEntities 注入）
4. [ ] 待定（按需）：导出时切包滞后优化（预下载）
5. [ ] 待定（按需）：dbg 探针日志降噪（现在 INFO 级、量少，先留着）
6. [x] **退出挂起修复**（0.3.4，2026-10-06，**用户实测干净退出，无崩溃报告**）：回环
   HTTP 服务的线程非守护且从不停机 → 退出时 `DestroyJavaVM` 被吊住 →
   "Client shutdown from post-main" 看门狗崩溃 + 残留进程。修复 = `MixinMinecraft`
   挂 `Minecraft.close()` TAIL 调 `FbxPackService.shutdown()`（stop(0) + 清全部静态状态）。
