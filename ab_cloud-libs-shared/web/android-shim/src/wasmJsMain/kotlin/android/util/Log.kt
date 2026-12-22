package android.util

/** #2216 S3 android.util.Log for the browser: the console, with Android's "<level>/<tag>: msg" shape. */
@JsFun("(level, line) => { const c = console; (level === 'E' ? c.error : level === 'W' ? c.warn : level === 'I' ? c.info : c.log)(line); }")
private external fun consoleLine(level: String, line: String)

object Log {
    const val VERBOSE = 2; const val DEBUG = 3; const val INFO = 4; const val WARN = 5; const val ERROR = 6; const val ASSERT = 7

    private fun out(level: String, tag: String?, msg: String?, tr: Throwable?): Int {
        val line = "$level/${tag.orEmpty()}: ${msg.orEmpty()}" + (tr?.let { "\n" + it.stackTraceToString() } ?: "")
        consoleLine(level, line); return line.length
    }

    fun v(tag: String?, msg: String): Int = out("V", tag, msg, null)
    fun v(tag: String?, msg: String?, tr: Throwable?): Int = out("V", tag, msg, tr)
    fun d(tag: String?, msg: String): Int = out("D", tag, msg, null)
    fun d(tag: String?, msg: String?, tr: Throwable?): Int = out("D", tag, msg, tr)
    fun i(tag: String?, msg: String): Int = out("I", tag, msg, null)
    fun i(tag: String?, msg: String?, tr: Throwable?): Int = out("I", tag, msg, tr)
    fun w(tag: String?, msg: String): Int = out("W", tag, msg, null)
    fun w(tag: String?, msg: String?, tr: Throwable?): Int = out("W", tag, msg, tr)
    fun w(tag: String?, tr: Throwable?): Int = out("W", tag, null, tr)
    fun e(tag: String?, msg: String): Int = out("E", tag, msg, null)
    fun e(tag: String?, msg: String?, tr: Throwable?): Int = out("E", tag, msg, tr)
    fun wtf(tag: String?, msg: String?): Int = out("E", tag, msg, null)
    fun isLoggable(tag: String?, level: Int): Boolean = level >= INFO
    fun getStackTraceString(tr: Throwable?): String = tr?.stackTraceToString().orEmpty()
}
