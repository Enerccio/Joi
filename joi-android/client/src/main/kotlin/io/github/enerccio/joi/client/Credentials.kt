package io.github.enerccio.joi.client

import io.github.enerccio.joi.protocol.InstantSerializer
import kotlinx.serialization.Serializable
import java.time.Instant

/** What the app has to call the server: a token the user made, or the OAuth pair of the device grant. */
@Serializable
public data class Credentials(
    /** A token the user made in the server's UI (`joi_...`): used as it is. */
    val token: String? = null,
    /** The OAuth access token (`joia_...`), short lived. */
    val accessToken: String? = null,
    /** The OAuth refresh token (`joir_...`); each use gives a new pair. */
    val refreshToken: String? = null,
    /** When the access token ends. */
    @Serializable(with = InstantSerializer::class) val accessExpires: Instant? = null,
) {
    /** The `Authorization` header, null for none. */
    val authorization: String?
        get() = token?.let { "Bearer $it" } ?: accessToken?.let { "Bearer $it" }

    override fun toString(): String = "Credentials(token=${token != null}, access=${accessToken != null}, refresh=${refreshToken != null}, expires=$accessExpires)"
}

/** Where the credentials are kept: encrypted by a key of the Android Keystore on the phone, memory in tests. */
public interface CredentialStore {
    public fun load(): Credentials
    public fun save(credentials: Credentials)

    /** Why the last `save` failed, null when it did not. */
    public val saveFailure: String? get() = null
}

public class MemoryCredentialStore(private var credentials: Credentials = Credentials()) : CredentialStore {
    @Synchronized override fun load(): Credentials = credentials

    @Synchronized override fun save(credentials: Credentials) {
        this.credentials = credentials
    }
}
