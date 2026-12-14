//! The wrong-turn scenario from the plan's simulation: a sprinter ahead takes the wrong road at a junction, two
//! riders stay on the main road. Synthetic: this proves the maths, not how it does on a real ride.

use std::f64::consts::TAU;
use twistgrip_api::rideline::{Place, RideLine};

const STEP: f64 = 5.0;

fn build(n: usize, start: (f64, f64), h0: f64, turn: impl Fn(usize) -> f64) -> Vec<(f64, f64)> {
    let (mut x, mut y, mut h) = (start.0, start.1, h0);
    let mut p = vec![(x, y)];
    for i in 0..n {
        h += turn(i);
        x += STEP * h.cos();
        y += STEP * h.sin();
        p.push((x, y));
    }
    p
}

fn at(p: &[(f64, f64)], s: f64) -> (f64, f64) {
    let i = ((s / STEP) as usize).min(p.len() - 2);
    let f = s / STEP - i as f64;
    (p[i].0 + (p[i + 1].0 - p[i].0) * f, p[i].1 + (p[i + 1].1 - p[i].1) * f)
}

struct Noise(u64);

impl Noise {
    fn unit(&mut self) -> f64 {
        self.0 = self.0.wrapping_mul(6_364_136_223_846_793_005).wrapping_add(1_442_695_040_888_963_407);
        ((self.0 >> 11) as f64 / (1u64 << 53) as f64).max(1e-12)
    }
    fn gauss(&mut self, sd: f64) -> f64 {
        sd * (-2.0 * self.unit().ln()).sqrt() * (TAU * self.unit()).cos()
    }
}

fn median(v: &mut [f64]) -> f64 {
    v.sort_by(f64::total_cmp);
    v[v.len() / 2]
}

#[test]
fn a_wrong_turn_ahead_leaves_the_others_measured_on_their_road() {
    let main = build(6000, (0.0, 0.0), 0.0, |i| 0.012 * (i as f64 / 90.0).sin());
    let junction = 9000.0;
    let j = (junction / STEP) as usize;
    let heading = (main[j + 1].1 - main[j].1).atan2(main[j + 1].0 - main[j].0);
    let wrong = build(1200, main[j], heading, |i| if i < 200 { 0.004 } else { 0.0 });

    let mut noise = Noise(11);
    let mut s = [300.0, 150.0, 0.0];
    let mut line = RideLine::default();
    let mut places: [Option<Place>; 3] = [None; 3];
    let (mut together, mut after, mut straight) = (vec![], vec![], vec![]);
    let (mut sprinter_split, mut checks) = (0, 0);
    let mut t = 0.0;
    while s[1] < junction + 4000.0 {
        t += 2.0;
        for (k, v) in [28.0, 19.0, 18.5].iter().enumerate() {
            s[k] += (v + 3.0 * (t / (40.0 + k as f64 * 17.0)).sin()) * 2.0;
        }
        let mut obs = [(0.0, 0.0); 3];
        for k in 0..3 {
            let p = if k == 0 && s[0] > junction { at(&wrong, s[0] - junction) } else { at(&main, s[k]) };
            obs[k] = (p.0 + noise.gauss(10.0), p.1 + noise.gauss(10.0));
        }
        for k in 0..3 {
            places[k] = line.observe(places[k], obs[k]);
        }
        if t < 120.0 {
            continue;
        }
        let truth = (s[1] - s[2]).abs();
        let (Some(b), Some(c)) = (places[1], places[2]) else { continue };
        straight.push(((obs[1].0 - obs[2].0).hypot(obs[1].1 - obs[2].1) - truth).abs());
        if s[1] > junction + 1500.0 && s[2] > junction + 1500.0 {
            assert_eq!(b.branch, c.branch, "riders on the main road split at t={t}");
            after.push(((b.along - c.along).abs() - truth).abs());
        } else if b.branch == c.branch {
            together.push(((b.along - c.along).abs() - truth).abs());
        }
        if s[1] > junction + 1500.0 {
            checks += 1;
            sprinter_split += i32::from(places[0].is_some_and(|a| a.branch != b.branch));
        }
    }
    assert!(line.branches() >= 2, "the wrong road never opened a branch");
    assert!(sprinter_split * 100 / checks > 90, "sprinter shown on another road only {sprinter_split} of {checks}");
    let (before, later) = (median(&mut together), median(&mut after));
    assert!(before < 60.0, "same-road median error {before}");
    assert!(later < 60.0, "after the split, median error {later}");
    println!("median error: before {before:.0} m, after split {later:.0} m, straight line {:.0} m", median(&mut straight));
}

#[test]
fn signal_lost_at_the_front_extends_the_line_and_a_lost_rider_behind_finds_it_again() {
    let mut line = RideLine::default();
    let mut lead = None;
    for i in 0..30 {
        lead = line.observe(lead, (i as f64 * 100.0, 0.0));
    }
    // 2 km with no fix, then back: still the same line.
    lead = line.observe(lead, (5000.0, 0.0));
    assert_eq!(lead.unwrap().branch, 0);
    assert_eq!(line.branches(), 1);
    assert!((lead.unwrap().along - 5000.0).abs() < 1.0);

    // A rider behind drops out for a while and reappears far along: the window misses, the search doesn't.
    let mut behind = line.observe(None, (200.0, 10.0));
    assert!((behind.unwrap().along - 200.0).abs() < 1.0);
    behind = line.observe(behind, (2500.0, 10.0));
    assert_eq!(behind.unwrap().branch, 0);
    assert!((behind.unwrap().along - 2500.0).abs() < 1.0);
    assert_eq!(line.branches(), 1);

    // Someone who started somewhere else has no place on the line until they reach it.
    assert_eq!(line.observe(None, (0.0, 3000.0)), None);
}
