package com.nuvio.app.features.livetv.sync

/**
 * Who this device's Live TV setup was last used by. Signing out keeps the setup here, so whoever
 * comes next can change it: an account that isn't the last one has its sync turned off until it
 * answers again, or those changes would be saved into its cloud copy.
 */
internal class SyncAccountMemory(
    private val lastUser: () -> String?,
    /** The account the device's saved copy belongs to, for a device from before [lastUser] was kept. */
    private val savedCopyUser: () -> String?,
    private val remember: (String) -> Unit,
    private val turnOff: (uid: String) -> Unit,
) {
    fun signedIn(uid: String) {
        val last = lastUser()
        if (last == uid) return
        val owner = last ?: savedCopyUser()
        // Turned off first: closing the app between the two must not leave it on.
        if (owner != null && owner != uid) turnOff(uid)
        remember(uid)
    }

    /** "Continue without account": the next account to sign in is asked again. */
    fun usedWithoutAccount() {
        if (lastUser() != null || savedCopyUser() != null) remember(GUEST)
    }

    private companion object {
        const val GUEST = "guest"
    }
}
