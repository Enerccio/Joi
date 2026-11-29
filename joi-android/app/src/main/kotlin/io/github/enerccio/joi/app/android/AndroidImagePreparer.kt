package io.github.enerccio.joi.app.android

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.exifinterface.media.ExifInterface
import io.github.enerccio.joi.app.core.ImagePreparing
import io.github.enerccio.joi.app.core.ImageSizes
import java.io.File
import java.util.UUID

/**
 * What the phone does with a photo before it sends it: decodes it scaled down already (`inSampleSize`: never the whole picture in memory),
 * turns it upright by its EXIF orientation, scales it to at most 1568 pixels on its longest side and writes a JPEG. The server does the same,
 * so this only saves the upload; what it cannot read, the server refuses.
 */
class AndroidImagePreparer(private val folder: File) : ImagePreparing {
    override fun prepare(file: File): File {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw IllegalArgumentException("This is not an image.")
        val options = BitmapFactory.Options().apply { inSampleSize = ImageSizes.sampleSize(bounds.outWidth, bounds.outHeight) }
        var bitmap = BitmapFactory.decodeFile(file.path, options) ?: throw IllegalArgumentException("The image can't be read.")
        val (width, height) = ImageSizes.fit(bitmap.width, bitmap.height)
        if (width != bitmap.width || height != bitmap.height) {
            bitmap = Bitmap.createScaledBitmap(bitmap, width, height, true)
        }
        val degrees = runCatching { ExifInterface(file.path).rotationDegrees }.getOrDefault(0)
        if (degrees != 0) {
            bitmap = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, Matrix().apply { postRotate(degrees.toFloat()) }, true)
        }
        folder.mkdirs()
        val target = File(folder, UUID.randomUUID().toString() + ".jpg")
        target.outputStream().use { if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 88, it)) throw IllegalStateException("The image can't be written.") }
        return target
    }
}
