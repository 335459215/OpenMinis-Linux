# Minis Ultra：运行时与全页面玻璃系统重构

日期：2026-11-20。基线：`dev@7b753c84a5de385f598c2b58398d07cb992df557`。

## 目标与边界

先审查和写方案，再施工和交叉复核。重建请求归属、执行取消、Agent2API 生命周期与共享视觉系统，保留已验证的数据格式、聊天记录、工具预检、去重账本和用户连接配置。采用 Android 原生 Compose 实现 iOS 风格的磨砂/透明玻璃，覆盖所有页面、导航、菜单、弹层与 Agent2API 外壳。

- 保持现有模型中继的服务商、URL、模型、凭据；不发起官方账号登录，不读取或输出凭据。
- `main` 继续作为上游同步分支；本工作在开发支路完成。
- 最低 Android API 26；真实背景模糊至少 API 31，旧系统及降低透明度模式用可读的半透明材质回退。
- 同一功能只保留一个主实现；新增依赖先核实已有能力和版本兼容性。
- 不通过清空用户库、重置管理员或替换服务商 ID 完成迁移。
- 文案与图标紧凑但触摸目标不少于 48dp；说明统一放在问号气泡，外部点击和返回关闭。

## 审查证据

本次完成全仓文件清点与静态模式扫描，并人工审查高风险调用链；不是“每一行已人工审查”。源码审查与设备性能测量分开记账，已有测试通过不能证明旧契约正确。

| 优先级 | 已确认问题 | 源码证据 | 必须满足的新契约 |
| --- | --- | --- | --- |
| P1 | Router 共享 HashMap/全局 pendingStickyKey；plan 与 acquire 分离 | `gateway/router/Router.kt:25–57,85,132,198` | 原子席位租约；完成只能修改自身会话/账号 |
| P1 | 流式输出后换账号重放；吞 CancellationException | `gateway/GatewayProvider.kt:100–121,137–154` | 提交输出后禁止自动重放；取消不处罚账号、不重试 |
| P1 | 构造首个候选失败直接中止；渠道 headersJson 不消费 | `gateway/GatewayProvider.kt:100,158`; `gateway/store/GatewayEntities.kt:30` | 配置失效在尝试边界内处理；渠道头有明确合并优先级 |
| P1 | 组路由与 key 记账依赖全局 lastPick/lastInstance | `data/GroupRoutingState.kt:67,136–158`; `provider/ProviderConfigStore.kt:760`; `ui/chat/ChatViewModelAgentLoopExt.kt:1075` | 显式携带实际 entry、instance、credential 引用，禁止完成时再读取当前选择 |
| P1 | 配额过期反复 refill，截止时间不推进 | `data/GroupRoutingState.kt:343–355` | 一个窗口只补充一次，时间推进可测 |
| P1 | MCP 产品路径未接取消/进度；写 pipe 可越过截止时间 | `tools/McpNativeTool.kt:99`; `mcp/client/McpNativeBridge.kt:212`; `McpStdioClient.kt:265–271` | 取消到传输；绝对截止时间；阻塞写不阻塞 close |
| P1 | 并发首次调用能绕过 STDIO 进程上限 | `mcp/client/McpNativeBridge.kt:340–379` | 在实际 spawn 点原子申请进程许可并归还 |
| P1 | A2A 启动删除 panelAdmin，与后续自动登录契约矛盾 | `a2a/A2aGateway.kt:201–204,237–243` | 保留认证状态；启动不直接修删上游业务库 |
| P1 | A2A stop 在主线程等跨网络/部署/20秒启动 monitor | `a2a/A2aSettingsActivity.kt:101`; `A2aGateway.kt:163–284,337` | 停止命令立即返回；慢操作在 IO，状态可观察 |
| P1 | 删除渠道遗留账号/模型/映射/加密 key | `gateway/store/GatewayRepository.kt:53`; `GatewayDao.kt:26`; `GatewayEntities.kt:45–113` | 事务删除聚合，密钥按已提交删除集合清理 |
| P2 | 账号变更不失效目录，其他写入逐次全量刷新 | `GatewayRepository.kt:63–115`; `MinisApp.kt:371` | 聚合写入发布一次代次；合并刷新，旧结果不能覆盖新状态 |
| P2 | 视觉令牌多套；没有实际 backdrop blur | `ui/theme/Theme.kt`; `ChatColors.kt`; `ui/components/MinisSurface.kt` | 一个材质系统与宿主，前景文字不模糊 |
| P2 | 68 个 Screen 中 23 个绕过共享 Scaffold；A2A 三个 Activity 单独实现 | `ui/navigation/HomeNavigationScaffold.kt`; `ui/settings/SettingsComponents.kt`; `a2a/*Activity.kt` | 路由、弹层、View 外壳都进入覆盖清单，逐项验证 |

UI 清点：566 个 Kotlin 文件，79 个文件含直接颜色值，262 处匹配；68 个 `*Screen.kt` 中 40 个使用 SettingsScaffold，23 个自行 Scaffold，5 个需要核对外层宿主。这些是迁移定位数据，不把内容图表/语法高亮的语义色机械替换为玻璃色。

## 请求与路由架构

请求输入冻结为不可变上下文，区分用户选择与实际执行。组路由、凭据选择与网关候选都返回本次尝试的归属；完成/失败钩子接收这一归属，不再查询全局“上次选择”。网关的排序检查与并发席位领取必须在一个临界区内完成，网络调用在临界区外。

