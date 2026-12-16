package com.savegram.app.data.log

import android.util.Log
import com.savegram.app.BuildConfig
import java.io.File
import java.time.LocalDateTime

/** Optional debug log the user can switch on and send with a bug report. Never holds cookies or signed URLs. */
object AppLog {
    private const val MAX_BYTES = 1_000_000L
    private val SECRET = Regex(
        """(?i)((?:\b(?:xs|fr|sb|mid|rur|datr|c_user|ds_user_id|ig_did)|(?:session|csrf|token|sid|uid|auth|sig|verify|password|cookie)[\w-]*)["']?\s*[=:]\s*["']?)[^\s;&"',}]+""",
    )
    private val QUERY = Regex("""(https?://[^\s?"']+)\?[^\s"']*""")

    @Volatile var enabled = false
    @Volatile private var file: File? = null

    fun init(dir: File) {
        file = File(dir.apply { mkdirs() }, "debug.log")
    }

    fun file(): File? = file?.takeIf { it.exists() }

    fun clear() {
        synchronized(this) { file?.delete() }
    }

    fun d(tag: String, message: String, error: Throwable? = null) {
        if (!enabled) return
        val line = redact("${LocalDateTime.now()} $tag: $message" + (error?.let { " | ${it.javaClass.simpleName}: ${it.message}" } ?: ""))
        if (BuildConfig.DEBUG) Log.d("SaveGram", line)
        synchronized(this) {
            val target = file ?: return
            runCatching {
                if (target.length() > MAX_BYTES) target.delete()
                target.appendText(line + "\n")
            }
        }
    }

    fun redact(text: String): String = text.replace(QUERY, "$1?…").replace(SECRET, "$1***")
}
