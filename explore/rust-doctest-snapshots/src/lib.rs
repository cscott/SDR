//! Just enough of `net.cscott.sdr.calls.Formation` to port some of its
//! jdoctests, written three ways:
//!
//! - [`Formation::only_selected`]: `insta` inline snapshots
//!   (`assert_snapshot!(value, @"...")`), the closest match to jdoctest.
//! - [`Formation::squared_set`]: `expect-test` (`expect![[...]]`).
//! - [`Formation::to_string_diagram`]: plain `assert_eq!` with `indoc!`.
//!
//! Positions are integers here; the real engine uses `Fraction`s.
//! `poc.sh` checks whether each style can rewrite its expected output
//! in place when that output changes.

use std::cmp::Ordering;
use std::fmt;

/// The direction a dancer faces.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Facing {
    North,
    East,
    South,
    West,
}

impl Facing {
    fn diagram_char(self) -> char {
        match self {
            Facing::North => '^',
            Facing::East => '>',
            Facing::South => 'v',
            Facing::West => '<',
        }
    }
    fn letter(self) -> char {
        match self {
            Facing::North => 'n',
            Facing::East => 'e',
            Facing::South => 's',
            Facing::West => 'w',
        }
    }
}

/// A dancer's location and facing direction.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct Position {
    pub x: i32,
    pub y: i32,
    pub facing: Facing,
}

impl Position {
    pub const fn new(x: i32, y: i32, facing: Facing) -> Self {
        Position { x, y, facing }
    }
    /// Top-to-bottom, then left-to-right (as in the Java code).
    fn sort_key(&self) -> (i32, i32) {
        (-self.y, self.x)
    }
}

impl fmt::Display for Position {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        write!(f, "{},{},{}", self.x, self.y, self.facing.letter())
    }
}

/// The eight dancers of a square.
#[derive(Clone, Copy, Debug, PartialEq, Eq, PartialOrd, Ord, Hash)]
pub enum StandardDancer {
    Couple1Boy,
    Couple1Girl,
    Couple2Boy,
    Couple2Girl,
    Couple3Boy,
    Couple3Girl,
    Couple4Boy,
    Couple4Girl,
}

impl StandardDancer {
    pub fn couple_number(self) -> u8 {
        self as u8 / 2 + 1
    }
    pub fn is_boy(self) -> bool {
        self as u8 % 2 == 0
    }
    pub fn is_head(self) -> bool {
        self.couple_number() % 2 == 1
    }
    pub fn is_side(self) -> bool {
        !self.is_head()
    }
    /// Two-character name used in diagrams, eg `1B`.
    pub fn short_name(self) -> String {
        format!("{}{}", self.couple_number(), if self.is_boy() { 'B' } else { 'G' })
    }
}

impl fmt::Display for StandardDancer {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        let sex = if self.is_boy() { "BOY" } else { "GIRL" };
        write!(f, "COUPLE {} {}", self.couple_number(), sex)
    }
}

/// Join with `,`, the way Rhino prints a JavaScript array.
pub fn js_list<T: fmt::Display>(items: &[T]) -> String {
    items.iter().map(T::to_string).collect::<Vec<_>>().join(",")
}

/// Dancers at positions, some of them selected.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct Formation {
    // Ordered, like the Java LinkedHashMap / LinkedHashSet.
    location: Vec<(StandardDancer, Position)>,
    selected: Vec<StandardDancer>,
}

impl Formation {
    /// A formation with every dancer selected.
    pub fn new(location: Vec<(StandardDancer, Position)>) -> Self {
        let selected = location.iter().map(|(d, _)| *d).collect();
        Formation { location, selected }
    }

