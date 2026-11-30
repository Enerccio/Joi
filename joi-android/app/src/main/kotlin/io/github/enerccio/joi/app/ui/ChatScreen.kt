package io.github.enerccio.joi.app.ui

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.Checkroom
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Hearing
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicNone
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Photo
import androidx.compose.material.icons.filled.QuestionAnswer
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import io.github.enerccio.joi.app.android.AvatarWebView
import io.github.enerccio.joi.app.body.AvatarModel
import io.github.enerccio.joi.app.core.AppModel
import io.github.enerccio.joi.app.core.ChatMessage
import io.github.enerccio.joi.app.core.ChatModel
import io.github.enerccio.joi.app.voice.VoiceInput
import io.github.enerccio.joi.protocol.BodyPart
import io.github.enerccio.joi.protocol.TaskInfo
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID

/** Her body above, the chat below (side by side when the phone lies down). The body takes half of the height, a quarter while the keyboard is up. */
@Composable
fun ChatScreen(chat: ChatModel, avatar: AvatarModel, model: AppModel, askNotifications: () -> Unit) {
    var showingParts by remember { mutableStateOf(false) }
    var showingHandsFree by remember { mutableStateOf(false) }
    val keyboard = keyboardShown()
    BoxWithConstraints(Modifier.fillMaxSize().imePadding()) {
        val controls = @Composable {
            AvatarControls(avatar, chat, onParts = { showingParts = true }, onHandsFree = { showingHandsFree = true }, onSignOut = { model.signOut() })
        }
        if (maxWidth > maxHeight) {
            Row(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(0.45f)) {
                    AvatarPane(avatar)
                    Box(Modifier.align(Alignment.TopEnd)) { controls() }
                }
                ChatColumn(chat, Modifier.fillMaxHeight().weight(1f))
            }
        } else {
            val height = maxHeight
            val share by animateFloatAsState(if (keyboard) 0.25f else 0.5f, label = "body")
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxWidth().height(height * share)) {
                    AvatarPane(avatar)
                    Box(Modifier.align(Alignment.TopEnd)) { controls() }
                }
                ChatColumn(chat, Modifier.fillMaxWidth().weight(1f))
            }
        }
    }
    if (showingParts) PartsSheet(chat, avatar) { showingParts = false }
    if (showingHandsFree) HandsFreeSheet(chat, askNotifications) { showingHandsFree = false }
}

/** Over her body: what she wears (when she has parts to switch) and the menu. */
@Composable
private fun AvatarControls(avatar: AvatarModel, chat: ChatModel, onParts: () -> Unit, onHandsFree: () -> Unit, onSignOut: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val tint = Color.White.copy(alpha = 0.8f)
    Row(Modifier.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (chat.privacyOn) {
            // privacy mode: what is said now stays in the house
            Icon(Icons.Filled.Lock, contentDescription = "Privacy mode is on", tint = tint, modifier = Modifier.padding(horizontal = 8.dp))
        }
        if (avatar.parts.isNotEmpty() || avatar.outfits.isNotEmpty()) {
            IconButton(onClick = onParts) { Icon(Icons.Filled.Checkroom, contentDescription = "Her look", tint = tint) }
        }
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, contentDescription = "Menu", tint = tint) }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                val on = chat.privacyOn
                DropdownMenuItem(text = { Text(if (on) "Leave privacy mode" else "Privacy mode") },
                    leadingIcon = { Icon(if (on) Icons.Filled.LockOpen else Icons.Filled.Lock, null) }, onClick = {
                        menu = false
                        scope.launch { chat.setPrivacy(!on) }
                    })
                if (chat.voice != null) {
                    DropdownMenuItem(text = { Text("Hands-free") }, leadingIcon = { Icon(Icons.Filled.Hearing, null) }, onClick = {
                        menu = false
                        onHandsFree()
                    })
                }
                DropdownMenuItem(text = { Text("Sign out", color = MaterialTheme.colorScheme.error) }, onClick = {
                    menu = false
                    onSignOut()
                })
            }
        }
    }
}

