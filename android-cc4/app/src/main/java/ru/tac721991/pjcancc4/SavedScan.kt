package ru.tac721991.pjcancc4

/** Auto scan never switches adapters, even when another device advertises as PJCAN. */
internal object SavedScan {
    const val TIMEOUT_MS = 12_000L
    fun matches(selectedAddress: String, discoveredAddress: String): Boolean =
        selectedAddress.isNotBlank() && selectedAddress.equals(discoveredAddress, ignoreCase = true)
}
