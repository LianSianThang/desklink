package com.desklink.app.domain.repository

import com.desklink.app.domain.model.AuthResult
import com.desklink.app.domain.model.Device
import com.desklink.app.domain.model.RemoteApp
import com.desklink.app.domain.model.SessionGrant
import com.desklink.app.domain.model.SessionInfo
import com.desklink.app.domain.model.SystemAction

interface AuthRepository {
    suspend fun register(email: String, password: String, name: String?): AuthResult
    suspend fun login(email: String, password: String): AuthResult
    suspend fun me(token: String): AuthResult
    suspend fun logout(token: String)
}

interface DeviceRepository {
    suspend fun devices(token: String): List<Device>
    suspend fun createSession(accountToken: String, deviceId: String, clientName: String): SessionGrant
    suspend fun endSession(grant: SessionGrant)
}

interface SessionRepository {
    suspend fun getSession(grant: SessionGrant): SessionInfo
    suspend fun apps(grant: SessionGrant): List<RemoteApp>
    suspend fun launchApp(grant: SessionGrant, appId: String)
    suspend fun sendSystem(grant: SessionGrant, action: SystemAction)
}
