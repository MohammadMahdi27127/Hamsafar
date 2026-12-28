package app.hamsafar.android.google

import app.hamsafar.android.core.common.AppError
import app.hamsafar.android.core.common.AppResult
import app.hamsafar.android.core.network.ApiRequest
import app.hamsafar.android.core.network.ApiResponse
import app.hamsafar.android.core.network.HamsafarApiTransport
import app.hamsafar.android.feature.calendar.CalendarRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class ScriptedTransport(
    private val handler: (ApiRequest) -> AppResult<ApiResponse>,
) : HamsafarApiTransport {
    val requests = mutableListOf<ApiRequest>()
    override suspend fun execute(request: ApiRequest): AppResult<ApiResponse> {
        requests.add(request)
        return handler(request)
    }
}

class OAuthAndGoogleAccountsTest {

    @Test
    fun oauthCallbackParserAcceptsValidStatusesAndRejectsInvalidUris() {
        val connected = OAuthCallbackParser.parseUri(
            "hamsafar://oauth/callback?provider=calendar&status=connected&correlation=conn-1",
            eventId = "ev-1",
        )
        assertNotNull(connected)
        assertEquals(GoogleIntegrationProvider.CALENDAR, connected!!.provider)
        assertEquals(OAuthReturnStatus.CONNECTED, connected.status)
        assertEquals("conn-1", connected.correlationId)

        val cancelled = OAuthCallbackParser.parseUri(
            "hamsafar://oauth/callback?provider=gmail&status=cancelled",
            eventId = "ev-2",
        )
        assertEquals(GoogleIntegrationProvider.GMAIL, cancelled!!.provider)
        assertEquals(OAuthReturnStatus.CANCELLED, cancelled.status)

        val mismatch = OAuthCallbackParser.parseUri(
            "hamsafar://oauth/callback?provider=calendar&status=account_mismatch&correlation=conn-2",
            eventId = "ev-3",
        )
        assertEquals(OAuthReturnStatus.ACCOUNT_MISMATCH, mismatch!!.status)

        assertNull(OAuthCallbackParser.parseUri("https://evil.example/oauth/callback?provider=gmail&status=connected"))
        assertNull(OAuthCallbackParser.parseUri("hamsafar://wrong/callback?provider=gmail&status=connected"))
        assertNull(OAuthCallbackParser.parseUri("hamsafar://oauth/callback?provider=unknown&status=connected"))
    }

    @Test
    fun cancelledCallbackDoesNotMarkAccountConnected() = runBlocking {
        val transport = ScriptedTransport {
            AppResult.Success(ApiResponse(200, """{"items":[]}"""))
        }
        val controller = GoogleAccountsController(
            calendarRepository = CalendarRepository(transport),
            gmailRepository = GmailRepository(transport),
        )
        val event = OAuthCallbackParser.parseUri(
            "hamsafar://oauth/callback?provider=gmail&status=cancelled",
            eventId = "ev-cancel",
        )!!
        assertTrue(controller.handleOAuthCallback(event))
        assertEquals(GoogleFlowPhase.CANCELLED, controller.state.value.phase)
        assertFalse(controller.state.value.anyConnected)
    }

