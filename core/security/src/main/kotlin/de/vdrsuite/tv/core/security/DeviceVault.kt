package de.vdrsuite.tv.core.security

/**
 * Protected storage contract for the single VDR-Suite Device credential.
 * Implementations MUST back encryption with hardware-protected platform keys (Android Keystore)
 * and verify readback on every write before reporting success.
 */
interface DeviceVault {
    /**
     * Verifies encryption, persistence, and readback before issuing a one-time pairing credential.
     */
    suspend fun preflightReadback(): Result<Unit>

    /**
     * Persists [credential] encrypted and verifies identical readback before returning success.
     */
    suspend fun storeWithReadback(credential: DeviceCredential): Result<Unit>

    /**
     * Reads the decrypted credential, or returns `Result.success(null)` if none is stored.
     * Distinct from `Result.failure(...)` which indicates a Keystore/decryption/storage failure.
     */
    suspend fun read(): Result<DeviceCredential?>

    /**
     * Removes the locally stored credential. Does not revoke the device on VDR-Suite.
     */
    suspend fun clear(): Result<Unit>
}
