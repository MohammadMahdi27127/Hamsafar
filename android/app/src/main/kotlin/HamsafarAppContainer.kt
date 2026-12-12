package app.hamsafar.android
import app.hamsafar.android.core.common.HamsafarClock

/**
 * Application-level DI boundary (composition root interface).
 * :app owns concrete bindings; features/core never construct their own
 * graph. Concrete implementations (manual DI or Hilt modules) are deferred
 * until the DI library version is finalised — no binding exists yet.
 */
interface HamsafarAppContainer {
    val clock: HamsafarClock
}
