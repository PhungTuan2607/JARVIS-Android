package com.jarvis.mobile.security

import android.graphics.Bitmap
import android.graphics.Matrix
import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.appcompat.app.AppCompatActivity
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.jarvis.mobile.voice.service.JarvisService
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Floating translucent popup Activity for Owner verification via:
 * 1) Front camera face check + blink liveness (eKYC style)
 * 2) BiometricPrompt (ultrasonic fingerprint / PIN) fallback
 * 3) Continue as Public (never traps the user)
 */
class FaceVerifyActivity : AppCompatActivity() {

    companion object {
        private const val TAG = "FaceVerifyActivity"
        const val EXTRA_MODE = "mode"
        const val EXTRA_DETECTED_MS = "detected_ms"
        const val EXTRA_OWNER_ID = "owner_id"
        const val EXTRA_OWNER_LABEL = "owner_label"
        const val MODE_VERIFY = "verify"
        const val MODE_ENROLL = "enroll"

        private val COLOR_BLUE = Color(0xFF3FA9FF)
        private val COLOR_PURPLE = Color(0xFF9B5AFF)
        private val COLOR_ORANGE = Color(0xFFFF8A3D)
        private val COLOR_TEAL = Color(0xFF00E0B0)
        private val COLOR_RED = Color(0xFFFF5A5F)
        private val SURFACE_DARK = Color(0xF2071220)

        fun createVerifyIntent(context: Context, detectedMs: Long): Intent {
            return Intent(context, FaceVerifyActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NO_ANIMATION)
                putExtra(EXTRA_MODE, MODE_VERIFY)
                putExtra(EXTRA_DETECTED_MS, detectedMs)
            }
        }

        fun createEnrollIntent(
            context: Context,
            ownerId: Int = 1,
            ownerLabel: String = FaceEmbeddingStore.defaultLabel(ownerId)
        ): Intent {
            return Intent(context, FaceVerifyActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                putExtra(EXTRA_MODE, MODE_ENROLL)
                putExtra(EXTRA_OWNER_ID, ownerId.coerceIn(1, 2))
                putExtra(EXTRA_OWNER_LABEL, ownerLabel)
            }
        }
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private lateinit var cameraExecutor: ExecutorService
    private var previewView: PreviewView? = null
    private var hasReportedResult = false
    private var isFinishingSuccess by mutableStateOf(false)
    private var remainingSeconds by mutableStateOf(15)

    private var mode by mutableStateOf(MODE_VERIFY)
    private var targetOwnerId by mutableStateOf(1)
    private var targetOwnerLabel by mutableStateOf(FaceEmbeddingStore.defaultLabel(1))
    private var detectedMs = 0L
    private var statusText by mutableStateOf("Nhìn vào camera và chớp mắt nhẹ...")
    private var accentColor by mutableStateOf(COLOR_BLUE)
    private var hasCameraPermission by mutableStateOf(false)
    private var isFaceEnrolled by mutableStateOf(false)
    private var activeBackend by mutableStateOf(FaceEmbeddingStore.BACKEND_LANDMARK_12)

    // Liveness state: require eyes open -> blink -> eyes open
    private var sawEyesOpen = false
    private var sawBlink = false
    private val enrollSamples = mutableListOf<FloatArray>()
    private var savedTemplates: List<FaceTemplate> = emptyList()
    private val faceEmbedder by lazy { OnnxFaceEmbedder(this) }

    private val faceDetector by lazy {
        val options = FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
            .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
            .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
            .setMinFaceSize(0.22f)
            .enableTracking()
            .build()
        FaceDetection.getClient(options)
    }

