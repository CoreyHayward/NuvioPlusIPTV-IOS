package com.nuvio.app.features.settings

/** Native iOS control surface. Swift owns Keychain storage and the pinned Go tunnel runtime. */
interface IosWireGuardBridge {
    fun profilesJson(): String
    fun snapshotJson(): String
    fun proxyConfigurationJson(): String
    fun importProfile(name: String, contents: String): Boolean
    fun selectProfile(id: String)
    fun removeProfile(id: String)
    fun connect()
    fun disconnect()
    fun setAutoConnect(enabled: Boolean)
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
    }

    fun create(): IosWireGuardBridge? = creator?.createBridge()
}
