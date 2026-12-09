package com.desklink.app.core.network.dto

import kotlinx.serialization.Serializable

@Serializable
data class AccountDto(
    val id: String = "",
    val email: String = "",
    val name: String? = null,
    val createdAt: String? = null
)

@Serializable
data class AppDto(
    val id: String = "",
    val name: String = "",
    val category: String? = null
)

@Serializable
data class DisplayDto(
    val index: Int = 0,
    val width: Int = 0,
    val height: Int = 0,
    val primary: Boolean = false,
    val label: String? = null
)

@Serializable
data class StatsDto(
    val kbps: Double? = null,
    val width: Int? = null,
    val height: Int? = null,
    val fps: Double? = null
)

@Serializable
data class RuntimeDto(
    val version: String? = null,
    val hostname: String? = null,
    val requireApproval: Boolean = false,
    val allowAnyApp: Boolean = false,
    val connectedAt: String? = null,
    val apps: List<AppDto> = emptyList(),
    val displays: List<DisplayDto> = emptyList(),
    val stats: StatsDto? = null,
    val activeSessionId: String? = null
)

@Serializable
data class DeviceDto(
    val id: String = "",
    val address: String = "",
    val name: String = "",
    val userId: String? = null,
    val platform: String? = null,
    val hostname: String? = null,
    val appVersion: String? = null,
    val requireApproval: Boolean = false,
    val createdAt: String? = null,
    val lastSeenAt: String? = null,
    val online: Boolean = false,
    val runtime: RuntimeDto? = null
)

@Serializable
data class AuthResponse(
    val token: String = "",
    val account: AccountDto = AccountDto(),
    val devices: List<DeviceDto> = emptyList()
)

@Serializable
data class DevicesResponse(
    val devices: List<DeviceDto> = emptyList()
)

@Serializable
data class SessionCreatedDto(
    val sessionId: String = "",
    val token: String = "",
    val status: String = "",
    val deviceId: String? = null,
    val address: String? = null,
    val formattedAddress: String? = null,
    val agentName: String? = null,
    val approvalRequired: Boolean = false,
    val expiresAt: String? = null,
    val ws: String? = null
)

@Serializable
data class SessionDto(
    val id: String = "",
    val status: String = "",
    val deviceId: String? = null,
    val address: String? = null,
    val agentName: String? = null,
    val clientName: String? = null,
    val reason: String? = null,
    val createdAt: String? = null,
    val approvedAt: String? = null,
    val endedAt: String? = null,
    val frames: Long? = null
)

@Serializable
data class SessionResponse(
    val session: SessionDto = SessionDto()
)

@Serializable
data class AppsResponse(
    val apps: List<AppDto> = emptyList()
)

@Serializable
data class ErrorBody(
    val error: ErrorDetail? = null
)

@Serializable
data class ErrorDetail(
    val code: String? = null,
    val message: String? = null
)

@Serializable
data class SimpleResponse(
    val ok: Boolean? = null,
    val ended: Boolean? = null
)
