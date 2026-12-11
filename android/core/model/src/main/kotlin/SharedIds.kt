// PACKAGE BLOCKED: final namespace/applicationId TBD (F.12 #5 / B-08).
// No package declaration until the architect finalizes the namespace;
// do not invent or reuse an old package name. See android/README.md.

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
