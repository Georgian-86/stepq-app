package com.stepq.app.ui.selfie

import android.Manifest
import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FlashOff
import androidx.compose.material.icons.outlined.FlashOn
import androidx.compose.material.icons.outlined.FlipCameraAndroid
import androidx.compose.material.icons.outlined.IosShare
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.stepq.app.ui.theme.Nunito
import com.stepq.app.ui.theme.StepqColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Draws the step selfie camera over the whole app while it's open. */
@Composable
fun StepSelfieHost() {
    if (StepSelfie.open) StepSelfieScreen(onClose = StepSelfie::close)
}

/** Backgrounds for a sticker without a photo, like a coloured story card. */
private val backdrops = listOf(
    listOf(Color(0xFF22C55E), Color(0xFF0A7F3F)),
    listOf(Color(0xFF0E2A1A), Color(0xFF17452C)),
    listOf(Color(0xFFFFB627), Color(0xFFF0533A)),
    listOf(Color(0xFF3B6FD8), Color(0xFF7C5CD6)),
)

/**
 * Step selfie: a full-screen camera with today's steps on a branded sticker. Swipe sideways
 * for another sticker, take the photo (or pick one, or use a colour), then share it to any app
 * or save it to the gallery. The camera is never recorded: only the photo taken is used.
 */
