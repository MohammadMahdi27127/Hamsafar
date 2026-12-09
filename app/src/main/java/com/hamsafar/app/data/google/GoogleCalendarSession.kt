package com.hamsafar.app.data.google

import com.hamsafar.app.domain.repository.CalendarSession
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Access tokens remain in memory; no Google credential is written to the local database. */
class GoogleCalendarSession : CalendarSession {
    private val mutableAccessToken = MutableStateFlow<String?>(null)
    override val accessToken = mutableAccessToken.asStateFlow()

    override fun setAccessToken(token: String?) {
        mutableAccessToken.value = token
    }
}
