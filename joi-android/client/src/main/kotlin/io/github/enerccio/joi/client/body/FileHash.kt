package io.github.enerccio.joi.client.body

import java.io.File
import java.security.MessageDigest

/** SHA-256 of files in blocks, so that a model of hundreds of megabytes is never in memory. */
public object FileHash {
    internal const val BLOCK: Int = 256 * 1024

    public fun hex(digest: ByteArray): String = digest.joinToString("") { "%02x".format(it.toInt() and 0xff) }

    /** The SHA-256 of a file in hex. */
    public fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(BLOCK)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return hex(digest.digest())
    }
}
