//! Certificate validity from a DER X.509 certificate, std only: the notAfter of the leaf the TLS phase saw, so a check can say "expires in N
//! days" per declared hostname (#1978 TLS phase). It reads the one field it needs (tbsCertificate.validity.notAfter); the trust decision is
//! rustls's, never this module's.

/// One DER element: (tag, content, rest after it). None on a truncated or malformed element (indefinite lengths are not DER).
fn tlv(d: &[u8]) -> Option<(u8, &[u8], &[u8])> {
    let tag = *d.first()?;
    let l0 = *d.get(1)?;
    let (len, hdr) = if l0 < 0x80 {
        (l0 as usize, 2)
    } else {
        let n = (l0 & 0x7f) as usize;
        if n == 0 || n > 4 || d.len() < 2 + n { return None; }
        // `+`, not `|`: (a << 8) has no bit below 8 set, so `|`, `^` and `+` are the same value and a mutation of `|` to `^` could
        // never be told apart by any test; `+` is the form every mutation of which a test can see.
        (d[2..2 + n].iter().fold(0usize, |a, b| (a << 8) + *b as usize), 2 + n)
    };
    let end = hdr.checked_add(len)?;
    if d.len() < end { return None; }
    Some((tag, &d[hdr..end], &d[end..]))
}

/// Days from 1970-01-01 to a civil date (proleptic Gregorian, Howard Hinnant's algorithm).
fn days_from_civil(y: i64, m: i64, d: i64) -> i64 {
    let y = if m <= 2 { y - 1 } else { y };
    let era = (if y >= 0 { y } else { y - 399 }) / 400;
    let yoe = y - era * 400;
    let mp = (m + 9) % 12;
    let doy = (153 * mp + 2) / 5 + d - 1;
    let doe = yoe * 365 + yoe / 4 - yoe / 100 + doy;
    era * 146_097 + doe - 719_468
}

/// UTCTime `YYMMDDHHMMSSZ` (RFC 5280: YY >= 50 is 19YY) or GeneralizedTime `YYYYMMDDHHMMSSZ` -> unix seconds. Only the `Z` form is valid.
pub fn parse_time(tag: u8, v: &[u8]) -> Option<i64> {
    let s = std::str::from_utf8(v).ok()?;
    let s = s.strip_suffix('Z')?;
    if !s.bytes().all(|b| b.is_ascii_digit()) { return None; }
    let (year, rest) = match (tag, s.len()) {
        (0x17, 12) => { let yy: i64 = s[..2].parse().ok()?; (if yy >= 50 { 1900 + yy } else { 2000 + yy }, &s[2..]) }
        (0x18, 14) => (s[..4].parse::<i64>().ok()?, &s[4..]),
        _ => return None,
    };
    let f = |i: usize| rest[i..i + 2].parse::<i64>().ok();
    let (mo, d, h, mi, se) = (f(0)?, f(2)?, f(4)?, f(6)?, f(8)?);
    if !(1..=12).contains(&mo) || !(1..=31).contains(&d) || h > 23 || mi > 59 || se > 60 { return None; }
    Some(days_from_civil(year, mo, d) * 86_400 + h * 3600 + mi * 60 + se)
}

/// notAfter of a DER certificate in unix seconds; None when the bytes are not a certificate this reader understands.
pub fn not_after(der: &[u8]) -> Option<i64> {
    let (t, cert, _) = tlv(der)?;
    if t != 0x30 { return None; }
    let (t, tbs, _) = tlv(cert)?;
    if t != 0x30 { return None; }
    let mut rest = tbs;
    // [0] EXPLICIT version (optional), then serialNumber, signature, issuer, validity
    let (t, _, r) = tlv(rest)?;
    rest = if t == 0xa0 { r } else { tbs };
    for _ in 0..3 { rest = tlv(rest)?.2; }   // serialNumber, signature AlgorithmIdentifier, issuer Name
    let (t, validity, _) = tlv(rest)?;
    if t != 0x30 { return None; }
    let (_, _, after_not_before) = tlv(validity)?;
    let (t, v, _) = tlv(after_not_before)?;
    parse_time(t, v)
}

