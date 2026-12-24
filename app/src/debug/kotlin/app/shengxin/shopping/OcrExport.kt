package app.shengxin.shopping

import android.app.Activity
import android.app.Instrumentation
import android.os.Bundle
import app.shengxin.shopping.share.OcrEngine
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject

// Stage images in files/ocr via run-as, then run am instrument -w app.shengxin.shopping/.OcrExport.
// Read the JSON files back via run-as. No shared storage permissions needed.
class OcrExport : Instrumentation() {
    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        start()
    }

    override fun onStart() {
        val engine = OcrEngine(targetContext)
        val images = targetContext.filesDir.resolve("ocr").listFiles().orEmpty()
            .filter { it.extension.lowercase() in setOf("png", "jpg", "jpeg") }
        require(images.isNotEmpty()) { "No images in files/ocr" }
        runBlocking {
            for (image in images) {
                val rows = JSONArray()
                for (line in engine.recognizeFile(image.path)) {
                    rows.put(JSONObject().put("text", line.text)
                        .put("left", line.left).put("top", line.top)
                        .put("right", line.right).put("bottom", line.bottom))
                }
                image.resolveSibling("${image.nameWithoutExtension}.json").writeText(rows.toString())
            }
        }
        finish(Activity.RESULT_OK, Bundle().apply { putInt("exported", images.size) })
    }
}
