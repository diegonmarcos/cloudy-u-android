//! The phased prober: DNS, TCP connect, TLS, HTTP first status line, each timed separately on ONE socket, so a failure names its phase.
//! TLS (feature `tls`, on by default, #1978) is a real rustls handshake on that socket ([crate::tls]): SNI and the certificate name check, the
//! Mozilla roots, the negotiated version and suite and the leaf's notAfter. A certificate the peer presents but we refuse is a warning (the
//! service answers, the certificate is the fault), a handshake that never completes is down, and a valid certificate close to its end warns
//! with the days left. Built with `default-features = false` (std only, no third-party crate) https is reported "tls: not served (no TLS
//! engine in this build)" with dns and tcp still measured. The JNI layer binds the socket to the VPN or the direct network before connect.

use crate::model::{Phases, Status};
use std::io::{Read, Write};
use std::net::{SocketAddr, TcpStream, ToSocketAddrs};
use std::time::{Duration, Instant};

#[derive(Debug, Clone, PartialEq)]
pub struct Target {
    pub scheme: String,
    pub host: String,
    pub port: u16,
    pub path: String,
}

/// `https://a.b:8443/x` -> Target; a bare `host:port` is tcp.
pub fn parse_url(url: &str) -> Option<Target> {
    let (scheme, rest) = match url.split_once("://") { Some((s, r)) => (s.to_ascii_lowercase(), r), None => ("tcp".to_string(), url) };
    let (hostport, path) = match rest.find('/') { Some(i) => (&rest[..i], &rest[i..]), None => (rest, "/") };
    let (host, port) = match hostport.rsplit_once(':') {
        Some((h, p)) if !h.is_empty() => (h.to_string(), p.parse::<u16>().ok()?),
        _ => {
            let d = match scheme.as_str() { "https" => 443, "http" => 80, _ => return None };
            (hostport.to_string(), d)
        }
    };
    if host.is_empty() || host.starts_with(':') { return None; }
    let host = host.trim_start_matches('[').trim_end_matches(']').to_string();
    Some(Target { scheme, host, port, path: path.to_string() })
}

/// What the TLS handshake learned about the peer (feature `tls`; absent in a std-only build and when the handshake did not complete).
#[derive(Debug, Clone, PartialEq)]
pub struct TlsInfo {
    /// `TLSv1.3` or `TLSv1.2`
    pub version: String,
    /// the negotiated suite, e.g. `TLS13_AES_256_GCM_SHA384`
    pub cipher: String,
    /// notAfter of the leaf certificate, unix seconds (None when the DER was not understood)
    pub not_after: Option<i64>,
    /// whole days from now to notAfter (negative once expired; None together with not_after)
    pub days_left: Option<i64>,
}

/// A valid certificate with fewer days left than this turns an answering https service into a warning.
pub const CERT_WARN_DAYS: i64 = 14;

/// Options of [probe_with]; the default is what [probe] uses.
#[derive(Debug, Clone, Default)]
pub struct Options {
    /// DER certificates trusted in addition to the Mozilla roots (a private CA of the mesh).
    pub extra_roots: Vec<Vec<u8>>,
}

#[derive(Debug, Clone, PartialEq)]
pub struct Probe {
    pub status: Status,
    pub phases: Phases,
    pub code: Option<u16>,
    /// which phase failed (dns, tcp, tls, http) and why; empty when it answered
    pub error: String,
    pub addr: String,
    /// the TLS session facts of an https probe whose handshake completed
    pub tls: Option<TlsInfo>,
}

fn ms(t: Instant) -> u64 {
    t.elapsed().as_millis() as u64
}

/// The status line's code: "HTTP/1.1 302 Found" -> 302.
pub fn status_code(line: &str) -> Option<u16> {
    let mut it = line.split_whitespace();
    let v = it.next()?;
    if !v.starts_with("HTTP/") { return None; }
    it.next()?.parse().ok()
}

