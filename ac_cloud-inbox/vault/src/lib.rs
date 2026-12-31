//! Matrix secret storage and encrypted attachments for Cloud Inbox (#2498), on matrix-sdk-crypto's `SecretStorageKey`,
//! `AttachmentEncryptor` and `AttachmentDecryptor`. This crate only turns their types into strings and bytes.

use std::io::{Cursor, Read};

use matrix_sdk_crypto::secret_storage::{AesHmacSha2EncryptedData, SecretStorageKey};
use matrix_sdk_crypto::{AttachmentDecryptor, AttachmentEncryptor, MediaEncryptionInfo};
use ruma::events::secret::request::SecretName;
use ruma::events::secret_storage::key::SecretStorageKeyEventContent;
use ruma::events::EventContentFromType;
use serde_json::{json, value::to_raw_value, Value};

uniffi::setup_scaffolding!();

const KEY_LENGTH: usize = 32;

/// A sealed secret or a key check, each part in base64 as account data holds it.
#[derive(uniffi::Record)]
pub struct Sealed {
    pub iv: String,
    pub ciphertext: String,
    pub mac: String,
}

/// The ciphertext of a file and what opens it.
#[derive(uniffi::Record)]
pub struct SealedData {
    pub bytes: Vec<u8>,
    pub key: String,
    pub iv: String,
    pub sha256: String,
}

/// A key description as account data holds it; `check` is its `iv` and `mac`, left out for a description with no check.
fn description(check: Option<(&str, &str)>) -> Option<SecretStorageKeyEventContent> {
    let content = match check {
        Some((iv, mac)) => json!({"algorithm": "m.secret_storage.v1.aes-hmac-sha2", "iv": iv, "mac": mac}),
        None => json!({"algorithm": "m.secret_storage.v1.aes-hmac-sha2"}),
    };
    SecretStorageKeyEventContent::from_parts("m.secret_storage.key.vault", &to_raw_value(&content).ok()?).ok()
}

/// The 32 bytes written out as a recovery key: the library takes a key in that form only.
fn written(key: &[u8]) -> Option<String> {
    if key.len() != KEY_LENGTH {
        return None;
    }
    let mut all = vec![0x8b, 0x01];
    all.extend_from_slice(key);
    all.push(all.iter().fold(0, |parity, byte| parity ^ byte));
    Some(bs58::encode(all).into_string())
}

fn storage_key(key: &[u8], check: Option<(&str, &str)>) -> Option<SecretStorageKey> {
    SecretStorageKey::from_account_data(&written(key)?, description(check)?).ok()
}

/// The 32 bytes of a recovery key as the library parses it; None when `text` is not one.
#[uniffi::export]
pub fn recovery_key_bytes(text: String) -> Option<Vec<u8>> {
    let key = SecretStorageKey::from_account_data(&text, description(None)?).ok()?;
    let spelled: String = key.to_base58().split_whitespace().collect();
    bs58::decode(spelled).into_vec().ok()?.get(2..2 + KEY_LENGTH).map(<[u8]>::to_vec)
}

/// Whether `iv` and `mac` are the check of `key`. A description that lacks either is no check: nothing opens it.
#[uniffi::export]
pub fn key_opens(key: Vec<u8>, iv: String, mac: String) -> bool {
    !iv.is_empty() && !mac.is_empty() && storage_key(&key, Some((&iv, &mac))).is_some()
}

fn seal(key: &[u8], name: &str, plain: Vec<u8>) -> Option<Sealed> {
    let data = storage_key(key, None)?.encrypt(plain, &SecretName::from(name));
    let value = serde_json::to_value(data).ok()?;
    let part = |field: &str| value.get(field).and_then(Value::as_str).map(str::to_owned);
    Some(Sealed { iv: part("iv")?, ciphertext: part("ciphertext")?, mac: part("mac")? })
}

/// The check a key description carries: 32 zero bytes sealed under no name. None when `key` is not 32 bytes.
#[uniffi::export]
pub fn key_check(key: Vec<u8>) -> Option<Sealed> {
    seal(&key, "", vec![0; KEY_LENGTH])
}

/// None when `key` is not 32 bytes.
#[uniffi::export]
pub fn seal_secret(key: Vec<u8>, name: String, secret: String) -> Option<Sealed> {
    seal(&key, &name, secret.into_bytes())
}

/// None when the secret was altered, or sealed under another key or name.
#[uniffi::export]
pub fn open_secret(key: Vec<u8>, name: String, iv: String, ciphertext: String, mac: String) -> Option<String> {
    let data: AesHmacSha2EncryptedData =
        serde_json::from_value(json!({"iv": iv, "ciphertext": ciphertext, "mac": mac})).ok()?;
    let plain = storage_key(&key, None)?.decrypt(&data, &SecretName::from(name.as_str())).ok()?;
    Some(String::from_utf8_lossy(&plain).into_owned())
}

/// A file under a fresh key and counter block. None only if the library's description of them lacks a part.
#[uniffi::export]
pub fn seal_file(bytes: Vec<u8>) -> Option<SealedData> {
    let mut plain = Cursor::new(bytes);
    let mut encryptor = AttachmentEncryptor::new(&mut plain);
    let mut sealed = Vec::new();
    encryptor.read_to_end(&mut sealed).ok()?;
    let info = serde_json::to_value(encryptor.finish()).ok()?;
    let part = |pointer: &str| info.pointer(pointer).and_then(Value::as_str).map(str::to_owned);
    Some(SealedData { bytes: sealed, key: part("/key/k")?, iv: part("/iv")?, sha256: part("/hashes/sha256")? })
}

/// None when the ciphertext is not the one announced, or the key or counter block cannot be read.
#[uniffi::export]
pub fn open_file(bytes: Vec<u8>, key: String, iv: String, sha256: String) -> Option<Vec<u8>> {
    // Senders differ in base64 alphabet and padding; the key is read in the URL-safe one.
    let key = key.trim_end_matches('=').replace('+', "-").replace('/', "_");
    let info: MediaEncryptionInfo = serde_json::from_value(json!({
        "v": "v2",
        "key": {"kty": "oct", "alg": "A256CTR", "ext": true, "k": key, "key_ops": ["decrypt", "encrypt"]},
        "iv": iv,
        "hashes": {"sha256": sha256},
    }))
    .ok()?;
    let mut sealed = Cursor::new(bytes);
    let mut clear = Vec::new();
    AttachmentDecryptor::new(&mut sealed, info).ok()?.read_to_end(&mut clear).ok()?;
    Some(clear)
}
