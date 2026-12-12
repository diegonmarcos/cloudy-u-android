package com.diegonmarcos.cloudlib.pdf

import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDDocument
import java.math.BigInteger
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.cert.X509Certificate
import java.util.Date
import org.bouncycastle.asn1.ASN1ObjectIdentifier
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.asn1.x509.ExtendedKeyUsage
import org.bouncycastle.asn1.x509.Extension
import org.bouncycastle.asn1.x509.KeyPurposeId
import org.bouncycastle.asn1.x509.BasicConstraints
import org.bouncycastle.asn1.x509.KeyUsage
import org.bouncycastle.asn1.x509.AlgorithmIdentifier
import org.bouncycastle.asn1.oiw.OIWObjectIdentifiers
import org.bouncycastle.cert.jcajce.JcaCertStore
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.cms.jcajce.JcaSimpleSignerInfoGeneratorBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import org.bouncycastle.operator.jcajce.JcaDigestCalculatorProviderBuilder
import org.bouncycastle.tsp.TSPAlgorithms
import org.bouncycastle.tsp.TimeStampRequest
import org.bouncycastle.tsp.TimeStampResponseGenerator
import org.bouncycastle.tsp.TimeStampTokenGenerator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** #2059 visible signature appearance, trust chain evaluation and RFC 3161 timestamps, on generated CA, signer and authority keys. */
class PdfVisibleTrustTimestampTest {
    private val pdf get() = PdfEditSession.blank(listOf(200f to 300f, 200f to 300f))
    private val day = 86_400_000L

    private fun keys(): KeyPair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()

    private fun cert(subject: String, key: KeyPair, issuer: String = subject, issuerKey: KeyPair = key, ca: Boolean = false, tsa: Boolean = false,
                     from: Date = Date(System.currentTimeMillis() - day), to: Date = Date(System.currentTimeMillis() + 365 * day)): X509Certificate {
        val b = JcaX509v3CertificateBuilder(X500Name("CN=$issuer"), BigInteger.valueOf(System.nanoTime()), from, to, X500Name("CN=$subject"), key.public)
        if (ca) { b.addExtension(Extension.basicConstraints, true, BasicConstraints(true)); b.addExtension(Extension.keyUsage, true, KeyUsage(KeyUsage.keyCertSign or KeyUsage.cRLSign)) }
        if (tsa) b.addExtension(Extension.extendedKeyUsage, true, ExtendedKeyUsage(KeyPurposeId.id_kp_timeStamping))
        return JcaX509CertificateConverter().getCertificate(b.build(JcaContentSignerBuilder("SHA256withRSA").build(issuerKey.private)))
    }

    private fun selfSigned(cn: String): PdfDigitalSignature.Identity { val k = keys(); return PdfDigitalSignature.Identity(k.private, listOf(cert(cn, k))) }

    /** A fake authority: answers every request with a token signed by its own time-stamping certificate. */
    private fun authority(at: Date = Date(), key: KeyPair = keys(), certificate: X509Certificate = cert("Test TSA", key, tsa = true)): PdfTimestampAuthority {
        val calc = JcaDigestCalculatorProviderBuilder().build()
        val gen = TimeStampTokenGenerator(
            JcaSimpleSignerInfoGeneratorBuilder().build("SHA256withRSA", key.private, certificate),
            calc.get(AlgorithmIdentifier(OIWObjectIdentifiers.idSHA1)), ASN1ObjectIdentifier("1.2.3.4.5"),
        )
        gen.addCertificates(JcaCertStore(listOf(certificate)))
        return PdfTimestampAuthority { req ->
            TimeStampResponseGenerator(gen, TSPAlgorithms.ALLOWED).generate(TimeStampRequest(req), BigInteger.valueOf(7), at).encoded
        }
    }

    // ── visible appearance ─────────────────────────────────────────────