@Composable
fun StepSelfieScreen(onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val stats by StepSelfie.stats.collectAsState()
    var photo by remember { mutableStateOf<ImageBitmap?>(null) }
    // A colour instead of the camera: index into [backdrops], or -1 for the camera.
    var backdrop by remember { mutableIntStateOf(-1) }
    var reviewing by remember { mutableStateOf(false) }
    var front by remember { mutableStateOf(true) }
    var flash by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var streakKept by remember { mutableStateOf(false) }
    // Snapped from a streak chat: the finished picture while Send to is open, and its state.
    var snapJpeg by remember { mutableStateOf<ByteArray?>(null) }
    var sendingSnap by remember { mutableStateOf(false) }
    var snapError by remember { mutableStateOf<String?>(null) }
    // A photo picked from the gallery can be shared to other apps, but not posted to Community.
    var fromGallery by remember { mutableStateOf(false) }
    val capture = remember { mutableStateOf<ImageCapture?>(null) }
    val shutterFlash = remember { Animatable(0f) }

    var cameraAllowed by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    var cameraAsked by remember { mutableStateOf(false) }
    val askCamera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        cameraAllowed = granted
        cameraAsked = true
        if (!granted && backdrop < 0) backdrop = 0
    }
    LaunchedEffect(Unit) { if (!cameraAllowed) askCamera.launch(Manifest.permission.CAMERA) }

    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            busy = true
            photo = withContext(Dispatchers.IO) { runCatching { decode(context, uri) }.getOrNull() }
            busy = false
            if (photo != null) {
                fromGallery = true
                reviewing = true
            } else {
                message = "Couldn't open that photo."
            }
        }
    }

    fun retake() {
        reviewing = false
        photo = null
        fromGallery = false
    }
    BackHandler { if (reviewing) retake() else onClose() }

    // The picture for the caption sheet, kept while the sheet animates away.
    var draft by remember { mutableStateOf<ImageBitmap?>(null) }
    var captioning by remember { mutableStateOf(false) }
    var draftError by remember { mutableStateOf<String?>(null) }
    var postingDraft by remember { mutableStateOf(false) }

    val pager = rememberPagerState(pageCount = { SelfieSticker.entries.size })
    val sticker = SelfieSticker.entries[pager.currentPage]
    val layer = rememberGraphicsLayer()

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        // Everything inside this box is what gets shared: the photo (or colour) and the sticker.
        Box(
            Modifier
                .fillMaxSize()
                .drawWithContent {
                    layer.record { this@drawWithContent.drawContent() }
                    drawLayer(layer)
                },
        ) {
            val shown = photo
            when {
                shown != null -> Image(shown, contentDescription = "Your photo", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                backdrop >= 0 -> Box(Modifier.fillMaxSize().background(Brush.linearGradient(backdrops[backdrop])))
                cameraAllowed -> CameraPreview(front, flash, capture)
                else -> Box(Modifier.fillMaxSize().background(Brush.linearGradient(backdrops[0])))
            }
            HorizontalPager(pager, Modifier.fillMaxSize(), userScrollEnabled = !reviewing) { page ->
                SelfieStickerLayer(SelfieSticker.entries[page], stats, friend = StepSelfie.friend)
            }
        }
        // The white blink when the photo is taken.
        if (shutterFlash.value > 0f) Box(Modifier.fillMaxSize().background(Color.White.copy(alpha = shutterFlash.value)))

        // Top bar
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RoundButton(if (reviewing) Icons.AutoMirrored.Outlined.ArrowBack else Icons.Outlined.Close, if (reviewing) "Retake" else "Close") {
                if (reviewing) retake() else onClose()
            }
            Spacer(Modifier.weight(1f))
            if (!reviewing) {
                RoundButton(Icons.Outlined.Palette, if (backdrop >= 0) "Next colour" else "Use a colour instead of the camera") {
                    backdrop = if (backdrop + 1 >= backdrops.size) (if (cameraAllowed) -1 else 0) else backdrop + 1
                }
                if (backdrop < 0 && cameraAllowed && !front) {
                    Spacer(Modifier.width(10.dp))
                    RoundButton(if (flash) Icons.Outlined.FlashOn else Icons.Outlined.FlashOff, if (flash) "Flash on" else "Flash off") { flash = !flash }
                }
            }
        }

        // Bottom controls
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(bottom = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            message?.let {
                LaunchedEffect(it) {
                    kotlinx.coroutines.delay(2_500)
                    message = null
                }
                Text(it, style = TextStyle(fontFamily = Nunito, fontWeight = FontWeight(700), fontSize = 14.sp, color = Color.White),
                    modifier = Modifier.clip(CircleShape).background(Color(0xCC0E2A1A)).padding(horizontal = 16.dp, vertical = 8.dp))
                Spacer(Modifier.height(12.dp))
            }
            if (!reviewing) {
                StickerChips(sticker) { target -> scope.launch { pager.animateScrollToPage(target.ordinal) } }
                Spacer(Modifier.height(18.dp))
                Row(Modifier.fillMaxWidth().padding(horizontal = 32.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (StepSelfie.forCommunity) {
                        // Community posts are taken here and now: no gallery.
                        Spacer(Modifier.size(52.dp))
                    } else {
                        RoundButton(Icons.Outlined.PhotoLibrary, "Pick a photo", big = true) {
                            pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    Shutter(busy) {
                        if (backdrop >= 0 || !cameraAllowed) {
                            reviewing = true
                            return@Shutter
                        }
                        val ic = capture.value ?: return@Shutter
                        busy = true
                        scope.launch {
                            shutterFlash.snapTo(0.9f)
                            shutterFlash.animateTo(0f, tween(350))
                        }
                        ic.takePicture(ContextCompat.getMainExecutor(context), object : ImageCapture.OnImageCapturedCallback() {
                            override fun onCaptureSuccess(image: ImageProxy) {
                                val mirror = front
                                scope.launch {
                                    photo = withContext(Dispatchers.Default) { image.use { upright(it, mirror) } }.asImageBitmap()
                                    busy = false
                                    reviewing = true
                                }
                            }

                            override fun onError(exception: ImageCaptureException) {
                                busy = false
                                message = "Couldn't take the photo. Try again."
                            }
                        })
                    }
                    Spacer(Modifier.weight(1f))
                    RoundButton(Icons.Outlined.FlipCameraAndroid, "Switch camera", big = true, enabled = cameraAllowed && backdrop < 0) { front = !front }
                }
                if (!cameraAllowed && cameraAsked) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "Camera is off. Pick a photo, use a colour, or allow the camera in Settings.",
                        style = TextStyle(fontFamily = Nunito, fontSize = 12.sp, color = Color.White.copy(alpha = 0.85f)),
                        modifier = Modifier.padding(horizontal = 32.dp),
                    )
                }
            } else {
                // From a streak chat: send it in StepQ as a snap, to this friend and anyone else.
                val chatFriend = StepSelfie.friend
                if (chatFriend != null && StepSelfie.snapSender != null) {
                    SendToButton(busy) {
                        busy = true
                        scope.launch {
                            snapJpeg = runCatching { jpegBytes(layer.toImageBitmap()) }.getOrNull()
                            busy = false
                            if (snapJpeg == null) message = "Couldn't make the picture. Try again."
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                }
                val poster = StepSelfie.poster
                val canPost = poster != null && !fromGallery && StepSelfie.friend == null
                ShareTargets(
                    busy,
                    // Community doesn't post straight away: it opens the caption sheet first.
                    onCommunity = if (!canPost) null else ({
                        scope.launch {
                            draft = runCatching { layer.toImageBitmap() }.getOrNull()
                            draftError = null
                            if (draft == null) message = "Couldn't make the picture. Try again." else captioning = true
                        }
                    }),
                ) { target ->
                    busy = true
                    scope.launch {
                        val file = runCatching { export(context, layer.toImageBitmap()) }.getOrNull()
                        busy = false
                        if (file == null) {
                            message = "Couldn't make the picture. Try again."
                            return@launch
                        }
                        when (target) {
                            null -> message = if (saveToGallery(context, file)) "Saved to Photos › StepQ" else "Couldn't save it."
                            else -> share(context, file, target)
                        }
                        // Snapped from a streak chat: today's steps go to that friend too, once.
                        StepSelfie.friend?.let { f ->
                            if (!streakKept) {
                                streakKept = true
                                f.onShared()
                                if (target == null) message = "Saved, and your steps went to ${f.name.substringBefore(' ')}"
                            }
                        }
                    }
                }
            }
        }
        // Posting to Community: show the picture, take a caption, and post only on "Post".
        AnimatedVisibility(
            captioning,
            enter = fadeIn(tween(160)) + slideInVertically(tween(260)) { it / 3 },
            exit = fadeOut(tween(140)) + slideOutVertically(tween(200)) { it / 3 },
        ) {
            draft?.let { picture ->
                CommunityPostSheet(
                    picture = picture,
                    posting = postingDraft,
                    error = draftError,
                    onCancel = { if (!postingDraft) captioning = false },
                    onPost = { caption ->
                        val poster = StepSelfie.poster ?: return@CommunityPostSheet
                        postingDraft = true
                        draftError = null
                        scope.launch {
                            val result = runCatching { jpegBytes(picture) }.fold({ poster(it, caption) }, { Result.failure(it) })
                            postingDraft = false
                            result
                                .onSuccess {
                                    captioning = false
                                    StepSelfie.posted()
                                    message = "Posted to Community"
                                    kotlinx.coroutines.delay(900)
                                    onClose()
                                }
                                .onFailure { e ->
                                    // Out of posts this month: close the camera so the Pro sheet shows.
                                    if (com.stepq.app.ui.components.ProSheets.showFor(e)) onClose()
                                    else draftError = com.stepq.app.ui.community.postErrorMessage(e)
                                }
                        }
                    },
                )
            }
        }
        // Send to (A12h): who gets the snap.
        val chatFriend = StepSelfie.friend
        val jpeg = snapJpeg
        val sender = StepSelfie.snapSender
        if (jpeg != null && chatFriend != null && sender != null) {
            val everyone = chatFriend.everyone.ifEmpty {
                listOf(SnapFriend(chatFriend.id, chatFriend.name, com.stepq.app.data.AvatarConfig(), chatFriend.streak, endsTonight = false))
            }
            SnapSendTo(
                friends = everyone,
                chatFriendId = chatFriend.id,
                sending = sendingSnap,
                error = snapError,
                onBack = {
                    snapJpeg = null
                    snapError = null
                },
            ) { ids ->
                sendingSnap = true
                snapError = null
                scope.launch {
                    val result = sender(jpeg, ids)
                    sendingSnap = false
                    result
                        .onSuccess { n ->
                            val names = everyone.filter { it.id in ids }.map { it.name }
                            StepSelfie.snapDelivered(if (n > 0) "Snap sent to ${namesLine(names)}" else "None of them could get it. Check they're still your friends.")
                            chatFriend.onSnapSent()
                            onClose()
                        }
                        .onFailure { snapError = "Couldn't send the snap. Check your connection and try again." }
                }
            }
        }
    }
}

/** The big "Send to" pill on a snap from a streak chat, Snapchat style. */
@Composable
private fun SendToButton(busy: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .padding(horizontal = 16.dp)
            .fillMaxWidth()
            .height(52.dp)
            .clip(CircleShape)
            .background(StepqColors.Leaf)
            .clickable(enabled = !busy, role = Role.Button, onClickLabel = "Send to friends", onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Text("Send to", style = TextStyle(fontFamily = Nunito, fontWeight = FontWeight(700), fontSize = 16.sp, color = Color.White))
        Spacer(Modifier.width(8.dp))
        Icon(Icons.AutoMirrored.Outlined.Send, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun CameraPreview(front: Boolean, flash: Boolean, capture: androidx.compose.runtime.MutableState<ImageCapture?>) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val view = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }
    LaunchedEffect(front) {
        val provider = runCatching { cameraProvider(context) }.getOrNull() ?: return@LaunchedEffect
        val preview = Preview.Builder().build().also { it.surfaceProvider = view.surfaceProvider }
        val ic = ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            .build()
        val selector = if (front && provider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
        runCatching {
            provider.unbindAll()
            provider.bindToLifecycle(owner, selector, preview, ic)
            capture.value = ic
        }
    }
    LaunchedEffect(flash, capture.value) {
        capture.value?.flashMode = if (flash) ImageCapture.FLASH_MODE_ON else ImageCapture.FLASH_MODE_OFF
    }
    DisposableEffect(Unit) {
        onDispose {
            capture.value = null
            runCatching { ProcessCameraProvider.getInstance(context).get().unbindAll() }
        }
    }
    AndroidView({ view }, Modifier.fillMaxSize())
}

@Composable
private fun RoundButton(icon: ImageVector, label: String, big: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        Modifier
            .size(if (big) 52.dp else 44.dp)
            .clip(CircleShape)
            .background(Color(0x66000000))
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = label, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = if (enabled) Color.White else Color.White.copy(alpha = 0.35f), modifier = Modifier.size(if (big) 26.dp else 22.dp))
    }
}

/** The big round shutter: a white ring with the brand green inside. */
@Composable
private fun Shutter(busy: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .size(84.dp)
            .border(5.dp, Color.White, CircleShape)
            .padding(9.dp)
            .clip(CircleShape)
            .background(StepqColors.Leaf)
            .clickable(enabled = !busy, role = Role.Button, onClickLabel = "Take the photo", onClick = onClick)
            .semantics { contentDescription = "Take the photo" },
        contentAlignment = Alignment.Center,
    ) {
        if (busy) CircularProgressIndicator(color = Color.White, strokeWidth = 3.dp, modifier = Modifier.size(28.dp))
    }
}

