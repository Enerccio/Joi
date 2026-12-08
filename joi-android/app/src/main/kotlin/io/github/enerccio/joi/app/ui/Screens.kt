package io.github.enerccio.joi.app.ui

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import io.github.enerccio.joi.app.core.AppModel
import io.github.enerccio.joi.protocol.DeviceAuthorization

val Ink = Color(0xFF111114)
val Accent = Color(0xFF7A5CFF)

@Composable
fun JoiTheme(content: @Composable () -> Unit) {
    val colors = if (isSystemInDarkTheme()) darkColorScheme(primary = Accent) else lightColorScheme(primary = Accent)
    MaterialTheme(colorScheme = colors) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background, content = content)
    }
}

/** All the app shows: the phase of [AppModel]. */
@Composable
fun RootScreen(model: AppModel, charging: () -> Boolean, askNotifications: () -> Unit) {
    // the chat keeps clear of the system bars itself: over her, her body goes under them
    Box(if (model.phase is AppModel.Phase.Ready) Modifier.fillMaxSize() else Modifier.fillMaxSize().safeDrawingPadding()) {
        when (val phase = model.phase) {
            AppModel.Phase.Setup -> SetupScreen(model)
            is AppModel.Phase.Working -> Column(
                Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                CircularProgressIndicator()
                Spacer(Modifier.height(16.dp))
                Text(phase.what, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = { model.cancel() }) { Text("Cancel") }
            }
            is AppModel.Phase.Pairing -> PairingScreen(phase.grant, model)
            is AppModel.Phase.Unencrypted -> Column(
                Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            ) {
                Text("This connection is not encrypted", style = MaterialTheme.typography.titleMedium)
                Text(
                    "${phase.host} is on plain http. Anyone on the same network can read the pairing, the app's key to your server and " +
                        "everything you say to her. Pair only on a network you trust; https (for example Tailscale) is safer.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { model.cancel() }) { Text("Cancel") }
                    TextButton(onClick = { model.pairUnencrypted() }) { Text("Pair anyway") }
                }
            }
            is AppModel.Phase.Ready -> {
                LaunchedEffect(phase.chat) { phase.chat.wake?.setCharging(charging()) }
                ChatScreen(phase.chat, phase.avatar, model, askNotifications)
            }
        }
    }
}

@Composable
private fun SetupScreen(model: AppModel) {
    val context = LocalContext.current
    val hasCamera = remember { context.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_CAMERA_ANY) }
    var scanning by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().padding(24.dp).imePadding(), verticalArrangement = Arrangement.Center) {
        Text("Your Joi server", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = model.serverText,
            onValueChange = { model.serverText = it },
            placeholder = { Text("joi.example.com") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go, autoCorrectEnabled = false),
            keyboardActions = KeyboardActions(onGo = { model.connect() }),
            modifier = Modifier.fillMaxWidth(),
        )
        model.error?.let {
            Spacer(Modifier.height(8.dp))
            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = { model.connect() }, enabled = model.serverText.isNotBlank()) { Text("Connect") }
            if (hasCamera) TextButton(onClick = { scanning = true }) { Text("Scan the server's code") }
        }
        if (hasCamera) {
            Spacer(Modifier.height(8.dp))
            Text(
                "On the server: User Settings → Access → Pair a phone. Scanning its code connects with no address and no code to type.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    if (scanning) {
        QrScanner(onCode = { code -> scanning = false; model.scanned(code) }, onClose = { scanning = false })
    }
}

@Composable
private fun PairingScreen(grant: DeviceAuthorization, model: AppModel) {
    val context = LocalContext.current
    val qr = remember(grant.verificationUriComplete) { qrCode(grant.verificationUriComplete) }
    Column(
        Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Approve this phone", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text(
            "Open the Joi server, User Settings → Access → Connect a device, and enter the code:",
            textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        SelectionContainer {
            Text(grant.userCode, fontSize = 34.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
        }
        qr?.let {
            Image(it.asImageBitmap(), contentDescription = "QR code of the link", modifier = Modifier.size(180.dp), filterQuality = FilterQuality.None, contentScale = ContentScale.Fit)
        }
        TextButton(onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(grant.verificationUriComplete))) } }) {
            Text("Or open the link")
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(8.dp))
            Text("Waiting for the approval", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        TextButton(onClick = { model.cancel() }) { Text("Cancel") }
    }
}

/** A QR code of the text as a bitmap (zxing's encoder, no network). */
fun qrCode(text: String): Bitmap? = runCatching {
    val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0)
    val bitmap = Bitmap.createBitmap(matrix.width, matrix.height, Bitmap.Config.ARGB_8888)
    for (x in 0 until matrix.width) for (y in 0 until matrix.height) {
        bitmap.setPixel(x, y, if (matrix[x, y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE)
    }
    bitmap
}.getOrNull()

@Composable
fun Banner(text: String, color: Color) {
    Text(
        text, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().background(color.copy(alpha = 0.2f)).padding(6.dp),
    )
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun keyboardShown(): Boolean = WindowInsets.isImeVisible

@Composable
fun Centered(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { content() }
}
