package com.openminis.app.gateway.router

import android.content.Context
import android.content.SharedPreferences
import com.openminis.app.data.model.RoutingStrategy

/**
 * [T-gateway-routing-screen] User-tunable counterparts of [RouteParams].
 *
 * Why this exists
 * ---------------
 * The four fault-tolerance knobs — cooldown, failure backoff, circuit breaker
 * and first-token timeout — used to be `const val` in [RouteParams], copied
 * verbatim from the upstream Rust route_state.rs. They are good defaults, but
 * they were unreachable: the gateway screen had no row for any of them, and a
 * user whose upstream is slow (a local relay, a free lane, a mobile network)
 * had no way to say "wait longer before giving up".
 *
 * The const values stay the defaults. This object only stores what the user
 * changed, and [Router] reads through these accessors instead of the constants.
 * Nothing else writes here, so a missing pref simply means "use the upstream
 * default" — behaviour is byte-for-byte identical to before for anyone who
 * never opens the screen.
 *
 * Storage is its own SharedPreferences file, same reasoning as RetryPrefs:
 * restoring a chat backup must not silently change how the router behaves.
 */
object RouteTuning {
    private const val PREFS = "minis_gateway_route_prefs"

    private const val KEY_STICKY_ENABLED = "stickyEnabled"
    private const val KEY_STICKY_TTL_SEC = "stickyTtlSec"
    private const val KEY_COOLDOWN_SEC = "cooldownSec"
    private const val KEY_BACKOFF_ENABLED = "backoffEnabled"
    private const val KEY_BREAKER_ENABLED = "breakerEnabled"
    private const val KEY_FIRST_TOKEN_SEC = "firstTokenSec"
    private const val KEY_DEFAULT_STRATEGY = "defaultStrategy"

    /** Sticky sessions are on by default; the upstream Rust StickyMode::Auto does the same. */
    const val DEFAULT_STICKY_ENABLED = true

    /** Failure backoff and the circuit breaker ship enabled — they are what keeps a dead pool from spinning. */
    const val DEFAULT_BACKOFF_ENABLED = true
    const val DEFAULT_BREAKER_ENABLED = true

    /** 0 = "not set" → the chat layer falls back to its own 45s / 90s budget (see GroupRoutingState). */
    const val DEFAULT_FIRST_TOKEN_SEC = 0

    /**
     * [T-gateway-routing-screen] The gateway screen's "路由策略" picker edits the default a new
     * group starts with, not a live routing decision: routing strategy is a ModelGroup property
     * (GroupRoutingState reads group.strategy), and a gateway with no group of its own has nothing
     * to store a strategy on. Smart is the default because it is the one that behaves well on an
     * unknown price ladder — light asks go to the cheap member, heavy ones to the strong member.
     */
    val DEFAULT_ROUTING_STRATEGY: RoutingStrategy = RoutingStrategy.smart

    /** Bounds the UI enforces. Cooldown 0 is legitimate: "retry the same account immediately". */
    const val MIN_COOLDOWN_SEC = 0
    const val MAX_COOLDOWN_SEC = 600

    const val MIN_STICKY_TTL_SEC = 60
    const val MAX_STICKY_TTL_SEC = 3600

    const val MIN_FIRST_TOKEN_SEC = 0
    const val MAX_FIRST_TOKEN_SEC = 300

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var cachedStickyEnabled: Boolean = DEFAULT_STICKY_ENABLED

    @Volatile
    private var cachedStickyTtlSec: Int = (RouteParams.STICKY_TTL_MS / 1000L).toInt()

    @Volatile
    private var cachedCooldownSec: Int = (RouteParams.RATE_LIMIT_DEFAULT_MS / 1000L).toInt()

    @Volatile
    private var cachedBackoffEnabled: Boolean = DEFAULT_BACKOFF_ENABLED

    @Volatile
    private var cachedBreakerEnabled: Boolean = DEFAULT_BREAKER_ENABLED

    @Volatile
    private var cachedFirstTokenSec: Int = DEFAULT_FIRST_TOKEN_SEC