/** The sticker names, Snapchat-filter style: swipe the photo or tap a name. */
@Composable
private fun StickerChips(current: SelfieSticker, onPick: (SelfieSticker) -> Unit) {
    Row(
        Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        SelfieSticker.entries.forEach { s ->
            val on = s == current
            Text(
                s.label,
                style = TextStyle(fontFamily = Nunito, fontWeight = FontWeight(800), fontSize = 13.sp, color = if (on) StepqColors.Ink else Color.White),
                modifier = Modifier
                    .clip(CircleShape)
                    .background(if (on) Color.White else Color(0x59000000))
                    .clickable(role = Role.Tab) { onPick(s) }
                    .padding(horizontal = 14.dp, vertical = 7.dp),
            )
        }
    }
}

/** Apps to share straight to; [ShareApp.Any] opens Android's share sheet with every app. */
private enum class ShareApp(val label: String, val pkg: String?) {
    Instagram("Instagram", "com.instagram.android"),
    WhatsApp("WhatsApp", "com.whatsapp"),
    Snapchat("Snapchat", "com.snapchat.android"),
    Any("More", null),
}

/** After the photo: share to the big apps, any other app, or save. null means save. */
@Composable
private fun ShareTargets(busy: Boolean, onCommunity: (() -> Unit)? = null, onTarget: (ShareApp?) -> Unit) {
    val context = LocalContext.current
    val installed = remember {
        ShareApp.entries.filter { it.pkg == null || isInstalled(context, it.pkg) }
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            if (onCommunity != null) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        Modifier
                            .size(54.dp)
                            .clip(CircleShape)
                            .background(StepqColors.Leaf)
                            .clickable(enabled = !busy, role = Role.Button, onClickLabel = "Post to Community", onClick = onCommunity),
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Outlined.Forum, contentDescription = null, tint = StepqColors.Ink) }
                    Spacer(Modifier.height(4.dp))
                    Text("Community", style = TextStyle(fontFamily = Nunito, fontWeight = FontWeight(700), fontSize = 12.sp, color = Color.White))
                }
            }
            installed.forEach { app ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        Modifier
                            .size(54.dp)
                            .clip(CircleShape)
                            .background(Color.White)
                            .clickable(enabled = !busy, role = Role.Button, onClickLabel = "Share to ${app.label}") { onTarget(app) },
                        contentAlignment = Alignment.Center,
                    ) {
                        when (app) {
                            ShareApp.Any -> Icon(Icons.Outlined.IosShare, contentDescription = null, tint = StepqColors.Ink)
                            else -> Text(app.label.take(1), style = TextStyle(fontFamily = com.stepq.app.ui.theme.Fredoka, fontWeight = FontWeight(600), fontSize = 22.sp, color = appColor(app)))
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(app.label, style = TextStyle(fontFamily = Nunito, fontWeight = FontWeight(700), fontSize = 12.sp, color = Color.White))
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        Modifier
                            .size(54.dp)
                            .clip(CircleShape)
                            .background(Color(0x66000000))
                            .clickable(enabled = !busy, role = Role.Button, onClickLabel = "Save to Photos") { onTarget(null) },
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Outlined.Download, contentDescription = null, tint = Color.White) }
                    Spacer(Modifier.height(4.dp))
                    Text("Save", style = TextStyle(fontFamily = Nunito, fontWeight = FontWeight(700), fontSize = 12.sp, color = Color.White))
                }
            }
        }
        AnimatedVisibility(busy, enter = fadeIn(), exit = fadeOut()) {
            CircularProgressIndicator(color = Color.White, strokeWidth = 3.dp, modifier = Modifier.padding(top = 12.dp).size(24.dp))
        }
    }
}