```text
用户选择 + 会话输入 + 能力要求
  → 冻结 RequestContext(session, entry, group, deadline)
  → 组路由 / 凭据快照
  → 原子 RouteLease(candidate, session, token)
  → 单个执行尝试 → 提交文本/推理/工具片段
  → success / failure / cancel(token) → finally release(token)
```

不因相同模型就把所有会话粘在一起。没有明确会话 ID 的旧调用不建立共享粘性。取消是控制信号；不加入失败统计。失败只在尚未提交语义输出且仍有请求预算时换候选。Started、心跳和纯 Usage 不算提交；文本、推理、工具参数片段算提交。禁止流后半段重新发起全量请求并把结果拼到旧输出。

智能路由先检查协议、输入模态、工具能力、可用性和用户限制，再进行稳定评分；不能满足硬要求时明确失败，不静默返回不支持的模型。默认不为每次工具调用增加额外模型裁判。保留用户手动模型选择的优先权。

## Agent2API 与工具执行架构

Agent2API 是本机 OpenAI 兼容服务，固定 provider ID `builtin-agent2api-local` 保留；它与 Gateway 共享可用性语义，不能作为另一个独立“最后选择”状态源。生命周期统一为 `Stopped/Starting/Ready/Degraded/Stopping/Failed`。进程存活和 HTTP Ready 分开。健康结果带时间；失败保留最后可用模型目录，不能误清模型。

启动/停止使用显式代次或拥有者 token，stop 意图不能被迟到的 start 结果清除。主线程只提交命令和读取状态；文件部署、进程结束、探活、模型同步在 IO。重复启动/同步合并。保留面板认证库，禁止每次启动删除管理员或错误记录来隐藏失败。

MCP 保留既有传输与请求账本，接通 coroutine cancellation、请求 abort、进度和绝对截止时间。写队列有界，pipe 卡住时取消/close 能独立完成；实际 spawn 申请全局许可。副作用工具取消后不盲目重试：输出未确认时记录“结果不确定”。已有 ToolCallPreflight 与 ToolExecutionLedger 是保留项。

工具并发以依赖与副作用为边界。写操作必须等待其之前的读任务完成；后续读等待之前写完成；只读任务可有限并行。不能为降低耗时让同一文件的读写竞态。测量排队、传输、执行与结果解析耗时，不记录参数中的私密数据。

## 全页面视觉与交互架构

一个 GlassHost 负责背景源，GlassSurface 只处理材质，文字/图标保持清晰。统一 `page/glass/glassStrong/sheet/menu/scrim/border/text/danger` 语义令牌。透明玻璃用于浮动导航/轻工具条，磨砂用于分组卡片/顶栏/Sheet，底页保留柔和底色与低对比光影以使透射可见。

- 禁止把 `Modifier.blur()` 加到整个卡片或 Scaffold；那会模糊文字而非背景。
- 模糊层按宿主/导航/Sheet 建立，禁止 LazyColumn 每行独立实时捕获。
- 弹窗跨窗口时选择同窗口弹层或支持正确 backdrop 的宿主，不能用透明白块冒充。
- 聊天、设置、会话、模型/路由、任务、文件/终端、浏览器和 A2A 外壳全部覆盖。Web 内容、终端文本、媒体本身保持清晰，玻璃作用于其原生导航和控制层。
- 正文通常 13–15sp，辅助信息 11–12sp，图标 16–20dp；层级由重要性决定，不统一放大。大标题用于页面定位，行内控制保持紧凑。
- 根导航维持少量任务域；详细功能按“连接/模型/执行/数据/系统”等任务分组。低频参数放二级页或展开区，帮助用问号。
- 字体放大、TalkBack、深浅色、键盘/返回、横屏/分屏与降低透明度必须验证。

真实背景模糊的原生支持和限制以 [Android 官方说明](https://developer.android.com/develop/ui/compose/graphics/blur/overview) 与 [RenderEffect](https://developer.android.com/reference/android/graphics/RenderEffect) 为依据。依赖选型必须与当前 Compose BOM 兼容，不能为了特效整体升级编译链。OmniBot 仅参考模块边界和按任务组织交互，不复制源码/资产或采用其账号连接方式。

## 验收与发布边界

1. 并发席位不超限、会话粘性不串、实际凭据/entry 记账正确；取消不重试，半流不拼接。
2. 渠道头确实到请求；失效候选能在首输出前换候选；删除无孤儿行与 key；目录变更不刷新风暴。
3. MCP 取消/超时/管道背压/进程 cap 有行为测试；A2A stop 不阻塞主线程，重启不改认证和用户配置。
4. 全页面覆盖清单记录宿主、材质、交互与截图状态；未实测项不能写“通过”。
5. 编译、相关 JVM 行为测试、现有架构/工具/资源检查、设备 UI 流程通过。设备不可运行的 ARM64 本机服务测试单独列为未验收，不用 UI 专用 APK 代替。
6. 在固定设备记录冷/热启动、长会话滚动、流式渲染、100 路并发选择、工具取消延迟、A2A 重启与内存。没有前后数据不宣称提速百分比。

审查结果和实施状态见同日期实施计划与验证记录。任何“所有页面完成”声明必须有覆盖清单，任何“性能提升”声明必须有对应测量。
