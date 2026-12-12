package com.diegonmarcos.cloudlib.pdf

import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.interactive.digitalsignature.PDSignature
import com.tom_roush.pdfbox.pdmodel.interactive.digitalsignature.SignatureInterface
import com.tom_roush.pdfbox.pdmodel.interactive.digitalsignature.SignatureOptions
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.cert.X509Certificate
import java.util.Calendar
import java.util.Date
import org.bouncycastle.asn1.ASN1EncodableVector
import org.bouncycastle.asn1.DERSet
import org.bouncycastle.asn1.cms.Attribute
import org.bouncycastle.asn1.cms.AttributeTable
import org.bouncycastle.asn1.ess.ESSCertIDv2
import org.bouncycastle.asn1.ess.SigningCertificateV2
import org.bouncycastle.asn1.nist.NISTObjectIdentifiers
import org.bouncycastle.asn1.pkcs.PKCSObjectIdentifiers
import org.bouncycastle.asn1.x500.RDN
import org.bouncycastle.asn1.x500.style.BCStyle
import org.bouncycastle.asn1.x500.style.IETFUtils
import org.bouncycastle.asn1.x509.AlgorithmIdentifier
import org.bouncycastle.cert.X509CertificateHolder
import org.bouncycastle.cert.jcajce.JcaCertStore
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cms.CMSProcessableByteArray
import org.bouncycastle.cms.CMSSignedData
import org.bouncycastle.cms.CMSSignedDataGenerator
import org.bouncycastle.cms.jcajce.JcaSimpleSignerInfoGeneratorBuilder
import org.bouncycastle.cms.jcajce.JcaSimpleSignerInfoVerifierBuilder
import org.bouncycastle.jce.provider.BouncyCastleProvider

/** One signature found in a PDF and what could be proven about it. */
data class PdfSignatureInfo(
    /** The signer's common name (else the whole subject), empty when the certificate could not be read. */
    val signer: String,
    /** The signing time the signer wrote into the PDF (the signer's own claim), or null. */
    val signedAt: Date?,
    val reason: String,
    /** The CMS signature checks out against the signed bytes: those bytes were not changed since signing. */
    val intact: Boolean,
    /** The signed ranges reach the end of the file: nothing was appended after signing. */
    val coversWholeFile: Boolean,
    /** The signer's certificate was inside its validity period at the signing time. */
    val certificateInDate: Boolean,
    /** Issuer equals subject: nobody vouches for this signer but the signer. */
    val selfSigned: Boolean,
    val subFilter: String,
    /** Why the signature could not be checked at all (unreadable), else null. */
    val problem: String? = null,
)

/**
 * #2059 digital-ID signing and validation as plain Kotlin on PdfBox-Android plus BouncyCastle (already in the fleet, MIT-style licence).
 * Signing writes an incremental update with a CAdES detached signature (PAdES baseline B: ETSI.CAdES.detached, SHA-256, the signer's
 * certificate hash in the signed attributes), so every earlier byte of the file stays untouched. Validation checks the signature
 * arithmetic, the signed range and the certificate dates; it does NOT build a trust chain to a root store, which the result says
 * through [PdfSignatureInfo.selfSigned] rather than claiming trust.
 */
object PdfDigitalSignature {
    /** The private key and certificate chain (signer first) of a PKCS#12 digital ID. */
    class Identity(val key: PrivateKey, val chain: List<X509Certificate>) {
        init { require(chain.isNotEmpty()) { "the digital ID has no certificate" } }
        val signer: String get() = commonName(X509CertificateHolder(chain[0].encoded))
    }

    private const val SIGNATURE_SIZE = 16384
    private val provider get() = BouncyCastleProvider()

    /** Reads a .p12 / .pfx. A wrong password or a file that is no PKCS#12 raises an exception with the reason. */
    fun loadIdentity(p12: ByteArray, password: CharArray): Identity {
        val ks = KeyStore.getInstance("PKCS12", provider)
        ks.load(ByteArrayInputStream(p12), password)
        val alias = ks.aliases().toList().firstOrNull { ks.isKeyEntry(it) } ?: throw IllegalArgumentException("no private key in this file")
        val key = ks.getKey(alias, password) as? PrivateKey ?: throw IllegalArgumentException("no private key in this file")
        val chain = ks.getCertificateChain(alias)?.map { it as X509Certificate } ?: listOf(ks.getCertificate(alias) as X509Certificate)
        return Identity(key, chain)
    }

    /** The JCA signature algorithm for [key]. */
    fun algorithm(key: PrivateKey): String = when (key.algorithm.uppercase()) {
        "RSA" -> "SHA256withRSA"
        "EC", "ECDSA" -> "SHA256withECDSA"
        else -> throw IllegalArgumentException("unsupported key type ${key.algorithm}")
    }

