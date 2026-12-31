package com.nuvio.app.features.settings

import com.nuvio.app.features.livetv.sync.WireGuardAccountSync

/** Native iOS control surface. Swift owns Keychain storage and the pinned Go tunnel runtime. */
interface IosWireGuardBridge {
    fun accountProfilesJson(): String?
    fun applyAccountProfiles(value: String, expected: String): Boolean
    fun profilesJson(): String
    fun snapshotJson(): String
    fun proxyConfigurationJson(): String
    fun openVpnAuth(contents: String): Int
    fun importProfile(name: String, contents: String, username: String, password: String): Boolean
    fun selectProfile(id: String)
    fun removeProfile(id: String)
    fun connect()
    fun disconnect()
    fun switchUser(id: Int)
    fun forgetUser(id: Int)
    fun configure(option: String, enabled: Boolean)
    fun editLogin(id: String, username: String, password: String): Boolean
    fun unpackBundle(path: String): String?
    fun verificationSettingsJson(): String
    fun saveVerificationSettings(
        ipEchoUrl: String,
        expectedIp: String,
        syntheticOrigin: String,
        playlistUrl: String,
        guideUrl: String,
        playerUrl: String,
        directComparison: Boolean,
    )
    fun checkEgress(url: String): String
    fun setPacketTuning(enabled: Boolean)
    fun runThroughputTest(): String
    fun compareExpectedIp(actual: String, expected: String): Boolean
    fun checkDirectEgress(url: String): String
    fun startPlayerCheck(url: String): Boolean
    fun playerCheckStatus(): String
}

interface IosWireGuardBridgeCreator {
    fun createBridge(): IosWireGuardBridge
}

object IosWireGuardBridgeFactory {
    private var creator: IosWireGuardBridgeCreator? = null

    fun registerCreator(value: IosWireGuardBridgeCreator) {
        creator = value
        value.createBridge().switchUser(com.nuvio.app.features.profiles.ProfileRepository.activeProfileId)
        WireGuardAccountSync.read = { value.createBridge().accountProfilesJson() }
        WireGuardAccountSync.applyProfiles = { payload, expected ->
            value.createBridge().applyAccountProfiles(payload, expected)
        }
    }

    fun create(): IosWireGuardBridge? = creator?.createBridge()
}
