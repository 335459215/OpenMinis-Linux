package com.openminis.app.ui.components

/**
 * [T-model-picker-scroll-ownership] Pure arbitration for「列表内滚动归谁」.
 *
 * Material3 1.3.2 的 `ModalBottomSheetContent` 在 Surface 上挂了
 * `ConsumeSwipeWithinBottomSheetBoundsNestedScrollConnection`：
 *  - `onPreScroll` 对 delta < 0 的 UserInput 先 `dispatchRawDelta`（父级先问）；
 *  - `onPostScroll` 把列表剩下的 available 全派给弹层；
 *  - `onPostFling` 无条件 `onFling(available)` → `sheetState.settle(v)`。
 *
 * 弹层用 `skipPartiallyExpanded = true`，锚点只有 Hidden / Expanded，
 * Expanded 就是 minAnchor，所以 pre 阶段那支被 clamp 成 0 消耗 —— 真正的
 * 两个病灶都在 post 阶段：列表滚到边界后残余 delta 被弹层吃掉（表现为
 * 往回拖时列表「卡住」并在拖柄外也能把整张弹层拖下去），以及每次列表
 * fling 结束都无条件 settle 一次、收敛到 Hidden（上滑滚列表就误 dismiss）。
 *
 * 约定（Compose nested scroll 的符号）：`y < 0` = 向列表末尾滚（手指上滑），
 * `y > 0` = 向列表开头滚（手指下滑）。
 *
 * 规则只有一条：**只有当列表已经到顶（不能继续向开头滚）且用户在往开头
 * 方向拖时，残余量才交给弹层**；其余一律由这里吃掉（返回值 = 吃掉多少）。
 *   - 向上/向末尾（y < 0）：永远吃掉。弹层在 Expanded 本来就上不去，吃掉
 *     可以杜绝「列表只要滚到头就把残余塞给弹层」引起的偏移漂移。
 *   - 向下/向开头（y > 0）：列表还能往回滚（`canScrollBackward`）就吃掉
 *     —— 那是列表自己的量（含 sub-pixel 余数）；只有列表已在顶端才放行，
 *     此时才「继续拖带动弹层 / 下滑收起」。
 *   - fling 同一规则：负向 fling 永远吃掉，绝不把列表的 fling 交到
 *     `settle()` 手里；只有列表已在顶端的正向 fling 才允许弹层收敛。
 *
 * 这个文件不依赖 Compose（只放纯逻辑），JVM 单测直接喂数值。
 */
internal object SheetScrollArbiter {

    /**
     * post-scroll / post-fling 的统一裁决：返回「我方吃掉多少」的 y 分量。
     *
     * @param availableY 列表消费完之后的残余 delta（或速度）y 分量
     * @param canScrollBackward 列表此刻是否还能向开头滚（LazyListState.canScrollBackward）
     */
    fun consume(availableY: Float, canScrollBackward: Boolean): Float {
        if (availableY == 0f) return 0f
        // 向上滑（滚向末尾）的量永远不交给弹层
        if (availableY < 0f) return availableY
        // 向下拖：列表还有空间就归列表；列表到顶才放行给弹层（0 吃 = 放行）
        return if (canScrollBackward) availableY else 0f
    }

    /** onPostScroll 入口，语义同 [consume]。 */
    fun postScrollConsumed(availableY: Float, canScrollBackward: Boolean): Float =
        consume(availableY, canScrollBackward)

    /** onPostFling 入口，语义同 [consume]。 */
    fun postFlingConsumed(availableVelocityY: Float, canScrollBackward: Boolean): Float =
        consume(availableVelocityY, canScrollBackward)
}