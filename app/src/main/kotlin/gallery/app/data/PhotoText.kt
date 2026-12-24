// Reads printed text in photos, on the phone itself (PaddleOCR, the model is in the app). It runs in a process of its
// own: its memory is given back a minute later, and an error in its native code can't close the gallery.
package gallery.app.data

import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.Process
import android.os.RemoteException
import android.system.Os
import android.util.Log
import com.equationl.ncnnandroidppocr.OCR
import com.equationl.ncnnandroidppocr.bean.Device
import com.equationl.ncnnandroidppocr.bean.DrawModel
import com.equationl.ncnnandroidppocr.bean.ImageSize
import com.equationl.ncnnandroidppocr.bean.ModelType
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

object PhotoText {
    // Enough for a page of a book; more takes much longer
    private const val LONGEST = 1600

    private var engine: OCR? = null

    @JvmStatic
    private external fun disableOcrParallel()

    // Only in the process of TextService. Null when it can't be read.
    fun read(context: Context, uri: Uri, mime: String): String? = try {
        val ocr = engine ?: start(context).also { engine = it }
        disableOcrParallel()
        val picture = if (mime == "image/jxl") readJxlBitmap(context, uri, LONGEST) else readBitmap(context, uri, LONGEST, mutable = true)
        val bitmap = if (picture.config == Bitmap.Config.ARGB_8888) picture else picture.copy(Bitmap.Config.ARGB_8888, false)
        ocr.detectBitmap(bitmap, DrawModel.None)?.text?.trim().orEmpty()
    } catch (e: Exception) {
        Log.w("Gallery", "The text can't be read", e)
        null
    } catch (e: LinkageError) {
        Log.w("Gallery", "The text recognition can't start", e)
        null
    }

    private fun start(context: Context): OCR {
        // Its thread library stops the process on some phones when it may use several threads
        Os.setenv("KMP_AFFINITY", "disabled", true)
        Os.setenv("OMP_PROC_BIND", "false", true)
        Os.setenv("OMP_NUM_THREADS", "1", true)
        System.loadLibrary("ocr-threads")
        val ocr = OCR()
        check(ocr.initModelFromAssert(context.assets, ModelType.Mobile, ImageSize.Size720, Device.CPU)) { "The model can't be loaded" }
        return ocr
    }
}

private const val READ = 1
private const val DONE = 2

class TextService : Service() {
    // One after the other: the engine is shared
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val end = Runnable { Process.killProcess(Process.myPid()) }

    private val inbox = Messenger(
        Handler(Looper.getMainLooper()) { message ->
            if (message.what != READ) return@Handler false
            val uri = Uri.parse(message.data.getString("uri"))
            val mime = message.data.getString("mime").orEmpty()
            val sender = message.replyTo
            main.removeCallbacks(end)
            worker.execute {
                val answer = Message.obtain(null, DONE).apply { data = Bundle().apply { putString("text", PhotoText.read(applicationContext, uri, mime)) } }
                try {
                    sender.send(answer)
                } catch (e: RemoteException) {
                    Log.w("Gallery", "Nobody waits for the text", e)
                }
                main.removeCallbacks(end)
                main.postDelayed(end, 60_000)
            }
            true
        },
    )

    override fun onBind(intent: Intent): IBinder = inbox.binder
}

// Null when it can't be read, empty when there is no text
suspend fun readText(context: Context, photo: Photo): String? = withContext(Dispatchers.Main) {
    withTimeoutOrNull(60_000) {
        suspendCancellableCoroutine { continuation ->
            var isOver = false
            lateinit var connection: ServiceConnection
            fun finish(text: String?) {
                if (isOver) return
                isOver = true
                context.unbindService(connection)
                if (continuation.isActive) continuation.resume(text)
            }
            connection = object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName, service: IBinder) {
                    val question = Message.obtain(null, READ)
                    question.data = Bundle().apply {
                        putString("uri", photo.uri.toString())
                        putString("mime", photo.mime)
                    }
                    question.replyTo = Messenger(
                        Handler(Looper.getMainLooper()) { answer ->
                            finish(answer.data.getString("text"))
                            true
                        },
                    )
                    try {
                        Messenger(service).send(question)
                    } catch (e: RemoteException) {
                        Log.w("Gallery", "The text recognition is gone", e)
                        finish(null)
                    }
                }

                override fun onServiceDisconnected(name: ComponentName) = finish(null)
            }
            continuation.invokeOnCancellation { Handler(Looper.getMainLooper()).post { finish(null) } }
            if (!context.bindService(Intent(context, TextService::class.java), connection, Context.BIND_AUTO_CREATE)) {
                finish(null)
            }
        }
    }
}