/// One `GET` on an open stream (plain or TLS): the first line of the reply and how many bytes were read to get it.
fn http_first_line<S: Read + Write>(s: &mut S, t: &Target) -> Result<(String, usize), String> {
    let req = format!("GET {} HTTP/1.1\r\nHost: {}\r\nUser-Agent: health-core\r\nConnection: close\r\n\r\n", t.path, t.host);
    s.write_all(req.as_bytes()).map_err(|e| format!("http: {}", e))?;
    let mut buf = [0u8; 512];
    let mut got = Vec::new();
    loop {
        match s.read(&mut buf) {
            Ok(0) => break,
            Ok(n) => { got.extend_from_slice(&buf[..n]); if got.contains(&b'\n') { break; } }
            // a TLS peer that closes without close_notify after answering is still an answer
            Err(e) if e.kind() == std::io::ErrorKind::UnexpectedEof && !got.is_empty() => break,
            Err(e) => return Err(format!("http: {}", e)),
        }
    }
    Ok((String::from_utf8_lossy(&got).lines().next().unwrap_or("").to_string(), got.len()))
}

/// The probe's verdict from the first reply line (any HTTP reply is an answer: a 302 to the login, a 401 from the gate; a 5xx from the edge is down).
fn http_verdict(ph: Phases, addr: String, tls: Option<TlsInfo>, reply: Result<(String, usize), String>) -> Probe {
    match reply {
        Err(e) => Probe { status: Status::Down, phases: ph, code: None, error: e, addr, tls },
        Ok((line, n)) => match status_code(&line) {
            Some(c) if c >= 500 => Probe { status: Status::Down, phases: ph, code: Some(c), error: format!("http: {}", line), addr, tls },
            Some(c) => Probe { status: Status::Ok, phases: ph, code: Some(c), error: String::new(), addr, tls },
            None => Probe { status: Status::Down, phases: ph, code: None, error: format!("http: no status line ({} bytes)", n), addr, tls },
        },
    }
}

pub fn probe(url: &str, timeout: Duration) -> Probe {
    probe_with(url, timeout, &Options::default())
}

pub fn probe_with(url: &str, timeout: Duration, opts: &Options) -> Probe {
    let mut ph = Phases::default();
    let fail = |ph: Phases, e: String, addr: String| Probe { status: Status::Down, phases: ph, code: None, error: e, addr, tls: None };
    let t = match parse_url(url) { Some(t) => t, None => return fail(ph, format!("dns: not a URL: {}", url), String::new()) };
    let t0 = Instant::now();
    let addrs: Vec<SocketAddr> = match (t.host.as_str(), t.port).to_socket_addrs() {
        Ok(a) => a.collect(),
        Err(e) => { ph.dns = Some(ms(t0)); return fail(ph, format!("dns: {}", e), String::new()); }
    };
    ph.dns = Some(ms(t0));
    let addr = match addrs.first() { Some(a) => *a, None => return fail(ph, "dns: no address".into(), String::new()) };
    let t1 = Instant::now();
    let mut sock = match TcpStream::connect_timeout(&addr, timeout) {
        Ok(s) => s,
        Err(e) => { ph.tcp = Some(ms(t1)); return fail(ph, format!("tcp: {}", e), addr.to_string()); }
    };
    ph.tcp = Some(ms(t1));
    let _ = sock.set_read_timeout(Some(timeout));
    let _ = sock.set_write_timeout(Some(timeout));
    let addr = addr.to_string();
    match t.scheme.as_str() {
        "tcp" => Probe { status: Status::Ok, phases: ph, code: None, error: String::new(), addr, tls: None },
        "https" => https(&t, sock, ph, addr, opts),
        _ => {
            let t3 = Instant::now();
            let reply = http_first_line(&mut sock, &t);
            ph.http = Some(ms(t3));
            http_verdict(ph, addr, None, reply)
        }
    }
}

#[cfg(not(feature = "tls"))]
fn https(_t: &Target, _sock: TcpStream, ph: Phases, addr: String, _opts: &Options) -> Probe {
    Probe { status: Status::Warn, phases: ph, code: None, error: "tls: not served (no TLS engine in this build)".into(), addr, tls: None }
}

