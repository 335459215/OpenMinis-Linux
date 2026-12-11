# 玻璃系统重新设计：源码根因、规范与实施建议

2026-11-20。状态：**调研/规划建议，未批准施工**。用户要求的顺序是继续调研 → 完整规划 → 效果图 → 用户确认 → 施工。本轮不修改生产代码、不运行 Gradle、不生成效果图。既有 import/材质接入不代表用户已接受外观。

## 结论

当前问题来自材质、源层、空间布局共同失效。已有 Haze 可以模糊背景，但页面几乎没有能体现透射的背景细节，容器又盖上很重的实色。Scaffold 把内容排除在浮动导航之外，控件采样时经常只能取得空白。其上保留原有分组卡片、间距、图标底块和配色，最终仍是旧版灰白/黑灰设置列表。

应重新设计页面层次及共享场景壳，按批准效果图迁移所有页面。只降低 alpha、换圆角、加渐变或再次批量改 import，均不足以满足要求。数据/登录/路由业务可以复用，布局与视觉结构不以保留旧版为前提。

## 证据与可见结果

本轮逐项读取实际渲染组件；下面的行号是本轮源码定位。既有 `.review/ui-captures-final/settings-light.png`、`native-channels-dark.png`、`toolbox-light.png` 已打开作拒绝版本的历史背景参考；它们不是本轮重新捕获的验收证据，尤其不能拿其中系统栏状态判断新 helper 的结果。本轮不宣称完成新的设备视觉审查。

| 根因 | 当前代码 | 对结果的影响 | 重构契约 |
| --- | --- | --- | --- |
| 背景几乎没有空间信息 | `GlassHost.kt:100–114`：背景灰/黑底，只叠 primary 7%/12%、tertiary 5%/9% 的全屏线性渐变 | 大半径模糊均匀区域几乎不改变图像，无法形成磨砂感；暗色缺少中间亮度 | 先批准 scene backdrop：有稳定、柔和、可辨的光影范围，克制的冷暖变化；真实内容作为浮动控件的动态采样源 |
| 内容分组默认采样的是 ambient | `GlassSurface.kt:56–58`：非 overlay 且无显式 backdrop 时走 ambient；`SettingsComponents.kt:259`、`MinisSurface.kt` 默认调用没有指定来源 | 所有卡片只呈相同背景的相同色块，与页面里的内容和控件没有明确空间关系 | API 显式区分 Decor、Content、Media 来源；内容分组可采 Decor，浮动控制采 Content，禁用隐式猜源 |
| 三档材质过于实色化 | `GlassSurface.kt:60–74`：Clear 44/48%、Frosted 64/66%、Strong 83/84%；16/22/28dp blur | 强材质只留下约16%背景变化；卡片自身已掩盖细节。加 blur 不能补救透射不足 | 先在同一背景测试板中批准透明/磨砂/阅读弹层三档，参数由效果与可读性共同决定；不要把所有弹层默认最厚 |
| fallback 本来就接近实心 | `GlassHost.kt:76,92`；`GlassSurface.kt:66`：初始降低透明度为 true、API31 以下关闭；fallback 97% | 首帧、旧系统、降低透明度或不支持渲染时就是高覆盖填色 | 保留正确降级，但开发诊断必须显示当前模式/原因。不能把 fallback 截图当透明玻璃验收，也不能以降低透明度模式覆盖默认视觉 |
| 控件下没有真实滚动内容 | `GlassScaffold.kt:39–48` 把 content 与 chrome 分开；`SettingsComponents.kt:140–143` 给整个滚动容器加 padding；`HomeNavigationScaffold.kt:108–151` 把底栏高度从内容中扣除 | 顶/底栏位于 source 内容边界之外，采样常为空或边缘延伸。浮动外形存在，下面却没有内容经过 | 内容视口延伸至系统栏/浮动栏下；首末项目通过 Lazy contentPadding 保证可触达，而非缩短整个视口。edge treatment 用于内容与 chrome 的交界 |
| 弹层所有场景统一 Strong | `GlassOverlays.kt:64`，`MinisMenu.kt`，`MinisAlertDialog.kt` | 菜单、底部 sheet、阅读/危险确认没有厚度差，弹出后像普通深色板 | 菜单偏轻、短操作 sheet 中等、复杂表单/危险确认以阅读优先；scrim 与 material 分别管理，避免双重过暗 |
| 子级不透明面仍存在 | `PickerSheetShell.kt:235–249` 的 `PickerSectionCard` 直接 `surfaceContainerHigh` 背景；其他控件自带 containerColor | 共享 sheet 有玻璃，内部卡片却盖成实心，导致接入不等于实际外观变化 | 迁移时清点全部 child backgrounds。一个阅读/功能分组由一个材质面拥有，子行透明，选中/错误/代码等语义底色另管 |
| 灰阶设置表的色板仍主导 | `Theme.kt:57,72,127–159`：浅灰+白，暗色纯黑+#1C1C1E/#2C2C2E；`ChatColors.kt` 又维护独立 input/tool/sheet 颜色 | 不同页面仍然是多套不透明表面；蓝色图标底块重复，层次主要靠实色卡片，而非光和深度 | 一个语义视觉令牌入口，Material 与 ChatPalette 暂时做适配器；文本/背景/材质/语义色不混为一个 surface 值；动态色只影响受控 accent |
| 布局仍是旧 Form 的密度 | `SettingsComponents.kt:145` 28sp 大标题、每 section 顶间距24dp；`SectionDesign.kt:41,59–79` 56dp行、28dp图标底块、10dp行内上下边距；`MinisSurface` 又加16dp内边距 | 稀疏短页上头部/状态/组标题之间空白被放大；所有项目等重；不同容器内缩叠加。56dp触摸行本身不能简单视为错误 | 按任务重排页面，设紧凑行/双行/表单/统计的不同度量，减少重复容器和无信息的区块。保留至少48dp点击区域，不靠缩小命中区域制造密度 |
| 只有统一边框，没有光学层次 | `GlassSurface.kt:80–87`：固定白色描边、noise=0，Haze 只有 blur/tint | 浅色像描白边卡片，暗色像灰边盒子；没有自然的边缘亮暗变化 | 一个克制的上沿高光、较弱下沿边界与低高度接触阴影；只作用材质，不模糊图标文字。不是全屏发光或持续动效 |

