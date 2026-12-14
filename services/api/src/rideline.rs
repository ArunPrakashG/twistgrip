//! The ride line: one shared path laid by whoever is furthest along, so the gap between two riders follows
//! the road and no lead rider is needed. A rider well off the line opens a new branch, so a wrong turn doesn't
//! drag everyone else's distances. Measured against a simulation in `tests/rideline.rs`.

/// Points closer than this add noise, not shape.
const POINT_SPACING_M: f64 = 100.0;
/// Within this of a line counts as on it.
const ON_LINE_M: f64 = 150.0;
/// A rider at the end of the line is extending it however far they've come, as after a tunnel.
const MAX_JUMP_M: f64 = 5_000.0;
const MAX_BRANCHES: usize = 32;
const MAX_POINTS: usize = 50_000;

pub type Point = (f64, f64);

#[derive(Default)]
struct Branch {
    points: Vec<Point>,
    /// Distance along the branch at each point.
    along: Vec<f64>,
}

struct Hit {
    error: f64,
    index: usize,
    along: f64,
}

fn dist(a: Point, b: Point) -> f64 {
    (a.0 - b.0).hypot(a.1 - b.1)
}

impl Branch {
    fn add(&mut self, q: Point) {
        match self.points.last() {
            Some(&last) if dist(last, q) < POINT_SPACING_M => {}
            Some(&last) => {
                self.along.push(self.along.last().unwrap_or(&0.0) + dist(last, q));
                self.points.push(q);
            }
            None => {
                self.along.push(0.0);
                self.points.push(q);
            }
        }
    }

    fn end(&self) -> f64 {
        *self.along.last().unwrap_or(&0.0)
    }

    /// The nearest place on the segments between `lo` and `hi`.
    fn project(&self, q: Point, lo: usize, hi: usize) -> Option<Hit> {
        if self.points.len() == 1 {
            return Some(Hit { error: dist(self.points[0], q), index: 0, along: 0.0 });
        }
        let hi = hi.min(self.points.len().saturating_sub(1));
        let mut best: Option<Hit> = None;
        for i in lo..hi {
            let (a, c) = (self.points[i], self.points[i + 1]);
            let (dx, dy) = (c.0 - a.0, c.1 - a.1);
            let len2 = (dx * dx + dy * dy).max(1.0);
            let t = (((q.0 - a.0) * dx + (q.1 - a.1) * dy) / len2).clamp(0.0, 1.0);
            let error = dist((a.0 + t * dx, a.1 + t * dy), q);
            if best.as_ref().is_none_or(|b| error < b.error) {
                best = Some(Hit { error, index: i, along: self.along[i] + t * len2.sqrt() });
            }
        }
        best
    }
}

/// Where one rider is on the line.
#[derive(Clone, Copy, Debug, PartialEq)]
pub struct Place {
    pub branch: usize,
    index: usize,
    pub along: f64,
}

#[derive(Default)]
pub struct RideLine {
    branches: Vec<Branch>,
    points: usize,
}

impl RideLine {
    pub fn branches(&self) -> usize {
        self.branches.len()
    }

    fn nearest(&self, q: Point) -> Option<(usize, Hit)> {
        let hits = self.branches.iter().enumerate().filter_map(|(b, l)| Some((b, l.project(q, 0, usize::MAX)?)));
        hits.filter(|(_, h)| h.error < ON_LINE_M).min_by(|a, b| a.1.error.total_cmp(&b.1.error))
    }

    fn extend(&mut self, branch: usize, q: Point) {
        if self.points < MAX_POINTS {
            let before = self.branches[branch].points.len();
            self.branches[branch].add(q);
            self.points += self.branches[branch].points.len() - before;
        }
    }

    /// Takes one position from a rider, updating the line and where the rider is on it. A rider stays off the
    /// line (`None`) until they come near it.
    pub fn observe(&mut self, place: Option<Place>, q: Point) -> Option<Place> {
        if self.branches.is_empty() {
            self.branches.push(Branch::default());
            self.extend(0, q);
            return Some(Place { branch: 0, index: 0, along: 0.0 });
        }
        let Some(place) = place else {
            return self.nearest(q).map(|(branch, h)| Place { branch, index: h.index, along: h.along });
        };
        let line = &self.branches[place.branch];
        let hit = line.project(q, place.index.saturating_sub(3), place.index + 6);
        if let Some(h) = &hit {
            // Past the end of the line is not off the line.
            if h.along >= line.end() - 1.0 && h.error < MAX_JUMP_M {
                let (index, past) = (h.index, h.along + h.error);
                self.extend(place.branch, q);
                let line = &self.branches[place.branch];
                let along = if dist(*line.points.last().expect("not empty"), q) < 1.0 { line.end() } else { past };
                return Some(Place { branch: place.branch, index, along });
            }
            if h.error < ON_LINE_M {
                return Some(Place { branch: place.branch, index: h.index, along: h.along });
            }
        }
        if let Some((branch, h)) = self.nearest(q) {
            return Some(Place { branch, index: h.index, along: h.along });
        }
        if self.branches.len() >= MAX_BRANCHES {
            return Some(place);
        }
        // Off every line: a new branch from where they left this one.
        let from = line.points[place.index.min(line.points.len() - 1)];
        let mut fresh = Branch::default();
        fresh.add(from);
        fresh.add(q);
        self.points += fresh.points.len();
        self.branches.push(fresh);
        Some(Place { branch: self.branches.len() - 1, index: 0, along: 0.0 })
    }
}
