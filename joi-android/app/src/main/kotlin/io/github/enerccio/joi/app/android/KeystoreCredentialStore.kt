package io.github.enerccio.joi.app.android

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import io.github.enerccio.joi.client.CredentialStore
import io.github.enerccio.joi.client.Credentials
import io.github.enerccio.joi.protocol.JoiJson
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * The credentials as JSON in a file of the app's no-backup folder, encrypted (AES-GCM) by a key of the Android Keystore that never leaves
 * it and is of this device only, as the iOS app's Keychain item (`AfterFirstUnlockThisDeviceOnly`). A file that cannot be read (the key is
 * gone, the app was restored on another phone) is no credentials: the user pairs again.
 */
class KeystoreCredentialStore(context: Context) : CredentialStore {
    private val file = File(context.noBackupFilesDir, "credentials.bin")
    @Volatile private var failure: String? = null

    override val saveFailure: String? get() = failure

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build(),
        )
        return generator.generateKey()
    }

    @Synchronized override fun load(): Credentials = try {
        if (!file.isFile) {
            Credentials()
        } else {
            val bytes = file.readBytes()
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, 12))
            JoiJson.decodeFromString(Credentials.serializer(), cipher.doFinal(bytes, 12, bytes.size - 12).decodeToString())
        }
    } catch (e: Exception) {
        Credentials()
    }

    @Synchronized override fun save(credentials: Credentials) {
        failure = try {
            if (credentials == Credentials()) {
                file.delete()
            } else {
                val cipher = Cipher.getInstance(TRANSFORMATION)
                cipher.init(Cipher.ENCRYPT_MODE, key())
                val sealed = cipher.iv + cipher.doFinal(JoiJson.encodeToString(Credentials.serializer(), credentials).encodeToByteArray())
                val temp = File(file.parentFile, file.name + ".tmp")
                temp.writeBytes(sealed)
                if (!temp.renameTo(file)) throw IllegalStateException("the file could not be written")
            }
            null
        } catch (e: Exception) {
            "the Keystore refused the credentials (${e.message})"
        }
    }

    private companion object {
        const val ALIAS = "joi-credentials"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}
