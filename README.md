# flashback-ext (FBX)

[Moulberry/Flashback](https://github.com/Moulberry/Flashback) 的自用扩展 addon（非官方），
把「切资源包 / 造演员 / 命令特效」直接变成时间轴上的原生关键帧，导出时逐 tick 重现。

**本仓库不含 Flashback 本体** —— Flashback 为 ARR 许可（Do not redistribute），
请自行从官方渠道获取，并在 `gradle.properties` 的 `flashback_jar_path` 指向你的本地 jar。

## 功能

| 轨道类型 | 说明 |
|---|---|
| 资源包切换 (FBX) | 到 tick 推送服务端资源包（本地文件 / 文件夹均可，走原版服务端包协议） |
| FBX 实体 | 按轨道 summon 实体并逐 tick 驱动位姿（关键帧硬锚点 + 位移增量，指令/击退位移可保留）；支持 SNBT 活体注入（如换 profile 皮肤），不打断插值；自动带 `fbx_entity` + 实体名两个 tag，可用 `/damage @e[tag=...]` 选中 |
| FBX 命令 | 预览里聊天栏输入的命令自动写成关键帧（同 tick 多条、可编辑）；`~` 相对坐标按输入时刻位置固定为绝对坐标；`@s` 重放时自动改写为观众名；seek 回退随时间轴重放 |
| `/summon`、`/gamemode` | 自动忽略并提示（回放不保留 summon 实体；gamemode 影响观众视角而非场景） |

其他：
- **导出抓帧闸门**：切包引发的资源重载在导出渲染里无闪烁、不丢帧（事件驱动，等 reload 完成再放行）
- 旧版命令日志文件（`command_logs/<replayIdentifier>.json`）打开回放时自动导入成关键帧

## 构建

- Minecraft **26.2** + Fabric Loader **0.19.5** + fabric-api 0.161.0+26.2
- JDK **25**、Gradle **9.7.0**、Loom **1.18.2**（26.1+ 原版未混淆，`noIntermediateMappings()` + stub mappings）
- 依赖的 Flashback jar 路径在 `gradle.properties` → `flashback_jar_path`

```bash
export JAVA_HOME=<jdk25>
gradle build
# 产物 build/libs/flashback-ext-<v>.jar
```

## 状态

自用优先，接口跟随 Flashback 0.43.3-for-MC26.2（升级 Flashback 前先验证内部钩子）。
许可证未定（仓库当前为私有）。

## 致谢

- [Moulberry/Flashback](https://github.com/Moulberry/Flashback) —— 本 addon 的宿主与灵感来源
- 社区 addon 先例：MultiView、FlashbackTurbo、Flashbatch
