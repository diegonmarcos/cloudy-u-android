package app.sterna.core.jmap

import okhttp3.Interceptor
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer
import okio.ForwardingSource
import okio.buffer

/**
 * #2064 step 7 (design B.9 "Counting"): every byte the JMAP client moves is reported to the run that asked for it. The
 * app binds [current] for a counted background run (a coroutine context element, so it follows the run across threads);
 * the Rust core's transport goes through this same client, so its bytes are counted with no change in Rust. Request
 * bytes are counted as sent, response bytes as read (a body read halfway counts halfway). Unbound: nothing is counted.
 */
object ByteCount {
    fun interface Sink {
        fun count(downBytes: Long, upBytes: Long)

        /** May the next request go out (the run's metered day budget, battery saver, no network)? Refused: the request
         *  fails before it leaves, like a lost link, and the caller keeps its cursor. */
        fun admit(): Boolean = true
    }

    /** The failure of a request the run's budget refused. */
    class Refused(message: String) : java.io.IOException(message)

    val current: ThreadLocal<Sink?> = ThreadLocal()

    /** A network interceptor: what really crossed the wire (after gzip, before inflation). */
    class Interceptor2064 : Interceptor {
        override fun intercept(chain: Interceptor.Chain): Response {
            val sink = current.get() ?: return chain.proceed(chain.request())
            if (!sink.admit()) throw Refused("background budget: request not sent")
            val up = chain.request().body?.contentLength()?.coerceAtLeast(0) ?: 0L
            if (up > 0) sink.count(0, up)
            val response = chain.proceed(chain.request())
            val body = response.body ?: return response
            val counted = object : ForwardingSource(body.source()) {
                override fun read(sink2: Buffer, byteCount: Long): Long {
                    val n = super.read(sink2, byteCount)
                    if (n > 0) sink.count(n, 0)
                    return n
                }
            }.buffer()
            return response.newBuilder().body(counted.asResponseBody(body.contentType(), body.contentLength())).build()
        }
    }
}
