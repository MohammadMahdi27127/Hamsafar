package com.hamsafar.app.domain.repository

import kotlinx.coroutines.flow.StateFlow

/** In-memory authorization state; implementations must not persist access tokens to disk. */
interface CalendarSession {
    val accessToken: StateFlow<String?>
    fun setAccessToken(token: String?)
}
