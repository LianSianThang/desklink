package com.desklink.app.core.network

class ApiException(
    val status: Int,
    val code: String,
    override val message: String
) : Exception(message) {

    val isAuthFailure: Boolean
        get() = status == 401 || status == 403

    val isNetwork: Boolean
        get() = status == 0
}
