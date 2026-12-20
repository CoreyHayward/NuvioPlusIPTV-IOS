package com.nuvio.app.features.profiles

import com.nuvio.app.features.settings.IosWireGuardBridgeFactory
import platform.Foundation.NSUserDefaults

actual object ProfileStorage {
    private const val payloadKey = "profile_payload"

    actual fun onActiveProfileChanged(id: Int) { IosWireGuardBridgeFactory.create()?.switchUser(id) }
    actual fun onProfileRemoved(id: Int) {
        IosWireGuardBridgeFactory.create()?.forgetUser(id)
        com.nuvio.app.features.sharing.SharingPlatform.forgetProfile(id)
    }

    actual fun loadPayload(): String? =
        NSUserDefaults.standardUserDefaults.stringForKey(payloadKey)

    actual fun savePayload(payload: String) {
        NSUserDefaults.standardUserDefaults.setObject(payload, forKey = payloadKey)
    }
}