    @Test
    fun connectedCallbackMustBeConfirmedByBackendAndDeduplicates() = runBlocking {
        var backendHasConnection = false
        val transport = ScriptedTransport { req ->
            when (req.path) {
                "/api/v1/calendar/connections" -> {
                    val body = if (backendHasConnection) {
                        """{"items":[{"id":"c1","provider":"google","status":"connected","account_email":"verified@gmail.com","granted_scopes":["https://www.googleapis.com/auth/calendar.readonly"],"write_enabled":false,"sync_status":"idle"}]}"""
                    } else {
                        """{"items":[]}"""
                    }
                    AppResult.Success(ApiResponse(200, body))
                }
                "/api/v1/gmail/connections" -> AppResult.Success(ApiResponse(200, """{"items":[]}"""))
                else -> AppResult.Failure(AppError("NOT_FOUND", "unexpected"))
            }
        }
        val controller = GoogleAccountsController(
            calendarRepository = CalendarRepository(transport),
            gmailRepository = GmailRepository(transport),
        )
        val event = OAuthCallbackParser.parseUri(
            "hamsafar://oauth/callback?provider=calendar&status=connected&correlation=c1",
            eventId = "ev-1",
        )!!

        // Backend says NOT connected yet -> UI MUST NOT claim connected.
        assertTrue(controller.handleOAuthCallback(event))
        assertEquals(GoogleFlowPhase.ERROR, controller.state.value.phase)
        assertFalse(controller.state.value.anyConnected)

        // Duplicate delivery of the exact same eventId is ignored.
        val countBefore = transport.requests.size
        assertFalse(controller.handleOAuthCallback(event))
        assertEquals(countBefore, transport.requests.size)

        // New event once backend confirms -> UI displays verified Google email.
        backendHasConnection = true
        val event2 = OAuthCallbackParser.parseUri(
            "hamsafar://oauth/callback?provider=calendar&status=connected&correlation=c1",
            eventId = "ev-2",
        )!!
        assertTrue(controller.handleOAuthCallback(event2))
        assertEquals(GoogleFlowPhase.CONNECTED, controller.state.value.phase)
        assertTrue(controller.state.value.anyConnected)
        assertEquals("verified@gmail.com", controller.state.value.verifiedGoogleEmail)
    }

    @Test
    fun accountMismatchShowsVerifiedEmailInsteadOfEnteredHint() = runBlocking {
        val transport = ScriptedTransport { req ->
            when (req.path) {
                "/api/v1/calendar/oauth/start" -> {
                    assertTrue(req.bodyJson?.contains("entered@gmail.com") == true)
                    AppResult.Success(ApiResponse(200, """{"authorization_url":"https://accounts.google.com/o/oauth2/v2/auth"}"""))
                }
                "/api/v1/calendar/connections" -> AppResult.Success(
                    ApiResponse(
                        200,
                        """{"items":[{"id":"c1","provider":"google","status":"connected","account_email":"actual@gmail.com","granted_scopes":["https://www.googleapis.com/auth/calendar.readonly"],"write_enabled":false}]}""",
                    ),
                )
                "/api/v1/gmail/connections" -> AppResult.Success(ApiResponse(200, """{"items":[]}"""))
                else -> AppResult.Failure(AppError("NOT_FOUND", "unexpected"))
            }
        }
        val controller = GoogleAccountsController(
            calendarRepository = CalendarRepository(transport),
            gmailRepository = GmailRepository(transport),
        )
        controller.onEmailChanged("entered@gmail.com")
        assertNotNull(controller.startOAuth(GoogleIntegrationProvider.CALENDAR))

        val event = OAuthCallbackParser.parseUri(
            "hamsafar://oauth/callback?provider=calendar&status=account_mismatch&correlation=c1",
            eventId = "ev-mm",
        )!!
        controller.handleOAuthCallback(event)
        assertEquals(GoogleFlowPhase.ACCOUNT_MISMATCH, controller.state.value.phase)
        assertEquals("actual@gmail.com", controller.state.value.mismatchVerifiedEmail)
        assertEquals("entered@gmail.com", controller.state.value.mismatchExpectedEmail)
        assertEquals("actual@gmail.com", controller.state.value.verifiedGoogleEmail)
    }

    @Test
    fun emailValidatorAcceptsValidAndRejectsInvalid() {
        assertTrue(GoogleEmailValidator.isValid("user.name+tag@gmail.com"))
        assertFalse(GoogleEmailValidator.isValid("not-an-email"))
        assertFalse(GoogleEmailValidator.isValid(""))
        assertFalse(GoogleEmailValidator.isValid("a@b"))
    }
}
