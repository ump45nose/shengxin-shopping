package app.shengxin.shopping.share

import android.content.Context
import android.graphics.Rect
import android.net.Uri
import app.shengxin.core.OcrLine
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.File

data class OcrRawLine(
    val text: String,
    val boundingBox: Rect?,
)

fun mapRawLinesToOcrLines(rawLines: List<OcrRawLine>): List<OcrLine> {
    var fallbackTop = 0
    return rawLines.mapNotNull { raw ->
        val cleaned = raw.text.trim()
        if (cleaned.isEmpty()) return@mapNotNull null
        val box = raw.boundingBox
        if (box != null) {
            OcrLine(
                text = cleaned,
                left = box.left,
                top = box.top,
                right = box.right,
                bottom = box.bottom,
            )
        } else {
            val top = fallbackTop
            fallbackTop += 32
            OcrLine(
                text = cleaned,
                left = 0,
                top = top,
                right = 200,
                bottom = top + 20,
            )
        }
    }
}

fun Text.toOcrLines(): List<OcrLine> = mapRawLinesToOcrLines(
    textBlocks.flatMap { block ->
        block.lines.map { line ->
            OcrRawLine(
                text = line.text,
                boundingBox = line.boundingBox ?: block.boundingBox,
            )
        }
    }
)

class OcrEngine(private val context: Context) {
    private val recognizer by lazy {
        TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
    }

    suspend fun recognizeFile(path: String): List<OcrLine> = withContext(Dispatchers.IO) {
        val file = File(path)
        if (!file.exists()) return@withContext emptyList()
        val input = InputImage.fromFilePath(context, Uri.fromFile(file))
        val result = recognizer.process(input).await()
        result.toOcrLines()
    }
}