private fun appColor(app: ShareApp) = when (app) {
    ShareApp.Instagram -> Color(0xFFD62976)
    ShareApp.WhatsApp -> Color(0xFF25D366)
    ShareApp.Snapchat -> Color(0xFFE6C200)
    ShareApp.Any -> StepqColors.Ink
}

private fun isInstalled(context: Context, pkg: String): Boolean =
    runCatching { context.packageManager.getPackageInfo(pkg, 0); true }.getOrDefault(false)

/** The process's camera provider, once CameraX has started. */
private suspend fun cameraProvider(context: Context): ProcessCameraProvider =
    kotlinx.coroutines.suspendCancellableCoroutine { cont ->
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            runCatching { future.get() }.fold({ cont.resumeWith(Result.success(it)) }, { cont.resumeWith(Result.failure(it)) })
        }, ContextCompat.getMainExecutor(context))
    }

/** The camera's frame turned upright, and mirrored for the front camera like the preview. */
private fun upright(image: ImageProxy, mirror: Boolean): Bitmap {
    val bmp = image.toBitmap()
    val m = Matrix().apply {
        postRotate(image.imageInfo.rotationDegrees.toFloat())
        if (mirror) postScale(-1f, 1f)
    }
    return Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
}

/** A picked photo, scaled down to at most 2160 px on its long side. */
private fun decode(context: Context, uri: Uri): ImageBitmap {
    val source = ImageDecoder.createSource(context.contentResolver, uri)
    val bmp = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
        val long = maxOf(info.size.width, info.size.height)
        if (long > 2160) {
            val f = 2160f / long
            decoder.setTargetSize((info.size.width * f).toInt(), (info.size.height * f).toInt())
        }
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
    }
    return bmp.asImageBitmap()
}