    @Test fun `a visible signature is a widget with a box and an appearance on its page, and still verifies`() {
        val box = PdfSignatureAppearance.Visible(1, 100f, 20f, 180f, 60f)
        val signed = PdfDigitalSignature.sign(pdf, selfSigned("Ada"), reason = "approved", location = "Madrid", visible = box, signedByLabel = "Signed by")
        val c = PdfDigitalSignature.verify(signed).single()
        assertTrue(c.intact)
        assertTrue(c.coversWholeFile)
        PDDocument.load(signed).use { doc ->
            assertEquals("not on the other page", 0, doc.getPage(0).annotations.size)
            val widget = doc.getPage(1).annotations.single()
            assertEquals("Widget", widget.subtype)
            assertEquals(80f, widget.rectangle.width, 0.01f)
            assertEquals(40f, widget.rectangle.height, 0.01f)
            assertEquals(100f, widget.rectangle.lowerLeftX, 0.01f)
            val ap = widget.appearance.normalAppearance.appearanceStream
            val text = String(ap.contentStream.toByteArray(), Charsets.ISO_8859_1)
            assertTrue(text, text.contains("(Signed by) Tj") && text.contains("(Ada) Tj") && text.contains("(approved) Tj") && text.contains("(Madrid) Tj"))
        }
    }

    @Test fun `an invisible signature adds no visible box`() {
        val signed = PdfDigitalSignature.sign(pdf, selfSigned("Ada"))
        PDDocument.load(signed).use { doc ->
            val rects = doc.getPage(0).annotations.map { it.rectangle?.width ?: 0f }
            assertTrue(rects.all { it == 0f })
        }
    }

    @Test fun `tampering with a visible signed file is still caught`() {
        val signed = PdfDigitalSignature.sign(pdf, selfSigned("Ada"), visible = PdfSignatureAppearance.defaultBox(0, PdfPageSize(200f, 300f)))
        val bad = signed.copyOf()
        val at = String(bad, Charsets.ISO_8859_1).indexOf("%PDF-1.") + 7
        bad[at] = if (bad[at] == '4'.code.toByte()) '5'.code.toByte() else '4'.code.toByte()
        assertFalse(PdfDigitalSignature.verify(bad).single().intact)
    }

    // ── trust chain ────────────────────────────────────────────────────

    private fun chained(): Triple<X509Certificate, PdfDigitalSignature.Identity, X509Certificate> {
        val caKey = keys(); val ca = cert("Test Root", caKey, ca = true)
        val k = keys()
        val leaf = cert("Grace", k, issuer = "Test Root", issuerKey = caKey)
        return Triple(ca, PdfDigitalSignature.Identity(k.private, listOf(leaf, ca)), leaf)
    }

    @Test fun `no roots given means trust is not claimed`() {
        val c = PdfDigitalSignature.verify(PdfDigitalSignature.sign(pdf, selfSigned("Ada"))).single()
        assertEquals(PdfTrust.NotChecked, c.trust)
        assertFalse(PdfSignatureChecks.lines(c).contains(PdfSignatureChecks.Line.Trusted))
        assertFalse(PdfSignatureChecks.lines(c).contains(PdfSignatureChecks.Line.NotTrusted))
    }

    @Test fun `a signer that chains to a given root is trusted`() {
        val (ca, id, _) = chained()
        val c = PdfDigitalSignature.verify(PdfDigitalSignature.sign(pdf, id), listOf(ca)).single()
        assertEquals(PdfTrust.Trusted, c.trust)
        assertTrue(PdfSignatureChecks.lines(c).contains(PdfSignatureChecks.Line.Trusted))
    }

    @Test fun `a signer under another root is not trusted`() {
        val (_, id, _) = chained()
        val (otherCa, _, _) = chained()
        val c = PdfDigitalSignature.verify(PdfDigitalSignature.sign(pdf, id), listOf(otherCa)).single()
        assertEquals(PdfTrust.NotTrusted, c.trust)
        assertTrue(PdfSignatureChecks.lines(c).contains(PdfSignatureChecks.Line.NotTrusted))
    }

    @Test fun `a self-signed signer is trusted only when its own certificate is a root`() {
        val id = selfSigned("Ada")
        val signed = PdfDigitalSignature.sign(pdf, id)
        assertEquals(PdfTrust.NotTrusted, PdfDigitalSignature.verify(signed, listOf(selfSigned("Other").chain[0])).single().trust)
        assertEquals(PdfTrust.Trusted, PdfDigitalSignature.verify(signed, id.chain).single().trust)
    }

