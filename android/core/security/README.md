# :core/security

Keystore-backed token vault and device-identity storage. Secrets are never
logged or stored in plain SharedPreferences.

**Status:** implemented — `KeystoreSecureTokenStore`, `SecureTokenStore`,
`DeviceIdentityStore`, and `SharedPreferencesDeviceIdentityStore` (non-secret
installation identity only). Token policy remains provisional pending B-12.

**Architecture:** Appendix D §D.2. Dependency rule: Feature -> Core only; Core
never depends on Feature; Features never depend on each other directly.