    private val cameraPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
        if (granted) {
            startCameraIfReady()
        } else {
            accentColor = COLOR_ORANGE
            statusText = "Chưa có quyền Camera. Bạn có thể dùng Vân tay hoặc Khách."
        }
    }

    private val timeoutRunnable = Runnable {
        if (!hasReportedResult && mode == MODE_VERIFY) {
            completeAndFinish(verifiedOwner = false, method = "TIMEOUT_PUBLIC")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        cameraExecutor = Executors.newSingleThreadExecutor()

        mode = intent.getStringExtra(EXTRA_MODE) ?: MODE_VERIFY
        targetOwnerId = intent.getIntExtra(EXTRA_OWNER_ID, 1).coerceIn(1, 2)
        targetOwnerLabel = intent.getStringExtra(EXTRA_OWNER_LABEL)
            ?.ifBlank { null } ?: FaceEmbeddingStore.defaultLabel(targetOwnerId)
        detectedMs = intent.getLongExtra(EXTRA_DETECTED_MS, System.currentTimeMillis())
        savedTemplates = FaceEmbeddingStore.loadAllTemplates(this)
        isFaceEnrolled = savedTemplates.isNotEmpty()
        activeBackend = if (faceEmbedder.isAvailable) {
            FaceEmbeddingStore.BACKEND_ONNX
        } else {
            FaceEmbeddingStore.BACKEND_LANDMARK_12
        }
        hasCameraPermission = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED

        if (mode == MODE_VERIFY && !isFaceEnrolled) {
            statusText = "Chưa đăng ký khuôn mặt. Bấm Đăng ký, Vân tay hoặc Khách."
            accentColor = COLOR_ORANGE
        } else if (mode == MODE_ENROLL) {
            statusText = "Giữ mặt trong khung để đăng ký $targetOwnerLabel..."
            accentColor = COLOR_PURPLE
        }

        if (mode == MODE_VERIFY) {
            mainHandler.postDelayed(timeoutRunnable, 15_000L)
        }

        setContent {
            FaceVerifyPopupUi()
        }

        if (!hasCameraPermission && (mode == MODE_ENROLL || isFaceEnrolled)) {
            cameraPermLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    @Composable
    private fun FaceVerifyPopupUi() {
        val animatedAccent by animateColorAsState(accentColor, label = "face_accent")
        val infiniteTransition = rememberInfiniteTransition(label = "face_verify_anim")
        val dotAlpha by infiniteTransition.animateFloat(
            initialValue = 1f,
            targetValue = 0.35f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 650, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "dot_alpha"
        )
        val rotationDuration = if (accentColor == COLOR_PURPLE) 750 else 1600
        val sweepAngle by infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = rotationDuration, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "arc_rotation"
        )
        val scanProgress by infiniteTransition.animateFloat(
            initialValue = 0.14f,
            targetValue = 0.84f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1900, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "scan_line"
        )

        LaunchedEffect(mode) {
            if (mode == MODE_VERIFY) {
                remainingSeconds = 15
                while (remainingSeconds > 0 && !isFinishingSuccess && !hasReportedResult) {
                    kotlinx.coroutines.delay(1000L)
                    remainingSeconds = (remainingSeconds - 1).coerceAtLeast(0)
                }
            }
        }

        val arcSweepDegrees = when {
            isFinishingSuccess -> 360f
            accentColor == COLOR_ORANGE -> 170f
            accentColor == COLOR_PURPLE -> 140f
            else -> 110f
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) {
                    if (mode == MODE_VERIFY) completeAndFinish(false, "DISMISSED_PUBLIC") else finish()
                },
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth(0.86f)
                    .clip(RoundedCornerShape(28.dp))
                    .background(SURFACE_DARK)
                    .border(1.5.dp, animatedAccent.copy(alpha = 0.8f), RoundedCornerShape(28.dp))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) {}
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .alpha(if (isFinishingSuccess) 1f else dotAlpha)
                                .clip(CircleShape)
                                .background(animatedAccent)
                        )
                        Text(
                            text = when {
                                isFinishingSuccess -> "ĐÃ XÁC MINH"
                                mode == MODE_ENROLL -> "ĐĂNG KÝ ${targetOwnerLabel.uppercase()}"
                                else -> "XÁC MINH DANH TÍNH"
                            },
                            color = animatedAccent,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.sp
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (mode == MODE_VERIFY && !isFinishingSuccess) {
                            Text(
                                text = "${remainingSeconds}s",
                                color = Color(0xFF6F93B8),
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp
                            )
                        }
                        Text(
                            text = if (activeBackend == FaceEmbeddingStore.BACKEND_ONNX) "CAO" else "CƠ BẢN",
                            color = Color(0xFF94A3B8),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp
                        )
                    }
                }

                // Circular/Oval Camera Preview with Animated Liveness Ring
                Box(
                    modifier = Modifier.size(226.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val strokePx = 3.5.dp.toPx()
                        drawCircle(
                            color = Color.White.copy(alpha = 0.08f),
                            style = Stroke(width = strokePx)
                        )
                        drawArc(
                            color = animatedAccent,
                            startAngle = if (isFinishingSuccess) -90f else sweepAngle - 90f,
                            sweepAngle = arcSweepDegrees,
                            useCenter = false,
                            style = Stroke(width = strokePx + 0.5.dp.toPx(), cap = StrokeCap.Round)
                        )
                    }

                    Box(
                        modifier = Modifier
                            .size(204.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF0B192C)),
                        contentAlignment = Alignment.Center
                    ) {
                        if (hasCameraPermission && (mode == MODE_ENROLL || isFaceEnrolled)) {
                            AndroidView(
                                factory = { ctx ->
                                    PreviewView(ctx).apply {
                                        scaleType = PreviewView.ScaleType.FILL_CENTER
                                        previewView = this
                                        post { startCameraIfReady() }
                                    }
                                },
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Text(
                                text = if (!hasCameraPermission) "Cần quyền\nCamera" else "Chưa có\nmẫu mặt",
                                color = Color(0xFF94A3B8),
                                fontSize = 13.sp,
                                textAlign = TextAlign.Center
                            )
                        }

                        // Vertical scan line while actively scanning
                        if (hasCameraPermission && (mode == MODE_ENROLL || isFaceEnrolled) && !isFinishingSuccess) {
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                val yPos = size.height * scanProgress
                                drawLine(
                                    brush = Brush.horizontalGradient(
                                        colors = listOf(
                                            Color.Transparent,
                                            animatedAccent.copy(alpha = 0.85f),
                                            Color.Transparent
                                        )
                                    ),
                                    start = Offset(size.width * 0.12f, yPos),
                                    end = Offset(size.width * 0.88f, yPos),
                                    strokeWidth = 2.dp.toPx(),
                                    cap = StrokeCap.Round
                                )
                            }
                        }

                        // Animated checkmark overlay on success
                        androidx.compose.animation.AnimatedVisibility(
                            visible = isFinishingSuccess,
                            enter = fadeIn(tween(180)) + scaleIn(initialScale = 0.5f, animationSpec = tween(320)),
                            exit = fadeOut()
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(COLOR_TEAL.copy(alpha = 0.22f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Canvas(modifier = Modifier.size(64.dp)) {
                                    val path = Path().apply {
                                        moveTo(size.width * 0.22f, size.height * 0.52f)
                                        lineTo(size.width * 0.42f, size.height * 0.72f)
                                        lineTo(size.width * 0.78f, size.height * 0.30f)
                                    }
                                    drawPath(
                                        path = path,
                                        color = COLOR_TEAL,
                                        style = Stroke(width = 5.dp.toPx(), cap = StrokeCap.Round)
                                    )
                                }
                            }
                        }
                    }
                }

                Text(
                    text = statusText,
                    color = Color(0xFFE2E8F0),
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center
                )

                // Actions
                if (mode == MODE_VERIFY) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (!isFaceEnrolled) {
                            Button(
                                onClick = {
                                    mode = MODE_ENROLL
                                    enrollSamples.clear()
                                    sawEyesOpen = false
                                    sawBlink = false
                                    accentColor = COLOR_PURPLE
                                    statusText = "Giữ mặt trong khung và chớp mắt để đăng ký..."
                                    if (!hasCameraPermission) {
                                        cameraPermLauncher.launch(Manifest.permission.CAMERA)
                                    } else {
                                        startCameraIfReady()
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = COLOR_PURPLE),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Đăng ký", color = Color.White, fontSize = 12.sp)
                            }
                        } else {
                            OutlinedButton(
                                onClick = { showFingerprintPrompt() },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Vân tay", color = COLOR_TEAL, fontSize = 12.sp)
                            }
                        }
                        Button(
                            onClick = { completeAndFinish(false, "USER_PUBLIC") },
                            colors = ButtonDefaults.buttonColors(containerColor = COLOR_BLUE.copy(alpha = 0.22f)),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Khách", color = COLOR_BLUE, fontSize = 12.sp)
                        }
                    }
                    if (!isFaceEnrolled) {
                        TextButton(onClick = { showFingerprintPrompt() }) {
                            Text("Dùng vân tay (BiometricPrompt)", color = COLOR_TEAL, fontSize = 12.sp)
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { finish() },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Hủy", color = Color(0xFF94A3B8), fontSize = 12.sp)
                        }
                        if (!hasCameraPermission) {
                            Button(
                                onClick = { cameraPermLauncher.launch(Manifest.permission.CAMERA) },
                                colors = ButtonDefaults.buttonColors(containerColor = COLOR_BLUE),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Cấp quyền", color = Color(0xFF04101B), fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }
    }

    private fun startCameraIfReady() {
        val pv = previewView ?: return
        if (!hasCameraPermission) return
        val providerFuture = ProcessCameraProvider.getInstance(this)
        providerFuture.addListener({
            try {
                val cameraProvider = providerFuture.get()
                val preview = Preview.Builder().build().also {
                    it.setSurfaceProvider(pv.surfaceProvider)
                }
                val analysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                    .also { it.setAnalyzer(cameraExecutor, ::analyzeFrame) }

                cameraProvider.unbindAll()
                cameraProvider.bindToLifecycle(
                    this,
                    CameraSelector.DEFAULT_FRONT_CAMERA,
                    preview,
                    analysis
                )
            } catch (e: Exception) {
                Log.e(TAG, "Camera bind failed: ${e.message}")
                mainHandler.post {
                    accentColor = COLOR_RED
                    statusText = "Không mở được camera trước. Vui lòng dùng Vân tay."
                }
            }
        }, ContextCompat.getMainExecutor(this))
    }

    @OptIn(ExperimentalGetImage::class)
    private fun analyzeFrame(imageProxy: ImageProxy) {
        if (isFinishingSuccess) {
            imageProxy.close()
            return
        }
        val mediaImage = imageProxy.image
        if (mediaImage == null) {
            imageProxy.close()
            return
        }
        val rotation = imageProxy.imageInfo.rotationDegrees
        val inputImage = InputImage.fromMediaImage(mediaImage, rotation)
        val frameBitmap = if (faceEmbedder.isAvailable) {
            runCatching { extractRotatedBitmap(imageProxy, rotation) }.getOrNull()
        } else {
            null
        }
        faceDetector.process(inputImage)
            .addOnSuccessListener { faces ->
                val face = faces.firstOrNull()
                if (face == null) {
                    mainHandler.post {
                        if (!isFinishingSuccess) {
                            accentColor = COLOR_BLUE
                            statusText = "Đưa khuôn mặt vào khung tròn..."
                        }
                    }
                    return@addOnSuccessListener
                }

                val leftOpen = face.leftEyeOpenProbability ?: -1f
                val rightOpen = face.rightEyeOpenProbability ?: -1f
                val validEyeState = leftOpen >= 0f && rightOpen >= 0f
                val eyesOpen = validEyeState && leftOpen > 0.65f && rightOpen > 0.65f
                val eyesClosed = validEyeState && leftOpen < 0.30f && rightOpen < 0.30f

                if (eyesOpen && !sawBlink) sawEyesOpen = true
                if (sawEyesOpen && eyesClosed) {
                    sawBlink = true
                    mainHandler.post {
                        if (!isFinishingSuccess) {
                            accentColor = COLOR_PURPLE
                            statusText = "Đã phát hiện chớp mắt — đang xác minh..."
                        }
                    }
                }

                val onnxEmbedding = if (frameBitmap != null && faceEmbedder.isAvailable) {
                    faceEmbedder.extractEmbedding(frameBitmap, face.boundingBox)
                } else {
                    null
                }
                val descriptor: FloatArray
                val currentBackend: String
                if (onnxEmbedding != null) {
                    descriptor = onnxEmbedding
                    currentBackend = FaceEmbeddingStore.BACKEND_ONNX
                } else {
                    descriptor = FaceEmbeddingStore.extractDescriptor(face) ?: return@addOnSuccessListener
                    currentBackend = FaceEmbeddingStore.BACKEND_LANDMARK_12
                }

                if (mode == MODE_ENROLL) {
                    if (eyesOpen && enrollSamples.size < 5) {
                        enrollSamples.add(descriptor)
                        mainHandler.post {
                            statusText = "Đang lưu $targetOwnerLabel (${enrollSamples.size}/5) [$currentBackend]"
                        }
                    }
                    if (enrollSamples.size >= 5) {
                        val avg = averageNormalized(enrollSamples)
                        val saved = FaceEmbeddingStore.saveTemplate(
                            context = this,
                            ownerId = targetOwnerId,
                            embedding = avg,
                            backend = currentBackend,
                            label = targetOwnerLabel
                        )
                        isFinishingSuccess = true
                        mainHandler.post {
                            if (saved) {
                                accentColor = COLOR_TEAL
                                statusText = "Đăng ký $targetOwnerLabel thành công!"
                                mainHandler.postDelayed({ finish() }, 650L)
                            } else {
                                accentColor = COLOR_RED
                                statusText = "Lưu mẫu thất bại."
                                isFinishingSuccess = false
                            }
                        }
                    }
                } else {
                    val compatibleTemplates = savedTemplates.filter { it.backend == currentBackend }
                    if (compatibleTemplates.isEmpty()) {
                        mainHandler.post {
                            if (!isFinishingSuccess) {
                                accentColor = COLOR_ORANGE
                                statusText = "Mẫu đã lưu không tương thích ($currentBackend). Vui lòng quét lại hoặc dùng Vân tay."
                            }
                        }
                        return@addOnSuccessListener
                    }
                    val match = FaceEmbeddingStore.findBestMatch(
                        templates = compatibleTemplates,
                        queryEmbedding = descriptor,
                        queryBackend = currentBackend
                    ) ?: return@addOnSuccessListener
                    val score = match.score
                    if (score >= match.threshold && sawBlink && eyesOpen) {
                        isFinishingSuccess = true
                        mainHandler.post {
                            accentColor = COLOR_TEAL
                            statusText = "Xác thực ${match.label} thành công! (${String.format("%.0f", score * 100)}%)"
                            mainHandler.postDelayed({
                                completeAndFinish(
                                    verifiedOwner = true,
                                    method = "FACE_${currentBackend}_LIVENESS",
                                    ownerId = match.ownerId,
                                    ownerLabel = match.label
                                )
                            }, 350L)
                        }
                    } else if (score >= match.threshold && !sawBlink) {
                        mainHandler.post {
                            if (!isFinishingSuccess) {
                                accentColor = COLOR_ORANGE
                                statusText = "Khớp ${match.label} — vui lòng chớp mắt để xác nhận"
                            }
                        }
                    } else {
                        mainHandler.post {
                            if (!isFinishingSuccess) {
                                accentColor = COLOR_ORANGE
                                statusText = "Giữ mặt thẳng và đủ sáng (${String.format("%.0f", score * 100)}%)"
                            }
                        }
                    }
                }
            }
            .addOnCompleteListener {
                frameBitmap?.recycle()
                imageProxy.close()
            }
    }

    private fun showFingerprintPrompt() {
        val biometricManager = BiometricManager.from(this)
        val canAuth = biometricManager.canAuthenticate(
            BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL
        )
        if (canAuth != BiometricManager.BIOMETRIC_SUCCESS) {
            accentColor = COLOR_RED
            statusText = "Thiết bị chưa thiết lập vân tay/PIN."
            return
        }
        val executor = ContextCompat.getMainExecutor(this)
        val prompt = BiometricPrompt(
            this,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    isFinishingSuccess = true
                    accentColor = COLOR_TEAL
                    statusText = "Xác thực vân tay thành công!"
                    completeAndFinish(true, "BIOMETRIC_PROMPT")
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    accentColor = COLOR_ORANGE
                    statusText = "Vân tay: $errString"
                }
            }
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Xác minh danh tính J.A.R.V.I.S")
            .setSubtitle("Mở quyền truy cập hồ sơ cá nhân")
            .setAllowedAuthenticators(
                BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL
            )
            .build()
        prompt.authenticate(info)
    }

    private fun completeAndFinish(
        verifiedOwner: Boolean,
        method: String,
        ownerId: Int = 1,
        ownerLabel: String = FaceEmbeddingStore.defaultLabel(ownerId)
    ) {
        if (hasReportedResult) return
        hasReportedResult = true
        mainHandler.removeCallbacks(timeoutRunnable)
        val resultIntent = Intent(this, JarvisService::class.java).apply {
            action = JarvisService.ACTION_FACE_VERIFY_RESULT
            putExtra(JarvisService.EXTRA_FACE_VERIFIED, verifiedOwner)
            putExtra(JarvisService.EXTRA_FACE_METHOD, method)
            putExtra(JarvisService.EXTRA_FACE_DETECTED_MS, detectedMs)
            putExtra(JarvisService.EXTRA_FACE_OWNER_ID, ownerId.coerceIn(1, 2))
            putExtra(JarvisService.EXTRA_FACE_OWNER_LABEL, ownerLabel)
        }
        startService(resultIntent)
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }

    private fun extractRotatedBitmap(imageProxy: ImageProxy, rotationDegrees: Int): Bitmap {
        val raw = imageProxy.toBitmap()
        if (rotationDegrees == 0) return raw
        val matrix = Matrix().apply { postRotate(rotationDegrees.toFloat()) }
        val rotated = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
        if (rotated !== raw) raw.recycle()
        return rotated
    }

    private fun averageNormalized(list: List<FloatArray>): FloatArray {
        val dim = list.first().size
        val sum = FloatArray(dim)
        list.forEach { v ->
            for (i in 0 until dim) sum[i] += v[i]
        }
        var sq = 0f
        for (i in 0 until dim) {
            sum[i] /= list.size.toFloat()
            sq += sum[i] * sum[i]
        }
        val norm = kotlin.math.sqrt(sq)
        if (norm > 1e-6f) {
            for (i in 0 until dim) sum[i] /= norm
        }
        return sum
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(timeoutRunnable)
        if (mode == MODE_VERIFY && !hasReportedResult) {
            completeAndFinish(false, "DESTROYED_PUBLIC")
        }
        runCatching { faceDetector.close() }
        runCatching { faceEmbedder.close() }
        runCatching { cameraExecutor.shutdown() }
        super.onDestroy()
    }
}
