package app.hamsafar.android.core.model

/** Strongly-typed IDs shared across modules (Appendix D §D.2 core:model). */

@JvmInline
value class UserId(val value: String)

@JvmInline
value class DeviceId(val value: String)

/** Opaque sync cursor. Only :core:sync interprets its format; never parse it in features. */
@JvmInline
value class SyncCursor(val value: String) {
    companion object {
        val NONE: SyncCursor = SyncCursor("")
    }
}