#[cfg(feature = "tls")]
fn https(t: &Target, mut sock: TcpStream, mut ph: Phases, addr: String, opts: &Options) -> Probe {
    use crate::tls::{handshake, Failure};
    let t2 = Instant::now();
    let hs = handshake(&mut sock, &t.host, &opts.extra_roots);
    ph.tls = Some(ms(t2));
    let (mut conn, info) = match hs {
        Ok(x) => x,
        // the peer spoke TLS and its certificate is the fault: the service answers, so a warning
        Err(Failure::Cert(why)) => return Probe { status: Status::Warn, phases: ph, code: None, error: format!("tls: {}", why), addr, tls: None },
        // no TLS session came out: https is not served
        Err(Failure::Handshake(why)) => return Probe { status: Status::Down, phases: ph, code: None, error: format!("tls: {}", why), addr, tls: None },
    };
    let t3 = Instant::now();
    let reply = http_first_line(&mut rustls::Stream::new(&mut conn, &mut sock), t);
    ph.http = Some(ms(t3));
    let days = info.days_left;
    let mut p = http_verdict(ph, addr, Some(info), reply);
    if p.status == Status::Ok {
        if let Some(d) = days.filter(|d| *d < CERT_WARN_DAYS) {
            p.status = Status::Warn;
            p.error = format!("tls: certificate expires in {} day{}", d, if d == 1 { "" } else { "s" });
        }
    }
    p
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::net::TcpListener;
    use std::thread;

    pub(super) fn serve(reply: &'static str) -> u16 {
        let l = TcpListener::bind("127.0.0.1:0").unwrap();
        let port = l.local_addr().unwrap().port();
        thread::spawn(move || {
            if let Ok((mut s, _)) = l.accept() {
                let mut b = [0u8; 1024];
                let _ = s.read(&mut b);
                let _ = s.write_all(reply.as_bytes());
            }
        });
        port
    }

    #[test]
    fn urls_parse_with_default_ports() {
        assert_eq!(parse_url("https://a.b/x").unwrap(), Target { scheme: "https".into(), host: "a.b".into(), port: 443, path: "/x".into() });
        assert_eq!(parse_url("http://a.b:8080").unwrap().port, 8080);
        assert_eq!(parse_url("10.0.0.1:53").unwrap().scheme, "tcp");
        assert!(parse_url("10.0.0.1").is_none(), "tcp needs a port");
        assert!(parse_url("http://:80/").is_none());
        assert_eq!(status_code("HTTP/1.1 302 Found"), Some(302));
        assert_eq!(status_code("SSH-2.0"), None);
    }

    #[test]
    fn each_phase_is_reported_separately() {
        let port = serve("HTTP/1.1 302 Found\r\nLocation: /login\r\n\r\n");
        let p = probe(&format!("http://127.0.0.1:{}/", port), Duration::from_secs(2));
        assert_eq!(p.status, Status::Ok);
        assert_eq!(p.code, Some(302));
        assert!(p.phases.dns.is_some() && p.phases.tcp.is_some() && p.phases.http.is_some());
        assert_eq!(p.phases.tls, None, "plain http has no tls phase");
    }

    #[test]
    fn a_5xx_is_down_and_names_http() {
        let port = serve("HTTP/1.1 502 Bad Gateway\r\n\r\n");
        let p = probe(&format!("http://127.0.0.1:{}/", port), Duration::from_secs(2));
        assert_eq!(p.status, Status::Down);
        assert!(p.error.starts_with("http:"));
        assert_eq!(p.code, Some(502));
    }

    #[test]
    fn refused_is_a_tcp_failure_with_dns_measured() {
        let l = TcpListener::bind("127.0.0.1:0").unwrap();
        let port = l.local_addr().unwrap().port();
        drop(l);
        let p = probe(&format!("http://127.0.0.1:{}/", port), Duration::from_secs(2));
        assert_eq!(p.status, Status::Down);
        assert!(p.error.starts_with("tcp:"), "{}", p.error);
        assert!(p.phases.dns.is_some() && p.phases.tcp.is_some());
        assert_eq!(p.phases.http, None);
    }

    #[test]
    fn dns_failure_stops_at_dns() {
        let p = probe("http://no-such-host.invalid/", Duration::from_secs(2));
        assert_eq!(p.status, Status::Down);
        assert!(p.error.starts_with("dns:"), "{}", p.error);
        assert_eq!(p.phases.tcp, None);
    }

    #[cfg(not(feature = "tls"))]
    #[test]
    fn https_keeps_tcp_green_and_says_tls_is_not_served() {
        let l = TcpListener::bind("127.0.0.1:0").unwrap();
        let port = l.local_addr().unwrap().port();
        let p = probe(&format!("https://127.0.0.1:{}/", port), Duration::from_secs(2));
        drop(l);
        assert_eq!(p.status, Status::Warn);
        assert!(p.error.starts_with("tls: not served"));
        assert!(p.phases.tcp.is_some());
        assert!(p.tls.is_none());
        let tcp = probe(&format!("127.0.0.1:{}", serve("x")), Duration::from_secs(2));
        assert_eq!(tcp.status, Status::Ok);
    }

    #[test]
    fn a_tcp_probe_never_reaches_tls() {
        let tcp = probe(&format!("127.0.0.1:{}", serve("x")), Duration::from_secs(2));
        assert_eq!(tcp.status, Status::Ok);
        assert_eq!(tcp.phases.tls, None);
        assert!(tcp.tls.is_none());
    }

    #[test]
    fn a_stream_that_ends_after_an_answer_is_an_answer() {
        struct Cut(Vec<u8>, bool);
        impl Read for Cut {
            fn read(&mut self, b: &mut [u8]) -> std::io::Result<usize> {
                if self.1 { return Err(std::io::ErrorKind::UnexpectedEof.into()); }
                self.1 = true;
                let n = self.0.len().min(b.len());
                b[..n].copy_from_slice(&self.0[..n]);
                Ok(n)
            }
        }
        impl Write for Cut {
            fn write(&mut self, b: &[u8]) -> std::io::Result<usize> { Ok(b.len()) }
            fn flush(&mut self) -> std::io::Result<()> { Ok(()) }
        }
        let t = parse_url("https://a.b/").unwrap();
        // an answer without a newline, then an unexpected EOF (a TLS peer that skipped close_notify): what was read counts
        let (line, n) = http_first_line(&mut Cut(b"HTTP/1.1 204 No Content".to_vec(), false), &t).unwrap();
        assert_eq!((line.as_str(), n), ("HTTP/1.1 204 No Content", 23));
        // the same EOF with nothing read is a failure
        assert!(http_first_line(&mut Cut(Vec::new(), true), &t).unwrap_err().starts_with("http:"));
    }
}

