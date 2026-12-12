//! The TLS phase of the prober (#1978): a real rustls handshake on the socket the TCP phase opened, timed on its own, with the server name
//! (SNI and certificate name check), the Mozilla roots of webpki-roots (no platform trust store: the same answer on the phone through JNI and on
//! the fleet reports runner) and an optional extra root list for a private CA. Pure Rust crypto provider is `ring`; nothing here reads a file.
//!
//! What a failure means (the prober maps it, this module only classifies):
//! - [Failure::Cert]: the peer answered TLS but its certificate is not acceptable (expired, not yet valid, issuer not trusted, wrong name,
//!   revoked, bad signature). The service is up and the certificate is the fault: a warning, never a "down" by itself.
//! - [Failure::Handshake]: no TLS session came out (the peer is not TLS, closed or reset, sent an alert, timed out). The https service is not
//!   serving: down.

use rustls::pki_types::{CertificateDer, ServerName};
use rustls::{CertificateError, ClientConfig, ClientConnection, RootCertStore};
use crate::prober::TlsInfo;
use std::io;
use std::net::TcpStream;
use std::sync::{Arc, OnceLock};

#[derive(Debug, Clone, PartialEq)]
pub enum Failure {
    /// the peer's certificate was refused; the text names why
    Cert(String),
    /// the handshake did not complete; the text names why
    Handshake(String),
}

// ring's default_provider is deprecated only for lacking post-quantum key exchange; a probe measures reachability and the certificate, and the
// ring suites keep the build free of a C++ toolchain (aws-lc-rs needs cmake and a C++ compiler on the NDK).
#[allow(deprecated)]
fn provider() -> Arc<rustls::crypto::CryptoProvider> {
    Arc::new(rustls::crypto::ring::default_provider())
}

fn build(extra_roots: &[Vec<u8>]) -> Result<Arc<ClientConfig>, String> {
    let mut roots = RootCertStore::empty();
    roots.extend(webpki_roots::TLS_SERVER_ROOTS.iter().cloned());
    for (i, der) in extra_roots.iter().enumerate() {
        roots.add(CertificateDer::from(der.clone())).map_err(|e| format!("extra root {}: {}", i, e))?;
    }
    let cfg = ClientConfig::builder_with_provider(provider())
        .with_safe_default_protocol_versions()
        .map_err(|e| format!("protocol versions: {}", e))?
        .with_root_certificates(roots)
        .with_no_client_auth();
    Ok(Arc::new(cfg))
}

/// The config for the Mozilla roots alone, built once.
fn default_config() -> Result<Arc<ClientConfig>, String> {
    static C: OnceLock<Result<Arc<ClientConfig>, String>> = OnceLock::new();
    C.get_or_init(|| build(&[])).clone()
}

/// The certificate refusal in words a report can show.
fn cert_text(e: &CertificateError, host: &str) -> String {
    match e {
        CertificateError::Expired | CertificateError::ExpiredContext { .. } => "certificate expired".into(),
        CertificateError::NotValidYet | CertificateError::NotValidYetContext { .. } => "certificate not valid yet".into(),
        CertificateError::UnknownIssuer => "certificate issuer not trusted".into(),
        CertificateError::NotValidForName | CertificateError::NotValidForNameContext { .. } => format!("certificate not valid for {}", host),
        CertificateError::Revoked => "certificate revoked".into(),
        CertificateError::BadSignature => "certificate has a bad signature".into(),
        other => format!("certificate refused ({:?})", other),
    }
}

fn classify(e: &io::Error, host: &str) -> Failure {
    match e.get_ref().and_then(|i| i.downcast_ref::<rustls::Error>()) {
        Some(rustls::Error::InvalidCertificate(c)) => Failure::Cert(cert_text(c, host)),
        Some(other) => Failure::Handshake(other.to_string()),
        None => Failure::Handshake(e.to_string()),
    }
}

fn version_text(v: Option<rustls::ProtocolVersion>) -> String {
    match v {
        Some(rustls::ProtocolVersion::TLSv1_3) => "TLSv1.3".into(),
        Some(rustls::ProtocolVersion::TLSv1_2) => "TLSv1.2".into(),
        Some(other) => format!("{:?}", other),
        None => String::new(),
    }
}

/// Handshake on `sock` for `host` (SNI + name check). `extra_roots` are DER certificates trusted in addition to the Mozilla roots. On success
/// returns the live connection (so the caller can speak HTTP on it) and what the peer presented.
pub fn handshake(sock: &mut TcpStream, host: &str, extra_roots: &[Vec<u8>]) -> Result<(ClientConnection, TlsInfo), Failure> {
    let cfg = (if extra_roots.is_empty() { default_config() } else { build(extra_roots) }).map_err(Failure::Handshake)?;
    let name = ServerName::try_from(host.to_string()).map_err(|e| Failure::Handshake(format!("server name {:?}: {}", host, e)))?;
    let mut conn = ClientConnection::new(cfg, name).map_err(|e| Failure::Handshake(e.to_string()))?;
    while conn.is_handshaking() {
        if let Err(e) = conn.complete_io(sock) { return Err(classify(&e, host)); }
    }
    let (not_after, days_left) = match conn.peer_certificates().and_then(|c| c.first()).and_then(|c| crate::cert::not_after(c.as_ref())) {
        Some(t) => (Some(t), Some(crate::cert::days_left(t, crate::cert::now()))),
        None => (None, None),
    };
    let info = TlsInfo {
        version: version_text(conn.protocol_version()),
        cipher: conn.negotiated_cipher_suite().map(|s| format!("{:?}", s.suite())).unwrap_or_default(),
        not_after,
        days_left,
    };
    Ok((conn, info))
}