    /** The detached CMS (CAdES) signature of [content] by [id]: the bytes that go into the PDF's /Contents. */
    fun cms(content: ByteArray, id: Identity): ByteArray {
        val signerCert = id.chain[0]
        val certId = ESSCertIDv2(AlgorithmIdentifier(NISTObjectIdentifiers.id_sha256), MessageDigest.getInstance("SHA-256").digest(signerCert.encoded))
        val attrs = ASN1EncodableVector()
        attrs.add(Attribute(PKCSObjectIdentifiers.id_aa_signingCertificateV2, DERSet(SigningCertificateV2(certId))))
        val signerInfo = JcaSimpleSignerInfoGeneratorBuilder().setProvider(provider)
            .setSignedAttributeGenerator(AttributeTable(attrs))
            .build(algorithm(id.key), id.key, signerCert)
        val gen = CMSSignedDataGenerator()
        gen.addSignerInfoGenerator(signerInfo)
        gen.addCertificates(JcaCertStore(id.chain))
        return gen.generate(CMSProcessableByteArray(content), false).encoded
    }

    /**
     * [pdf] with a digital signature appended as an incremental update (an invisible signature field; every earlier byte is kept, so
     * earlier signatures stay valid). Saving the file through [PdfEditSession] afterwards rewrites it and breaks the signature, so
     * sign last.
     */
    fun sign(pdf: ByteArray, id: Identity, reason: String? = null, location: String? = null, now: Calendar = Calendar.getInstance()): ByteArray {
        return PDDocument.load(pdf).use { doc ->
            val sig = PDSignature()
            sig.setFilter(PDSignature.FILTER_ADOBE_PPKLITE)
            sig.setSubFilter(PDSignature.SUBFILTER_ETSI_CADES_DETACHED)
            sig.setName(id.signer)
            if (!reason.isNullOrBlank()) sig.setReason(reason)
            if (!location.isNullOrBlank()) sig.setLocation(location)
            sig.setSignDate(now)
            val options = SignatureOptions()
            options.setPreferredSignatureSize(SIGNATURE_SIZE)
            try {
                doc.addSignature(sig, SignatureInterface { content -> cms(content.readBytes(), id) }, options)
                val out = ByteArrayOutputStream()
                doc.saveIncremental(out)
                out.toByteArray()
            } finally {
                options.close()
            }
        }
    }

    /** Every signature in [pdf], in file order; empty when there is none. A signature that cannot be read is reported with a [PdfSignatureInfo.problem]. */
    fun verify(pdf: ByteArray): List<PdfSignatureInfo> = PDDocument.load(pdf).use { doc -> doc.signatureDictionaries.map { inspect(pdf, it) } }

    private fun inspect(pdf: ByteArray, sig: PDSignature): PdfSignatureInfo {
        val range = sig.byteRange
        val whole = range.size == 4 && range[0] == 0 && range[2] + range[3] == pdf.size
        val base = PdfSignatureInfo("", sig.signDate?.time, sig.reason.orEmpty(), false, whole, false, false, sig.subFilter.orEmpty())
        return try {
            val cms = CMSSignedData(CMSProcessableByteArray(sig.getSignedContent(pdf)), sig.getContents(pdf))
            val signer = cms.signerInfos.signers.firstOrNull() ?: return base.copy(problem = "no signer in the signature")
            val holder = cms.certificates.getMatches(signer.sid as org.bouncycastle.util.Selector<X509CertificateHolder>).firstOrNull() ?: return base.copy(problem = "the signer's certificate is not in the signature")
            val intact = runCatching { signer.verify(JcaSimpleSignerInfoVerifierBuilder().setProvider(provider).build(JcaX509CertificateConverter().setProvider(provider).getCertificate(holder).publicKey)) }.getOrDefault(false)
            val at = sig.signDate?.time ?: Date()
            base.copy(signer = commonName(holder), intact = intact, certificateInDate = holder.isValidOn(at), selfSigned = holder.subject == holder.issuer)
        } catch (e: Exception) {
            base.copy(problem = e.message ?: e.javaClass.simpleName)
        }
    }

    private fun commonName(c: X509CertificateHolder): String {
        val cn: Array<RDN> = c.subject.getRDNs(BCStyle.CN)
        return if (cn.isNotEmpty()) IETFUtils.valueToString(cn[0].first.value) else c.subject.toString()
    }
}

/** #2059 what a signature check says, as plain Kotlin so it is tested without a screen: which lines the check dialog shows for one signature. */
object PdfSignatureChecks {
    enum class Line { Intact, Broken, Appended, Expired, SelfSigned, Unreadable }

    fun lines(c: PdfSignatureInfo): List<Line> {
        if (c.problem != null) return listOf(Line.Unreadable)
        val out = ArrayList<Line>()
        out.add(if (c.intact) Line.Intact else Line.Broken)
        if (c.intact && !c.coversWholeFile) out.add(Line.Appended)
        if (!c.certificateInDate) out.add(Line.Expired)
        if (c.selfSigned) out.add(Line.SelfSigned)
        return out
    }
}