#[cfg(all(test, feature = "tls"))]
mod tls_tests {
    //! The TLS phase against real rustls servers on 127.0.0.1 with certificates made by rcgen: a private CA the probe is told to trust, an
    //! expired leaf, a wrong name, an untrusted issuer, a leaf close to its end, a plain-HTTP port and a peer that hangs up.
    use super::tests::serve;
    use super::*;
    use rcgen::{BasicConstraints, CertificateParams, DnType, IsCa, KeyPair, SanType};
    use rustls::pki_types::{CertificateDer, PrivateKeyDer, PrivatePkcs8KeyDer};
    use std::net::{IpAddr, Ipv4Addr, TcpListener};
    use std::sync::Arc;
    use std::thread;
    use time::{Duration as Td, OffsetDateTime};

    struct Ca { cert: rcgen::Certificate, key: KeyPair }

    fn ca() -> Ca {
        let mut p = CertificateParams::new(Vec::new()).unwrap();
        p.distinguished_name.push(DnType::CommonName, "health-core test CA");
        p.is_ca = IsCa::Ca(BasicConstraints::Unconstrained);
        let key = KeyPair::generate().unwrap();
        Ca { cert: p.self_signed(&key).unwrap(), key }
    }

    fn days(n: i64) -> i64 { n * 24 }

