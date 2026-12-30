//! Encryption at rest. Each user has a random data key, wrapped by a key derived from the master key
//! in `.env`. This protects a leaked database or backup, not a compromised running server.

use aes_gcm::aead::{Aead, KeyInit, Payload};
use aes_gcm::{Aes256Gcm, Key, Nonce};
use base64::Engine;
use base64::engine::general_purpose::URL_SAFE_NO_PAD;
use hkdf::Hkdf;
use hmac::{Hmac, Mac};
use rand::{Rng, RngCore};
use sha2::{Digest, Sha256};
use uuid::Uuid;

const VERSION: u8 = 1;
const NONCE_LEN: usize = 12;

#[derive(Clone)]
pub struct Crypto {
    wrap_key: [u8; 32],
    email_key: [u8; 32],
    nonce_key: [u8; 32],
    code_key: [u8; 32],
}

/// A user's unwrapped data key.
pub struct Dek([u8; 32]);

impl Crypto {
    pub fn new(master: &[u8; 32]) -> Self {
        let hk = Hkdf::<Sha256>::new(Some(b"twistgrip-api"), master);
        let derive = |info: &[u8]| {
            let mut out = [0u8; 32];
            hk.expand(info, &mut out).expect("32 bytes is a valid HKDF length");
            out
        };
        Self { wrap_key: derive(b"wrap"), email_key: derive(b"email-hash"), nonce_key: derive(b"sign-in-nonce"), code_key: derive(b"join-code") }
    }

    pub fn new_wrapped_dek(&self, user: Uuid) -> Vec<u8> {
        let mut dek = [0u8; 32];
        rand::thread_rng().fill_bytes(&mut dek);
        seal(&self.wrap_key, user.as_bytes(), &dek)
    }

    pub fn unwrap_dek(&self, user: Uuid, wrapped: &[u8]) -> Option<Dek> {
        let plain = open(&self.wrap_key, user.as_bytes(), wrapped)?;
        Some(Dek(plain.try_into().ok()?))
    }

    /// The form invites are matched on: trimmed, lower case, then a keyed hash, so a leaked table can't be
    /// checked against a list of addresses.
    pub fn email_hash(&self, email: &str) -> Vec<u8> {
        let mut mac = <Hmac<Sha256> as Mac>::new_from_slice(&self.email_key).expect("any key length");
        mac.update(email.trim().to_lowercase().as_bytes());
        mac.finalize().into_bytes().to_vec()
    }

    /// A join code is short enough to try them all, so a leaked table only holds it under a key.
    pub fn code_hash(&self, code: &str) -> Vec<u8> {
        let mut mac = <Hmac<Sha256> as Mac>::new_from_slice(&self.code_key).expect("any key length");
        mac.update(code.as_bytes());
        mac.finalize().into_bytes().to_vec()
    }

    /// A sign-in nonce: when it was made, some randomness, and a MAC over both.
    pub fn new_nonce(&self, now_s: i64) -> String {
        let mut raw = [0u8; 24];
        raw[..8].copy_from_slice(&now_s.to_be_bytes());
        rand::thread_rng().fill_bytes(&mut raw[8..]);
        let tag = self.nonce_tag(&raw);
        let mut out = raw.to_vec();
        out.extend_from_slice(&tag);
        URL_SAFE_NO_PAD.encode(out)
    }

    /// The time a nonce was made, if this server really made it.
    pub fn check_nonce(&self, nonce: &str) -> Option<i64> {
        let bytes = URL_SAFE_NO_PAD.decode(nonce).ok()?;
        if bytes.len() != 56 {
            return None;
        }
        let mut mac = <Hmac<Sha256> as Mac>::new_from_slice(&self.nonce_key).expect("any key length");
        mac.update(&bytes[..24]);
        mac.verify_slice(&bytes[24..]).ok()?;
        Some(i64::from_be_bytes(bytes[..8].try_into().ok()?))
    }

    fn nonce_tag(&self, raw: &[u8]) -> Vec<u8> {
        let mut mac = <Hmac<Sha256> as Mac>::new_from_slice(&self.nonce_key).expect("any key length");
        mac.update(raw);
        mac.finalize().into_bytes().to_vec()
    }
}

impl Dek {
    pub fn seal(&self, aad: &[u8], plain: &[u8]) -> Vec<u8> {
        seal(&self.0, aad, plain)
    }
    pub fn open(&self, aad: &[u8], sealed: &[u8]) -> Option<Vec<u8>> {
        open(&self.0, aad, sealed)
    }
}

fn seal(key: &[u8; 32], aad: &[u8], plain: &[u8]) -> Vec<u8> {
    let cipher = Aes256Gcm::new(Key::<Aes256Gcm>::from_slice(key));
    let mut nonce = [0u8; NONCE_LEN];
    rand::thread_rng().fill_bytes(&mut nonce);
    let ct = cipher.encrypt(Nonce::from_slice(&nonce), Payload { msg: plain, aad }).expect("AES-GCM sealing can't fail on this size");
    let mut out = Vec::with_capacity(1 + NONCE_LEN + ct.len());
    out.push(VERSION);
    out.extend_from_slice(&nonce);
    out.extend_from_slice(&ct);
    out
}

fn open(key: &[u8; 32], aad: &[u8], sealed: &[u8]) -> Option<Vec<u8>> {
    if sealed.len() < 1 + NONCE_LEN || sealed[0] != VERSION {
        return None;
    }
    let cipher = Aes256Gcm::new(Key::<Aes256Gcm>::from_slice(key));
    cipher.decrypt(Nonce::from_slice(&sealed[1..1 + NONCE_LEN]), Payload { msg: &sealed[1 + NONCE_LEN..], aad }).ok()
}

pub fn new_token() -> String {
    let mut raw = [0u8; 32];
    rand::thread_rng().fill_bytes(&mut raw);
    URL_SAFE_NO_PAD.encode(raw)
}

/// What a join code is made of: no 0, O, 1, I or L, which look alike, and no vowels, so it can't spell a word.
const CODE_LETTERS: &[u8] = b"23456789BCDFGHJKMNPQRSTVWXYZ";
const CODE_LEN: usize = 6;

/// A code to read out, without its dash: about 480 million of them.
pub fn new_code() -> String {
    let mut rng = rand::thread_rng();
    (0..CODE_LEN).map(|_| CODE_LETTERS[rng.gen_range(0..CODE_LETTERS.len())] as char).collect()
}

/// A code as someone typed it, in either case and with or without the dash. None if it can't be one.
pub fn typed_code(text: &str) -> Option<String> {
    let code: String = text.chars().filter(|c| !c.is_whitespace() && *c != '-').map(|c| c.to_ascii_uppercase()).collect();
    (code.len() == CODE_LEN && code.bytes().all(|b| CODE_LETTERS.contains(&b))).then_some(code)
}

pub fn sha256(data: &[u8]) -> Vec<u8> {
    Sha256::digest(data).to_vec()
}
