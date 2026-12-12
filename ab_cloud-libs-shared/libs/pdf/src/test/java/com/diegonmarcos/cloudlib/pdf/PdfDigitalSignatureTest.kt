package com.diegonmarcos.cloudlib.pdf

import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.cert.X509Certificate
import java.util.Calendar
import java.util.Date
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** #2059 digital-ID signing and validation on a generated self-signed identity: sign, read back, tamper, append, expire. */
class PdfDigitalSignatureTest {
    private val pwd = "s3cret".toCharArray()

    private fun identity(cn: String = "Ada Lovelace", from: Date = Date(System.currentTimeMillis() - 86_400_000L), to: Date = Date(System.currentTimeMillis() + 86_400_000L * 365)): PdfDigitalSignature.Identity {
        val kp = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val name = X500Name("CN=$cn")
        val holder = JcaX509v3CertificateBuilder(name, BigInteger.valueOf(System.nanoTime()), from, to, name, kp.public)
            .build(JcaContentSignerBuilder("SHA256withRSA").build(kp.private))
        val cert: X509Certificate = JcaX509CertificateConverter().getCertificate(holder)
        return PdfDigitalSignature.Identity(kp.private, listOf(cert))
    }

    private fun p12(id: PdfDigitalSignature.Identity): ByteArray {
        val ks = KeyStore.getInstance("PKCS12", BouncyCastleProvider())
        ks.load(null, null)
        ks.setKeyEntry("id", id.key, pwd, id.chain.toTypedArray())
        return ByteArrayOutputStream().also { ks.store(it, pwd) }.toByteArray()
    }

    private val pdf get() = PdfEditSession.blank(listOf(200f to 300f))

    @Test fun `a signed PDF verifies as intact, whole, in date and self-signed`() {
        val signed = PdfDigitalSignature.sign(pdf, identity(), reason = "approved")
        val c = PdfDigitalSignature.verify(signed).single()
        assertEquals("Ada Lovelace", c.signer)
        assertTrue("signature arithmetic", c.intact)
        assertTrue("covers the whole file", c.coversWholeFile)
        assertTrue(c.certificateInDate)
        assertTrue(c.selfSigned)
        assertEquals("approved", c.reason)
        assertEquals("ETSI.CAdES.detached", c.subFilter)
        assertNotNull(c.signedAt)
        assertEquals(null, c.problem)
        assertEquals(listOf(PdfSignatureChecks.Line.Intact, PdfSignatureChecks.Line.SelfSigned), PdfSignatureChecks.lines(c))
    }

    @Test fun `the original bytes are kept, the signature is an incremental update`() {
        val original = pdf
        val signed = PdfDigitalSignature.sign(original, identity())
        assertTrue(signed.size > original.size)
        assertTrue("every earlier byte is untouched", signed.copyOf(original.size).contentEquals(original))
        PdfEditSession.open(signed).use { assertEquals(1, it.pageCount) }
    }

    @Test fun `changing a signed byte breaks the signature`() {
        val signed = PdfDigitalSignature.sign(pdf, identity())
        val range = PdfDigitalSignature.verify(signed).single()
        assertTrue(range.intact)
        // The first bytes sit inside the signed range: flip one inside the header comment line's version digit.
        val bad = signed.copyOf()
        val at = String(bad, Charsets.ISO_8859_1).indexOf("%PDF-1.") + 7
        bad[at] = if (bad[at] == '4'.code.toByte()) '5'.code.toByte() else '4'.code.toByte()
        val c = PdfDigitalSignature.verify(bad).single()
        assertFalse(c.intact)
        assertTrue(PdfSignatureChecks.lines(c).contains(PdfSignatureChecks.Line.Broken))
    }

    @Test fun `bytes appended after signing are reported while the signature stays valid`() {
        val signed = PdfDigitalSignature.sign(pdf, identity())
        val appended = signed + "\n% extra\n".toByteArray()
        val c = PdfDigitalSignature.verify(appended).single()
        assertTrue(c.intact)
        assertFalse(c.coversWholeFile)
        assertTrue(PdfSignatureChecks.lines(c).contains(PdfSignatureChecks.Line.Appended))
    }

    @Test fun `a certificate out of date at signing time is reported`() {
        val old = identity(from = Date(0), to = Date(86_400_000L * 365))
        val c = PdfDigitalSignature.verify(PdfDigitalSignature.sign(pdf, old)).single()
        assertTrue(c.intact)
        // signing time is "now", far outside the 1970 validity window
        assertFalse(c.certificateInDate)
        assertTrue(PdfSignatureChecks.lines(c).contains(PdfSignatureChecks.Line.Expired))
    }

    @Test fun `a second signature keeps the first valid`() {
        val first = PdfDigitalSignature.sign(pdf, identity("First"))
        val both = PdfDigitalSignature.sign(first, identity("Second"))
        val checks = PdfDigitalSignature.verify(both)
        assertEquals(listOf("First", "Second"), checks.map { it.signer })
        assertTrue(checks.all { it.intact })
        assertFalse("the first no longer reaches the end of the file", checks[0].coversWholeFile)
        assertTrue(checks[1].coversWholeFile)
    }

    @Test fun `a PDF without signatures has none`() {
        assertEquals(emptyList<PdfSignatureInfo>(), PdfDigitalSignature.verify(pdf))
    }

    @Test fun `a PKCS12 file loads with its password and fails with another`() {
        val id = identity("Grace")
        val file = p12(id)
        val loaded = PdfDigitalSignature.loadIdentity(file, pwd)
        assertEquals("Grace", loaded.signer)
        val c = PdfDigitalSignature.verify(PdfDigitalSignature.sign(pdf, loaded)).single()
        assertTrue(c.intact)
        try {
            PdfDigitalSignature.loadIdentity(file, "wrong".toCharArray())
            fail("a wrong password must not load")
        } catch (_: Exception) { }
    }

    @Test fun `an unreadable signature is reported with its problem, not as valid`() {
        val c = PdfSignatureInfo("", null, "", false, true, false, false, "x", problem = "garbage")
        assertEquals(listOf(PdfSignatureChecks.Line.Unreadable), PdfSignatureChecks.lines(c))
    }

    @Test fun `the algorithm follows the key type`() {
        assertEquals("SHA256withRSA", PdfDigitalSignature.algorithm(identity().key))
        val ec = KeyPairGenerator.getInstance("EC").apply { initialize(256) }.generateKeyPair().private
        assertEquals("SHA256withECDSA", PdfDigitalSignature.algorithm(ec))
    }

    @Test fun `a signing time is carried into the file`() {
        val at = Calendar.getInstance().apply { set(2026, Calendar.MARCH, 1, 12, 0, 0) }
        val c = PdfDigitalSignature.verify(PdfDigitalSignature.sign(pdf, identity(), now = at)).single()
        assertEquals(at.timeInMillis / 1000, c.signedAt!!.time / 1000)
    }
}
