package com.example.dexcode.ui

import com.example.dexcode.R

/** Turns a window's free-text phase into the header's status chip state. Android-free for tests. */
object HeaderStatus {
    enum class State(val label: Int, val needsAction: Boolean) {
        READY(R.string.header_ready, false),
        LOADING(R.string.header_loading, false),
        RECONNECTING(R.string.header_reconnecting, false),
        LOGIN_REQUIRED(R.string.header_login_required, false),
        DISCONNECTED(R.string.header_disconnected, true),
        ERROR(R.string.header_error, true),
    }

    /** Set by tunnel windows while a sign-in popup is open. */
    const val LOGIN_REQUIRED_PHASE = "Login required"
    private const val RECONNECTING_PREFIX = "SSH reconnecting • "

    fun reconnectingPhase(message: String) = RECONNECTING_PREFIX + message

    fun classify(phase: String): State {
        val value = phase.lowercase()
        return when {
            phase == LOGIN_REQUIRED_PHASE -> State.LOGIN_REQUIRED
            // A failed reconnect reports "SSH connection failed" without the prefix, so it is not caught here.
            phase.startsWith(RECONNECTING_PREFIX) -> State.RECONNECTING
            "disconnected" in value || "connection failed" in value -> State.DISCONNECTED
            // "page loaded • fixed forward errors" is still a working editor.
            "loaded" in value || "remote vs code is ready" in value -> State.READY
            "failed" in value || "error" in value || value.startsWith("http ") -> State.ERROR
            else -> State.LOADING
        }
    }

    /** Dot color (ARGB) per state for the dark or light header. */
    fun color(state: State, dark: Boolean): Int = when (state) {
        State.READY -> if (dark) 0xFF4CC38A.toInt() else 0xFF167050.toInt()
        State.LOADING -> if (dark) 0xFF7FA6FF.toInt() else 0xFF285EC2.toInt()
        State.RECONNECTING, State.LOGIN_REQUIRED -> if (dark) 0xFFE5A84B.toInt() else 0xFF8A5A00.toInt()
        State.DISCONNECTED, State.ERROR -> if (dark) 0xFFF07A7A.toInt() else 0xFFAB2E2E.toInt()
    }
}
