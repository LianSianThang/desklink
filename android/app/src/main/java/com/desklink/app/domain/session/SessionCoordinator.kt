package com.desklink.app.domain.session

import com.desklink.app.domain.model.SessionGrant

/**
 * Keeps the hand-off between the device list and the immersive session screen
 * outside of navigation arguments, since a session grant contains a secret.
 */
class SessionCoordinator {
    @Volatile
    var grant: SessionGrant? = null
        private set

    @Volatile
    var exitMessage: String? = null
        private set

    fun begin(grant: SessionGrant) {
        this.grant = grant
        exitMessage = null
    }

    fun finish(message: String? = null) {
        grant = null
        exitMessage = message
    }

    fun consumeExitMessage(): String? {
        val message = exitMessage
        exitMessage = null
        return message
    }
}
