package app.hamsafar.android.core.common

/** Time source boundary so domain/sync logic is testable without Android framework. */
fun interface HamsafarClock {
    fun nowEpochMs(): Long
}
