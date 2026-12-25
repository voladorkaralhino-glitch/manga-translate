package com.example.mangatranslate

import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import android.view.Gravity
import android.graphics.BitmapFactory

class MainActivity : AppCompatActivity() {
    private val pickImage = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        uri?.let { openImage(it) }
    }
    private val screenCapture = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK && result.data != null) {
            val svc = Intent(this, LiveTranslateService::class.java).apply {
                action = LiveTranslateService.ACTION_START
                putExtra(LiveTranslateService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(LiveTranslateService.EXTRA_DATA, result.data)
            }
            androidx.core.content.ContextCompat.startForegroundService(this, svc)
            Toast.makeText(this, "Tradução ao vivo iniciada. Abra seu mangá.", Toast.LENGTH_LONG).show()
        } else {
            Toast.makeText(this, "A captura de tela não foi autorizada.", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(28, 32, 28, 32)
            setBackgroundColor(0xFF171321.toInt())
        }
        val title = TextView(this).apply {
            text = "MangaTranslate"
            textSize = 30f
            setTextColor(0xFFFFFFFF.toInt())
            gravity = Gravity.CENTER
        }
        val subtitle = TextView(this).apply {
            text = "Tradução contínua: inglês e japonês → português"
            textSize = 15f
            setTextColor(0xFFD7D0E8.toInt())
            gravity = Gravity.CENTER
            setPadding(0, 12, 0, 26)
        }
        val live = button("Iniciar tradução em tempo real") { startLiveMode() }
        val stop = button("Parar tradução ao vivo") {
            stopService(Intent(this, LiveTranslateService::class.java))
            Toast.makeText(this, "Tradução ao vivo parada.", Toast.LENGTH_SHORT).show()
        }
        val gallery = button("Traduzir imagem da galeria") { pickImage.launch("image/*") }
        val note = TextView(this).apply {
            text = "No modo ao vivo, o Android mostrará uma confirmação de compartilhamento de tela. O processamento é feito periodicamente para poupar bateria."
            textSize = 13f
            setTextColor(0xFFB9B1C9.toInt())
            gravity = Gravity.CENTER
            setPadding(8, 22, 8, 0)
        }
        root.addView(title); root.addView(subtitle)
        root.addView(live, LinearLayout.LayoutParams(-1, 58).apply { bottomMargin = 10 })
        root.addView(stop, LinearLayout.LayoutParams(-1, 54).apply { bottomMargin = 10 })
        root.addView(gallery, LinearLayout.LayoutParams(-1, 54))
        root.addView(note)
        setContentView(root)
    }

    private fun startLiveMode() {
        if (!Settings.canDrawOverlays(this)) {
            val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
            overlayPermission.launch(intent)
            return
        }
        requestScreenCapture()
    }

    private val overlayPermission = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (Settings.canDrawOverlays(this)) requestScreenCapture()
        else Toast.makeText(this, "Permita a sobreposição para mostrar a tradução sobre outros apps.", Toast.LENGTH_LONG).show()
    }

    private fun requestScreenCapture() {
        val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        screenCapture.launch(manager.createScreenCaptureIntent())
    }

    private fun button(label: String, action: () -> Unit) = Button(this).apply {
        text = label; isAllCaps = false; textSize = 14f
        setOnClickListener { action() }
    }

    private fun openImage(uri: Uri) {
        try {
            val bitmap = contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
            if (bitmap == null) {
                Toast.makeText(this, "Não foi possível abrir essa imagem.", Toast.LENGTH_SHORT).show()
                return
            }
            ImageTranslator.translate(this, bitmap) { translated ->
                runOnUiThread {
                    ResultStore.bitmap = translated
                    startActivity(Intent(this, ResultActivity::class.java))
                }
            }
        } catch (e: Exception) {
            Toast.makeText(this, "Erro ao carregar imagem: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }
}