/** Her body, or what is going on while it is not there. */
@Composable
private fun AvatarPane(avatar: AvatarModel) {
    Box(Modifier.fillMaxSize().background(Ink), contentAlignment = Alignment.Center) {
        // the page stays while her body is loaded again
        AndroidView(
            factory = { context -> AvatarWebView(context, avatar.bridge) },
            onRelease = { it.detach() },
            modifier = Modifier.fillMaxSize().semantics { contentDescription = "Her body" },
        )
        val note = Color.White.copy(alpha = 0.7f)
        when (val status = avatar.status) {
            AvatarModel.Status.Shown -> if (!avatar.drawn) Progress("Drawing her", note)
            is AvatarModel.Status.Loading -> Progress(status.what, note)
            AvatarModel.Status.None -> Text("She has no body yet.", color = note, style = MaterialTheme.typography.bodySmall)
            is AvatarModel.Status.Failed -> Text(
                "Her body could not be loaded: ${status.why}", color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center, modifier = Modifier.padding(16.dp),
            )
        }
    }
}

@Composable
private fun Progress(text: String, color: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        CircularProgressIndicator(color = Color.White, modifier = Modifier.size(28.dp), strokeWidth = 2.dp)
        Spacer(Modifier.height(8.dp))
        Text(text, color = color, style = MaterialTheme.typography.bodySmall)
    }
}

/** The parts of her body the user can put in another state (take her hat off): the server keeps it, she may react, and may refuse in character. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PartsSheet(chat: ChatModel, avatar: AvatarModel, dismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var note by remember { mutableStateOf<String?>(null) }
    ModalBottomSheet(onDismissRequest = dismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Her look", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                if (chat.switchingPart != null || chat.wearingOutfit != null) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                TextButton(onClick = dismiss) { Text("Done") }
            }
            note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            if (avatar.outfits.isNotEmpty()) {
                val worn = avatar.outfits.firstOrNull { it.worn }
                Picker(
                    label = "Outfit",
                    value = worn?.name ?: "Own mix",
                    options = avatar.outfits.map { it.id to it.name },
                    enabled = chat.wearingOutfit == null,
                ) { id -> if (worn?.id != id) scope.launch { chat.wearOutfit(id) } }
                worn?.description?.takeIf { it.isNotEmpty() }?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                chat.outfitFailure?.let { Text("Not changed: $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                HorizontalDivider()
            }
            for (part in avatar.parts) {
                val states = part.states
                if (states != null && states.size > 1) {
                    Picker(
                        label = part.name,
                        value = part.stateName ?: states.firstOrNull { it.id == part.state }?.name ?: "",
                        options = states.map { it.id to it.name },
                        enabled = chat.switchingPart == null,
                    ) { state -> choose(chat, part, state, scope) { note = it } }
                } else {
                    Row(Modifier.fillMaxWidth()) {
                        Text(part.name, modifier = Modifier.weight(1f))
                        Text(part.stateName ?: "", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

private fun choose(chat: ChatModel, part: BodyPart, state: String, scope: kotlinx.coroutines.CoroutineScope, note: (String?) -> Unit) {
    if (state == part.state) return
    note(null)
    scope.launch {
        when (val answer = chat.switchPart(part.id, state)) {
            is ChatModel.PartAnswer.Kept -> Unit // her body is read again, and the list shows what it is now
            is ChatModel.PartAnswer.Refused -> note(answer.reason?.let { "She did not allow it: $it" } ?: "She did not allow it.")
            is ChatModel.PartAnswer.Failed -> note("Not changed: ${answer.why}")
        }
    }
}

/** A label and a menu of choices (a picker). */
@Composable
private fun Picker(label: String, value: String, options: List<Pair<String, String>>, enabled: Boolean, choose: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f))
        Box {
            OutlinedButton(onClick = { open = true }, enabled = enabled) { Text(value) }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                for ((id, name) in options) {
                    DropdownMenuItem(text = { Text(name) }, onClick = {
                        open = false
                        choose(id)
                    })
                }
            }
        }
    }
}