    /// A leaf for `sans` valid from `from_hours_ago` hours back to `hours` hours from now (negative = already over), signed by `ca`.
    fn leaf(ca: &Ca, sans: Vec<SanType>, from_hours_ago: i64, hours: i64) -> (Vec<CertificateDer<'static>>, PrivateKeyDer<'static>) {
        let mut p = CertificateParams::new(Vec::new()).unwrap();
        p.subject_alt_names = sans;
        let now = OffsetDateTime::now_utc();
        p.not_before = now - Td::hours(from_hours_ago);
        p.not_after = now + Td::hours(hours);
        let key = KeyPair::generate().unwrap();
        let cert = p.signed_by(&key, &ca.cert, &ca.key).unwrap();
        (vec![cert.der().clone()], PrivateKeyDer::Pkcs8(PrivatePkcs8KeyDer::from(key.serialize_der())))
    }

    fn ip() -> Vec<SanType> { vec![SanType::IpAddress(IpAddr::V4(Ipv4Addr::LOCALHOST))] }

    /// Serves ONE TLS connection with `reply` after the request; the handshake error of a refusing client is ignored.
    fn serve_tls(chain: Vec<CertificateDer<'static>>, key: PrivateKeyDer<'static>, reply: &'static str) -> u16 {
        #[allow(deprecated)]
        let cfg = rustls::ServerConfig::builder_with_provider(Arc::new(rustls::crypto::ring::default_provider()))
            .with_safe_default_protocol_versions().unwrap().with_no_client_auth().with_single_cert(chain, key).unwrap();
        let l = TcpListener::bind("127.0.0.1:0").unwrap();
        let port = l.local_addr().unwrap().port();
        thread::spawn(move || {
            if let Ok((mut s, _)) = l.accept() {
                let mut c = rustls::ServerConnection::new(Arc::new(cfg)).unwrap();
                while c.is_handshaking() { if c.complete_io(&mut s).is_err() { return; } }
                let mut st = rustls::Stream::new(&mut c, &mut s);
                let mut b = [0u8; 1024];
                let _ = st.read(&mut b);
                let _ = st.write_all(reply.as_bytes());
                c.send_close_notify();
                let _ = c.complete_io(&mut s);
            }
        });
        port
    }

    fn opts(ca: &Ca) -> Options { Options { extra_roots: vec![ca.cert.der().to_vec()] } }
    fn url(port: u16) -> String { format!("https://127.0.0.1:{}/", port) }
    const T: Duration = Duration::from_secs(5);

    #[test]
    fn a_trusted_certificate_gives_a_timed_tls_phase_then_the_http_status() {
        let ca = ca();
        let (c, k) = leaf(&ca, ip(), days(1), days(90));
        let port = serve_tls(c, k, "HTTP/1.1 302 Found\r\nLocation: /login\r\n\r\n");
        let p = probe_with(&url(port), T, &opts(&ca));
        assert_eq!(p.status, Status::Ok, "{:?}", p);
        assert_eq!(p.code, Some(302));
        assert!(p.error.is_empty());
        assert!(p.phases.dns.is_some() && p.phases.tcp.is_some() && p.phases.tls.is_some() && p.phases.http.is_some(), "{:?}", p.phases);
        let t = p.tls.expect("the session facts");
        assert_eq!(t.version, "TLSv1.3");
        assert!(t.cipher.starts_with("TLS13_"), "{}", t.cipher);
        let d = t.days_left.unwrap();
        assert!((88..=90).contains(&d), "days left {}", d);
        let na = t.not_after.unwrap();
        assert!((na - (crate::cert::now() + 90 * 86_400)).abs() < 120, "notAfter {}", na);
    }

    #[test]
    fn a_5xx_over_tls_is_down_and_names_http_with_the_session_kept() {
        let ca = ca();
        let (c, k) = leaf(&ca, ip(), days(1), days(90));
        let port = serve_tls(c, k, "HTTP/1.1 502 Bad Gateway\r\n\r\n");
        let p = probe_with(&url(port), T, &opts(&ca));
        assert_eq!(p.status, Status::Down);
        assert_eq!(p.code, Some(502));
        assert!(p.error.starts_with("http:"), "{}", p.error);
        assert!(p.tls.is_some() && p.phases.tls.is_some());
    }

