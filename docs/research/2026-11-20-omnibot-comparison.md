# OmniBot → OpenMinis 功能规划证据（只读研究）

日期：2026-11-20，Asia/Hong_Kong。目的：为“先调研、再规划、再效果图、确认后施工”提供可审查的功能依据。本轮没有修改 OpenMinis 生产代码，没有调用模型端点、真实账号或登录流程，没有安装新插件/技能。

## 研究边界与结论

复用已有本地克隆 `C:/Users/H3354/AppData/Local/Temp/omnibot-openminis-reference-20261119`。本次 `git ls-remote` 核实 OmniBot 远端 HEAD 与本地一样，均为 `5addd9be2078acdd92b468bf3270923a94bc3470`。下列外链固定此提交。

OpenMinis 对照对象是 `G:/project/minis ultra/OpenMinis-Linux` 当前工作区；HEAD 为 `7b753c84`，且存在大量未提交功能修改。因此“已有”仅表示源码中存在机制，不能据此声称本轮运行验证通过。旧 `docs/audits/2026-11-20-routing.md` 有些问题已有工作区修复，规划不得直接把旧问题清单当成当前缺陷。

最有价值的借鉴是执行契约、取消/失败边界、配置版本、凭据生命周期和可验证状态。OpenMinis 已有自己的原生调度、工具预检、凭据池、网关和统一模型入口；无需复制 OmniBot 的 Flutter/Kotlin 双层框架、Alpine 环境或官方账号服务。

