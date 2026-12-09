package com.desklink.app.data

import com.desklink.app.core.network.ApiClient
import com.desklink.app.core.network.dto.AccountDto
import com.desklink.app.core.network.dto.AppDto
import com.desklink.app.core.network.dto.DeviceDto
import com.desklink.app.core.network.dto.DisplayDto
import com.desklink.app.core.network.dto.SessionCreatedDto
import com.desklink.app.core.network.dto.SessionDto
import com.desklink.app.core.network.dto.StatsDto
import com.desklink.app.domain.model.Account
import com.desklink.app.domain.model.AuthResult
import com.desklink.app.domain.model.Device
import com.desklink.app.domain.model.DisplayInfo
import com.desklink.app.domain.model.RemoteApp
import com.desklink.app.domain.model.SessionGrant
import com.desklink.app.domain.model.SessionInfo
import com.desklink.app.domain.model.SessionStatus
import com.desklink.app.domain.model.StreamStats
import com.desklink.app.domain.model.SystemAction
import com.desklink.app.domain.model.formatAddress
import com.desklink.app.domain.repository.AuthRepository
import com.desklink.app.domain.repository.DeviceRepository
import com.desklink.app.domain.repository.SessionRepository
import java.time.Instant

class AuthRepositoryImpl(private val api: ApiClient) : AuthRepository {
    override suspend fun register(email: String, password: String, name: String?): AuthResult {
        val response = api.register(email, password, name)
        return AuthResult(
            token = response.token,
            account = response.account.toDomain(),
            devices = response.devices.map { it.toDomain() }
        )
    }

    override suspend fun login(email: String, password: String): AuthResult {
        val response = api.login(email, password)
        return AuthResult(
            token = response.token,
            account = response.account.toDomain(),
            devices = response.devices.map { it.toDomain() }
        )
    }

    override suspend fun me(token: String): AuthResult {
        val response = api.me(token)
        return AuthResult(
            token = token,
            account = response.account.toDomain(),
            devices = response.devices.map { it.toDomain() }
        )
    }

    override suspend fun logout(token: String) {
        api.logout(token)
    }
}

class DeviceRepositoryImpl(private val api: ApiClient) : DeviceRepository {
    override suspend fun devices(token: String): List<Device> =
        api.devices(token).map { it.toDomain() }

    override suspend fun createSession(
        accountToken: String,
        deviceId: String,
        clientName: String
    ): SessionGrant {
        val dto = api.createSession(accountToken, deviceId, clientName)
        return dto.toGrant()
    }

    override suspend fun endSession(grant: SessionGrant) {
        api.endSession(grant.sessionId, grant.token)
    }
}

class SessionRepositoryImpl(private val api: ApiClient) : SessionRepository {
    override suspend fun getSession(grant: SessionGrant): SessionInfo {
        val dto = api.getSession(grant.sessionId, grant.token).session
        return SessionInfo(
            id = dto.id.ifBlank { grant.sessionId },
            status = SessionStatus.fromWire(dto.status),
            reason = dto.reason,
            agentName = dto.agentName,
            address = dto.address
        )
    }

    override suspend fun apps(grant: SessionGrant): List<RemoteApp> =
        api.apps(grant.sessionId, grant.token).map { it.toDomain() }

    override suspend fun launchApp(grant: SessionGrant, appId: String) {
        api.launchApp(grant.sessionId, grant.token, appId)
    }

    override suspend fun sendSystem(grant: SessionGrant, action: SystemAction) {
        api.sendSystem(grant.sessionId, grant.token, action.wire, action.delaySeconds)
    }
}

/* ---------------------------------------------------------------------- */
/* Mappers                                                                */
/* ---------------------------------------------------------------------- */

fun AccountDto.toDomain(): Account = Account(id = id, email = email, name = name)

fun AppDto.toDomain(): RemoteApp = RemoteApp(id = id, name = name, category = category ?: "Apps")

fun DisplayDto.toDomain(): DisplayInfo = DisplayInfo(
    index = index,
    width = width,
    height = height,
    primary = primary,
    label = label ?: "Display ${index + 1}"
)

fun StatsDto.toDomain(): StreamStats = StreamStats(
    width = width ?: 0,
    height = height ?: 0,
    fps = fps ?: 0.0,
    kbps = kbps ?: 0.0
)

fun DeviceDto.toDomain(): Device = Device(
    id = id,
    address = address,
    formattedAddress = formatAddress(address),
    name = name.ifBlank { hostname ?: "DeskLink PC" },
    online = online,
    platform = platform,
    hostname = hostname,
    appVersion = appVersion,
    requireApproval = runtime?.requireApproval ?: requireApproval,
    lastSeenAt = lastSeenAt,
    apps = runtime?.apps.orEmpty().map { it.toDomain() },
    displays = runtime?.displays.orEmpty().map { it.toDomain() },
    stats = runtime?.stats?.toDomain()
)

fun SessionCreatedDto.toGrant(): SessionGrant {
    val normalizedStatus = SessionStatus.fromWire(status.ifBlank { "pending" })
    return SessionGrant(
        sessionId = sessionId,
        token = token,
        deviceId = deviceId.orEmpty(),
        agentName = agentName ?: "DeskLink PC",
        address = address.orEmpty(),
        formattedAddress = formattedAddress ?: formatAddress(address.orEmpty()),
        status = normalizedStatus,
        expiresAt = parseInstant(expiresAt)
    )
}

fun SessionDto.toSessionInfo(fallback: SessionGrant): SessionInfo = SessionInfo(
    id = id.ifBlank { fallback.sessionId },
    status = SessionStatus.fromWire(status),
    reason = reason,
    agentName = agentName,
    address = address
)

fun parseInstant(value: String?): Long? {
    if (value.isNullOrBlank()) return null
    return runCatching { Instant.parse(value).toEpochMilli() }.getOrNull()
}