/**
 * Talking to her without touching the phone: the wake word (the app's own, off until the user turns it on) and how to start her from the
 * launcher, the Assistant or a routine (set up by the user: an app cannot do it for them).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HandsFreeSheet(chat: ChatModel, askNotifications: () -> Unit, dismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = dismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Hands-free", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                TextButton(onClick = dismiss) { Text("Done") }
            }
            chat.wake?.let { wake ->
                Text("Wake word", style = MaterialTheme.typography.titleSmall)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Listen for “${wake.phrase}”", modifier = Modifier.weight(1f))
                    Switch(checked = wake.enabled, onCheckedChange = {
                        if (it) askNotifications()
                        wake.setEnabled(it)
                    })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Only while charging", modifier = Modifier.weight(1f))
                    Switch(checked = wake.onlyWhileCharging, onCheckedChange = { wake.setOnlyWhileCharging(it) }, enabled = wake.enabled)
                }
                Text(
                    "The microphone stays open (Android shows its dot and a notification) and the recognizer works on the phone, so the battery " +
                        "pays for it. What you say after ${wake.phrase} goes to ${chat.joiName} as words; nothing is recorded. It listens while " +
                        "the app is open or in the background, and stops while she talks.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                HorizontalDivider()
            }
            Text("From the launcher", style = MaterialTheme.typography.titleSmall)
            Text("Long-press the Joi icon and choose Talk (drag it to the home screen for a button of its own). The app opens and listens.")
            Text("With the Assistant", style = MaterialTheme.typography.titleSmall)
            Text("Say “Hey Google, open Joi”. For the app to listen at once, make a routine whose action opens the link joi://talk.")
            Text("With another app", style = MaterialTheme.typography.titleSmall)
            Text("Any app that opens links (Tasker, a button of the phone, NFC) can open joi://talk.")
        }
    }
}

/** A task of hers that waits for the user: what she asked a tool for, and the answer. The oldest is shown, with how many more wait. */
@Composable
private fun TaskQuestionCard(chat: ChatModel, question: TaskInfo) {
    val scope = rememberCoroutineScope()
    var menu by remember { mutableStateOf(false) }
    Surface(color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.QuestionAnswer, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(question.title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                if (chat.questions.size > 1) Text("+${chat.questions.size - 1}", style = MaterialTheme.typography.bodySmall)
            }
            (question.toolDescription ?: question.tool)?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            question.question?.takeIf { it.isNotEmpty() }?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            question.url?.takeIf { it.isNotEmpty() }?.let {
                SelectionContainer { Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.MiddleEllipsis) }
            }
            chat.questionNote?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val free = chat.answering == null
                Button(onClick = { scope.launch { chat.answer(question, ChatModel.TaskAnswer.APPROVE) } }, enabled = free) { Text("Approve") }
                OutlinedButton(onClick = { scope.launch { chat.answer(question, ChatModel.TaskAnswer.DENY) } }, enabled = free) {
                    Text("Deny", color = MaterialTheme.colorScheme.error)
                }
                Spacer(Modifier.weight(1f))
                if (chat.answering == question.id) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                question.tool?.let { tool ->
                    Box {
                        IconButton(onClick = { menu = true }, enabled = free) { Icon(Icons.Filled.MoreVert, contentDescription = "More answers") }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(text = { Text("Always approve $tool") }, onClick = {
                                menu = false
                                scope.launch { chat.answer(question, ChatModel.TaskAnswer.APPROVE_ALWAYS) }
                            })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChatColumn(chat: ChatModel, modifier: Modifier) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var input by rememberSaveable { mutableStateOf("") }
    /** Files of the images waiting to be sent with the words. */
    val images = remember { mutableStateListOf<File>() }
    val list = rememberLazyListState()
    val voice = chat.voice

    fun send() {
        if (chat.sending || (input.isBlank() && images.isEmpty())) return
        val text = input
        val files = images.toList()
        input = ""
        images.clear()
        scope.launch {
            // the words and the images leave the field at once and come back when the message was not sent
            if (chat.send(text, files)) {
                files.forEach { it.delete() }
            } else {
                if (input.isEmpty()) input = text
                images.addAll(files)
            }
        }
    }

    // stays at the end while her words grow, and when the keyboard comes
    val last = chat.messages.lastOrNull()
    LaunchedEffect(chat.messages.size, last?.text?.length) {
        if (chat.messages.isNotEmpty()) list.scrollToItem(chat.messages.size - 1, Int.MAX_VALUE / 2)
    }
    // words heard but not sent (the connection was down) wait in the field
    LaunchedEffect(voice?.leftover) {
        val words = voice?.takeLeftover()
        if (words != null && input.isEmpty()) input = words
    }

    Column(modifier) {
        StatusBanner(chat.status) { scope.launch { chat.start() } }
        chat.questions.firstOrNull()?.let { TaskQuestionCard(chat, it) }
        LazyColumn(state = list, modifier = Modifier.weight(1f).fillMaxWidth(), contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(chat.messages, key = { it.id }) { MessageRow(it) }
        }
        if (images.isNotEmpty()) PendingImages(images)
        if (voice != null) VoiceStrip(voice)
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (chat.canSeeImages) ImageAttachButton(context, images)
            if (voice != null) VoiceButton(voice, connected = chat.status == ChatModel.Status.Connected && !chat.sending)
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                placeholder = { Text("Say something to ${chat.joiName}") },
                maxLines = 4,
                keyboardOptions = KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { send() }),
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = { send() }, enabled = !chat.sending && (input.isNotBlank() || images.isNotEmpty())) {
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send")
            }
        }
    }
}

