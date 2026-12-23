package com.diegonmarcos.cloudsuperintel.specialists

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.io.Closeable
import java.io.File
import java.nio.LongBuffer

/**
 * #2217 A3 e5-small on the phone (nlp/embed, model local/e5-small): the C3 ML Routing gateway's embedder
 * (src/models.rs E5), step for step, over onnxruntime-android, so a vector made here is the gateway's vector.
 *  - the tokenizer is [E5Tokenizer] (HF's pipeline, held to HF by SpecialistsE5TokenizerTest), and the gateway's canary
 *    ([E5CanaryData]) runs at every load BEFORE the ONNX session is built: a tokenizer.json that is not the canary's
 *    (sha256) or that gives other ids is refused (fail closed, as the gateway's tokenizer_self_check);
 *  - ONE text per run: the INT8 model quantises activations over the whole batch, so a batched vector moves with its
 *    companions; one text per run keeps a text's vector the same alone or in a backfill;
 *  - each text's ids are cut at [maxTokens] (the gateway's runtime.gateway.models.max_tokens, 512): the cut drops the
 *    tail ids, `</s>` included, exactly as run_ids does; token_type_ids are all 0;
 *  - mean pooling over the attention mask, then L2 normalisation (the e5 recipe), in float32 in the gateway's order;
 *  - the session options are the gateway's declared memory options: CPU arena off, memory pattern off, prepacking off,
 *    graph optimisation at its highest level, [threads] intra-op threads (intra_threads 2).
 * The inputs are used as given: e5 expects "query: " or "passage: " prefixes, which the caller chooses.
 */
class E5Embedder private constructor(
    private val env: OrtEnvironment,
    private val session: OrtSession,
    val tokenizer: E5Tokenizer,
    private val inputNames: List<String>,
    val maxTokens: Int,
) : Closeable, SpecialistsCore.TextEmbedder {
    /** The vectors of [texts] (one inference each) and the tokens fed (after the cut). */
    override fun embed(texts: List<String>): Pair<List<FloatArray>, Int> {
        val out = ArrayList<FloatArray>(texts.size)
        var tokens = 0
        for (t in texts) {
            val (v, n) = runIds(listOf(tokenizer.encode(t)))
            tokens += n
            out.add(v[0])
        }
        return out to tokens
    }

    /** Vectors for already tokenised inputs (each cut to [maxTokens]), batched as given. */
    fun runIds(enc: List<IntArray>): Pair<List<FloatArray>, Int> {
        val x = inputs(enc, maxTokens)
        val shape = longArrayOf(x.batch.toLong(), x.seq.toLong())
        val tensors = LinkedHashMap<String, OnnxTensor>()
        return try {
            for (n in inputNames) {
                val data = when (n) {
                    "input_ids" -> x.ids
                    "attention_mask" -> x.mask
                    "token_type_ids" -> LongArray(x.batch * x.seq)
                    else -> throw IllegalStateException("unexpected model input $n")
                }
                tensors[n] = OnnxTensor.createTensor(env, LongBuffer.wrap(data), shape)
            }
            session.run(tensors).use { r ->
                val o = r.get(OUTPUT).orElseThrow { IllegalStateException("the model has no $OUTPUT output") } as OnnxTensor
                val dims = o.info.shape
                check(dims.size == 3 && dims[0] == x.batch.toLong() && dims[1] == x.seq.toLong()) { "unexpected output shape ${dims.toList()}" }
                val fb = o.floatBuffer
                val data = FloatArray(fb.remaining()).also { fb.get(it) }
                pool(data, x.batch, x.seq, dims[2].toInt(), x.mask) to x.tokens
            }
        } finally {
            tensors.values.forEach { it.close() }
        }
    }

    override fun close() {
        session.close()
    }

    /** The model inputs of one batch: ids and mask laid out [batch, seq], seq = the longest cut input (at least 1). */
    class Inputs(val batch: Int, val seq: Int, val ids: LongArray, val mask: LongArray, val tokens: Int)

    companion object {
        /** The gateway's runtime.gateway.models.max_tokens. */
        const val MAX_TOKENS = 512
        /** The gateway's runtime.gateway.models.intra_threads. */
        const val THREADS = 2
        const val DIMENSIONS = 384
        private const val OUTPUT = "last_hidden_state"

        /** run_ids' layout: each input cut to [maxTokens], zero-padded to the longest; the tokens counted after the cut. */
        fun inputs(enc: List<IntArray>, maxTokens: Int): Inputs {
            val b = enc.size
            val seq = maxOf(1, enc.maxOfOrNull { minOf(it.size, maxTokens) } ?: 1)
            val ids = LongArray(b * seq)
            val mask = LongArray(b * seq)
            var tokens = 0
            for ((i, e) in enc.withIndex()) {
                val n = minOf(e.size, maxTokens)
                tokens += n
                for (j in 0 until n) {
                    ids[i * seq + j] = e[j].toLong()
                    mask[i * seq + j] = 1
                }
            }
            return Inputs(b, seq, ids, mask, tokens)
        }

        /** Mean pooling over the mask, then L2 normalisation, in float32 and in the gateway's order (norm floored at 1e-12). */
        fun pool(data: FloatArray, b: Int, seq: Int, h: Int, mask: LongArray): List<FloatArray> {
            require(data.size == b * seq * h) { "hidden state of ${data.size} floats is not $b x $seq x $h" }
            val out = ArrayList<FloatArray>(b)
            for (i in 0 until b) {
                val acc = FloatArray(h)
                var n = 0f
                for (j in 0 until seq) {
                    if (mask[i * seq + j] == 1L) {
                        n += 1f
                        val row = (i * seq + j) * h
                        for (k in 0 until h) acc[k] += data[row + k]
                    }
                }
                val d = maxOf(n, 1f)
                for (k in 0 until h) acc[k] /= d
                var ss = 0f
                for (v in acc) ss += v * v
                val norm = maxOf(kotlin.math.sqrt(ss), 1e-12f)
                for (k in 0 until h) acc[k] /= norm
                out.add(acc)
            }
            return out
        }

        /**
         * The checked tokenizer of [dir]/tokenizer.json: the canary's own file (sha256), and the canary's ids for its
         * texts. Anything else throws: e5-small is refused, never served with a tokenizer that disagrees.
         */
        fun checkedTokenizer(dir: File, canaryJson: String = E5CanaryData.JSON): E5Tokenizer {
            val (sha, cases) = E5Tokenizer.canary(canaryJson)
            val f = File(dir, "tokenizer.json")
            val got = SpecialistsCore.sha256(f)
            check(got == sha) { "tokenizer self-check failed: tokenizer.json is $got, the canary belongs to $sha; e5-small is refused" }
            val t = E5Tokenizer.load(f)
            E5Tokenizer.selfCheck(t, cases).getOrThrow()
            return t
        }

        /** Load e5-small from [dir] (model.onnx and tokenizer.json, as the installer put them). The tokenizer is checked first. */
        fun load(dir: File, maxTokens: Int = MAX_TOKENS, threads: Int = THREADS): E5Embedder {
            val tokenizer = checkedTokenizer(dir)
            val env = OrtEnvironment.getEnvironment()
            val opts = OrtSession.SessionOptions().apply {
                setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
                setIntraOpNumThreads(maxOf(1, threads))
                setCPUArenaAllocator(false)
                setMemoryPatternOptimization(false)
                addConfigEntry("session.disable_prepacking", "1")
            }
            val session = opts.use { env.createSession(File(dir, "model.onnx").absolutePath, it) }
            return E5Embedder(env, session, tokenizer, session.inputNames.toList(), maxTokens)
        }
    }
}