    #[test]
    fn an_issuer_the_roots_do_not_know_is_a_warning_naming_the_certificate() {
        let ca = ca();
        let (c, k) = leaf(&ca, ip(), days(1), days(90));
        let port = serve_tls(c, k, "HTTP/1.1 200 OK\r\n\r\n");
        let p = probe(&url(port), T);   // default roots only: the private CA is not among them
        assert_eq!(p.status, Status::Warn, "{:?}", p);
        assert_eq!(p.error, "tls: certificate issuer not trusted");
        assert!(p.phases.tls.is_some() && p.phases.http.is_none(), "{:?}", p.phases);
        assert!(p.tls.is_none());
        assert_eq!(p.code, None);
    }

    #[test]
    fn an_expired_certificate_is_a_warning_with_expired_in_the_words() {
        let ca = ca();
        let (c, k) = leaf(&ca, ip(), days(40), days(-10));
        let port = serve_tls(c, k, "HTTP/1.1 200 OK\r\n\r\n");
        let p = probe_with(&url(port), T, &opts(&ca));
        assert_eq!(p.status, Status::Warn, "{:?}", p);
        assert_eq!(p.error, "tls: certificate expired");
        assert!(p.phases.http.is_none());
    }

    #[test]
    fn a_certificate_not_yet_valid_is_a_warning() {
        let ca = ca();
        let (c, k) = leaf(&ca, ip(), days(-5), days(30));
        let port = serve_tls(c, k, "HTTP/1.1 200 OK\r\n\r\n");
        let p = probe_with(&url(port), T, &opts(&ca));
        assert_eq!(p.status, Status::Warn, "{:?}", p);
        assert_eq!(p.error, "tls: certificate not valid yet");
    }

    #[test]
    fn a_certificate_for_another_name_is_a_warning_naming_the_host() {
        let ca = ca();
        let (c, k) = leaf(&ca, vec![SanType::DnsName("other.example".try_into().unwrap())], days(1), days(90));
        let port = serve_tls(c, k, "HTTP/1.1 200 OK\r\n\r\n");
        let p = probe_with(&url(port), T, &opts(&ca));
        assert_eq!(p.status, Status::Warn, "{:?}", p);
        assert_eq!(p.error, "tls: certificate not valid for 127.0.0.1");
    }

    #[test]
    fn a_valid_certificate_near_its_end_warns_with_the_days_left_and_still_reports_the_answer() {
        let ca = ca();
        let (c, k) = leaf(&ca, ip(), days(80), days(5));
        let port = serve_tls(c, k, "HTTP/1.1 200 OK\r\n\r\n");
        let p = probe_with(&url(port), T, &opts(&ca));
        assert_eq!(p.status, Status::Warn, "{:?}", p);
        assert!(p.error.starts_with("tls: certificate expires in ") && p.error.ends_with(" days"), "{}", p.error);
        assert_eq!(p.code, Some(200), "the service answered");
        let d = p.tls.unwrap().days_left.unwrap();
        assert!((4..=5).contains(&d), "{}", d);
    }