/** Take a photo with the camera, or choose up to four from the photos: each is copied to a file of the cache (never held in memory). */
@Composable
private fun ImageAttachButton(context: Context, images: MutableList<File>) {
    var menu by remember { mutableStateOf(false) }
    var photo by remember { mutableStateOf<File?>(null) }
    val left = ChatModel.MAX_IMAGES - images.size
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(ChatModel.MAX_IMAGES)) { uris ->
        for (uri in uris.take(ChatModel.MAX_IMAGES - images.size)) copy(context, uri)?.let { images.add(it) }
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { taken ->
        val file = photo
        if (taken && file != null && file.length() > 0) images.add(file) else file?.delete()
        photo = null
    }
    val hasCamera = remember { context.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_CAMERA_ANY) }
    fun takePhoto() {
        val file = File(File(context.cacheDir, "photos").apply { mkdirs() }, UUID.randomUUID().toString() + ".jpg")
        photo = file
        camera.launch(FileProvider.getUriForFile(context, context.packageName + ".files", file))
    }
    // the app declares the camera (its code scanner), so Android lets the camera app take a photo for it only once that is granted
    val askCamera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> if (granted) takePhoto() }
    Box {
        IconButton(onClick = { menu = true }, enabled = left > 0) { Icon(Icons.Filled.Photo, contentDescription = "Add an image") }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            if (hasCamera) {
                DropdownMenuItem(text = { Text("Take a photo") }, onClick = {
                    menu = false
                    if (hasCameraPermission(context)) takePhoto() else askCamera.launch(android.Manifest.permission.CAMERA)
                })
            }
            DropdownMenuItem(text = { Text("Choose from the photos") }, onClick = {
                menu = false
                pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            })
        }
    }
}

private fun copy(context: Context, uri: Uri): File? = runCatching {
    val file = File(File(context.cacheDir, "photos").apply { mkdirs() }, UUID.randomUUID().toString() + ".img")
    context.contentResolver.openInputStream(uri)!!.use { input -> file.outputStream().use { input.copyTo(it) } }
    file
}.getOrNull()

/** The images waiting to be sent, small, each with a button to take it away. */
@Composable
private fun PendingImages(images: MutableList<File>) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (file in images.toList()) {
            val thumb = remember(file) {
                runCatching {
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(file.path, bounds)
                    var sample = 1
                    while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 160) sample *= 2
                    BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
                }.getOrNull()
            }
            Box(Modifier.size(56.dp)) {
                if (thumb != null) {
                    Image(thumb, contentDescription = "An image to send", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(8.dp)))
                }
                IconButton(onClick = {
                    images.remove(file)
                    file.delete()
                }, modifier = Modifier.align(Alignment.TopEnd).size(22.dp)) {
                    Icon(Icons.Filled.Cancel, contentDescription = "Remove", tint = Color.White)
                }
            }
        }
    }
}

