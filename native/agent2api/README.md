# Minis 原生渠道运行时

仅复用 Agent2API 的独立渠道模块、账号生命周期、渠道任务与执行能力。APK 不再部署其管理网页；原生页面通过受限管理客户端调用模块。公开模型服务入口是 Minis 的智能路由，各渠道/账号配置始终保留在所属源中。

## 来源与可重现修改

`upstream.lock.json` 固定服务端和 Web provider 模块的源码提交、协议版本、Android ABI、NDK、补丁哈希与产物哈希。修改分别保存在 `patches/0001-minis-native-routing.patch` 和 `patches/0002-web-providers-chatglm-refresh.patch`；Agent2API 的 AGPL 许可证随附。源码来自锁文件记录的公开仓库，修改后的两个模块仍受原许可证约束，项目本身的许可证不在此变更。

Linux/WSL 有 Rust 和 NDK 后：

```sh
MINIS_A2A_COMPONENT=server MINIS_A2A_TEST_ONLY=1 bash scripts/build_agent2api_android.sh
MINIS_A2A_COMPONENT=server ANDROID_NDK_HOME=/path/to/android-ndk-r29 bash scripts/build_agent2api_android.sh
MINIS_A2A_COMPONENT=web-providers MINIS_A2A_TEST_ONLY=1 bash scripts/build_agent2api_android.sh
MINIS_A2A_COMPONENT=web-providers ANDROID_NDK_HOME=/path/to/android-ndk-r29 bash scripts/build_agent2api_android.sh
```

脚本只在独立缓存检出指定提交，先校验补丁哈希，再应用补丁；不读取用户账号，不自动替换 APK 二进制。`MINIS_A2A_SOURCE_DIR`、`CARGO_TARGET_DIR` 可复用已有构建缓存。服务端保留上游集成测试因字段/函数签名变化缺少默认参数的修正，Web provider 保留 ChatGLM refresh-token 账号更新修正。

构建前会用临时 Git 索引核对已跟踪源码和补丁新增文件必须等于锁定提交加指定补丁，拒绝其他已跟踪修改、删除、新增跟踪文件及未被 Git 忽略的未跟踪文件；不会暂存或重置调用者的文件。Git 规范化的 CRLF 检出、`.git` 为文件的 worktree 和已忽略的构建缓存均支持。Android 构建会核对 NDK `source.properties` 与锁文件中的版本一致。可用 `python3 scripts/tests/test_build_agent2api_android.py` 离线验证这些边界，无需 Rust、NDK 或网络。

这里的可重现修改指可从固定源码与补丁重建。锁文件中的二进制哈希用于校验随 APK 分发的具体产物，不能据此承诺不同检出目录、换行或工具链环境下逐字节一致。2026-11-20 在 WSL 全新检出的验证中，Web provider ARM64 重建哈希与原产物一致；服务端 clean-script 产物 `45cca3a8e8a57f862fce30f9805c9c12e88a4dc844d4c7c602e6df2b2d669733` 连续重建哈希稳定，与最初旧产物 `623591b5…` 不同。服务端生产源码一致（忽略 CRLF，仅测试断言有差异），但跨目录哈希差异原因尚未完全定位。重建后应重新运行测试并独立核对 ABI、工具链和产物，再决定采用哪份已核验 payload。

## 指定目标协议 v1

只有配置 `AGENT2API_MINIS_BRIDGE_TOKEN` 的私有本机实例才声明 `health.nativeRoutingVersion=1`。Minis 的模块适配器验证该版本后，在普通生产 `/v1/chat/completions` 发送：

- `X-Minis-Bridge-Token`：App 私有随机本机能力凭证，永不进入日志、模型列表或界面。
- `X-Minis-Channel`：独立模块渠道 ID。
- `X-Minis-Account`：该渠道内的确切账号 ID。
- 请求体的 `model`：该渠道实际上游模型名；公开别名由 Minis 路由负责解析。

服务先校验能力凭证、请求原始授权范围和账号归属/启用/凭证状态，再将生产 forward 严格限制到指定渠道和账号。缺少目标、禁用/不存在的账号或错误凭证均明确失败，不回落到另一个账号。私有三头在请求进入上游转发前删除。原生目标不使用服务端的全局默认模型、自动续写或测试端点；相同请求体也按目标隔离在途去重。

模块负责各自的官方登录适配、账号续期/保活、任务/签到/积分和客户端身份资料。Minis 只提供声明式宿主、通用界面、执行预算和路由，不把各家的上游规则搬进全局 API 伪装设置。

## 已验证边界

最终 APK payload 已采用上述 clean-script 服务端产物；锁文件记录完整 `45cca3a8…d669733` 哈希。采用前已复核同一干净源码的 6 个行为测试、连续三次构建哈希、ELF/ABI 与文件长度。跨目录逐字节一致性仍不在本次验证结论内。

本次 6 个服务端 Rust 边界测试与 3 个 ChatGLM refresh-token Rust 测试通过；其中 6 个服务端测试已在上述 clean-script 同一源码上重新运行并全部通过。服务端测试覆盖精确目标、私有头移除、缺失/错误能力凭证、半目标失败关闭、普通请求兼容、生产 HTTP 中间件强制鉴权和原授权范围不扩张。两个 Android ARM64 产物通过 ELF64/AArch64 与 `/system/bin/linker64` 检查。通用无 Key `/v1` 请求仍失败关闭；Minis 只设置私有本机桥接令牌，不开启 Agent2API 全局无 Key 模式。真实渠道短信登录、用户积分/签到和 ARM64 设备执行需要对应测试证据，不能由上述单元测试替代。