    #[test]
    fn the_expiry_threshold_is_exact() {
        let ca = ca();
        // CERT_WARN_DAYS + 1 days of validity left reads as CERT_WARN_DAYS whole days: no warning
        let (c, k) = leaf(&ca, ip(), days(1), days(CERT_WARN_DAYS + 1));
        let port = serve_tls(c, k, "HTTP/1.1 200 OK\r\n\r\n");
        let p = probe_with(&url(port), T, &opts(&ca));
        assert_eq!(p.status, Status::Ok, "{:?}", p);
        // a day less than the threshold warns; 12 hours left read as 0 whole days, 36 hours as 1 day (singular)
        let (c, k) = leaf(&ca, ip(), days(1), days(CERT_WARN_DAYS - 1));
        let port = serve_tls(c, k, "HTTP/1.1 200 OK\r\n\r\n");
        assert_eq!(probe_with(&url(port), T, &opts(&ca)).status, Status::Warn);
        let (c, k) = leaf(&ca, ip(), days(1), 12);
        let port = serve_tls(c, k, "HTTP/1.1 200 OK\r\n\r\n");
        assert_eq!(probe_with(&url(port), T, &opts(&ca)).error, "tls: certificate expires in 0 days");
        let (c, k) = leaf(&ca, ip(), days(1), 36);
        let port = serve_tls(c, k, "HTTP/1.1 200 OK\r\n\r\n");
        assert_eq!(probe_with(&url(port), T, &opts(&ca)).error, "tls: certificate expires in 1 day", "exactly one whole day is singular");
    }

    #[test]
    fn a_plain_http_port_on_an_https_url_is_down_at_tls_not_a_warning() {
        let port = serve("HTTP/1.1 200 OK\r\n\r\n");
        let p = probe(&url(port), T);
        assert_eq!(p.status, Status::Down, "{:?}", p);
        assert!(p.error.starts_with("tls:"), "{}", p.error);
        assert!(p.phases.tcp.is_some() && p.phases.tls.is_some() && p.phases.http.is_none());
    }

    #[test]
    fn a_peer_that_hangs_up_before_the_handshake_is_down_at_tls() {
        let l = TcpListener::bind("127.0.0.1:0").unwrap();
        let port = l.local_addr().unwrap().port();
        let h = thread::spawn(move || { let _ = l.accept(); });
        let p = probe(&url(port), T);
        h.join().unwrap();
        assert_eq!(p.status, Status::Down, "{:?}", p);
        assert!(p.error.starts_with("tls:"), "{}", p.error);
        assert_eq!(p.phases.http, None);
    }

    #[test]
    fn a_silent_peer_times_out_in_the_tls_phase() {
        let l = TcpListener::bind("127.0.0.1:0").unwrap();
        let port = l.local_addr().unwrap().port();
        let (tx, rx) = std::sync::mpsc::channel::<()>();
        let h = thread::spawn(move || { let c = l.accept(); let _ = rx.recv(); drop(c); });
        let t0 = Instant::now();
        let p = probe(&url(port), Duration::from_millis(400));
        let took = t0.elapsed();
        let _ = tx.send(());
        h.join().unwrap();
        assert_eq!(p.status, Status::Down, "{:?}", p);
        assert!(p.error.starts_with("tls:"), "{}", p.error);
        assert!(took < Duration::from_secs(4), "bounded by the timeout, took {:?}", took);
    }

    #[test]
    fn a_dns_name_is_sent_as_sni_and_checked() {
        let ca = ca();
        let (c, k) = leaf(&ca, vec![SanType::DnsName("localhost".try_into().unwrap())], days(1), days(90));
        let port = serve_tls(c, k, "HTTP/1.1 200 OK\r\n\r\n");
        let p = probe_with(&format!("https://localhost:{}/", port), T, &opts(&ca));
        // localhost may resolve to ::1 first on some hosts; the server listens on 127.0.0.1 only, so accept either a clean answer or a tcp failure
        assert!(p.status == Status::Ok || p.error.starts_with("tcp:"), "{:?}", p);
        if p.status == Status::Ok { assert_eq!(p.tls.unwrap().version, "TLSv1.3"); }
    }

    #[test]
    fn a_bad_extra_root_does_not_panic_and_is_a_handshake_failure() {
        let ca = ca();
        let (c, k) = leaf(&ca, ip(), days(1), days(90));
        let port = serve_tls(c, k, "HTTP/1.1 200 OK\r\n\r\n");
        let p = probe_with(&url(port), T, &Options { extra_roots: vec![vec![1, 2, 3]] });
        assert_eq!(p.status, Status::Down, "{:?}", p);
        assert!(p.error.starts_with("tls: extra root 0"), "{}", p.error);
    }
}
