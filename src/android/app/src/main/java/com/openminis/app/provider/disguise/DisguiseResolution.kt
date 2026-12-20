package com.openminis.app.provider.disguise

import com.openminis.app.data.ClientDisguisePrefs

/**
 * [T-client-disguise-app-level] 请求层统一的伪装决议。
 *
 * 优先级（用户要求）：App 级「客户端伪装」页里的渠道绑定 > 服务商详情 / 添加页
 * 里的「官方 CLI 指纹」开关。绑定为空（或总开关关闭 → 绑定查询返回 null）时
 * 回落服务商自己的开关：开 → 该 provider 家族的官方 CLI；关 → 不伪装。
 */
object DisguiseResolution {
    /**
     * 该渠道此刻应该套用的客户端身份；null = 不伪装。
     *
     * @param channelId 渠道实例 id（[com.openminis.app.provider.SamplingIdentity.of]）
     * @param providerTypeName `ProviderType.name`
     * @param instanceSwitchOn 服务商实例的指纹开关（codexClientFingerprint / cliFingerprintEnabled）
     * @param appIdentityEnabled false = module hop 这类不属于 App 渠道的载体：
     *   不读 App 级伪装，也不回落实例开关（与旧 appClientIdentity 的语义一致）
     * @param configured 渠道绑定查询（测试可注入）
     */
    fun resolveClientId(
        channelId: String?,
        providerTypeName: String?,
        instanceSwitchOn: Boolean,
        appIdentityEnabled: Boolean = true,
        configured: (String) -> String? = ClientDisguisePrefs::clientForChannel,
    ): String? {
        if (!appIdentityEnabled) return null
        if (!channelId.isNullOrBlank()) {
            val bound = configured(channelId)
            if (bound != null) {
                // 绑定优先：适配该 provider 家族的绑定生效；不适配的绑定视为「不伪装」，
                // 不再回落服务商开关（显式绑定压过开关）。
                return bound.takeIf { DisguiseClients.appliesToProvider(it, providerTypeName) }
            }
        }
        if (!instanceSwitchOn) return null
        return DisguiseClients.officialClientForProvider(providerTypeName)?.id
    }
}
