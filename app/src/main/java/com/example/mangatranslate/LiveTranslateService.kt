package com.example.mangatranslate

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.WindowManager
import android.widget.FrameLayout
import android.view.View
import androidx.core.app.NotificationCompat
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import java.util.concurrent.atomic.AtomicBoolean

class LiveTranslateService : Service() {
    companion object {
        const val ACTION_START = "com.example.mangatranslate.START"
        const val ACTION_STOP = "com.example.mangatranslate.STOP"
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_DATA = "result_data"
        private const val CHANNEL_ID = "manga_live_translation"
        private const val NOTIFICATION_ID = 41
    }

    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var overlay: TranslationOverlay? = null
    private var windowManager: WindowManager? = null
    private var worker: Handler? = null
    private var workerThread: HandlerThread? = null
    private var width = 0
    private var height = 0
    private var density = 1
    private val processing = AtomicBoolean(false)
    private var lastFrameHash = 0
    private val latinRecognizer: TextRecognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }
    private val japaneseRecognizer: TextRecognizer by lazy {
        TextRecognition.getClient(JapaneseTextRecognizerOptions.Builder().build())
    }
    private val enTranslator: Translator by lazy {
        Translation.getClient(TranslatorOptions.Builder()
            .setSourceLanguage(TranslateLanguage.ENGLISH)
            .setTargetLanguage(TranslateLanguage.PORTUGUESE).build())
    }
    private val jaTranslator: Translator by lazy {
        Translation.getClient(TranslatorOptions.Builder()
            .setSourceLanguage(TranslateLanguage.JAPANESE)
            .setTargetLanguage(TranslateLanguage.PORTUGUESE).build())
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_START) {
            startForeground(NOTIFICATION_ID, notification())
            val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0)
            @Suppress("DEPRECATION")
            val data: Intent? = if (Build.VERSION.SDK_INT >= 33) {
                intent.getParcelableExtra(EXTRA_DATA, Intent::class.java)
            } else {
                intent.getParcelableExtra(EXTRA_DATA)
            }
            if (data != null) startCapture(resultCode, data)
        }
        return START_NOT_STICKY
    }

    private fun notification(): Notification {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(NotificationChannel(
                CHANNEL_ID, "Tradução ao vivo", NotificationManager.IMPORTANCE_LOW
            ))
        }
        val stopIntent = Intent(this, LiveTranslateService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPendingIntent = android.app.PendingIntent.getService(
            this,
            42,
            stopIntent,
            android.app.PendingIntent.FLAG_UPDATE_CURRENT or
                (if (Build.VERSION.SDK_INT >= 23) android.app.PendingIntent.FLAG_IMMUTABLE else 0)
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("MangaTranslate está sendo usado")
            .setContentText("Tradução de tela ativa • Inglês/Japonês → Português")
            .setSmallIcon(android.R.drawable.ic_menu_search)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(android.R.drawable.ic_media_pause, "Parar tradução", stopPendingIntent)
            .build()
    }

    private fun startCapture(resultCode: Int, data: Intent) {
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        (getSystemService(WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(metrics)
        width = metrics.widthPixels
        height = metrics.heightPixels
        density = metrics.densityDpi

        workerThread = HandlerThread("MangaTranslateCapture").also { it.start() }
        worker = Handler(workerThread!!.looper)
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        overlay = TranslationOverlay(this, width, height)
        val overlayParams = WindowManager.LayoutParams(
            width, height,
            if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START }
        try { windowManager?.addView(overlay, overlayParams) } catch (_: Exception) {}

        imageReader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
        val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        projection = manager.getMediaProjection(resultCode, data)
        projection?.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() { stopSelf() }
        }, worker)
        virtualDisplay = projection?.createVirtualDisplay(
            "MangaTranslateDisplay", width, height, density,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader?.surface, null, worker
        )
        worker?.postDelayed(captureLoop, 1200)
    }

    private val captureLoop = object : Runnable {
        override fun run() {
            if (processing.compareAndSet(false, true)) {
                val image = try { imageReader?.acquireLatestImage() } catch (_: Exception) { null }
                if (image != null) {
                    val bitmap = imageToBitmap(image)
                    image.close()
                    if (bitmap != null) {
                        val hash = bitmapHash(bitmap)
                        if (hash != lastFrameHash) {
                            lastFrameHash = hash
                            analyze(bitmap)
                        } else processing.set(false)
                    } else processing.set(false)
                } else processing.set(false)
            }
            worker?.postDelayed(this, 1800)
        }
    }

    private fun imageToBitmap(image: Image): Bitmap? {
        val plane = image.planes.firstOrNull() ?: return null
        val buffer = plane.buffer
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        val rowPadding = rowStride - pixelStride * width
        val padded = Bitmap.createBitmap(
            width + rowPadding / pixelStride, height, Bitmap.Config.ARGB_8888
        )
        padded.copyPixelsFromBuffer(buffer)
        val cropped = Bitmap.createBitmap(padded, 0, 0, width, height)
        padded.recycle()
        return cropped
    }

    private fun bitmapHash(bitmap: Bitmap): Int {
        // Pequena amostra para evitar OCR repetido em frames idênticos.
        var hash = 1
        val sx = (bitmap.width / 12).coerceAtLeast(1)
        val sy = (bitmap.height / 12).coerceAtLeast(1)
        for (y in 0 until bitmap.height step sy) {
            for (x in 0 until bitmap.width step sx) hash = 31 * hash + bitmap.getPixel(x, y)
        }
        return hash
    }

    private fun analyze(bitmap: Bitmap) {
        val input = InputImage.fromBitmap(bitmap, 0)
        latinRecognizer.process(input).addOnSuccessListener { latin ->
            japaneseRecognizer.process(input).addOnSuccessListener { japanese ->
                val combined = (latin.textBlocks + japanese.textBlocks)
                    .distinctBy { it.boundingBox?.let { b -> "${b.left}:${b.top}:${b.right}:${b.bottom}" } ?: it.text }
                translateBlocks(combined)
            }.addOnFailureListener { translateBlocks(latin.textBlocks) }
        }.addOnFailureListener { processing.set(false) }
    }

    private fun translateBlocks(blocks: List<Text.TextBlock>) {
        if (blocks.isEmpty()) {
            overlay?.post { overlay?.setTranslations(emptyList()) }
            processing.set(false)
            return
        }
        val translated = ArrayList<OverlayText>()
        var pending = blocks.size
        blocks.forEach { block ->
            val box = block.boundingBox
            if (box == null) {
                pending--
                if (pending == 0) finishOverlay(translated)
                return@forEach
            }
            val japanese = block.text.any {
                it.code in 0x3040..0x30FF || it.code in 0x4E00..0x9FFF
            }
            val translator = if (japanese) jaTranslator else enTranslator
            translator.downloadModelIfNeeded().addOnSuccessListener {
                translator.translate(block.text).addOnSuccessListener { result ->
                    translated.add(OverlayText(box.left, box.top, box.right, box.bottom, result))
                    pending--
                    if (pending == 0) finishOverlay(translated)
                }.addOnFailureListener {
                    translated.add(OverlayText(box.left, box.top, box.right, box.bottom, block.text))
                    pending--
                    if (pending == 0) finishOverlay(translated)
                }
            }.addOnFailureListener {
                translated.add(OverlayText(box.left, box.top, box.right, box.bottom, block.text))
                pending--
                if (pending == 0) finishOverlay(translated)
            }
        }
    }

    private fun finishOverlay(items: List<OverlayText>) {
        overlay?.post { overlay?.setTranslations(items) }
        processing.set(false)
    }

    override fun onDestroy() {
        worker?.removeCallbacksAndMessages(null)
        try { overlay?.let { windowManager?.removeView(it) } } catch (_: Exception) {}
        virtualDisplay?.release()
        imageReader?.close()
        projection?.stop()
        workerThread?.quitSafely()
        try { latinRecognizer.close(); japaneseRecognizer.close(); enTranslator.close(); jaTranslator.close() } catch (_: Exception) {}
        super.onDestroy()
    }
}

