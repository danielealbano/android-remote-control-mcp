@file:Suppress("TooManyFunctions")

package com.danielealbano.androidremotecontrolmcp.services.camera

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Log
import android.util.Size
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FileDescriptorOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.core.content.ContextCompat
import com.danielealbano.androidremotecontrolmcp.data.model.CameraInfo
import com.danielealbano.androidremotecontrolmcp.data.model.Limit
import com.danielealbano.androidremotecontrolmcp.data.model.PhotoResolution
import com.danielealbano.androidremotecontrolmcp.data.model.ScreenshotData
import com.danielealbano.androidremotecontrolmcp.data.model.VideoResolution
import com.danielealbano.androidremotecontrolmcp.data.repository.SettingsRepository
import com.danielealbano.androidremotecontrolmcp.mcp.McpToolException
import com.danielealbano.androidremotecontrolmcp.services.screencapture.ScreenshotEncoder
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.util.concurrent.Executor
import javax.inject.Inject
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.roundToInt

/**
 * CameraX-based implementation of [CameraProvider].
 *
 * Uses [ProcessCameraProvider] for camera access, [ImageCapture] for photos,
 * [VideoCapture] with [Recorder] for video, and [MediaMetadataRetriever]
 * for thumbnail extraction.
 *
 * All camera operations are serialized via [Mutex] with timeout to prevent
 * concurrent camera access and indefinite blocking.
 */