    @Test fun `a chain whose leaf was out of date is not trusted`() {
        val caKey = keys(); val ca = cert("Test Root", caKey, ca = true)
        val k = keys()
        val old = cert("Old", k, issuer = "Test Root", issuerKey = caKey, from = Date(0), to = Date(day * 365))
        val c = PdfDigitalSignature.verify(PdfDigitalSignature.sign(pdf, PdfDigitalSignature.Identity(k.private, listOf(old, ca))), listOf(ca)).single()
        assertEquals(PdfTrust.NotTrusted, c.trust)
    }

    @Test fun `the JVM has no phone root store`() {
        assertEquals(emptyList<X509Certificate>(), PdfTrusts.systemRoots())
    }

    // ── timestamp ──────────────────────────────────────────────────────

    @Test fun `a timestamp token rides in the signature and checks out`() {
        val at = Date(System.currentTimeMillis() - 60_000)
        val signed = PdfDigitalSignature.sign(pdf, selfSigned("Ada"), tsa = authority(at))
        val c = PdfDigitalSignature.verify(signed).single()
        assertTrue("the signature itself is still intact", c.intact)
        val t = c.timestamp!!
        assertTrue(t.problem, t.valid)
        assertEquals("Test TSA", t.authority)
        assertEquals(at.time / 1000, t.at!!.time / 1000)
        assertTrue(PdfSignatureChecks.lines(c).contains(PdfSignatureChecks.Line.Timestamped))
    }

    @Test fun `a signature without a timestamp says none`() {
        assertNull(PdfDigitalSignature.verify(PdfDigitalSignature.sign(pdf, selfSigned("Ada"))).single().timestamp)
    }

    @Test fun `a valid timestamp is the time the certificate dates are checked at`() {
        val k = keys()
        val shortLived = PdfDigitalSignature.Identity(k.private, listOf(cert("Ada", k, from = Date(System.currentTimeMillis() - 10 * day), to = Date(System.currentTimeMillis() - 2 * day))))
        val stampedThen = Date(System.currentTimeMillis() - 5 * day)
        val tsaKey = keys()  // the authority's own certificate must itself be in date at the stamped time
        val withStamp = PdfDigitalSignature.verify(PdfDigitalSignature.sign(pdf, shortLived, tsa = authority(stampedThen, tsaKey, cert("Test TSA", tsaKey, tsa = true, from = Date(System.currentTimeMillis() - 30 * day))))).single()
        assertTrue("in date at the timestamp", withStamp.certificateInDate)
        val without = PdfDigitalSignature.verify(PdfDigitalSignature.sign(pdf, shortLived)).single()
        assertFalse("out of date at the claimed time", without.certificateInDate)
    }

    @Test fun `a token for other bytes is rejected`() {
        val a = PdfDigitalSignature.cms("one".toByteArray(), selfSigned("Ada"), authority())
        val data = org.bouncycastle.cms.CMSSignedData(a)
        val signer = data.signerInfos.signers.first()
        val info = PdfTimestamps.read(signer)!!
        assertTrue(info.valid)
        // A different signature value (a second signing) with the first one's token swapped in has the wrong imprint.
        val b = org.bouncycastle.cms.CMSSignedData(PdfDigitalSignature.cms("two".toByteArray(), selfSigned("Ada")))
        val forged = org.bouncycastle.cms.SignerInformation.replaceUnsignedAttributes(b.signerInfos.signers.first(), signer.unsignedAttributes)
        val read = PdfTimestamps.read(forged)!!
        assertFalse(read.valid)
        assertNotNull(read.problem)
    }

    @Test fun `an authority that refuses stops the signing with its reason`() {
        val refusing = PdfTimestampAuthority { throw java.io.IOException("the timestamp authority answered HTTP 503") }
        try {
            PdfDigitalSignature.sign(pdf, selfSigned("Ada"), tsa = refusing)
            fail("no signature without the asked timestamp")
        } catch (e: Exception) {
            assertTrue(generateSequence<Throwable>(e) { it.cause }.any { it.message.orEmpty().contains("503") })
        }
    }

    @Test fun `the timestamp url is declared in data and read into the build`() {
        val build = java.io.File("build.gradle").readText()
        assertTrue(build.contains("pdf?.timestamp?.url"))
        assertTrue(build.contains("PDF_TSA_URL"))
        val json = java.io.File("../../../ac_cloud-drive/build.json").readText()
        assertTrue(Regex("\"timestamp\"\\s*:\\s*\\{[^}]*\"url\"\\s*:\\s*\"https://").containsMatchIn(json))
    }
}
