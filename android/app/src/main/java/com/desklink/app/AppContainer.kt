package com.desklink.app

import android.content.Context
import com.desklink.app.core.network.ApiClient
import com.desklink.app.core.storage.AppPreferences
import com.desklink.app.data.AuthRepositoryImpl
import com.desklink.app.data.DeviceRepositoryImpl
import com.desklink.app.data.SessionRepositoryImpl
import com.desklink.app.domain.session.SessionCoordinator
import kotlinx.serialization.json.Json

class AppContainer(context: Context) {
    val json: Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        explicitNulls = false
        encodeDefaults = false
    }

    val preferences = AppPreferences(context.applicationContext, json)

    val api = ApiClient(json).apply {
        setBaseUrl(preferences.serverUrl)
    }

    val authRepository = AuthRepositoryImpl(api)
    val deviceRepository = DeviceRepositoryImpl(api)
    val sessionRepository = SessionRepositoryImpl(api)
    val sessionCoordinator = SessionCoordinator()
}
