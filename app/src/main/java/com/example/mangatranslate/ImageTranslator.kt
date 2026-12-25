package com.example.mangatranslate

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.widget.Toast
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions

object ResultStore { var bitmap: Bitmap? = null }

object ImageTranslator {
    fun translate(context: Context, source: Bitmap, onDone: (Bitmap) -> Unit) {
        val input = InputImage.fromBitmap(source, 0)
        val latin = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        val japanese = TextRecognition.getClient(JapaneseTextRecognizerOptions.Builder().build())

        // Executa os dois reconhecedores para localizar tanto inglês quanto japonês.
        latin.process(input).addOnSuccessListener { latinText ->
            japanese.process(input).addOnSuccessListener { japaneseText ->
                val blocks = (latinText.textBlocks + japaneseText.textBlocks)
                    .distinctBy { b -> b.boundingBox?.let { "${it.left}:${it.top}:${it.right}:${it.bottom}" } ?: b.text }
                translateBlocks(context, source, blocks, onDone)
            }.addOnFailureListener {
                translateBlocks(context, source, latinText.textBlocks, onDone)
            }
        }.addOnFailureListener {
            japanese.process(input).addOnSuccessListener { translateBlocks(context, source, it.textBlocks, onDone) }
                .addOnFailureListener { onDone(source) }
        }
    }

    private fun translateBlocks(context: Context, source: Bitmap, blocks: List<Text.TextBlock>, onDone: (Bitmap) -> Unit) {
        if (blocks.isEmpty()) {
            Toast.makeText(context, "Nenhum texto foi encontrado na imagem.", Toast.LENGTH_LONG).show()
            onDone(source)
            return
        }
        val output = source.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(output)
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; style = Paint.Style.FILL }
        val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textAlign = Paint.Align.CENTER
            typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL)
        }

        val optionsEn = TranslatorOptions.Builder()
            .setSourceLanguage(TranslateLanguage.ENGLISH)
            .setTargetLanguage(TranslateLanguage.PORTUGUESE).build()
        val optionsJa = TranslatorOptions.Builder()
            .setSourceLanguage(TranslateLanguage.JAPANESE)
            .setTargetLanguage(TranslateLanguage.PORTUGUESE).build()
        val enTranslator = Translation.getClient(optionsEn)
        val jaTranslator = Translation.getClient(optionsJa)

        val work = blocks.toMutableList()
        val results = mutableListOf<Pair<Text.TextBlock, String>>()
        var remaining = work.size

        fun finishOne(block: Text.TextBlock, translated: String) {
            results.add(block to translated)
            remaining--
            if (remaining == 0) {
                results.forEach { (item, text) ->
                    val box = item.boundingBox ?: return@forEach
                    val rect = RectF(box.left.toFloat(), box.top.toFloat(), box.right.toFloat(), box.bottom.toFloat())
                    val pad = (rect.height() * 0.10f).coerceAtLeast(3f)
                    rect.inset(-pad, -pad)
                    canvas.drawRoundRect(rect, 4f, 4f, fill)
                    val maxWidth = rect.width() - 8f
                    var size = (rect.height() / 2.2f).coerceIn(10f, 30f)
                    ink.textSize = size
                    while (ink.measureText(text) > maxWidth && size > 8f) {
                        size -= 1f
                        ink.textSize = size
                    }
                    val lines = wrap(text, ink, maxWidth)
                    val lineHeight = size * 1.15f
                    val totalHeight = lines.size * lineHeight
                    var y = rect.centerY() - totalHeight / 2f + size
                    lines.take(4).forEach { line ->
                        canvas.drawText(line, rect.centerX(), y, ink)
                        y += lineHeight
                    }
                }
                onDone(output)
            }
        }

        blocks.forEach { block ->
            val text = block.text.trim()
            val looksJapanese = text.any { it.code in 0x3040..0x30FF || it.code in 0x4E00..0x9FFF }
            val translator = if (looksJapanese) jaTranslator else enTranslator
            translator.downloadModelIfNeeded()
                .addOnSuccessListener {
                    translator.translate(text)
                        .addOnSuccessListener { finishOne(block, it) }
                        .addOnFailureListener { finishOne(block, text) }
                }
                .addOnFailureListener { finishOne(block, text) }
        }
    }

    private fun wrap(text: String, paint: Paint, maxWidth: Float): List<String> {
        val words = text.replace("\n", " ").split(Regex("\\s+"))
        val lines = mutableListOf<String>()
        var line = ""
        for (word in words) {
            val candidate = if (line.isEmpty()) word else "$line $word"
            if (paint.measureText(candidate) <= maxWidth || line.isEmpty()) line = candidate
            else { lines.add(line); line = word }
        }
        if (line.isNotEmpty()) lines.add(line)
        return lines
    }
}
