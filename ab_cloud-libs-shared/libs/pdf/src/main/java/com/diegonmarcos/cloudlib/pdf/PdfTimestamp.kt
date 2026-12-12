package com.diegonmarcos.cloudlib.pdf

import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.net.HttpURLConnection
import java.net.URL
import java.security.SecureRandom
import java.util.Date
import org.bouncycastle.asn1.ASN1Encodable
import org.bouncycastle.asn1.ASN1EncodableVector
import org.bouncycastle.asn1.ASN1Primitive
import org.bouncycastle.asn1.DERSet
import org.bouncycastle.asn1.cms.Attribute
import org.bouncycastle.asn1.cms.AttributeTable
import org.bouncycastle.asn1.cms.ContentInfo
import org.bouncycastle.asn1.pkcs.PKCSObjectIdentifiers
import org.bouncycastle.cert.X509CertificateHolder
import org.bouncycastle.cms.CMSSignedData
import org.bouncycastle.cms.SignerInformation
import org.bouncycastle.cms.SignerInformationStore
import org.bouncycastle.cms.jcajce.JcaSimpleSignerInfoVerifierBuilder
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.bouncycastle.operator.jcajce.JcaDigestCalculatorProviderBuilder
import org.bouncycastle.tsp.TSPAlgorithms
import org.bouncycastle.tsp.TimeStampRequest
import org.bouncycastle.tsp.TimeStampRequestGenerator
import org.bouncycastle.tsp.TimeStampResponse
import org.bouncycastle.tsp.TimeStampToken
import org.bouncycastle.util.Selector

/** A time-stamping authority (RFC 3161): answers a DER TimeStampReq with a DER TimeStampResp. */
fun interface PdfTimestampAuthority {
    fun stamp(request: ByteArray): ByteArray
}

/** The authority at [url] over HTTP(S) (POST application/timestamp-query). Only a hash of the signature leaves the device. */
class PdfHttpTimestampAuthority(private val url: String, private val timeoutMs: Int = 15_000) : PdfTimestampAuthority {
    override fun stamp(request: ByteArray): ByteArray {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"
            c.doOutput = true
            c.connectTimeout = timeoutMs
            c.readTimeout = timeoutMs
            c.setRequestProperty("Content-Type", "application/timestamp-query")
            c.setRequestProperty("Accept", "application/timestamp-reply")
            c.outputStream.use { it.write(request) }
            if (c.responseCode !in 200..299) throw java.io.IOException("the timestamp authority answered HTTP ${c.responseCode}")
            return ByteArrayOutputStream().also { out -> c.inputStream.use { it.copyTo(out) } }.toByteArray()
        } finally {
            c.disconnect()
        }
    }
}

/** What a signature's embedded timestamp proves. */
data class PdfTimestampInfo(
    /** The time the authority vouches the signature existed. */
    val at: Date?,
    /** The token's own signature and certificate check out and its imprint is the hash of this signature's value. */
    val valid: Boolean,
    /** The authority's certificate common name, empty when unreadable. */
    val authority: String,
    /** Why the token could not be accepted, else null. */
    val problem: String? = null,
)

/**
 * #2059 RFC 3161 timestamps on a CMS signature (PAdES baseline B-T): the authority signs the hash of the signature value, and the
 * token rides inside the signature as the unsigned attribute id-aa-signatureTimeStampToken, so the signed PDF bytes are unchanged.
 */
object PdfTimestamps {
    private val provider get() = BouncyCastleProvider()

    /** [cms] (an encoded CMS signature, one signer) with a timestamp token from [tsa] added. Throws when the authority refuses or answers wrongly. */
    fun add(cms: ByteArray, tsa: PdfTimestampAuthority): ByteArray {
        val data = CMSSignedData(cms)
        val signer = data.signerInfos.signers.first()
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest(signer.signature)
        val request = TimeStampRequestGenerator().apply { setCertReq(true) }.generate(TSPAlgorithms.SHA256, digest, BigInteger(64, SecureRandom()))
        val response = TimeStampResponse(tsa.stamp(request.encoded))
        response.validate(request)
        val token = response.timeStampToken ?: throw java.io.IOException("the timestamp authority refused: ${response.statusString ?: response.status}")
        val vector = ASN1EncodableVector()
        signer.unsignedAttributes?.toASN1EncodableVector()?.let { v -> for (i in 0 until v.size()) vector.add(v.get(i)) }
        vector.add(Attribute(PKCSObjectIdentifiers.id_aa_signatureTimeStampToken, DERSet(ASN1Primitive.fromByteArray(token.encoded) as ASN1Encodable)))
        val stamped = SignerInformation.replaceUnsignedAttributes(signer, AttributeTable(vector))
        return CMSSignedData.replaceSigners(data, SignerInformationStore(stamped)).encoded
    }

    /** The timestamp on [signer], or null when it carries none. */
    @Suppress("UNCHECKED_CAST")
    fun read(signer: SignerInformation): PdfTimestampInfo? {
        val attr = signer.unsignedAttributes?.get(PKCSObjectIdentifiers.id_aa_signatureTimeStampToken) ?: return null
        return try {
            val token = TimeStampToken(CMSSignedData(ContentInfo.getInstance(attr.attrValues.getObjectAt(0))))
            val info = token.timeStampInfo
            val holder = token.certificates.getMatches(token.sid as Selector<X509CertificateHolder>).firstOrNull()
                ?: return PdfTimestampInfo(info.genTime, false, "", "the authority's certificate is not in the token")
            val name = PdfDigitalSignature.commonName(holder)
            val calc = JcaDigestCalculatorProviderBuilder().build().get(info.hashAlgorithm)
            calc.outputStream.use { it.write(signer.signature) }
            val imprintOk = java.security.MessageDigest.isEqual(calc.digest, info.messageImprintDigest)
            if (!imprintOk) return PdfTimestampInfo(info.genTime, false, name, "the timestamp is for different bytes")
            token.validate(JcaSimpleSignerInfoVerifierBuilder().setProvider(provider).build(holder))
            PdfTimestampInfo(info.genTime, true, name)
        } catch (e: Exception) {
            PdfTimestampInfo(null, false, "", e.message ?: e.javaClass.simpleName)
        }
    }
}
