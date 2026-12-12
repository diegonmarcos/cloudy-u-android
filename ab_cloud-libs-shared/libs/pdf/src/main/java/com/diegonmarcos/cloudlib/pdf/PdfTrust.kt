package com.diegonmarcos.cloudlib.pdf

import java.security.KeyStore
import java.security.cert.CertPathBuilder
import java.security.cert.CertStore
import java.security.cert.CollectionCertStoreParameters
import java.security.cert.PKIXBuilderParameters
import java.security.cert.TrustAnchor
import java.security.cert.X509CertSelector
import java.security.cert.X509Certificate
import java.util.Date
import org.bouncycastle.jce.provider.BouncyCastleProvider

/** What a signer's certificate chain proves against a set of root certificates. */
enum class PdfTrust {
    /** No root set was given, so nothing is claimed either way. */
    NotChecked,

    /** A path from the signer's certificate to a given root exists and every certificate on it was in date at the checked time. */
    Trusted,

    /** No such path: the issuer is unknown, a certificate on the way is out of date, or a signature on the path does not match. */
    NotTrusted,
}

/**
 * #2059 trust chain evaluation (PKIX path building, no revocation lookup) against a root store. Roots come from the caller: the
 * phone's own CA store on Android ([systemRoots]) or any list in a test. Revocation (CRL, OCSP) is not checked, and the result
 * says only "chains to a root", never that the signer is who they claim to be.
 */
object PdfTrusts {
    /** Evaluates [signer] with the certificates [pool] carried in the signature, at time [at], against [roots]. */
    fun evaluate(signer: X509Certificate, pool: List<X509Certificate>, roots: Collection<X509Certificate>, at: Date): PdfTrust {
        if (roots.isEmpty()) return PdfTrust.NotChecked
        return try {
            if (roots.any { it == signer }) { signer.checkValidity(at); return PdfTrust.Trusted }
            val provider = BouncyCastleProvider()
            val params = PKIXBuilderParameters(roots.map { TrustAnchor(it, null) }.toSet(), X509CertSelector().apply { certificate = signer })
            params.isRevocationEnabled = false
            params.date = at
            params.addCertStore(CertStore.getInstance("Collection", CollectionCertStoreParameters(pool), provider))
            CertPathBuilder.getInstance("PKIX", provider).build(params)
            PdfTrust.Trusted
        } catch (e: Exception) {
            PdfTrust.NotTrusted
        }
    }

    /** The root certificates the phone trusts (Android's AndroidCAStore); empty where that store does not exist (a plain JVM). */
    fun systemRoots(): List<X509Certificate> = runCatching {
        val ks = KeyStore.getInstance("AndroidCAStore")
        ks.load(null, null)
        ks.aliases().toList().mapNotNull { ks.getCertificate(it) as? X509Certificate }
    }.getOrDefault(emptyList())
}
