package ru.tac721991.pjcancc4

/** Connection setup delays; never added to ordinary telemetry or display commands. */
internal object GattStartup {
    const val QUIET_MS = 900L
    const val REPLY_WITHOUT_ACK_MS = 2500L
}
