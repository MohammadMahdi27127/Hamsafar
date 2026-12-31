package app.hamsafar.android

import app.hamsafar.android.core.common.AppResult
import app.hamsafar.android.core.network.ApiRequest
import app.hamsafar.android.core.network.HamsafarApiTransport
import app.hamsafar.android.core.permissions.DeviceCapabilitySource
import app.hamsafar.android.core.security.DeviceIdentityStore
import java.time.Instant
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

/**
 * Phase 4: reports this installation's capability states to the backend over
 * the existing authenticated transport (no new auth, no new polling).
 *
 * The report carries only the capability catalog ids and their states plus an
 * observation timestamp (used server-side to reject stale reports). It never
 * contains installed apps, message content or any personal data.
 *
 * Callers decide when to report (after authenticated session/registration,
 * after a permission decision); this class only performs one single-flight
 * authenticated POST.
 */
class DeviceCapabilityReporter(
    private val transport: HamsafarApiTransport,
    private val identityStore: DeviceIdentityStore,
    private val capabilities: DeviceCapabilitySource,
    private val now: () -> Instant = { Instant.now() },
) {
    private val mutex = Mutex()

    suspend fun report(): Boolean = mutex.withLock {
        val deviceId = identityStore.serverDeviceId()?.takeIf { it.isNotBlank() } ?: return false
        val states = runCatching { capabilities.snapshot() }.getOrNull() ?: return false
        if (states.isEmpty()) return false
        val body = JSONObject()
            .put("capabilities", JSONObject(states))
            .put("observed_at", now().toString())
        val response = transport.execute(
            ApiRequest(
                method = "POST",
                path = "/api/v1/devices/$deviceId/capabilities",
                headers = mapOf("Content-Type" to "application/json"),
                bodyJson = body.toString(),
            ),
        )
        return when (response) {
            is AppResult.Failure -> false
            is AppResult.Success -> response.value.statusCode in 200..299
        }
    }
}