data class OverlayText(val left: Int, val top: Int, val right: Int, val bottom: Int, val text: String)

class TranslationOverlay(context: Context, private val screenW: Int, private val screenH: Int) : View(context) {
    private var entries: List<OverlayText> = emptyList()
    private val background = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; style = Paint.Style.FILL }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK
        textAlign = Paint.Align.CENTER
        typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL)
    }

    fun setTranslations(items: List<OverlayText>) {
        entries = items
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        entries.forEach { item ->
            val rect = RectF(item.left.toFloat(), item.top.toFloat(), item.right.toFloat(), item.bottom.toFloat())
            val pad = (rect.height() * 0.12f).coerceAtLeast(3f)
            rect.inset(-pad, -pad)
            canvas.drawRoundRect(rect, 4f, 4f, background)
            var size = (rect.height() / 2.3f).coerceIn(10f, 28f)
            textPaint.textSize = size
            val maxWidth = (rect.width() - 8f).coerceAtLeast(20f)
            while (textPaint.measureText(item.text) > maxWidth && size > 8f) {
                size -= 1f; textPaint.textSize = size
            }
            val lines = wrap(item.text, maxWidth).take(4)
            val lineHeight = size * 1.12f
            var y = rect.centerY() - (lines.size * lineHeight) / 2f + size
            lines.forEach { canvas.drawText(it, rect.centerX(), y, textPaint); y += lineHeight }
        }
    }

    private fun wrap(text: String, maxWidth: Float): List<String> {
        val words = text.replace("\n", " ").split(Regex("\\s+"))
        val lines = mutableListOf<String>()
        var line = ""
        for (word in words) {
            val candidate = if (line.isEmpty()) word else "$line $word"
            if (textPaint.measureText(candidate) <= maxWidth || line.isEmpty()) line = candidate
            else { lines.add(line); line = word }
        }
        if (line.isNotEmpty()) lines.add(line)
        return lines
    }
}