/// Whole days from `now` (unix seconds) to `not_after`, rounded down; negative once expired.
pub fn days_left(not_after: i64, now: i64) -> i64 {
    (not_after - now).div_euclid(86_400)
}

/// Unix seconds now (0 if the clock is before 1970).
pub fn now() -> i64 {
    std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map(|d| d.as_secs() as i64).unwrap_or(0)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn dates_convert_to_unix_seconds() {
        assert_eq!(parse_time(0x18, b"19700101000000Z"), Some(0));
        assert_eq!(parse_time(0x18, b"20300101000000Z"), Some(1_893_456_000));
        assert_eq!(parse_time(0x17, b"300101000000Z"), Some(1_893_456_000), "UTCTime YY < 50 is 20YY");
        assert_eq!(parse_time(0x17, b"491231235959Z"), Some(2_524_607_999));
        assert_eq!(parse_time(0x17, b"500101000000Z"), Some(-631_152_000), "UTCTime YY >= 50 is 19YY");
        assert_eq!(parse_time(0x18, b"20240229120000Z"), Some(1_709_208_000), "a leap day");
    }

    #[test]
    fn a_year_before_zero_march_converts_through_the_negative_era() {
        // Jan/Feb count to the previous civil year, so year 0000 January is year -1 inside the algorithm (era -1)
        assert_eq!(parse_time(0x18, b"00000101000000Z"), Some(-62_167_219_200), "0000-01-01");
        assert_eq!(parse_time(0x18, b"00000229000000Z"), Some(-62_162_121_600), "0000-02-29, year 0 is a leap year");
        assert_eq!(parse_time(0x18, b"00000301000000Z"), Some(-62_162_035_200), "0000-03-01");
    }

    #[test]
    fn minute_and_second_bounds_are_exact() {
        assert_eq!(parse_time(0x18, b"19700101002959Z"), Some(29 * 60 + 59), "minute 59 and second 59 are valid");
        assert_eq!(parse_time(0x18, b"19700101000060Z"), Some(60), "second 60 (a leap second) is valid");
        assert_eq!(parse_time(0x18, b"19700101000061Z"), None, "second 61");
        assert_eq!(parse_time(0x18, b"19700101006000Z"), None, "minute 60 with second 0");
        assert_eq!(parse_time(0x18, b"19700101230000Z"), Some(23 * 3600), "hour 23 is valid");
    }

    #[test]
    fn der_lengths_are_exact_at_the_short_and_long_form_boundaries() {
        // 0x80 is the indefinite-length marker, never a 128-byte short form
        let mut d = vec![0x30, 0x80];
        d.extend(vec![0u8; 128]);
        assert_eq!(tlv(&d), None, "0x80 is indefinite, not length 128");
        assert_eq!(tlv(&[0x30, 0x80, 0, 0]), None, "zero length-of-length bytes");
        // the largest short form
        let mut d = vec![0x04, 0x7f];
        d.extend(vec![7u8; 127]);
        let (t, c, r) = tlv(&d).unwrap();
        assert_eq!((t, c.len(), r.len()), (0x04, 127, 0));
        // length-of-length 4 is the widest accepted, 5 is refused even with the data present
        assert_eq!(tlv(&[0x04, 0x84, 0, 0, 0, 1, 0xaa, 0xbb]), Some((0x04, &[0xaa][..], &[0xbb][..])));
        assert_eq!(tlv(&[0x04, 0x85, 0, 0, 0, 0, 1, 0xaa]), None, "five length bytes");
        // a header that ends exactly at the end of the data is an empty element, one byte short is not an element
        assert_eq!(tlv(&[0x04, 0x81, 0x00]), Some((0x04, &[][..], &[][..])), "n=1, header only");
        assert_eq!(tlv(&[0x04, 0x83, 0, 0, 0]), Some((0x04, &[][..], &[][..])), "n=3, header only");
        assert_eq!(tlv(&[0x04, 0x81]), None, "n=1, length byte missing");
        assert_eq!(tlv(&[0x04, 0x83, 0, 0]), None, "n=3, one length byte missing");
        // a multi-byte length keeps its high byte: 0x012c = 300
        let mut d = vec![0x04, 0x82, 0x01, 0x2c];
        d.extend(vec![1u8; 300]);
        d.push(9);
        let (_, c, r) = tlv(&d).unwrap();
        assert_eq!((c.len(), r), (300, &[9u8][..]));
    }

    #[test]
    fn malformed_times_are_refused() {
        assert_eq!(parse_time(0x18, b"20300101000000"), None, "no Z");
        assert_eq!(parse_time(0x18, b"2030010100000Z"), None, "short");
        assert_eq!(parse_time(0x17, b"30010100000aZ"), None, "not digits");
        assert_eq!(parse_time(0x18, b"20301301000000Z"), None, "month 13");
        assert_eq!(parse_time(0x18, b"20300132000000Z"), None, "day 32");
        assert_eq!(parse_time(0x18, b"20300101240000Z"), None, "hour 24");
        assert_eq!(parse_time(0x04, b"20300101000000Z"), None, "wrong tag");
    }

    #[test]
    fn a_certificate_shaped_der_yields_its_not_after() {
        // Certificate { tbs { [0] v3, serial, sigalg, issuer, validity { 2020-01-01, 2030-01-01 } } }
        fn el(tag: u8, c: &[u8]) -> Vec<u8> {
            let mut v = vec![tag];
            if c.len() < 0x80 { v.push(c.len() as u8) } else { v.extend([0x82, (c.len() >> 8) as u8, c.len() as u8]) }
            v.extend(c);
            v
        }
        let validity = el(0x30, &[el(0x18, b"20200101000000Z"), el(0x17, b"300101000000Z")].concat());
        let tbs = el(0x30, &[el(0xa0, &el(0x02, &[2])), el(0x02, &[1]), el(0x30, &[]), el(0x30, &el(0x04, &vec![b'x'; 200])), validity].concat());
        let der = el(0x30, &[tbs.clone(), el(0x30, &[]), el(0x03, &[0])].concat());
        assert_eq!(not_after(&der), Some(1_893_456_000));
        // no version element (v1): the serial comes first
        let v1 = el(0x30, &[el(0x02, &[1]), el(0x30, &[]), el(0x30, &[]), el(0x30, &[el(0x17, b"200101000000Z"), el(0x18, b"20400101000000Z")].concat())].concat());
        assert_eq!(not_after(&el(0x30, &v1)), Some(2_208_988_800));
    }

    #[test]
    fn garbage_is_none_never_a_panic() {
        assert_eq!(not_after(&[]), None);
        assert_eq!(not_after(&[0x30]), None);
        assert_eq!(not_after(&[0x30, 0x84, 0xff, 0xff, 0xff, 0xff, 0]), None, "length beyond the data");
        assert_eq!(not_after(&[0x30, 0x80, 0, 0]), None, "indefinite length");
        assert_eq!(not_after(b"-----BEGIN CERTIFICATE-----"), None);
        assert_eq!(not_after(&[0x31, 0x00]), None, "a SET is not a certificate");
        for n in 0..64u8 { let _ = not_after(&vec![0x30; n as usize]); }
    }

    #[test]
    fn days_left_rounds_down_and_goes_negative() {
        assert_eq!(days_left(86_400 * 10, 0), 10);
        assert_eq!(days_left(86_400 * 10 - 1, 0), 9);
        assert_eq!(days_left(0, 1), -1);
        assert_eq!(days_left(0, 86_400), -1);
        assert_eq!(days_left(0, 86_401), -2);
    }
}