/** The microphone: tap to talk, tap again to send what was said at once. */
@Composable
private fun VoiceButton(voice: VoiceInput, connected: Boolean) {
    val listening = voice.state == VoiceInput.State.LISTENING
    val enabled = if (voice.state == VoiceInput.State.IDLE || voice.state == VoiceInput.State.WAITING) connected else listening
    IconButton(onClick = { voice.toggle() }, enabled = enabled) {
        Icon(
            if (listening) Icons.Filled.Mic else Icons.Filled.MicNone,
            contentDescription = if (listening) "Send what you said" else "Talk",
            tint = if (listening) Color.Red else if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
        )
    }
}

/** What the microphone does: what is heard as the user talks, why nothing was said (when so), and a way to cancel. */
@Composable
private fun VoiceStrip(voice: VoiceInput) {
    when (voice.state) {
        VoiceInput.State.WAITING -> Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Hearing, null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(6.dp))
            Text("Listening for the wake word", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        VoiceInput.State.IDLE -> voice.note?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp))
        }
        else -> Surface(color = MaterialTheme.colorScheme.surfaceVariant) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                when (voice.state) {
                    VoiceInput.State.STARTING -> {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text("Starting the microphone…", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                    }
                    VoiceInput.State.LISTENING -> {
                        Icon(Icons.Filled.GraphicEq, null, tint = Color.Red)
                        Spacer(Modifier.width(8.dp))
                        Text(voice.heard.ifEmpty { "Listening…" }, maxLines = 3, modifier = Modifier.weight(1f))
                    }
                    else -> {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text(voice.heard.ifEmpty { "Finishing…" }, maxLines = 3, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                    }
                }
                if (voice.state != VoiceInput.State.FINISHING) {
                    IconButton(onClick = { voice.cancel() }, modifier = Modifier.size(28.dp)) { Icon(Icons.Filled.Cancel, contentDescription = "Cancel") }
                }
            }
        }
    }
}

@Composable
private fun StatusBanner(status: ChatModel.Status, retry: () -> Unit) {
    when (status) {
        ChatModel.Status.Connected -> Unit
        ChatModel.Status.Connecting -> Banner("Connecting…", Color.Gray)
        is ChatModel.Status.Reconnecting -> Banner("Connection lost, trying again in ${status.seconds} s", Color(0xFFFF9800))
        is ChatModel.Status.Offline -> Row(Modifier.fillMaxWidth().background(Color.Red.copy(alpha = 0.2f)).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(status.why, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
            TextButton(onClick = retry) { Text("Try again", fontWeight = FontWeight.Bold) }
        }
    }
}

@Composable
private fun MessageRow(message: ChatMessage) {
    when (message.role) {
        ChatMessage.Role.USER -> Bubble(userText(message), MaterialTheme.colorScheme.primary.copy(alpha = 0.25f), end = true)
        ChatMessage.Role.JOI -> Bubble(joiText(message), Color.Gray.copy(alpha = 0.2f), end = false)
        ChatMessage.Role.NOTE -> Text(message.text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        ChatMessage.Role.ERROR -> Text(message.text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
            textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        ChatMessage.Role.SUMMARY_BREAK -> Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            HorizontalDivider(Modifier.weight(1f))
            Text(message.text, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 8.dp))
            HorizontalDivider(Modifier.weight(1f))
        }
    }
}

/** Her words, with a line for the pictures her tools brought in that turn. */
fun joiText(message: ChatMessage): String {
    val words = if (message.text.isEmpty() && message.streaming) "…" else message.text
    if (message.toolImageCount <= 0) return words
    val line = "🖼 " + if (message.toolImageCount == 1) "1 picture from her tools" else "${message.toolImageCount} pictures from her tools"
    return if (words.isEmpty()) line else words + "\n" + line
}

/** The words, with a line for the images that went with them. */
fun userText(message: ChatMessage): String {
    if (message.imageCount <= 0) return message.text
    val line = "📷 " + if (message.imageCount == 1) "1 image" else "${message.imageCount} images"
    return if (message.text.isEmpty()) line else message.text + "\n" + line
}

@Composable
private fun Bubble(text: String, color: Color, end: Boolean) {
    Box(Modifier.fillMaxWidth(), contentAlignment = if (end) Alignment.CenterEnd else Alignment.CenterStart) {
        SelectionContainer {
            Text(text, modifier = Modifier.widthIn(max = 320.dp).background(color, RoundedCornerShape(14.dp)).padding(10.dp))
        }
    }
}