@Suppress("LargeClass", "TooGenericExceptionCaught", "SwallowedException")
class CameraProviderImpl
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val screenshotEncoder: ScreenshotEncoder,
        private val settingsRepository: SettingsRepository,
    ) : CameraProvider {
        private val cameraMutex = Mutex()
        private val mainExecutor: Executor = ContextCompat.getMainExecutor(context)

        // ─────────────────────────────────────────────────────────────────────
        // Permission checks
        // ─────────────────────────────────────────────────────────────────────

        override fun isCameraPermissionGranted(): Boolean =
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.CAMERA,
            ) == PackageManager.PERMISSION_GRANTED

        override fun isMicrophonePermissionGranted(): Boolean =
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO,
            ) == PackageManager.PERMISSION_GRANTED

        // ─────────────────────────────────────────────────────────────────────
        // Camera enumeration
        // ─────────────────────────────────────────────────────────────────────

        @androidx.camera.camera2.interop.ExperimentalCamera2Interop
        override suspend fun listCameras(): List<CameraInfo> {
            requireCameraPermission()
            val provider = acquireCameraProviderOrNull() ?: return emptyList()
            return provider.availableCameraInfos.map { cameraInfo ->
                val camera2Info = Camera2CameraInfo.from(cameraInfo)
                val cameraId = camera2Info.cameraId
                val lensFacing =
                    camera2Info.getCameraCharacteristic(
                        CameraCharacteristics.LENS_FACING,
                    )
                val facing =
                    when (lensFacing) {
                        CameraCharacteristics.LENS_FACING_FRONT -> "front"
                        CameraCharacteristics.LENS_FACING_BACK -> "back"
                        CameraCharacteristics.LENS_FACING_EXTERNAL -> "external"
                        else -> "unknown"
                    }
                val hasFlash = cameraInfo.hasFlashUnit()
                val videoCapabilities = Recorder.getVideoCapabilities(cameraInfo)
                val supportsVideo =
                    videoCapabilities
                        .getSupportedQualities(
                            androidx.camera.core.DynamicRange.SDR,
                        ).isNotEmpty()

                CameraInfo(
                    cameraId = cameraId,
                    facing = facing,
                    hasFlash = hasFlash,
                    supportsPhoto = true,
                    supportsVideo = supportsVideo,
                )
            }
        }

        @androidx.camera.camera2.interop.ExperimentalCamera2Interop
        override suspend fun listPhotoResolutions(cameraId: String): List<PhotoResolution> {
            requireCameraPermission()
            val provider = getCameraProvider()
            val cameraInfo = findCameraInfo(provider, cameraId)
            val camera2Info = Camera2CameraInfo.from(cameraInfo)
            val streamConfigMap =
                camera2Info.getCameraCharacteristic(
                    CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP,
                ) ?: throw McpToolException.ActionFailed(
                    "Could not query stream configuration for camera '$cameraId'",
                )

            val outputSizes =
                streamConfigMap.getOutputSizes(ImageFormat.JPEG)
                    ?: return emptyList()

            return outputSizes
                .map { size ->
                    val mp = (size.width.toLong() * size.height.toLong()) / MEGAPIXEL_DIVISOR
                    val megapixels = (mp * MEGAPIXEL_ROUNDING).roundToInt() / MEGAPIXEL_ROUNDING
                    PhotoResolution(
                        width = size.width,
                        height = size.height,
                        megapixels = megapixels,
                        aspectRatio = computeAspectRatio(size.width, size.height),
                    )
                }.sortedByDescending { it.megapixels }
        }

        @androidx.camera.camera2.interop.ExperimentalCamera2Interop
        override suspend fun listVideoResolutions(cameraId: String): List<VideoResolution> {
            requireCameraPermission()
            val provider = getCameraProvider()
            val cameraInfo = findCameraInfo(provider, cameraId)
            val videoCapabilities = Recorder.getVideoCapabilities(cameraInfo)
            val supportedQualities =
                videoCapabilities.getSupportedQualities(
                    androidx.camera.core.DynamicRange.SDR,
                )

            return supportedQualities
                .mapNotNull { quality ->
                    val size = qualityToSize(quality) ?: return@mapNotNull null
                    VideoResolution(
                        width = size.width,
                        height = size.height,
                        aspectRatio = computeAspectRatio(size.width, size.height),
                        qualityLabel = qualityToLabel(quality),
                    )
                }.sortedByDescending { it.width }
        }

        // ─────────────────────────────────────────────────────────────────────
        // Photo capture (inline base64)
        // ─────────────────────────────────────────────────────────────────────

        @Suppress("CyclomaticComplexMethod")
        @androidx.camera.camera2.interop.ExperimentalCamera2Interop
        override suspend fun takePhoto(
            cameraId: String,
            width: Int?,
            height: Int?,
            quality: Int,
            flashMode: String,
        ): ScreenshotData {
            requireCameraPermission()

            val limits = settingsRepository.getServerConfig().limits
            val cappedWidth =
                width?.let { w -> limits.limit(Limit.CAMERA_INLINE_WIDTH)?.let { w.coerceAtMost(it) } ?: w }
            val cappedHeight =
                height?.let { h -> limits.limit(Limit.CAMERA_INLINE_HEIGHT)?.let { h.coerceAtMost(it) } ?: h }

            return withTimeout(CameraProvider.PHOTO_OPERATION_TIMEOUT_MS) {
                cameraMutex.withLock {
                    val lifecycleOwner = ServiceLifecycleOwner()
                    try {
                        withContext(Dispatchers.Main) {
                            val provider = getCameraProvider()
                            val selector = buildCameraSelector(provider, cameraId)
                            val imageCapture =
                                buildImageCapture(
                                    cappedWidth,
                                    cappedHeight,
                                    flashMode,
                                )

                            provider.unbindAll()
                            provider.bindToLifecycle(lifecycleOwner, selector, imageCapture)
                            lifecycleOwner.start()

                            delay(CAMERA_WARMUP_MS)

                            val imageProxy = captureImage(imageCapture)
                            try {
                                val bitmap = imageProxyToBitmap(imageProxy)
                                try {
                                    withContext(Dispatchers.Default) {
                                        screenshotEncoder.bitmapToScreenshotData(
                                            bitmap,
                                            quality,
                                        )
                                    }
                                } finally {
                                    bitmap.recycle()
                                }
                            } finally {
                                imageProxy.close()
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        mapCameraFailure(e, "Photo capture")
                    } finally {
                        withContext(NonCancellable + Dispatchers.Main) {
                            lifecycleOwner.stop()
                        }
                    }
                }
            }
        }

        // ─────────────────────────────────────────────────────────────────────
        // Photo capture (save to URI)
        // ─────────────────────────────────────────────────────────────────────

        @Suppress("CyclomaticComplexMethod")
        @androidx.camera.camera2.interop.ExperimentalCamera2Interop
        override suspend fun savePhoto(
            cameraId: String,
            outputUri: Uri,
            width: Int?,
            height: Int?,
            quality: Int,
            flashMode: String,
        ): Long {
            requireCameraPermission()

            return withTimeout(CameraProvider.PHOTO_OPERATION_TIMEOUT_MS) {
                cameraMutex.withLock {
                    val lifecycleOwner = ServiceLifecycleOwner()
                    try {
                        val imageCapture =
                            withContext(Dispatchers.Main) {
                                val provider = getCameraProvider()
                                val selector = buildCameraSelector(provider, cameraId)
                                val capture =
                                    buildImageCapture(width, height, flashMode, quality)

                                provider.unbindAll()
                                provider.bindToLifecycle(
                                    lifecycleOwner,
                                    selector,
                                    capture,
                                )
                                lifecycleOwner.start()
                                capture
                            }

                        delay(CAMERA_WARMUP_MS)

                        withContext(Dispatchers.IO) {
                            var outputStream: java.io.OutputStream? = null
                            try {
                                outputStream =
                                    context.contentResolver.openOutputStream(outputUri)
                                        ?: throw McpToolException.ActionFailed(
                                            "Failed to open output URI for writing",
                                        )
                                val outputOptions =
                                    ImageCapture.OutputFileOptions
                                        .Builder(outputStream)
                                        .build()
                                saveImageToStream(imageCapture, outputOptions)
                            } finally {
                                outputStream?.close()
                            }
                        }

                        getFileSize(outputUri)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        mapCameraFailure(e, "Photo save")
                    } finally {
                        withContext(NonCancellable + Dispatchers.Main) {
                            lifecycleOwner.stop()
                        }
                    }
                }
            }
        }

        // ─────────────────────────────────────────────────────────────────────
        // Video recording (save to URI)
        // ─────────────────────────────────────────────────────────────────────

        @Suppress("LongMethod", "CyclomaticComplexMethod")
        @androidx.camera.camera2.interop.ExperimentalCamera2Interop
        override suspend fun saveVideo(
            cameraId: String,
            outputUri: Uri,
            durationSeconds: Int,
            width: Int?,
            height: Int?,
            audio: Boolean,
            flashMode: String,
        ): VideoRecordingResult {
            requireCameraPermission()
            validateVideoParams(audio, durationSeconds, settingsRepository.getServerConfig().limits)

            val timeoutMs =
                CameraProvider.VIDEO_OPERATION_BASE_TIMEOUT_MS +
                    durationSeconds * MILLIS_PER_SECOND

            return withTimeout(timeoutMs) {
                cameraMutex.withLock {
                    val lifecycleOwner = ServiceLifecycleOwner()
                    var pfd: android.os.ParcelFileDescriptor? = null
                    try {
                        val recordingResult =
                            withContext(Dispatchers.Main) {
                                val provider = getCameraProvider()
                                val selector = buildCameraSelector(provider, cameraId)

                                val qualitySelector = buildVideoQualitySelector(width, height)
                                val recorder =
                                    Recorder
                                        .Builder()
                                        .setQualitySelector(qualitySelector)
                                        .build()
                                val videoCapture = VideoCapture.withOutput(recorder)

                                provider.unbindAll()
                                val camera =
                                    provider.bindToLifecycle(
                                        lifecycleOwner,
                                        selector,
                                        videoCapture,
                                    )
                                lifecycleOwner.start()

                                if (flashMode == "on" || flashMode == "auto") {
                                    camera.cameraControl.enableTorch(true)
                                }

                                val openedPfd =
                                    context.contentResolver.openFileDescriptor(outputUri, "w")
                                        ?: throw McpToolException.ActionFailed(
                                            "Failed to open output URI for video recording",
                                        )
                                pfd = openedPfd

                                val outputOptions =
                                    FileDescriptorOutputOptions
                                        .Builder(openedPfd)
                                        .build()

                                val pendingRecording =
                                    if (audio) {
                                        @Suppress("MissingPermission")
                                        recorder
                                            .prepareRecording(context, outputOptions)
                                            .withAudioEnabled()
                                    } else {
                                        recorder.prepareRecording(context, outputOptions)
                                    }

                                val startTimeMs = System.currentTimeMillis()
                                val finalizeDeferred = CompletableDeferred<Unit>()

                                val recording =
                                    pendingRecording.start(mainExecutor) { event ->
                                        if (event is VideoRecordEvent.Finalize) {
                                            val error = event.error
                                            if (error != VideoRecordEvent.Finalize.ERROR_NONE) {
                                                Log.w(
                                                    TAG,
                                                    "Video recording finalized with error: $error",
                                                )
                                                finalizeDeferred.completeExceptionally(
                                                    McpToolException.ActionFailed(
                                                        "Video recording finalized with error " +
                                                            "code: $error",
                                                    ),
                                                )
                                            } else {
                                                Log.d(
                                                    TAG,
                                                    "Video recording finalized successfully",
                                                )
                                                finalizeDeferred.complete(Unit)
                                            }
                                        }
                                    }

                                delay(durationSeconds * MILLIS_PER_SECOND)
                                recording.stop()

                                val actualDurationMs = System.currentTimeMillis() - startTimeMs

                                if (flashMode == "on" || flashMode == "auto") {
                                    camera.cameraControl.enableTorch(false)
                                }

                                // Wait for CameraX to fully finalize the recording
                                // (flush buffers, write metadata) before accessing the
                                // file for size and thumbnail extraction.
                                finalizeDeferred.await()

                                actualDurationMs
                            }

                        pfd?.close()
                        pfd = null

                        val fileSize = getFileSize(outputUri)
                        val thumbnail = extractVideoThumbnail(outputUri)

                        VideoRecordingResult(
                            fileSizeBytes = fileSize,
                            durationMs = recordingResult,
                            thumbnailData = thumbnail.data,
                            thumbnailWidth = thumbnail.width,
                            thumbnailHeight = thumbnail.height,
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        mapCameraFailure(e, "Video recording")
                    } finally {
                        pfd?.close()
                        withContext(NonCancellable + Dispatchers.Main) {
                            lifecycleOwner.stop()
                        }
                    }
                }
            }
        }

        // ─────────────────────────────────────────────────────────────────────
        // Private helpers
        // ─────────────────────────────────────────────────────────────────────

        private fun requireCameraPermission() {
            if (!isCameraPermissionGranted()) {
                throw McpToolException.PermissionDenied(
                    "CAMERA permission not granted. Please grant camera permission in the app.",
                )
            }
        }

        /**
         * Validates the parameters of a video-recording request.
         *
         * @throws McpToolException.PermissionDenied if [audio] is requested without the mic permission.
         * @throws McpToolException.InvalidParams if [durationSeconds] is out of the allowed range.
         */
        private fun validateVideoParams(
            audio: Boolean,
            durationSeconds: Int,
            limits: com.danielealbano.androidremotecontrolmcp.data.model.LimitsConfig,
        ) {
            if (audio && !isMicrophonePermissionGranted()) {
                throw McpToolException.PermissionDenied(
                    "RECORD_AUDIO permission not granted. Required for video recording with audio.",
                )
            }
            val maxDuration = limits.limit(Limit.CAMERA_VIDEO_SECONDS)
            if (durationSeconds < 1 || (maxDuration != null && durationSeconds > maxDuration)) {
                val range = maxDuration?.let { "between 1 and $it" } ?: "1 or more"
                throw McpToolException.InvalidParams(
                    "Duration must be $range seconds, got: $durationSeconds",
                )
            }
        }

        /**
         * Rethrows an [McpToolException] unchanged and wraps any other failure as an
         * [McpToolException.ActionFailed] describing the failed [action]. Never returns normally,
         * so it can terminate a `catch` block in place of an inline `throw`.
         */
        private fun mapCameraFailure(
            e: Exception,
            action: String,
        ): Nothing =
            throw if (e is McpToolException) {
                e
            } else {
                McpToolException.ActionFailed("$action failed: ${e.message ?: "Unknown error"}")
            }

        /**
         * Cheap camera-presence probe via [CameraManager], used to avoid CameraX initialization
         * entirely on camera-less devices.
         *
         * CameraX 1.6+ (CameraPipe stack) constructs a fresh pipe component — including new
         * threads — on every failed-init retry when no camera is present, and those threads are
         * never reclaimed. Repeated [ProcessCameraProvider.getInstance] attempts on a camera-less
         * device (e.g., redroid in E2E) then exhaust the process/container thread limit
         * (`pthread_create failed: Try again`), crashing the app. Querying
         * [CameraManager.getCameraIdList] is a single lightweight binder call with no CameraX
         * involvement, so guarding on it prevents the leak.
         *
         * Returns `true` when the query itself fails, so a transient [CameraManager] error defers
         * to CameraX init for the definitive answer instead of hiding real cameras.
         */
        private fun hasSystemCameras(): Boolean =
            try {
                val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
                cameraManager.cameraIdList.isNotEmpty()
            } catch (e: Exception) {
                Log.w(TAG, "CameraManager camera-id query failed, deferring to CameraX init", e)
                true
            }

        /**
         * Acquires the [ProcessCameraProvider] for enumeration, or `null` when the device has no
         * cameras (per [hasSystemCameras]) or CameraX initialization fails.
         */
        private suspend fun acquireCameraProviderOrNull(): ProcessCameraProvider? {
            if (!hasSystemCameras()) {
                Log.i(TAG, "No cameras reported by CameraManager, returning empty camera list")
                return null
            }
            return try {
                getCameraProvider()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Camera provider unavailable, returning empty camera list", e)
                null
            }
        }

        private suspend fun getCameraProvider(): ProcessCameraProvider {
            // Guard ALL camera paths (photo/video/resolutions), not just listCameras — see
            // hasSystemCameras for why CameraX init must be avoided on camera-less devices.
            if (!hasSystemCameras()) {
                throw McpToolException.ActionFailed("No cameras available on this device")
            }
            return suspendCancellableCoroutine { continuation ->
                val future = ProcessCameraProvider.getInstance(context)
                continuation.invokeOnCancellation { future.cancel(true) }
                future.addListener(
                    {
                        if (continuation.isActive) {
                            try {
                                continuation.resume(future.get())
                            } catch (e: Exception) {
                                continuation.resumeWithException(e)
                            }
                        }
                    },
                    mainExecutor,
                )
            }
        }

        @androidx.camera.camera2.interop.ExperimentalCamera2Interop
        private fun findCameraInfo(
            provider: ProcessCameraProvider,
            cameraId: String,
        ): androidx.camera.core.CameraInfo {
            for (cameraInfo in provider.availableCameraInfos) {
                val camera2Info = Camera2CameraInfo.from(cameraInfo)
                if (camera2Info.cameraId == cameraId) {
                    return cameraInfo
                }
            }
            throw McpToolException.ActionFailed("Camera not found: '$cameraId'")
        }

        @androidx.camera.camera2.interop.ExperimentalCamera2Interop
        private fun buildCameraSelector(
            provider: ProcessCameraProvider,
            cameraId: String,
        ): CameraSelector {
            val cameraInfo = findCameraInfo(provider, cameraId)
            val camera2Info = Camera2CameraInfo.from(cameraInfo)
            val lensFacing =
                camera2Info.getCameraCharacteristic(
                    CameraCharacteristics.LENS_FACING,
                )

            val selectorFacing =
                when (lensFacing) {
                    CameraCharacteristics.LENS_FACING_FRONT -> CameraSelector.LENS_FACING_FRONT
                    CameraCharacteristics.LENS_FACING_BACK -> CameraSelector.LENS_FACING_BACK
                    else -> CameraSelector.LENS_FACING_BACK
                }

            return CameraSelector
                .Builder()
                .requireLensFacing(selectorFacing)
                .addCameraFilter { cameraInfos ->
                    cameraInfos.filter { info ->
                        Camera2CameraInfo.from(info).cameraId == cameraId
                    }
                }.build()
        }

        private fun buildImageCapture(
            width: Int?,
            height: Int?,
            flashMode: String,
            jpegQuality: Int? = null,
        ): ImageCapture {
            val targetWidth = width ?: CameraProvider.DEFAULT_RESOLUTION_WIDTH
            val targetHeight = height ?: CameraProvider.DEFAULT_RESOLUTION_HEIGHT

            val resolutionStrategy =
                ResolutionStrategy(
                    Size(targetWidth, targetHeight),
                    ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER,
                )
            val resolutionSelector =
                ResolutionSelector
                    .Builder()
                    .setResolutionStrategy(resolutionStrategy)
                    .build()

            val captureFlashMode =
                when (flashMode) {
                    "off" -> ImageCapture.FLASH_MODE_OFF
                    "on" -> ImageCapture.FLASH_MODE_ON
                    "auto" -> ImageCapture.FLASH_MODE_AUTO
                    else -> ImageCapture.FLASH_MODE_AUTO
                }

            val builder =
                ImageCapture
                    .Builder()
                    .setResolutionSelector(resolutionSelector)
                    .setFlashMode(captureFlashMode)
            if (jpegQuality != null) {
                builder.setJpegQuality(jpegQuality)
            }
            return builder.build()
        }

        @Suppress("UnusedParameter")
        private fun buildVideoQualitySelector(
            width: Int?,
            height: Int?,
        ): QualitySelector {
            val targetHeight = height ?: CameraProvider.DEFAULT_RESOLUTION_HEIGHT
            val quality =
                when {
                    targetHeight >= UHD_HEIGHT -> Quality.UHD
                    targetHeight >= FHD_HEIGHT -> Quality.FHD
                    targetHeight >= HD_HEIGHT -> Quality.HD
                    else -> Quality.SD
                }
            return QualitySelector.from(
                quality,
                androidx.camera.video.FallbackStrategy
                    .higherQualityOrLowerThan(quality),
            )
        }

        private suspend fun captureImage(imageCapture: ImageCapture): ImageProxy =
            suspendCancellableCoroutine { continuation ->
                imageCapture.takePicture(
                    mainExecutor,
                    object : ImageCapture.OnImageCapturedCallback() {
                        override fun onCaptureSuccess(image: ImageProxy) {
                            if (continuation.isActive) {
                                continuation.resume(image)
                            } else {
                                image.close()
                            }
                        }

                        override fun onError(exception: ImageCaptureException) {
                            if (continuation.isActive) {
                                continuation.resumeWithException(
                                    McpToolException.ActionFailed(
                                        "Image capture failed: ${exception.message}",
                                    ),
                                )
                            }
                        }
                    },
                )
            }

        private suspend fun saveImageToStream(
            imageCapture: ImageCapture,
            outputOptions: ImageCapture.OutputFileOptions,
        ) {
            suspendCancellableCoroutine<Unit> { continuation ->
                imageCapture.takePicture(
                    outputOptions,
                    mainExecutor,
                    object : ImageCapture.OnImageSavedCallback {
                        override fun onImageSaved(results: ImageCapture.OutputFileResults) {
                            if (continuation.isActive) {
                                continuation.resume(Unit)
                            }
                        }

                        override fun onError(exception: ImageCaptureException) {
                            if (continuation.isActive) {
                                continuation.resumeWithException(
                                    McpToolException.ActionFailed(
                                        "Image save failed: ${exception.message}",
                                    ),
                                )
                            }
                        }
                    },
                )
            }
        }

        private fun imageProxyToBitmap(imageProxy: ImageProxy): Bitmap {
            val buffer = imageProxy.planes[0].buffer
            val bytes = ByteArray(buffer.remaining())
            buffer.get(bytes)
            return android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                ?: throw McpToolException.ActionFailed("Failed to decode captured image to bitmap")
        }

        private fun getFileSize(uri: Uri): Long =
            context.contentResolver
                .openFileDescriptor(uri, "r")
                ?.use { it.statSize }
                ?: 0L

        @Suppress("TooGenericExceptionCaught", "NestedBlockDepth", "ThrowsCount")
        private fun extractVideoThumbnail(uri: Uri): ScreenshotData {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, uri)
                val frame =
                    retriever.getFrameAtTime(0)
                        ?: throw McpToolException.ActionFailed(
                            "Failed to extract video thumbnail",
                        )
                try {
                    val resized =
                        screenshotEncoder.resizeBitmapProportional(
                            frame,
                            THUMBNAIL_MAX_WIDTH,
                            null,
                        )
                    try {
                        return screenshotEncoder.bitmapToScreenshotData(
                            resized,
                            THUMBNAIL_QUALITY,
                        )
                    } finally {
                        if (resized !== frame) {
                            resized.recycle()
                        }
                    }
                } finally {
                    frame.recycle()
                }
            } catch (e: McpToolException) {
                throw e
            } catch (e: Exception) {
                throw McpToolException.ActionFailed(
                    "Failed to extract video thumbnail: ${e.message ?: "Unknown error"}",
                )
            } finally {
                retriever.close()
            }
        }

        private fun computeAspectRatio(
            width: Int,
            height: Int,
        ): String {
            val gcd = gcd(width, height)
            return "${width / gcd}:${height / gcd}"
        }

        private fun gcd(
            a: Int,
            b: Int,
        ): Int = if (b == 0) a else gcd(b, a % b)

        private fun qualityToSize(quality: Quality): Size? =
            when (quality) {
                Quality.UHD -> Size(UHD_WIDTH, UHD_HEIGHT)
                Quality.FHD -> Size(FHD_WIDTH, FHD_HEIGHT)
                Quality.HD -> Size(HD_WIDTH, HD_HEIGHT)
                Quality.SD -> Size(SD_WIDTH, SD_HEIGHT)
                else -> null
            }

        private fun qualityToLabel(quality: Quality): String =
            when (quality) {
                Quality.UHD -> "UHD"
                Quality.FHD -> "FHD"
                Quality.HD -> "HD"
                Quality.SD -> "SD"
                else -> "Unknown"
            }

        companion object {
            private const val TAG = "MCP:CameraProvider"
            private const val CAMERA_WARMUP_MS = 2_000L
            private const val MEGAPIXEL_DIVISOR = 1_000_000.0
            private const val MEGAPIXEL_ROUNDING = 10.0
            private const val MILLIS_PER_SECOND = 1000L
            private const val THUMBNAIL_MAX_WIDTH = 720
            private const val THUMBNAIL_QUALITY = 80
            private const val UHD_WIDTH = 3840
            private const val UHD_HEIGHT = 2160
            private const val FHD_WIDTH = 1920
            private const val FHD_HEIGHT = 1080
            private const val HD_WIDTH = 1280
            private const val HD_HEIGHT = 720
            private const val SD_WIDTH = 720
            private const val SD_HEIGHT = 480
        }
    }