/** The finished picture as a JPEG for a Community post, at most 1440 px wide. */
private suspend fun jpegBytes(image: ImageBitmap): ByteArray = withContext(Dispatchers.Default) {
    var bitmap = image.asAndroidBitmap().let { if (it.config == Bitmap.Config.HARDWARE) it.copy(Bitmap.Config.ARGB_8888, false) else it }
    if (bitmap.width > 1440) {
        bitmap = Bitmap.createScaledBitmap(bitmap, 1440, (bitmap.height * 1440f / bitmap.width).toInt(), true)
    }
    java.io.ByteArrayOutputStream().use { out ->
        bitmap.compress(Bitmap.CompressFormat.JPEG, 85, out)
        out.toByteArray()
    }
}

/** Writes the finished picture to the shared cache folder (see res/xml/shared_files.xml). */
private suspend fun export(context: Context, image: ImageBitmap): File = withContext(Dispatchers.IO) {
    val dir = File(context.cacheDir, "selfies").apply { mkdirs() }
    // Only the newest few are kept.
    dir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(4)?.forEach { it.delete() }
    val file = File(dir, "stepq-${System.currentTimeMillis()}.jpg")
    val bitmap = image.asAndroidBitmap().let { if (it.config == Bitmap.Config.HARDWARE) it.copy(Bitmap.Config.ARGB_8888, false) else it }
    file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 92, it) }
    file
}

private fun share(context: Context, file: File, app: ShareApp) {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "image/jpeg"
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_TEXT, "Walking with StepQ. stepq.in")
        clipData = ClipData.newRawUri(null, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        app.pkg?.let { setPackage(it) }
    }
    val intent = if (app.pkg == null) Intent.createChooser(send, "Share your steps") else send
    runCatching { context.startActivity(intent) }
        .onFailure { context.startActivity(Intent.createChooser(send.setPackage(null), "Share your steps")) }
}

/** Saves to Pictures/StepQ (Android 10 and later need no permission for this). */
private suspend fun saveToGallery(context: Context, file: File): Boolean = withContext(Dispatchers.IO) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return@withContext false
    runCatching {
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, file.name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/StepQ")
        }
        val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return@runCatching false
        context.contentResolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } }
        true
    }.getOrDefault(false)
}
