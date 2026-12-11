# Agent2API 原生渠道接口补充方案

2026-11-20。只读参考：`335459215/Agent2API@a013366e4b700f85b43e31ca24ee4f4131e6d69c`，本地 APK 的 `assets/a2a/packs/*/pack.json`、`ui/provider-docs.json`、签到页 API 与 `a2a-ui.zip`。捆绑服务二进制中已确认存在 login/methods、accounts/usage、checkin-center、models/manage 路径；静态存在不等于真实账号已验收。

## 领域边界

- 每个模块 provider ID 是独立 channelId；manifest 与运行期实际 provider 交集构成目录，隐藏 demo 不展示。普通 API provider 配置不复制、不改写。
- 原生 DTO 只存白名单公开账号字段；Cookie/Token/SMS ticket 只经输入请求传给已有本地模块存储，不进日志、UI 列表、Room 或 saved state。
- 管理请求限定 127.0.0.1，原生 OkHttp 内存会话 Cookie，复用既有本机管理员身份内部鉴权。没有管理 WebView 或外部面板。
- 先由动态 `/api/session/login/methods?provider=` 取得真实 methodIndex、prompts、select options。API 类型可原生填写；OAuth/desktop-only 不自动启动。旧模块缺 schema 时只提供由已有源码确认的手填字段，不猜协议。
- SMS 只启用真正存在 HTTP 处理器的 AutoClaw 国内版、Loomy、Tabbit 国内版。Kuku 的 SMS 依赖上游桌面壳窗口脚本，当前不能冒充 APK 已支持。Captcha 是一个明确未完成的 challenge，不假报“短信已发送”。
- 管理列表用 `/api/models/manage` 的 provider/model 行保留跨渠道同名；不使用去重后的 session.models 作为唯一目录。
- 生产请求按根新增的 authenticated native pin 契约接 ModelSourceAdapter；只有 health.nativeRoutingVersion>=1 时启用 exact channel/account。不会把模型测试 API 当聊天 API。

## 已核实接口

| 行为 | API 与重要字段 |
|---|---|
| 公开状态 | GET `/api/session` → accounts.providers[{id,label,count,category}], accounts.accounts, accountFeatures |
| 模块能力 | GET `/api/plugins` → providerDocs[].providers[{id,enabled,loaded,capabilities.{refresh,usage,checkin,claims}.status}] |
| 独立模型目录 | GET `/api/models/manage` → models[{id,name,provider,enabled,aliases,capabilities}], mappings |
| 登录字段 | GET `/api/session/login/methods?provider=` → methods[{methodIndex,type,label,prompts[{key,type,label,secret,optional,options,when}]}] |
| 手填账号 | POST `/api/accounts` → `{provider,name,...declaredFields}`；动态 API 登录可走 `/api/session/login/start` `{provider,methodIndex,inputs}` 后 `/wait?state=` |
| SMS | POST `/api/session/login/sms/{send,verify}` AutoClaw `{phone,provider,code?,deviceId?}`；`/loomy/sms/*` 使用 msgid；`/tabbit/sms/*` 使用 uuid 与 captcha 状态 |
| 改/删账号 | PATCH/DELETE `/api/accounts/{id}`；客户端先验证 account.channelId |
| 续期 | POST `/api/accounts/refresh` `{id}`，绝不空 body 使用全局默认账号 |
| 积分 | GET `/api/accounts/usage?id=` → results[{id,usage,error,code?}]；读取快照 `/usage/snapshot` |
| 签到 | POST `/api/accounts/checkin` `{id}`，不使用空 body 批量全部渠道 |
| 活跃保活 | POST `/api/checkin-activity` `{id,mode:"keepalive"}`；仅 runtime checkin modes 声明的渠道可执行 |
| 任务状态 | GET `/api/checkin-center`；GET `/api/accounts/{id}/onboarding`、`/growth`（按 capability 显示） |
| 任务执行 | POST `/api/accounts/{id}/onboarding/claim`；`/growth/task` `{code,mode}`、`/growth/travel`、`/growth/school` |
| 定时签到 | GET/POST `/api/checkin-schedules`，POST `/{id}/run`、`/{id}/delete`；providers 范围固定单一 channelId |
| 模型映射 | `/api/models/mappings` 与 remove 端点，以已核实 schema 编码 provider/alias/target；同渠道 alias 唯一，跨渠道允许同名 |

`/api/keepalive-strip` 是“去除流保活换行”的设置，不是账号保活，原生账号操作不暴露它。导出凭据、备份、远程插件市场、全局管理员设置等不进入本 client 白名单。

## 实施与验证

运行时组：`a2a/channels/A2aChannelModels.kt`、`A2aChannelClient.kt`、`A2aChannelRepository.kt`、`A2aBundledCatalog.kt` 与纯 JVM fixture/MockWebServer 测试；视觉组：ViewModel、原生页面与 Compose fake-repository 测试。先覆盖跨渠道账号拒绝、同名模型隔离、schema 保留真实索引、SMS 中间票据绑定、未声明能力拒绝、错误信封归一、取消与失败不重放。

设备端没有真实账号时只能报告本地 API/fixture 通过；不能声称 SMS 已发送、已签到、已拿积分。若服务未提供续期/定时续期等能力，明确 unsupported，不用另造全局计划冒充模块能力。