    /// Starting formation for 8-couple dancing.
    ///
    /// Ported from the `SQUARED_SET` jdoctest, in `expect-test` style:
    ///
    /// ```
    /// # use expect_test::expect;
    /// use sdr_poc::Formation;
    /// expect![[r#"
    ///          3Gv  3Bv
    ///
    ///     4B>            2G<
    ///
    ///     4G>            2B<
    ///
    ///          1B^  1G^"#]]
    /// .assert_eq(&Formation::squared_set().to_string_diagram());
    /// ```
    pub fn squared_set() -> Self {
        use Facing::*;
        use StandardDancer::*;
        Formation::new(vec![
            (Couple3Girl, Position::new(-1, 3, South)),
            (Couple3Boy, Position::new(1, 3, South)),
            (Couple4Boy, Position::new(-3, 1, East)),
            (Couple2Girl, Position::new(3, 1, West)),
            (Couple4Girl, Position::new(-3, -1, East)),
            (Couple2Boy, Position::new(3, -1, West)),
            (Couple1Boy, Position::new(-1, -3, North)),
            (Couple1Girl, Position::new(1, -3, North)),
        ])
    }

    pub fn location(&self, d: StandardDancer) -> Option<Position> {
        self.location.iter().find(|(e, _)| *e == d).map(|(_, p)| *p)
    }

    /// The dancers, top-to-bottom then left-to-right.
    pub fn sorted_dancers(&self) -> Vec<StandardDancer> {
        let mut v: Vec<_> = self.location.clone();
        v.sort_by(|(d1, p1), (d2, p2)| match p1.sort_key().cmp(&p2.sort_key()) {
            Ordering::Equal => d1.cmp(d2),
            c => c,
        });
        v.into_iter().map(|(d, _)| d).collect()
    }

    /// Build a new formation with only the given dancers selected.
    pub fn select(&self, dancers: &[StandardDancer]) -> Self {
        let selected = self
            .location
            .iter()
            .map(|(d, _)| *d)
            .filter(|d| dancers.contains(d))
            .collect();
        Formation { location: self.location.clone(), selected }
    }

    /// Create a new formation containing only the selected dancers from this
    /// formation.
    ///
    /// Ported from the `onlySelected()` jdoctest, in `insta` inline-snapshot
    /// style.  The Java original:
    ///
    /// ```text
    /// js> f = Formation.SQUARED_SET ; undefined
    /// js> sides = [d for each (d in Iterator(f.sortedDancers())) if (d.isSide())]
    /// COUPLE 4 BOY,COUPLE 2 GIRL,COUPLE 4 GIRL,COUPLE 2 BOY
    /// js> f2 = f.select(Arrays.asList(sides)).onlySelected()
    /// net.cscott.sdr.calls.Formation[
    ///   location={COUPLE 4 BOY=-3,1,e, COUPLE 2 GIRL=3,1,w, COUPLE 4 GIRL=-3,-1,e, COUPLE 2 BOY=3,-1,w}
    ///   selected=[COUPLE 4 BOY, COUPLE 2 GIRL, COUPLE 4 GIRL, COUPLE 2 BOY]
    /// ]
    /// js> f2.toStringDiagram()
    /// 4B>            2G<
    ///
    /// 4G>            2B<
    /// ```
    ///
    /// In Rust:
    ///
    /// ```
    /// # use insta::assert_snapshot;
    /// use sdr_poc::{Formation, js_list};
    /// let f = Formation::squared_set();
    /// let sides: Vec<_> = f.sorted_dancers().into_iter().filter(|d| d.is_side()).collect();
    /// assert_snapshot!(js_list(&sides), @"COUPLE 4 BOY,COUPLE 2 GIRL,COUPLE 4 GIRL,COUPLE 2 BOY");
    /// let f2 = f.select(&sides).only_selected();
    /// assert_snapshot!(f2, @r"
    /// Formation[
    ///   location={COUPLE 4 BOY=-3,1,e, COUPLE 2 GIRL=3,1,w, COUPLE 4 GIRL=-3,-1,e, COUPLE 2 BOY=3,-1,w}
    ///   selected=[COUPLE 4 BOY, COUPLE 2 GIRL, COUPLE 4 GIRL, COUPLE 2 BOY]
    /// ]
    /// ");
    /// assert_snapshot!(f2.to_string_diagram_with_prefix("|"), @r"
    /// |4B>            2G<
    /// |
    /// |4G>            2B<
    /// ");
    /// ```
    pub fn only_selected(&self) -> Self {
        Formation::new(
            self.location
                .iter()
                .filter(|(d, _)| self.selected.contains(d))
                .cloned()
                .collect(),
        )
    }