需要避免另一个误诊：Haze 的 `backgroundColor` 不是最终盖在所有内容上方的实色涂层。1.6.10 的 `HazeStyle` 文档明确它位于被采样内容后方，建议为不透明底。把它改成透明可能重新叠出未模糊原图；根因主要在 source 有无、来源/边界、tint、opaque children 和布局。

## Apple 的可核对原则及对应落实

Apple 将 controls/navigation 与 content 分层；普通磨砂材料用于内容组织，透明玻璃适合有丰富图像的背景。所有页面采用一致语言，不等于所有行和内容都覆上同一种动态玻璃。regular 偏阅读性，clear 偏展示底下内容。用户降低透明度/增强对比度时需要响应。[Apple HIG Materials](https://developer.apple.com/design/human-interface-guidelines/materials)

滚动内容应经过浮动工具栏/导航下方；scroll edge 的职责是形成内容与控件边界，每个视图使用一个一致的边缘处理，而不是叠多个黑色渐变。[WWDC25: Get to know the new design system](https://developer.apple.com/videos/play/wwdc2025/356/)

Apple 的玻璃外观会随底下内容变化；固定深浅两种灰色不具备这种适应性。Android 方案先用可控的 source、blur、色调和边缘层次表达这一设计，不声称 Haze 自动拥有 Apple 的折射、交互形变和全套亮度适应算法。[WWDC25: Build a SwiftUI app with the new design](https://developer.apple.com/videos/play/wwdc2025/323/)

## Android 可实现范围与技术选择

保持 Kotlin2.1 / Compose BOM2025.09.00 / UI1.9.1 / Haze1.6.10 作为候选实现基线，不因调研新 API 而直接升级编译链。兼容证据仍在 `.review/haze-compat/`；本轮未重新编译。

- 平台均匀 blur 从 API31 支持，`Modifier.blur` 处理该节点内容，不会自行采集后方页面。真实背景必须由独立 retained source 提供。[Android Graphics modifiers](https://developer.android.com/develop/ui/compose/graphics/draw/modifiers)
- 已读 **实际1.6.10源码**：`androidMain/.../HazeEffectNode.android.kt:11–37` 在API31+硬件画布选 RenderEffect；旧平台另有 RenderScript/最终scrim路径。目前应用明确关闭<=30实时模糊，建议继续采用可读降级，避免为视觉引入旧软件模糊的成本和稳定性风险。
- `androidMain/.../Utils.android.kt:14–16` 使用 `positionOnScreen()`，用于Dialog/Popup。`commonMain/.../HazeDialog.kt` 已把专用HazeDialog标为不再必要。跨窗口并非原理上不可行；仍必须检查 source 是否存在、窗口坐标、IME/旋转/动画、clipping 与边缘，而不是用“支持跨窗”替代验收。
- `HazeChild.kt:55–61,127–161` 已提供 mask、progressive、实验性inputScale。边缘先用单次均匀blur+alpha mask原型；progressive和降采样只在测量后启用。不要照搬当前在线文档里的更高Compose版本API；例如Android文档已标 `LayerOutsets` 需1.12.0-alpha01，本项目1.9.1不可直接使用。[Android graphics layer constraints](https://developer.android.com/develop/ui/compose/graphics/draw/modifiers)
- VideoView 是 SurfaceView 的子类，拥有独立显示 surface，不能假设被Compose retained layer捕获。图片可用image/pager source；视频先保留真实清晰内容与独立可读chrome。如果批准方案必须透射视频像素，应单独评估TextureView输出及功耗/播放兼容性，再批准技术变更，不做逐帧PixelCopy/readback。[Android SurfaceView](https://developer.android.com/reference/android/view/SurfaceView)
- 可读性优先于透明。触摸目标至少48dp；小图标/小字与命中区域分离。[Android accessibility defaults](https://developer.android.com/develop/ui/compose/accessibility/api-defaults)

## 共享组件的重建建议

以下是规划中的契约名，不是当前已存在/已完成的类。

1. **SceneStage**：一个活动窗口/分栏拥有 scene palette、reduce-transparency、source注册、Insets与性能档位。背景先有设计稿，默认不持续动画，不把整个页面默认染纯黑/灰。
2. **SceneContent**：一个真实滚动/内容层，铺到浮动控件下，拥有ContentSource；Lazy列表有正确首尾padding、stable key和滚动位置保存。独立Activity与主NavHost使用同一契约；pane在宽屏上独立拥有source。
3. **ChromeLayer**：top actions、搜索、tab/rail、composer按批准稿浮在ContentSource之上；统一透明/磨砂角色、edge mask与Insets。允许内容从其下穿过，交互区域不被内容覆盖。
4. **SurfaceGroup**：内容分组采DecorSource或经批准的静态scene层；**不能采包含自身的ContentSource**。子行无重复玻璃，不默认一行一卡；嵌套区域默认仅布局、分隔和语义状态。替代MinisSurface/SettingsSection/SectionCard的多套shape/padding。
5. **OverlayHost**：只使用明确的当前pane/window ContentSource，分别提供menu/action sheet/form sheet/reading/confirmation角色；focus、outside/back、IME、scrim、最大宽度都在同一契约管理。跨窗坐标有真页面case，不靠字符串别名证明覆盖。
6. **NativeContentFrame**：浏览器/官方登录/终端/代码/媒体像素保持清晰，native chrome进入共享层；明确哪些source可以采样。官方登录仍只承接模块声明的流程，不能退回管理面板。
7. **SemanticControls**：紧凑row、icon action、search、segmented picker、field、switch、value/status、help有独立tokens与完整语义。说明在?气泡；值、错误、运行状态无需藏进帮助。问号外点/返回关闭、焦点能返回原控件。

依赖图必须单向：DecorSource → 内容分组 → ContentSource → Chrome/Overlay。不能让Chrome/Overlay包含在它自身所读的source中。当前 `overlay:Boolean + 三个CompositionLocal的回退` 应改为显式且可诊断的来源契约。

## 材质/颜色/密度的候选参数

先批准同背景测试板，再写token；下列是原型探索范围，**不是Apple数值规范，也不是未测已达标配置**。

| 角色 | 视觉与采样目标 | 原型探索点 |
| --- | --- | --- |
| clear chrome | 可明显辨认底色随内容经过而变化，轮廓轻 | tint约0.10–0.24；blur约12–18dp；media允许局部dimming，不把所有图片控制统一变灰黑块 |
| frosted group / regular chrome | 可见底下色调，细节被充分柔化，文字清晰 | tint约0.22–0.44；blur约18–26dp；浅/暗需要各自测试，亮度不是固定白/黑描边替代 |
| reading/form overlay | 阅读密度高时提高遮蔽，仍与页面材质有联系 | tint约0.40–0.68；blur约22–30dp；不足对比时增加局部内容保护，不全页统一Strong |
| reduced transparency / <=API30 | 明确的实色阅读档位，保留层级、圆角、间距和语义 | 实色token、无实时blur，无“透明玻璃已通过”声明 |

建议紧凑单行高度起点48–52dp、双行64–68dp；正文13–15sp、辅助11–12sp、普通图标16–20dp。少量顶级页标题22–28sp，详情标题16–20sp；不要每个层级同等大。分组间距先试12–16dp，header到内容6–8dp；保留清晰层级，避免全局24dp间距。普通图标不都放28dp蓝底方块；颜色只强调状态/品牌/主操作，不能靠每行同色tile制造界面重量。最终量值随用户选中的图和大字测试确定。

短页的大空白不能用无功能卡片补齐。渠道目录应利用真实模块名称、可用状态、账号数量与支持动作帮助选择；无账号显示准确的首要登录入口。先检查真实数据量，不能把仅两个Fake渠道的fixture当完整目录密度结论。

## 全页面迁移计划与阶段门

当前源码扫描有586个`ui/` Kotlin文件、71个`*Screen.kt`；既有候选清单171项还包括多个sheet/menu/activity/helper。171不是完整交互状态数量，71也不是所有导航目标数量。建议保留原清单作历史接入记录，另建真正的route+state视觉验收表。

详见同目录 `glass-redesign-source-map-2026-11-20.csv`：逐项给171个来源分配候选阶段、目标壳、source策略和验收场景；另将71个Screen逐一列到下方附录。所有计划条目均为等待用户确认后施工，不修改旧rendered状态。

| 阶段 | 范围 | 必须产出 |
| --- | --- | --- |
| G0：当前，只调研/规划 | 本文、Apple/Android约束、功能分组输入、完整页面/状态图 | 总规划、效果图所需状态清单；尚不开始组件或布局生产实现 |
| G1：根统一出效果图 | 至少聊天/会话、工具任务、设置、独立渠道目录/详情、复杂sheet；浅暗、同数据和同尺寸 | 用户能比较信息层级、密度、clear/frosted与帮助交互的效果图；**明确用户确认后才进入I1** |
| I1：共享系统与试点 | SceneStage/Content/Chrome、材质/颜色/密度、SurfaceGroup、Overlay/控制、Insets | 在真实代表页证明背景穿行、文字清晰、source无反馈、降级可读；不扩散未通过组件 |
| I2：主要日常界面 | HomeNavigation、会话/聊天、设置入口、工具入口、Quick | 按新结构重排布局；包含运行/搜索/空/长内容状态；主模型仅public route，不出现渠道聚合Provider |
| I3：独立渠道/连接/模型 | 原生模块目录/账号/登录/模型映射/任务/能力schema、普通API/provider/model、gateway/SSH/onboarding/quota | 同一外观，渠道保持独立；模块功能跟schema，验证码优先与官方流程宿主保留；不新造全局分渠道配置 |
| I4：执行与自动化 | scheduled/automation、skills/MCP、Agent执行/多Agent/工具限制/生命周期等 | 紧凑运行列表/详情、状态/日志/错误、常用与高级任务分层；不中断已验证执行状态契约 |
| I5：内容和工具工作区 | 文件、git、浏览器、WebApp、终端、预览、图/音/视频、翻译、分享 | 内容清晰、浮动chrome一致；大目录/长文本/播放/缩放/键盘/独立窗口分别验收 |
| I6：个人/系统/数据恢复 | 外观、网络/权限、储存/日志/备份、数据库指导、启动失败/恢复等 | 低频参数二级组织；危险操作、无网络、恢复错误、大字体与无障碍完整覆盖 |
| I7：全矩阵验收 | 所有已注册route+state，含动态模块schema和standalone窗口 | fresh screenshot逐项人工比稿、交互测试、真实设备性能和fallback；无记录不得宣布全页完成 |

共享组件与业务页面可以在I1通过后按所有权并行，但同一renderer、tokens、navigation host只设一个负责人，避免多代理分别调参。每次只迁移一个完整任务路径，包括它的sheet/menu/help/error，不能只迁移入口截图。

## 效果图的技术输入（交给root，不在本轮生成）

效果图需明确：背景是stage还是实际内容；哪个层浮动、哪个层滚动；每组与子行的关系；clear和frosted在同一背景上的差别；文案/图标大小与命中范围；空/忙/失败/无账号状态；问号展开与外部收起。主图用代表性真实字段/数量，不能只放大标题和两个空列表行。

要特别画一张“内容从上下玻璃控件下面经过”的状态，以及一个有真实字段/滚动内容的底部登录/管理sheet；否则效果图自身也会掩盖当前采样/布局缺陷。图片/网页/终端仍是内容，不要求把内容文字模糊。

## 性能与验收的可执行预算

下面是建议的立项门槛，均未在本轮测出；阈值须绑定实际设备与批准后的renderer，不是当前通过率。

- 每个活动pane默认一个DecorSource、一个ContentSource；媒体临时source仅在对应页面可见时存在。禁止Lazy行独立source、逐帧bitmap/PixelCopy/readback、屏外持续blur、持续装饰背景动画。
- 手机代表页同时可见的动态blur区域先控制在4个以内，分组材质总effect区域先控制在6个以内；平板按pane明确预算。隐藏/后台窗口释放或停止更新。超预算优先合并功能分组/减少嵌套，再考虑经测量的降采样，不全局偷偷变实色。
- 首版不启用progressive blur、设备运动高光或AGSL折射。先用已存在的Haze uniform blur+mask；后续任一高级效果均作为独立性能变更。
- 固定一台低/中档API31+ ARM64真机为60Hz门槛，另测一台高刷机和API26/30回退；仿真器只做结构/交互，不据此宣称实机性能。固定数据、亮度/刷新率、构建variant和温度区间，每case 3次warm-up后至少10次。
- 10秒列表滚动/长会话流式/Sheet开关/模型搜索case：FrameTiming P95 frameOverrun<=0ms、P99<=8ms，冻结帧>700ms为0；frameDurationCpu的P95目标<=12ms@60Hz，高刷单独按实际deadline评估。frameOverrun不是GPU总耗时，必须同时看Perfetto GPU/compositor。若现业务基线已更差，先记录并修复，再作同等glass-on/off比较。[Android Macrobenchmark metrics](https://developer.android.com/topic/performance/benchmarking/macrobenchmark-metrics)
- CPU/JVM之外记录GPU/PSS：退出图片/Sheet/独立Activity循环20次、稳定60秒后，PSS不得持续线性上升；对比非玻璃同场景额外PSS先设<=32MiB预算，并以设备数据调整。捕获层预算可用宽×高×4×buffer数作粗估，不能当实际总内存。冷启动中位数/首可交互时间相对相同业务基线回退不超过5%且不超过50ms（二者取严格者）；主线程不做磁盘/网络和bitmap采集。
- 平面纹理测试是必要但不足：高对比条纹/品牌色从bar下通过，背景细节柔化、前景字/图标边缘清晰；source平移一致，IME/旋转/分屏/弹层过程中不跳源。每个真实route至少light/dark、fontScale1/2、正常/empty/error，表单加IME与校验，媒体加实际内容。帮助外点关闭、TalkBack顺序/名称与点击目标需交互测试。
- 开发构建中显示source ID、source矩形与effect矩形、activeBlur/fallback原因、当前alpha/radius、可见effect数量的诊断；不记录账号/字段/登录值。使用差分场景确认改变source会改变材质里的像素，而非仅“存在hazeEffect调用”。

## 风险与尚待决策

1. 用户尚未确认新视觉目标；本建议不得被当作施工批准。
2. 不承诺Haze等价Apple私有的折射/形变。若效果图要求真实强折射，须在G1写清Android/API33路径及API26–32的差异，再评估是否值得采用；不能先画无法实现的系统特效再临时退灰色卡片。
3. API26–30与reduce transparency保留实色阅读档，外观一致性来自结构/色板/层级，不伪称有实时backdrop。
4. 跨窗口图片和Compose内容可行不代表SurfaceView视频可采样；TextureView方案是独立决策。
5. 现171项source表只能导航审查，不能替代所有route/state验证。旧“migrated”不是新设计完成标记，也不能自动继承新的render pass。

## 本轮只读核查记录

读取GlassHost/Surface/Scaffold/Overlays、MinisSurface、SettingsComponents、SectionDesign、Theme、ChatColors、HomeNavigationScaffold、MinisMenu、PickerSheetShell及代表页。检查本地发布的Haze1.6.10源码，读取Apple/Android官方文档；Product Design用户上下文preflight无已保存配置。本轮只写规划文件和独立规划映射，不改生产/旧覆盖CSV/依赖/基线，不运行Gradle。

## 附录：全部71个Screen的候选阶段
下表按当前文件名逐项登记，不把同文件内的多个route或动态schema状态合并成一个验收结果。每项都等待用户批准视觉后施工。
| 阶段 | Screen 来源（相对于 `com/openminis/app/`） |
| --- | --- |
| I2 | `ui/chat/ChatScreen.kt` |
| I2 | `ui/navigation/HomeToolboxScreen.kt` |
| I2 | `ui/sessions/SessionListScreen.kt` |
| I2 | `ui/settings/SettingsCategoryScreen.kt` |
| I2 | `ui/settings/SettingsScreen.kt` |
| I3 | `ui/channels/A2aChannelsScreen.kt` |
| I3 | `ui/gateway/GatewaySettingsScreen.kt` |
| I3 | `ui/onboarding/OnboardingModelSelectionScreen.kt` |
| I3 | `ui/settings/AddCustomModelScreen.kt` |
| I3 | `ui/settings/AddModelsToGroupScreen.kt` |
| I3 | `ui/settings/AddProviderScreen.kt` |
| I3 | `ui/settings/ClientDisguiseScreen.kt` |
| I3 | `ui/settings/ModelEntryDetailScreen.kt` |
| I3 | `ui/settings/ModelGroupDetailScreen.kt` |
| I3 | `ui/settings/ModelGroupsScreen.kt` |
| I3 | `ui/settings/ProviderDetailScreen.kt` |
| I3 | `ui/settings/ProviderListScreen.kt` |
| I3 | `ui/ssh/SshHostsScreen.kt` |
| I4 | `automation/ui/AutomationRuleEditScreen.kt` |
| I4 | `automation/ui/AutomationRuleRunsScreen.kt` |
| I4 | `ui/scheduled/ScheduledTaskEditScreen.kt` |
| I4 | `ui/scheduled/ScheduledTaskRunsScreen.kt` |
| I4 | `ui/scheduled/ScheduledTasksScreen.kt` |
| I4 | `ui/settings/AgentRuntimeSettingsScreen.kt` |
| I4 | `ui/settings/EvolutionSettingsScreen.kt` |
| I4 | `ui/settings/LifecycleHooksScreen.kt` |
| I4 | `ui/settings/MCPIntegrationsScreen.kt` |
| I4 | `ui/settings/MinisSkillsBrowserScreen.kt` |
| I4 | `ui/settings/MultiAgentSettingsScreen.kt` |
| I4 | `ui/settings/PluginMarketScreen.kt` |
| I4 | `ui/settings/SkillsManagementScreen.kt` |
| I4 | `ui/settings/SoulPromptEditorScreen.kt` |
| I4 | `ui/settings/SoulSettingsScreen.kt` |
| I4 | `ui/settings/ToolLimitsSettingsScreen.kt` |
| I5 | `ui/git/GitPanelScreen.kt` |
| I5 | `ui/preview/WebPreviewFullscreenScreen.kt` |
| I5 | `ui/sandbox/FileBrowserScreen.kt` |
| I5 | `ui/sandbox/FilePreviewScreen.kt` |
| I5 | `ui/sandbox/MirrorSettingsScreen.kt` |
| I5 | `ui/sandbox/RootfsManagementScreen.kt` |
| I5 | `ui/settings/MountDetailScreen.kt` |
| I5 | `ui/settings/MountedFoldersScreen.kt` |
| I5 | `ui/settings/SharedFolderDetailScreen.kt` |
| I5 | `ui/settings/SharedFoldersScreen.kt` |
| I5 | `ui/settings/TranslateScreen.kt` |
| I5 | `ui/settings/TranslationSettingsScreen.kt` |
| I5 | `ui/settings/WebSearchSettingsScreen.kt` |
| I5 | `ui/terminal/TerminalScreen.kt` |
| I6 | `ui/NewerDatabaseGuidanceScreen.kt` |
| I6 | `ui/settings/AboutScreen.kt` |
| I6 | `ui/settings/AppearanceScreen.kt` |
| I6 | `ui/settings/BackgroundSettingsScreen.kt` |
| I6 | `ui/settings/backup/BackupAndRestoreScreen.kt` |
| I6 | `ui/settings/backup/BackupDestinationBrowseScreen.kt` |
| I6 | `ui/settings/backup/BackupHistoryDetailScreen.kt` |
| I6 | `ui/settings/backup/RcloneDestinationsScreen.kt` |
| I6 | `ui/settings/backup/RestoreBrowseScreen.kt` |
| I6 | `ui/settings/backup/RestoreServersScreen.kt` |
| I6 | `ui/settings/ConfigAuditScreen.kt` |
| I6 | `ui/settings/EnvironmentVariablesScreen.kt` |
| I6 | `ui/settings/LogcatPanelScreen.kt` |
| I6 | `ui/settings/LogManagementScreen.kt` |
| I6 | `ui/settings/MemoryManagementScreen.kt` |
| I6 | `ui/settings/NetworkSettingsScreen.kt` |
| I6 | `ui/settings/OffloadPermissionScreen.kt` |
| I6 | `ui/settings/ShadowVoiceDetailScreen.kt` |
| I6 | `ui/settings/ShizukuPermissionScreen.kt` |
| I6 | `ui/settings/StorageManagementScreen.kt` |
| I6 | `ui/settings/SuPermissionScreen.kt` |
| I6 | `ui/settings/UsageStatsScreen.kt` |
| I6 | `ui/StartupFailureScreen.kt` |
