package app.hamsafar.android.core.testing
import app.hamsafar.android.core.common.HamsafarClock

/** Test-only fake clock (test source sets / :core:testing). Never used in production code paths. */
class FakeHamsafarClock(@Volatile var nowMs: Long = 0L) : HamsafarClock {
    override fun nowEpochMs(): Long = nowMs
    fun advanceBy(deltaMs: Long) { nowMs += deltaMs }
}
