//! The ride sample blob, as described in `spec/ride-blob.md`. The server decodes it to check uploads and to
//! score rides. The phone is what writes it.

use flate2::read::DeflateDecoder;
use std::io::Read;

pub const MAGIC: &[u8; 4] = b"TGS1";
const MAX_INFLATED: u64 = 16 * 1024 * 1024;
/// About 55 hours at one sample a second, and these limits keep a hostile blob inside the 128 MB container.
const MAX_SAMPLES: u64 = 200_000;

#[derive(Debug, Clone, Default, PartialEq)]
pub struct Sample {
    pub t_ms: i64,
    pub speed_kmh: Option<i32>,
    pub rpm: Option<i32>,
    pub throttle_pct: Option<i32>,
    pub gear: Option<i32>,
    pub brake: Option<bool>,
    pub fuel_pct: Option<i32>,
    pub odo_km: Option<f64>,
    pub lat: Option<f64>,
    pub lon: Option<f64>,
    pub alt_m: Option<f64>,
    pub battery_v: Option<i32>,
    pub engine_temp_raw: Option<i32>,
}

struct Reader<'a> {
    bytes: &'a [u8],
    at: usize,
}

impl Reader<'_> {
    fn varint(&mut self) -> Option<u64> {
        let mut out = 0u64;
        for shift in (0..64).step_by(7) {
            let b = *self.bytes.get(self.at)?;
            self.at += 1;
            out |= u64::from(b & 0x7f) << shift;
            if b & 0x80 == 0 {
                return Some(out);
            }
        }
        None
    }

    /// One column of `n` values: 0 for null, otherwise 1 plus the zigzag delta from the last non-null value.
    fn column(&mut self, n: usize) -> Option<Vec<Option<i64>>> {
        let mut out = Vec::with_capacity(n);
        let mut last = 0i64;
        for _ in 0..n {
            let v = self.varint()?;
            if v == 0 {
                out.push(None);
            } else {
                let z = v - 1;
                let delta = ((z >> 1) as i64) ^ -((z & 1) as i64);
                last = last.checked_add(delta)?;
                out.push(Some(last));
            }
        }
        Some(out)
    }
}

/// Decodes a blob; `None` if it isn't a well-formed one.
pub fn decode(blob: &[u8]) -> Option<Vec<Sample>> {
    if blob.len() < 5 || &blob[..4] != MAGIC {
        return None;
    }
    let mut body = Vec::new();
    DeflateDecoder::new(&blob[4..]).take(MAX_INFLATED + 1).read_to_end(&mut body).ok()?;
    if body.len() as u64 > MAX_INFLATED {
        return None;
    }
    let mut r = Reader { bytes: &body, at: 0 };
    let n = r.varint()?;
    if n > MAX_SAMPLES {
        return None;
    }
    let n = n as usize;
    let t = r.column(n)?;
    let speed = r.column(n)?;
    let rpm = r.column(n)?;
    let throttle = r.column(n)?;
    let gear = r.column(n)?;
    let brake = r.column(n)?;
    let fuel = r.column(n)?;
    let odo = r.column(n)?;
    let lat = r.column(n)?;
    let lon = r.column(n)?;
    let alt = r.column(n)?;
    let battery = r.column(n)?;
    let temp = r.column(n)?;
    if r.at != body.len() {
        return None;
    }
    let int = |v: Option<i64>| v.and_then(|x| i32::try_from(x).ok());
    let mut out = Vec::with_capacity(n);
    for i in 0..n {
        out.push(Sample {
            t_ms: t[i]?,
            speed_kmh: int(speed[i]),
            rpm: int(rpm[i]),
            throttle_pct: int(throttle[i]),
            gear: int(gear[i]),
            brake: brake[i].map(|b| b != 0),
            fuel_pct: int(fuel[i]),
            odo_km: odo[i].map(|x| x as f64 / 1e3),
            lat: lat[i].map(|x| x as f64 / 1e7),
            lon: lon[i].map(|x| x as f64 / 1e7),
            alt_m: alt[i].map(|x| x as f64 / 10.0),
            battery_v: int(battery[i]),
            engine_temp_raw: int(temp[i]),
        });
    }
    Some(out)
}
