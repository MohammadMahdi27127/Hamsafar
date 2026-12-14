package app.hamsafar.android.feature.chat

/**
 * Pure follow-mode decisions for chat auto-scroll, kept free of Compose
 * types so the behavior is unit-testable on the JVM.
 */
internal object ChatAutoScrollLogic {

    /**
     * True when the last item is visible and its bottom edge is within
     * [thresholdPx] of the viewport end. [lastItemEndPx] is in the same
     * coordinate space as [viewportEndPx] (LazyList item offset + size).
     */
    fun isAtBottom(
        lastVisibleIndex: Int,
        lastItemEndPx: Int,
        viewportEndPx: Int,
        totalItemCount: Int,
        thresholdPx: Int = 96,
    ): Boolean {
        if (totalItemCount <= 0) return true
        if (lastVisibleIndex < totalItemCount - 1) return false
        return lastItemEndPx <= viewportEndPx + thresholdPx
    }

    /** Auto-scroll only while following, or when explicitly forced (send). */
    fun shouldAutoScroll(follow: Boolean, force: Boolean): Boolean = follow || force
}
