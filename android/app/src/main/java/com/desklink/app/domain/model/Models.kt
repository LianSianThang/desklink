package com.desklink.app.domain.model

import java.time.Instant

data class Account(
    val id: String,
    val email: String,
    val name: String?
) {
    val displayName: String
        get() = name?.takeIf { it.isNotBlank() } ?: email.substringBefore('@')
    val initials: String
        get() {
            val words = displayName.split(' ', '.', '_', '-').filter { it.isNotBlank() }
            return when {
                words.size >= 2 -> "${words[0].first()}${words[1].first()}".uppercase()
                words.isNotEmpty() -> words[0].take(2).uppercase()
                else -> "DL"
            }
        }
}

data class RemoteApp(
    val id: String,
    val name: String,
    val category: String = "Apps"
)

data class DisplayInfo(
    val index: Int,
    val width: Int,
    val height: Int,
    val primary: Boolean,
    val label: String
) {
    val resolutionLabel: String
        get() = if (width > 0 && height > 0) "$width × $height" else "Unknown resolution"
}

data class StreamStats(
    val width: Int = 0,
    val height: Int = 0,
    val fps: Double = 0.0,
    val kbps: Double = 0.0
) {
    val resolutionLabel: String
        get() = if (width > 0 && height > 0) "$width×$height" else ""
}

data class Device(
    val id: String,
    val address: String,
    val formattedAddress: String,
    val name: String,
    val online: Boolean,
    val platform: String?,
    val hostname: String?,
    val appVersion: String?,
    val requireApproval: Boolean,
    val lastSeenAt: String?,
    val apps: List<RemoteApp> = emptyList(),
    val displays: List<DisplayInfo> = emptyList(),
    val stats: StreamStats? = null
) {
    val isWindows: Boolean
        get() = platform?.contains("win", ignoreCase = true) == true || platform == null

    val platformLabel: String
        get() = when {
            platform.isNullOrBlank() -> "Windows PC"
            platform.contains("win", ignoreCase = true) -> "Windows PC"
            else -> platform
        }

    val lastSeenLabel: String
        get() {
            if (online) return "Online now"
            val seen = lastSeenAt ?: return "Offline"
            return runCatching {
                val then = Instant.parse(seen)
                val minutes = java.time.Duration.between(then, Instant.now()).toMinutes()
                when {
                    minutes < 1 -> "Seen just now"
                    minutes < 60 -> "Seen ${minutes}m ago"
                    minutes < 60 * 24 -> "Seen ${minutes / 60}h ago"
                    minutes < 60 * 24 * 7 -> "Seen ${minutes / (60 * 24)}d ago"
                    else -> "Offline"
                }
            }.getOrDefault("Offline")
        }
}

data class SessionGrant(
    val sessionId: String,
    val token: String,
    val deviceId: String,
    val agentName: String,
    val address: String,
    val formattedAddress: String,
    val status: SessionStatus,
    val expiresAt: Long?
)

enum class SessionStatus {
    PENDING,
    ACTIVE,
    ENDED,
    DENIED;

    companion object {
        fun fromWire(value: String?): SessionStatus = when (value) {
            "pending" -> PENDING
            "active" -> ACTIVE
            "denied" -> DENIED
            "ended" -> ENDED
            else -> PENDING
        }
    }
}

data class SessionInfo(
    val id: String,
    val status: SessionStatus,
    val reason: String?,
    val agentName: String?,
    val address: String?
)

enum class QualityPreset(
    val key: String,
    val label: String,
    val summary: String,
    val fps: Int,
    val width: Int,
    val quality: Int
) {
    DATA_SAVER("low", "Data saver", "960 px · 8 fps · lower bandwidth", 8, 960, 40),
    BALANCED("balanced", "Balanced", "1280 px · 15 fps · recommended", 15, 1280, 55),
    SHARP("sharp", "Sharp", "1600 px · 20 fps · best detail", 20, 1600, 70);

    companion object {
        fun fromKey(value: String?): QualityPreset =
            entries.firstOrNull { it.key == value } ?: BALANCED
    }
}

enum class SystemAction(val wire: String, val label: String, val description: String, val delaySeconds: Int?) {
    LOCK("lock", "Lock", "Lock Windows immediately", null),
    SLEEP("sleep", "Sleep", "Put the PC to sleep", null),
    RESTART("restart", "Restart", "Restart the PC in 30 seconds", 30),
    SHUTDOWN("shutdown", "Shut down", "Shut down the PC in 30 seconds", 30),
    LOGOFF("logoff", "Sign out", "Sign out of Windows now", null),
    CANCEL_SHUTDOWN("cancel-shutdown", "Cancel shutdown", "Cancel a pending shutdown or restart", null);

    val isDestructive: Boolean
        get() = this == RESTART || this == SHUTDOWN || this == LOGOFF
}

data class AuthResult(
    val token: String,
    val account: Account,
    val devices: List<Device>
)

/**
 * Formats the relay's 9-digit device address as `808 720 150` so it reads like
 * a phone number on every surface that displays it.
 */
fun formatAddress(value: String): String {
    val digits = value.filter { it.isDigit() }.take(9)
    return when {
        digits.length <= 3 -> digits
        digits.length <= 6 -> "${digits.take(3)} ${digits.drop(3)}"
        else -> "${digits.take(3)} ${digits.drop(3).take(3)} ${digits.drop(6)}"
    }
}
