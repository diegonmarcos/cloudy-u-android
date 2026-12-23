package com.diegonmarcos.cloudsuperintel.specialists

import org.json.JSONObject
import org.json.JSONTokener
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * #2217 A3 the on-device e5-small tokenizer ([E5Tokenizer]) gives HF's ids, held without HF code to two files the C3 ML
 * Routing gateway proves are HF tokenizers 0.22.2's own output (tests/g4.rs): the startup canary
 * (data/e5-tokenizer-canary.json) and the parity digests of g4.rs parity_inputs (data/e5-tokenizer-parity-digest.json).
 * The copies in test/fixtures/c3ml, the fixed sample and this test's pinned tokenizer.json are kept equal to the
 * gateway's by test-superintel-c3ml-sync.sh. parity_inputs is ported here input for input (the same splitmix64 stream),
 * so the digests compare the same 525,141 texts: the fixed sample, every vocabulary piece as written and with U+2581 as
 * a space, 20,000 piece mixes, 5,000 random code-point strings, the special-token literals in context.
 *
 * The tokenizer.json is the gateway's pinned file (Hugging Face revision 761b726d, sha256 checked), downloaded once into
 * build/c3ml-test; an unreachable or different file is RED, never a skip.
 */
class SpecialistsE5TokenizerTest {
    companion object {
        /** The gateway's data/models.json e5-small tokenizer.json (url and sha256; test-superintel-c3ml-sync.sh C7). */
        const val TOKENIZER_URL = "https://huggingface.co/Xenova/multilingual-e5-small/resolve/761b726dd34fb83930e26aab4e9ac3899aa1fa78/tokenizer.json"
        const val TOKENIZER_SHA256 = "0b44a9d7b51c3c62626640cda0e2c2f70fdacdc25bbbd68038369d14ebdf4c39"
        /** The compact model's memory: about 10 MB (HF's trie was 251 MiB). A ratchet, not a target (the gateway's bound). */
        const val HEAP_BYTES_MAX = 16L * 1024 * 1024

        private val fixtures = File("../test/fixtures/c3ml")
        private val GROUPS = listOf("sample", "vocab", "mixes", "random", "special")

        private fun sha256(b: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

        /** The pinned tokenizer.json: the cached copy when its sha256 is right, else downloaded (3 tries). */
        val tokenizerBytes: ByteArray by lazy {
            val cache = File("build/c3ml-test/tokenizer.json")
            if (cache.isFile && sha256(cache.readBytes()) == TOKENIZER_SHA256) return@lazy cache.readBytes()
            var err: Throwable? = null
            for (attempt in 1..3) {
                try {
                    val c = URL(TOKENIZER_URL).openConnection() as HttpURLConnection
                    c.connectTimeout = 30_000; c.readTimeout = 120_000
                    c.instanceFollowRedirects = true
                    val b = c.inputStream.use { it.readBytes() }
                    val got = sha256(b)
                    if (got != TOKENIZER_SHA256) throw IllegalStateException("$TOKENIZER_URL is $got, not the pinned $TOKENIZER_SHA256")
                    cache.parentFile.mkdirs()
                    cache.writeBytes(b)
                    return@lazy b
                } catch (t: Throwable) {
                    err = t
                    Thread.sleep(3000L * attempt)
                }
            }
            throw AssertionError("the pinned e5-small tokenizer.json is unreachable: $TOKENIZER_URL ($err)", err)
        }

        val tokenizer: E5Tokenizer by lazy { E5Tokenizer.load(tokenizerBytes) }
        val digest: JSONObject by lazy { JSONObject(File(fixtures, "e5-tokenizer-parity-digest.json").readText()) }
        val inputs: Map<String, List<String>> by lazy { parityInputs(tokenizerBytes) }

        /** splitmix64, as tests/g4.rs Mix: a fixed stream, so the random strings are the gateway's. */
        private class Mix(private var s: Long) {
            fun next(): Long {
                s += 0x9E3779B97F4A7C15uL.toLong()
                var z = s
                z = (z xor (z ushr 30)) * 0xBF58476D1CE4E5B9uL.toLong()
                z = (z xor (z ushr 27)) * 0x94D049BB133111EBuL.toLong()
                return z xor (z ushr 31)
            }
            fun below(n: Long): Long = java.lang.Long.remainderUnsigned(next(), n)
        }

        /** tests/g4.rs parity_inputs, group by group in the gateway's order. */
        fun parityInputs(tokenizerJson: ByteArray): Map<String, List<String>> {
            val out = LinkedHashMap<String, List<String>>()
            // Rust's str::lines(): a final newline ends the last line, it does not start an empty one.
            val lines = File(fixtures, "e5-tokenizer-parity-sample.jsonl").readText().split('\n').let { if (it.last().isEmpty()) it.dropLast(1) else it }
            out["sample"] = lines.map { JSONTokener(it).nextValue() as String }
            val r = TokenizerJson.read(tokenizerJson)
            val pieces = (r.ends.indices).map { i -> val s = if (i == 0) 0 else r.ends[i - 1]; String(r.arena, s, r.ends[i] - s, Charsets.UTF_8) }
            assertEquals(250_002, pieces.size)
            out["vocab"] = pieces.flatMap { listOf(it, it.replace('\u2581', ' ')) }
            val seps = listOf("", " ", "  ", "\t", "\n", "\u3000")
            val m = Mix(2217)
            out["mixes"] = (0 until 20_000).map {
                val k = 1 + m.below(8)
                val sb = StringBuilder()
                for (j in 0 until k) {
                    sb.append(pieces[m.below(pieces.size.toLong()).toInt()])
                    sb.append(seps[m.below(seps.size.toLong()).toInt()])
                }
                sb.toString()
            }
            out["random"] = (0 until 5_000).map {
                val k = 1 + m.below(24)
                val sb = StringBuilder()
                for (j in 0 until k) {
                    val c = when (m.below(3)) {
                        0L -> 32 + m.below(0x2fffL - 32)
                        1L -> if (m.below(2) == 0L) 0x3000 + m.below(0xd7ffL - 0x3000) else 0xe000 + m.below(0xffefL - 0xe000)
                        else -> 0x10000 + m.below(0x1faffL - 0x10000)
                    }
                    sb.appendCodePoint(c.toInt())
                }
                sb.toString()
            }
            out["special"] = listOf("<s>", "</s>", "<pad>", "<unk>", "<mask>").flatMap { t -> listOf("before $t after", "$t$t x", "  $t  ") }
            return out
        }

        /** The group digest: sha256 over `id,id,...\n` per input, in order (the digest file's form). */
        fun groupDigest(t: E5Tokenizer, xs: List<String>): String {
            val md = MessageDigest.getInstance("SHA-256")
            for (x in xs) md.update((t.encode(x).joinToString(",") + "\n").toByteArray(Charsets.UTF_8))
            return md.digest().joinToString("") { "%02x".format(it) }
        }

        /** The first group whose digest is not HF's, or null when every group is HF's. */
        fun firstDifferentGroup(t: E5Tokenizer): String? =
            GROUPS.firstOrNull { g -> groupDigest(t, inputs.getValue(g)) != digest.getJSONObject("groups").getJSONObject(g).getString("ids_sha256") }

        private val fixtureCanary by lazy { E5Tokenizer.canary(File(fixtures, "e5-tokenizer-canary.json").readText()) }
    }

    @Test fun theDownloadedTokenizerIsThePinnedOneAndTheCanariesBelongToIt() {
        assertEquals(TOKENIZER_SHA256, sha256(tokenizerBytes))
        assertEquals(TOKENIZER_SHA256, fixtureCanary.first)
        assertEquals(TOKENIZER_SHA256, digest.getString("tokenizer_sha256"))
        assertEquals(TOKENIZER_SHA256, E5CanaryData.TOKENIZER_SHA256)
    }

    @Test fun theCanaryTheAppBakesIsTheGatewaysCanary() {
        val (sha, cases) = E5Tokenizer.canary(E5CanaryData.JSON)
        assertEquals(fixtureCanary.first, sha)
        assertEquals(fixtureCanary.second.size, cases.size)
        assertTrue("at least 20 canaries", cases.size >= 20)
        for ((a, b) in fixtureCanary.second.zip(cases)) {
            assertEquals(a.text, b.text)
            assertTrue("canary ${a.text}", a.ids.contentEquals(b.ids))
        }
    }

    @Test fun theCanariesGiveHfsIds() {
        assertEquals(Result.success(fixtureCanary.second.size), E5Tokenizer.selfCheck(tokenizer, fixtureCanary.second))
    }

    @Test fun theParityInputsAreTheGatewaysAndEveryGroupGivesHfsIds() {
        assertEquals(GROUPS, (0 until digest.getJSONArray("group_order").length()).map { digest.getJSONArray("group_order").getString(it) })
        for (g in GROUPS) assertEquals("group $g inputs", digest.getJSONObject("groups").getJSONObject(g).getInt("inputs"), inputs.getValue(g).size)
        assertEquals(122 + 500_004 + 20_000 + 5_000 + 15, inputs.values.sumOf { it.size })
        // The sample in full first, so a difference names its text.
        val want = digest.getJSONArray("sample_ids")
        val sample = inputs.getValue("sample")
        assertEquals(sample.size, want.length())
        for ((i, t) in sample.withIndex()) {
            val w = want.getJSONArray(i).let { a -> IntArray(a.length()) { a.getInt(it) } }
            val got = tokenizer.encode(t)
            if (!got.contentEquals(w)) fail("sample $i ${JSONObject.quote(t)}: HF ${w.toList()} ours ${got.toList()}")
        }
        for (g in GROUPS) {
            assertEquals("group $g: the ids differ from HF's", digest.getJSONObject("groups").getJSONObject(g).getString("ids_sha256"), groupDigest(tokenizer, inputs.getValue(g)))
        }
    }

    @Test fun everyMutantIsCaughtByTheDigestsAndByTheCanary() {
        val mutants = E5Tokenizer.Mutant.values().filter { it != E5Tokenizer.Mutant.NONE }
        assertEquals(5, mutants.size)
        for (m in mutants) {
            val t = E5Tokenizer.load(tokenizerBytes, m)
            assertTrue("mutant $m passed the parity digests: they do not test what they claim", firstDifferentGroup(t) != null)
            assertTrue("the canaries let mutant $m through", E5Tokenizer.selfCheck(t, fixtureCanary.second).isFailure)
        }
    }

    @Test fun theCompactModelStaysSmall() {
        assertEquals(250_002, tokenizer.vocabSize)
        val held = tokenizer.heapBytes
        assertTrue("the compact model holds $held bytes (ratchet $HEAP_BYTES_MAX)", held < HEAP_BYTES_MAX)
    }
}