    /// An ascii-art diagram of this formation, with no trailing newline.
    ///
    /// Plain `assert_eq!` with `indoc!`.  Note `indoc!` keeps the leading
    /// newline unless the string starts right after the quote.
    ///
    /// ```
    /// # use indoc::indoc;
    /// use sdr_poc::{Formation, StandardDancer::*};
    /// let f = Formation::squared_set().select(&[Couple1Boy, Couple1Girl]).only_selected();
    /// assert_eq!(f.to_string_diagram(), indoc! {"
    ///     1B^  1G^"}.trim_start_matches('\n'));
    /// ```
    pub fn to_string_diagram(&self) -> String {
        self.to_string_diagram_with_prefix("")
    }

    /// The diagram with `prefix` at the start of each line.  Snapshot
    /// tools strip indentation common to every line; a prefix such as `|`
    /// makes the whitespace after it significant.
    ///
    /// ```
    /// # use insta::assert_snapshot;
    /// use sdr_poc::Formation;
    /// assert_snapshot!(Formation::squared_set().to_string_diagram_with_prefix("|"), @r"
    /// |     3Gv  3Bv
    /// |
    /// |4B>            2G<
    /// |
    /// |4G>            2B<
    /// |
    /// |     1B^  1G^
    /// ");
    /// ```
    pub fn to_string_diagram_with_prefix(&self, prefix: &str) -> String {
        // Port of Formation.GridString: rows grow as needed, empty rows
        // stay empty, and y runs upward.
        let mut cells: Vec<(i32, i32, char)> = Vec::new();
        for d in self.sorted_dancers() {
            let p = self.location(d).unwrap();
            // Java's Math.round(x * 5/2) rounds halves toward +infinity.
            let x = (5 * p.x + 1).div_euclid(2);
            let name: Vec<char> = d.short_name().chars().collect();
            cells.push((x, p.y, p.facing.diagram_char()));
            cells.push((x - 2, p.y, name[0]));
            cells.push((x - 1, p.y, name[1]));
        }
        let Some(minx) = cells.iter().map(|c| c.0).min() else {
            return String::new();
        };
        let miny = cells.iter().map(|c| c.1).min().unwrap();
        let maxy = cells.iter().map(|c| c.1).max().unwrap();
        let mut rows = Vec::new();
        for y in (miny..=maxy).rev() {
            let mut row: Vec<char> = Vec::new();
            for &(x, _, c) in cells.iter().filter(|c| c.1 == y) {
                let i = (x - minx) as usize;
                if row.len() <= i {
                    row.resize(i + 1, ' ');
                }
                row[i] = c;
            }
            rows.push(format!("{prefix}{}", row.into_iter().collect::<String>()));
        }
        rows.join("\n")
    }
}

impl fmt::Display for Formation {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        let loc: Vec<String> = self.location.iter().map(|(d, p)| format!("{d}={p}")).collect();
        let sel: Vec<String> = self.selected.iter().map(|d| d.to_string()).collect();
        writeln!(f, "Formation[")?;
        writeln!(f, "  location={{{}}}", loc.join(", "))?;
        writeln!(f, "  selected=[{}]", sel.join(", "))?;
        write!(f, "]")
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    /// Control: the same check as a unit test, where inline-snapshot
    /// rewriting is known to work.
    #[test]
    fn heads_diagram() {
        let f = Formation::squared_set();
        let heads: Vec<_> = f.sorted_dancers().into_iter().filter(|d| d.is_head()).collect();
        insta::assert_snapshot!(f.select(&heads).only_selected().to_string_diagram_with_prefix("|"), @"
        |3Gv  3Bv
        |
        |
        |
        |
        |
        |1B^  1G^
        ");
    }
}