    @Volatile
    private var cachedDefaultStrategy: RoutingStrategy = DEFAULT_ROUTING_STRATEGY

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Called once from the app graph; reads every value into volatile caches so [Router] never touches disk. */
    fun install(context: Context) {
        val p = prefs(context)
        appContext = context.applicationContext
        cachedStickyEnabled = p.getBoolean(KEY_STICKY_ENABLED, DEFAULT_STICKY_ENABLED)
        cachedStickyTtlSec = p.getInt(KEY_STICKY_TTL_SEC, cachedStickyTtlSec)
            .coerceIn(MIN_STICKY_TTL_SEC, MAX_STICKY_TTL_SEC)
        cachedCooldownSec = p.getInt(KEY_COOLDOWN_SEC, cachedCooldownSec)
            .coerceIn(MIN_COOLDOWN_SEC, MAX_COOLDOWN_SEC)
        cachedBackoffEnabled = p.getBoolean(KEY_BACKOFF_ENABLED, DEFAULT_BACKOFF_ENABLED)
        cachedBreakerEnabled = p.getBoolean(KEY_BREAKER_ENABLED, DEFAULT_BREAKER_ENABLED)
        cachedFirstTokenSec = p.getInt(KEY_FIRST_TOKEN_SEC, DEFAULT_FIRST_TOKEN_SEC)
            .coerceIn(MIN_FIRST_TOKEN_SEC, MAX_FIRST_TOKEN_SEC)
        cachedDefaultStrategy = p.getString(KEY_DEFAULT_STRATEGY, null)
            ?.let { name -> RoutingStrategy.entries.firstOrNull { it.name == name } }
            ?: DEFAULT_ROUTING_STRATEGY
    }

    val stickyEnabled: Boolean get() = cachedStickyEnabled
    val backoffEnabled: Boolean get() = cachedBackoffEnabled
    val breakerEnabled: Boolean get() = cachedBreakerEnabled

    /** Sticky TTL in ms; [Router] wants millis, the UI shows seconds. */
    val stickyTtlMs: Long get() = cachedStickyTtlSec * 1000L

    /** Rate-limit cooldown in ms (the 429 reset window). */
    val cooldownMs: Long get() = cachedCooldownSec * 1000L

    /** 0 means "no override" — the chat layer keeps its 45s / 90s budget. */
    val firstTokenOverrideMs: Long get() = cachedFirstTokenSec * 1000L

    /** Default strategy a newly created group starts with. */
    val defaultStrategy: RoutingStrategy get() = cachedDefaultStrategy

    fun setStickyEnabled(value: Boolean) {
        cachedStickyEnabled = value
        appContext?.let { prefs(it).edit().putBoolean(KEY_STICKY_ENABLED, value).apply() }
    }

    fun setStickyTtlSec(value: Int) {
        val v = value.coerceIn(MIN_STICKY_TTL_SEC, MAX_STICKY_TTL_SEC)
        cachedStickyTtlSec = v
        appContext?.let { prefs(it).edit().putInt(KEY_STICKY_TTL_SEC, v).apply() }
    }

    fun setCooldownSec(value: Int) {
        val v = value.coerceIn(MIN_COOLDOWN_SEC, MAX_COOLDOWN_SEC)
        cachedCooldownSec = v
        appContext?.let { prefs(it).edit().putInt(KEY_COOLDOWN_SEC, v).apply() }
    }

    fun setBackoffEnabled(value: Boolean) {
        cachedBackoffEnabled = value
        appContext?.let { prefs(it).edit().putBoolean(KEY_BACKOFF_ENABLED, value).apply() }
    }

    fun setBreakerEnabled(value: Boolean) {
        cachedBreakerEnabled = value
        appContext?.let { prefs(it).edit().putBoolean(KEY_BREAKER_ENABLED, value).apply() }
    }

    fun setFirstTokenSec(value: Int) {
        val v = value.coerceIn(MIN_FIRST_TOKEN_SEC, MAX_FIRST_TOKEN_SEC)
        cachedFirstTokenSec = v
        appContext?.let { prefs(it).edit().putInt(KEY_FIRST_TOKEN_SEC, v).apply() }
    }

    fun setDefaultStrategy(value: RoutingStrategy) {
        cachedDefaultStrategy = value
        appContext?.let { prefs(it).edit().putString(KEY_DEFAULT_STRATEGY, value.name).apply() }
    }

    /** Test hook: clears the in-memory cache back to defaults without touching storage. */
    internal fun resetCacheForTest() {
        appContext = null
        cachedStickyEnabled = DEFAULT_STICKY_ENABLED
        cachedStickyTtlSec = (RouteParams.STICKY_TTL_MS / 1000L).toInt()
        cachedCooldownSec = (RouteParams.RATE_LIMIT_DEFAULT_MS / 1000L).toInt()
        cachedBackoffEnabled = DEFAULT_BACKOFF_ENABLED
        cachedBreakerEnabled = DEFAULT_BREAKER_ENABLED
        cachedFirstTokenSec = DEFAULT_FIRST_TOKEN_SEC
        cachedDefaultStrategy = DEFAULT_ROUTING_STRATEGY
    }
}