OmniBot [LICENSE](https://github.com/omnimind-ai/OmniBot/blob/5addd9be2078acdd92b468bf3270923a94bc3470/LICENSE) 写明分段双重许可与用途条件。这里提出独立实现的行为规范，不复制源码、图标或产品素材。

## 1. 有界并发与写入屏障：保留现有调度，补实际执行契约

**OmniBot 证据。** [AgentToolExecutionPolicy.kt](https://github.com/omnimind-ai/OmniBot/blob/5addd9be2078acdd92b468bf3270923a94bc3470/app/src/main/java/cn/com/omnimind/bot/agent/runtime/AgentToolExecutionPolicy.kt#L4) 用显式独立读白名单和 `MAX_PARALLEL_READS=4`；`batches()` 将写操作、未知工具、shell 与设备操作作为独占屏障。[AgentOrchestrator.run()](https://github.com/omnimind-ai/OmniBot/blob/5addd9be2078acdd92b468bf3270923a94bc3470/app/src/main/java/cn/com/omnimind/bot/agent/runtime/AgentOrchestrator.kt#L436) 在同一取消域执行，完成后按原始 tool-call 顺序写入模型历史。其 `AgentOrchestratorTest` 包含 `independentReadsUseBoundedRollingSlotsAndKeepModelResultOrder`、`exclusiveWriteAndUnknownToolsSeparateIndependentReadGroups` 与模拟耗时基准。

**OpenMinis 对照。** [ToolCallScheduler.execute](<G:/project/minis ultra/OpenMinis-Linux/src/android/app/src/main/java/com/openminis/app/tools/ToolCallScheduler.kt:12>) 已有读并发与写屏障；[ToolCallLanes](<G:/project/minis ultra/OpenMinis-Linux/src/android/app/src/main/java/com/openminis/app/tools/ToolCallLanes.kt>) 对未知、本地命令插件、shell 默认串行。`ChatViewModelToolTurnExec.executePlannedToolTurn()` 还把相邻 spawn 分组，避免跨越中间依赖。

**适用与差异。** 无需再写一个调度器。OmniBot 并发名单主要为独立读；OpenMinis 也把媒体生成列为可并发操作。这类操作可能付费、写文件或依赖服务端容量，不能仅凭“在不同结果文件中输出”推定无限独立；应在现有分类增加效果/资源声明，再由现有 scheduler 消费，而不是按名称自动开放。

**候选改动。** 将工具元数据统一为执行效果（读/写/外部副作用）、冲突域（同文件/同浏览器页/同设备）、并发预算和重复执行策略。默认保守；插件声明须经本地批准，不能因名称带 read 就并发。避免同功能工具同时注册原生入口和插件入口为两个主项。

**验收。** 8 个假独立读峰值不超过配置值；慢读不能让槽位闲置；读→写→读严格观察依赖顺序；并发完成次序不同但模型历史次序相同；取消后未开始写入为零。分别记录真实本地读取与模拟 I/O 的 p50/p95、峰值并发和 UI 主线程时间，不能把模拟 4×80ms 的结果宣传为手机整体提速倍数。

## 2. 工具调用只执行一次，取消后如实记录“结果未知”

**OmniBot 证据。** [AgentOrchestrator.executeSingleTool()](https://github.com/omnimind-ai/OmniBot/blob/5addd9be2078acdd92b468bf3270923a94bc3470/app/src/main/java/cn/com/omnimind/bot/agent/runtime/AgentOrchestrator.kt#L661) 将运行句柄绑定实际协程；用户手动停单工具与整个任务取消分别处理，`finally` 完成句柄。`run()` 的并发异常处理保留成功兄弟结果，并区分“已开始、无最终结果”和“尚未开始”，不把未知写入谎称失败且未发生；[appendToolResultMessage()](https://github.com/omnimind-ai/OmniBot/blob/5addd9be2078acdd92b468bf3270923a94bc3470/app/src/main/java/cn/com/omnimind/bot/agent/runtime/AgentOrchestrator.kt#L712) 按真实 `toolCallId` 配对回放。对应测试包括 `unexpectedExclusiveFailureRetainsUnknownOutcomeAndDoesNotReplayEffect` 与 `cancellingAReadGroupKeepsCompletedSiblingAndPairsUnstartedCallsWithoutReplay`。

**OpenMinis 对照。** `ChatViewModelToolTurnExec` 已有重复工具调用拒绝、执行账本 `executeOnce`、并发结果按 id 汇总和有序历史装配；`ChatViewModelStopRunExt` 已补中断工具结果。共享 [ToolCallPreflight.finalize()](<G:/project/minis ultra/OpenMinis-Linux/src/android/app/src/main/java/com/openminis/app/tools/ToolCallPreflight.kt:205>) 统一主会话、子代理、群聊参数校验，包含长度截断写拒绝。此处应补验，不再重复建立第二套账本/参数修复层。

**候选改动。** 统一终态 `Succeeded / FailedKnown / CancelledBeforeStart / OutcomeUnknown` 与执行 owner；工具进度和最终结果都带 requestId、toolCallId、attemptId。保持幂等键与实际副作用边界一致：在 dispatch 之前 claim，不能事后替换显示结果来掩盖重复执行。UI 可以小型状态点加单行摘要；结果未知必须直接可见，其含义与核实方式再由问号补充；不要默认“重试整个批次”。

**验收。** 重复 stream tool-call、用户停止同时收到最终结果、写入完成但响应丢失、一个读失败而兄弟成功、子代理重复 spawn 等确定性交错。对写/发送操作只断言一次副作用；历史每个 tool-call 恰好一个对应结果；未知状态需手动核实/明确再次执行，不透明重放。模型 finish_reason=length 的完整 JSON 前缀也不能冒充完整参数。

## 3. MCP 的请求期限与进程期限分开：当前本地实现更完整，应保留

**OmniBot 证据。** [withMcpRequestTimeout()](https://github.com/omnimind-ai/OmniBot/blob/5addd9be2078acdd92b468bf3270923a94bc3470/app/src/main/java/cn/com/omnimind/bot/agent/runtime/McpRequestTimeout.kt#L8) 只把本请求超时转为传输错误；再次检查外层协程是否取消，防止把用户停止当成普通超时继续执行。[closeMcpProcess()](https://github.com/omnimind-ai/OmniBot/blob/5addd9be2078acdd92b468bf3270923a94bc3470/app/src/main/java/cn/com/omnimind/bot/agent/runtime/McpProcessCleanup.kt#L7) 先停 producer，再关闭 reader，规避 `readLine()` 与 `close()` 共享锁导致的永久等待。`McpRequestTimeoutTest` 明确覆盖局部超时、外层取消、显式取消。

**OpenMinis 对照。** [McpRequestBook](<G:/project/minis ultra/OpenMinis-Linux/src/android/app/src/main/java/com/openminis/app/mcp/client/McpRequestBook.kt>) 已有 idle timeout、absolute timeout、单调时间 deadline、first-result-wins 与 progress token；[McpStdioClient.ensureInitialized()](<G:/project/minis ultra/OpenMinis-Linux/src/android/app/src/main/java/com/openminis/app/mcp/client/McpStdioClient.kt:420>) 将初始化等待纳入预算。`McpNativeBridge.callToolCancellable()` 接真实取消；`McpTransportLifetimeTest` 使用阻塞 stdin 模拟，覆盖“写管道堵住时也能超时/关闭”。功能比 OmniBot 的小 helper 广，不应替换为简单 withTimeout。

**候选改动。** 保留现有 native MCP 为主入口、CLI 仅作为不同环境 fallback。只把各种路径的取消原因和期限统一展示为用户可理解的状态：连接中、执行中、无进度超时、总时间耗尽、已停止。请求的最终错误不应一律启动/重启 MCP 服务，更不应自动重放有副作用工具。

**验收。** tools/call 长期上报 progress 仍不能突破 absolute deadline；初始化+排队+请求共享同一预算；静默 stdout、堵塞 stdin、关闭进程、SSE 请求取消、晚到结果分别验证线程/进程/permit 最终清理。停止后不增加下一次 tools/call，未知副作用不重放。

## 4. 账号、渠道、逻辑模型不是同一层；沿用请求归属与能力约束

**OmniBot 证据。** [SceneModelCatalogResolver.listCatalogItems()](https://github.com/omnimind-ai/OmniBot/blob/5addd9be2078acdd92b468bf3270923a94bc3470/baselib/src/main/java/cn/com/omnimind/baselib/llm/SceneModelCatalogResolver.kt#L4) 将场景、绑定 profile、有效模型和缺失配置分开投影；有继承链去环。它是场景绑定器，不能据此认为 OmniBot 已提供 OpenMinis 的多账号网关 lease、配额与熔断。

**OpenMinis 对照。** [ModelFacade](<G:/project/minis ultra/OpenMinis-Linux/src/android/app/src/main/java/com/openminis/app/routing/ModelFacade.kt>) 将公开模型与 source/channel/remote model 分开；`register` 拒绝同 id 的第二个不同 adapter。[FacadeModelProvider.candidates()](<G:/project/minis ultra/OpenMinis-Linux/src/android/app/src/main/java/com/openminis/app/routing/FacadeModelProvider.kt:43>) 在候选层按图片、工具、思考要求过滤。[Router.tryAcquire()](<G:/project/minis ultra/OpenMinis-Linux/src/android/app/src/main/java/com/openminis/app/gateway/router/Router.kt:57>) 原子选候选+占席位，完成 API 接不可变 lease。[RoutingExecutionContext](<G:/project/minis ultra/OpenMinis-Linux/src/android/app/src/main/java/com/openminis/app/routing/RoutingExecutionContext.kt>) 有 requestId/sessionId、CallAttribution、总 deadline 和 attempts。流已经输出后抛 `PartialStreamFailure`，避免拼接第二份完整回答。

**适用与差异。** 模型名相同只代表用户入口可合并，不代表不同 source 的账号、cookies、OAuth grant 或额度可合并。不能把一个来源的 header/token 带给另一个候选。没有账号的来源应显示未配置并保持 dormant；兼容中继可以继续调用，不代表已取得第三方账号授权。维持现有 provider/base URL/model/credentials，不启动官方登录。

**候选改动。** 前端按“逻辑模型 → 可用渠道 → 账号健康”钻取，而非把所有 key/模型平铺；默认只显示选中逻辑模型与简短可用状态。路由解释按需显示实际 source/channel、原因、是否 fallback、这次请求的账号标识（opaque/masked）。不展示密钥、完整授权 headers。优先核实统一 facade 的所有聊天/子代理/压缩/语音调用都真正经过同一契约，不再新增另一套“统一网关”。

**验收。** 两会话同时共用一个模型、账号删除/重排后旧请求失败、取消与成功交错、stream 首内容前后错误、图像硬约束与同名文本候选并存。断言故障只记实际 lease；取消不罚账号；headers 不跨 source；没有满足硬能力的候选就明确失败。假 adapter/本地 MockWebServer 足够，不需要真实账号。

## 5. 能力信息要保留来源和“未知”，不能靠模型名猜测

**OmniBot 证据。** [ProviderModelCapabilities.applyDeclared()](https://github.com/omnimind-ai/OmniBot/blob/5addd9be2078acdd92b468bf3270923a94bc3470/baselib/src/main/java/cn/com/omnimind/baselib/llm/ProviderModelCapabilities.kt#L20) 归一化不同 provider 的 reasoning/effort 声明，并记录来源。`normalize()` 保留未知、显式 false 优先，不从可选 effort 反推所有能力。[ModelProviderConfigStore.resolveModelCapabilities()](https://github.com/omnimind-ai/OmniBot/blob/5addd9be2078acdd92b468bf3270923a94bc3470/baselib/src/main/java/cn/com/omnimind/baselib/llm/ModelProviderConfigStore.kt#L184) 让 editor 和 agent adapter 共用一个能力投影，内置目录只补缺口。

**OpenMinis 对照。** 现有各 provider 的模型目录解析、`ModelEntry` overrides、`CapabilityRouter` 与 facade candidates 已包含能力判断。`ModelFacade.refresh` 的公开模型展示会汇总多个渠道的能力，因此公开入口上的“支持图片/工具”必须与“当前有满足条件的可用候选”一致，不能以某个不可用成员的能力承诺本次能运行。

**候选改动。** 建立统一元数据字段的优先级与来源：用户明确 override > provider 当前声明 > 本地目录补全 > unknown。对硬要求，unknown 是否允许需明确产品策略，默认不能把 unknown 展示成检测成功；把“未检测/声明支持/实测成功”分开。思考等级只呈现当前渠道可执行项。无需增加一次远端 LLM 来决定路由。

**验收。** 同名模型在两渠道的图像/工具能力不同；provider 明确 false 与内置目录 true 冲突；模型名相似但不同协议；已删除渠道留下缓存；unknown、false、true 三态逐一测试。UI 显示与实际发送 JSON 使用同一解析结果。

## 6. 目录缓存绑定配置版本，后台更新不阻塞首屏

**OmniBot 证据。** [cachedModels()](https://github.com/omnimind-ai/OmniBot/blob/5addd9be2078acdd92b468bf3270923a94bc3470/baselib/src/main/java/cn/com/omnimind/baselib/llm/ModelProviderConfigStore.kt#L155) 用 profile revision + canonical base URL 检查缓存；`rememberModels()` 写入前确认 profile 仍相同。Flutter [fetchProviderModels](https://github.com/omnimind-ai/OmniBot/blob/5addd9be2078acdd92b468bf3270923a94bc3470/ui/lib/services/model_provider_config_service.dart#L748) 把 expected revision/base 送给原生端。会话启动消费本地目录，显式刷新才强制拉取。

**OpenMinis 对照。** 当前 `ModelCatalogCache` 已有 request snapshot、刷新 generation 和发布 guard；`ModelCatalogConnection` 还纳入 providerId/runtime revision，比只按 URL 更精确。`ModelFacade` 有 refreshMutex 和 lastGood fallback；MCP、模块还有各自 capability cache。不要再新增共享 URL→models 缓存而丢失账号隔离。

**候选改动。** 明确缓存所有者和刷新来源，业务事务产生一次失效事件、合并短期突发，保留 per-source 版本。UI 先显示 last-good+刷新中，再在版本仍相符时替换。错误保留目录与“空目录是成功结果”应按 source 区分；用户已删空本地渠道不能被当网络失败恢复旧模型。性能验收应计算目录解析/DB查询/刷新次数，不只是是否丢弃旧 publish。

**验收。** 刷新 A→编辑 endpoint B→A 晚到；凭据变更且不触发新 refresh；运行模块重启 generation 改变；一笔账号/映射事务只触发一次有效更新；服务不可用与用户删除全部条目区分。冷启未联网仍能打开设置/已缓存模型选择器，不向未知远端请求。

## 7. 凭据保存的“已成功”必须代表持久化成功；重复保存不应触发重建风暴

**OmniBot 证据。** [writeProviderSecretValuesIfChanged()](https://github.com/omnimind-ai/OmniBot/blob/5addd9be2078acdd92b468bf3270923a94bc3470/baselib/src/main/java/cn/com/omnimind/baselib/llm/ModelProviderSecretStore.kt#L23) 在创建加密 editor 前比较原始值，相同则不写；改变时一起 commit 并检查结果，随后由 owner 做语义回读。`FailClosedModelProviderSecretStore` 在加密存储不可用后，写入/删除明确报错，避免 UI 宣称保存成功。对应 `ModelProviderSecretValuesTest` 测相同值跳过 commit、写失败、不规范 JSON 修复；另有 fail-closed 专项测试。

**OpenMinis 对照。** [EncryptedPrefsFactory.safeCreate/open](<G:/project/minis ultra/OpenMinis-Linux/src/android/app/src/main/java/com/openminis/app/util/EncryptedPrefsFactory.kt:54>) 已拒绝明文降级，失败时用不落盘内存 store 保持 app 存活；该行为不同于 OmniBot 的写失败，不应照搬替换。当前 [ProviderConfigStore.saveApiKey()](<G:/project/minis ultra/OpenMinis-Linux/src/android/app/src/main/java/com/openminis/app/data/repository/ProviderConfigStore.kt:609>) 无论内容是否相同都写入、增加 revision 并失效 provider factory；值得规划“无有效变化不触发重建”的优化。此判断来自源码路径，未读取任何实际密钥。

**候选改动。** 区分持久存储可用、仅本次会话内存、写失败三态；设置页显示小型状态与按需说明，不能在仅内存 fallback 时提示永久保存成功。敏感编辑在 IO 执行，保存成功后才宣布新 revision；无变化则 no-op。保留原中继数据，不自动重置/迁移到别的账号。加密存储损坏的恢复策略需要单独评审，不能把本研究当成批准删库/清 key。

**验收。** Fake encrypted prefs 统计 edit/commit 次数；重复保存不重建 provider、不触发全量刷新；失败不出现成功 toast；新写入→模拟进程重启→可读一致性；仅内存模式明确说明退出会丢失。测试只用假凭据。

## 8. 外部进程的模型访问权要有 owner 和撤销生命周期

**OmniBot 证据。** [AgentProviderAccess / PreparedAcpLaunch](https://github.com/omnimind-ai/OmniBot/blob/5addd9be2078acdd92b468bf3270923a94bc3470/app/src/main/java/cn/com/omnimind/bot/agent/runtime/AgentProviderAccess.kt#L5) 把 process 与 probe 的准备目的区分；资源在连接阶段归 connect attempt，初始化成功才归 runtime；`AtomicBoolean` 保证 close 只撤销一次，字符串输出脱敏。`LocalAcpProviderAccessTest` 覆盖初始化取消、transport 构造失败、进程退出、probe 不撤销借来的授权，以及先撤权后异步清理。

**适用与差异。** 这套接口适用于“未来确需外部 agent/MCP 进程请求模型”时的所有权规范；OpenMinis 当前统一 facade、native MCP 与进程管理已经存在，不应为了复刻 ACP 再搭一套 broker。OmniBot 具体 ChatGPT 官方账号 bridge 依赖它自己的账号授权，不适用于用户现有自定义中继；绝不运行官方登录、创建平台 key，亦不能把中继 key 复制到第三方服务。

**候选改动。** 对现有进程访问逐一标明 owner、引用计数、关闭责任和最小访问范围；只在确需跨进程代理时使用本地、短期、可撤销的 capability，真实中继凭据仍由现有连接所有者保管。配置探测不创建长期进程/凭据授权；功能插件只有一个 active primary，fallback 仅保留不同环境所需路径。

**验收。** 准备成功但初始化取消、进程异常退出、两会话共用进程关闭其中一个、probe 与真实连接同时进行、旧请求完成晚于撤权。验证撤销最多一次、共享 owner 不被错误关闭、日志/env dump 无真实凭据、进程死后 capability 不可用。全用 fake access/process，真实账号保持 dormant。

## 9. 运行中追加输入：去重键与结束边界比“更多发送模式”更重要

**OmniBot 证据。** [AgentPromptInbox.offer()/drainOrSeal()](https://github.com/omnimind-ai/OmniBot/blob/5addd9be2078acdd92b468bf3270923a94bc3470/app/src/main/java/cn/com/omnimind/bot/agent/runtime/AgentPromptInbox.kt#L21) 在同一锁下校验 requestId/hostTurnId、先发布用户历史再排入执行、去重同请求；最终边界原子 drain 或 seal。测试 `steering and final response race never acknowledges a lost input` 直接覆盖竞态。

**OpenMinis 对照。** [AgentSteeringQueue](<G:/project/minis ultra/OpenMinis-Linux/src/android/app/src/main/java/com/openminis/app/ui/chat/AgentSteeringQueue.kt:84>) 已有 one/all、撤回、编辑、结束 fallback，且 interrupt queue 与 steering 的语义有意不同。当前 `offer(text)` 为每次提交生成新 id，未在纯 queue 层接收外部请求幂等键；是否在 VM/API 层去重及封口，需要补调用链核实，不能仅看此函数断言整系统一定重复。

**候选改动。** 给 UI/API 发送意图一个稳定 requestId 和明确目标 turn，统一确认回执；先落用户消息再入执行队列。补原子“最后一次 drain 或关闭 admission”，迟到输入转下一次正常发送。保留中断/排队/边界追加的真实语义，在输入框菜单中按任务状态呈现，不直接照搬 OmniBot 的单一 ACP prompt 结束行为。

**验收。** 双击发送、网络重传同 requestId、同 id 不同内容、最后 token 与追加输入并发、切换会话、编辑/撤回后重发。每次 accepted 输入恰有一个历史项并最终归某个明确 turn；任何未被接收的输入仍留在编辑器/下一轮，不显示已接收后静默丢失。

## 规划优先级与对效果图的输入

| 批次 | 功能范围 | 实际交付 | 不依赖的外部条件 |
|---|---|---|---|
| A：契约盘点 | 1–4，已有机制为主 | 工具/路由入口覆盖表；成功、取消、超时、未知的统一状态；完整 fake 测试矩阵 | 不需要真实模型账号 |
| B：正确性补足 | 5–9，经确认选择后实施 | 能力来源、持久化结果、配置版本、追加输入 admission；每项先证明缺口，再改 | 不需要官方 OAuth/远端服务 |
| C：效率基线 | 1、3、6、7 | 有界并发、冷启/目录更新、主线程、持久化次数的基准；优化前后同工作负载 | 假模型+本地服务器+设备测试 |
| D：界面功能图 | 只消费已确定能力和状态 | 会话、工具、任务、设置；模型/渠道/账号钻取；图标动作；问号说明；正常/停止/错误/缺配置状态 | 可用真实本地截图和静态数据 |
| E：效果图确认后施工 | 用户选定的视觉方向 | 原生 Compose 实现与现有运行时接线、功能验收和逐屏视觉比较 | 用户确认视觉方向是此阶段入口 |

效果图需要覆盖的关键状态：选中模型但部分渠道不可用；当前任务执行中/停止中/已停止/结果未知；模型信息来自声明还是实测；凭据仅内存或未配置；问号帮助展开与外部点击收起。默认入口保持紧凑，把复杂诊断收进二级页或说明弹层；停止、失败、未保存等影响决策的状态应直接可见。

## 研究完成标准与后续使用

本材料完成了源码证据与当前项目映射，未运行 OmniBot 或 OpenMinis 新测试，不给出实际速度提升百分比，也不把参考项目测试代码当成本项目已验证结果。具体施工清单应在用户确认功能边界后由 root 收敛，再生成效果图，得到用户选择后开始生产代码修改。
