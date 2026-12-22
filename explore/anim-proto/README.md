# Animation prototype, round one (2026-12-22)

Cartoony 3D dancers that step and bounce on the beat, played from
timelines exported from the Java engine.  The brief is
[`../handoff/animation-prototype.md`](../handoff/animation-prototype.md);
this is what was built and what was learned.  There is no speech, no Rust
and no live Java.

## Run it

Needs Godot 4.6 (made with 4.6.1).

```sh
godot --headless --path project --import   # once
godot --path project                       # play; pick sequence, cast, view, speed
godot --headless --path project -- --check --seq=1 --cast=kenney   # numbers
GODOT=godot ./render.sh 1 kenney out.mp4   # film it (needs ffmpeg)
```

`--seq` is 1 to 4; `--cast` is `kenney` or `big`; `--view` is 0 (caller),
1 (from above) or 2 (close); `--debug` shows landings and holds.  Drag to
move the camera in views 1 and 2.

To export again, or to add a sequence (a file in `sequences/`, and its
name in `SEQUENCES` in `main.gd`), build the engine with `ant jar`, then
`export/export.sh /path/to/SDR`.  The data here came from `main` at
167ffd9.

## What is where

- `export/ExportTimeline.java`: calls in, JSON out: positions and facings
  8 times a beat, and the `DancerPath` segments.
- `project/motion.gd`: the choreography of the body.  Plans every step and
  hand hold when a timeline is loaded, then answers "where is this foot at
  beat t?".  No nodes, no state: this is the part to move to Rust, if any.
- `project/dancer.gd`: puts a character's bones where `motion.gd` says.
- `project/main.gd`: hall, clock, camera, sound, controls, checks.

## How the dancers move

- **All of it is procedural.**  The characters' own animations aren't used.
  Forward, sideways, backward and turning steps come from one rule: a foot
  lands on each beat, on alternate feet, where the body will be half way
  through the time that foot carries it.  A foot already in the right place
  stays put.
- **Two steps in a beat** when a dancer has over 1.25 units to go, or turns
  more than about 125 degrees.  That is a quarter to a third of the steps
  in most sequences (see "The engine's paths" below).
- **Hands** are guessed from the formation: dancers side by side within
  2.45 units join inside hands, nearest pairs first; four who turn about
  one centre (`FOUR_DANCERS`, `SQUARE_CENTER`) make a star.
- **A unit is 0.34 m**, about 0.4 of a Kenney character's height, a bit
  over the stride of its walk cycle (0.28 m).  Any less and heads collide
  and arms have no room.
- Kenney's heads are drawn at 88% of their size, for the same reason.

## Measured (`--check`)

| | Kenney | Big monsters |
|---|---|---|
| Planted feet drift, 99% of the time | under 5 mm | 0 |
| Planted feet drift, worst | 141 mm, once (below) | 0 |
| Hands apart in a hold, average | 2-6 mm | 1-3 mm |
| Hands apart, worst (joining or letting go) | 248 mm | 272 mm |
| Closest two bodies come | 423 mm | 423 mm |

In the filmed sound the clicks are within 2 ms of the beat.  Frame rates on
a real GPU and on the Pixel have **not** been measured: this was made on a
machine without a GPU, and filmed offline.

## The characters

- **Kenney's Mini Characters** (CC0): seven bones; no elbows or knees, so no
  two-bone IK.  Each leg swings from the hip, stretches a little, and rolls
  from heel to toe; each arm swings and stretches.  At this scale it looks
  right.  Straight arms are fine for couples, waves and stars; a swing or a
  courtesy turn would need elbows.
- **Quaternius's Ultimate Monsters, "Big"** (CC0; the licence file in the
  pack names another pack, but his site says CC0 for this one): one skeleton for all 16,
  with elbows, knees and fingers.  Two-bone IK, done in `dancer.gd` rather
  than with `TwoBoneIK3D`, so a pose depends only on the beat.
- Neither set has cycles for sideways, backward or turning steps, and with
  the step planner neither needs them.

| Pack | Walk | Sideways | Back | Turn | Licence |
|---|---|---|---|---|---|
| Kenney Mini Characters | 0.67 s | - | - | - | CC0 |
| Quaternius Ultimate Monsters, Big | 1.00 s | - | - | - | CC0 |
| KayKit Adventurers | 1.07 s | run only, 0.80 s | 1.07 s | - | CC0 |
| Chickensoft chicken | 0.80 s | walk, 0.80 s | - | - | CC-BY 4.0 (animations CC0) |
| Godot TPS demo robot | 1.25 s | 0.83 s | 0.83 s | - | CC-BY 3.0 |
| Quaternius animation libraries 1, 2 (free) | 1.33 s | - | - | - | CC0 |
| GDQuest Gobot | 0.80 s | - | - | - | CC-BY 4.0 until 2026-05-16, then NC |

Times are for a cycle of two steps.

## The engine's paths

Worth a look in the engine; the prototype works round all of these.

- **Dancers walk through each other.**  In sequence 4, at beat 32, "girls
  trade" (from the ends of lines, facing the same way) sends 1G and 2G
  through the same point, and 3G and 4G too.  `motion.gd` makes them pass
  right shoulders.
- **Speeds are uneven.**  The nominal speed is 1 unit a beat, but paths
  reach 3 to 6 for a moment.  The worst: at beat 35 of sequence 4 (the end
  of "pass thru") 1B goes 4 units in one beat, then stops dead at 36.  That
  is the 141 mm slip above.  Some of it is the formation closing up again,
  crammed into the call's last beat.
- `motion.gd` smooths positions and facings (Gaussian, sigma 0.3 and 0.18
  beats), which cuts corners slightly.

## Next

- On a real GPU and the Pixel: frame rate, and the feel of the live
  controls.
- Holds from the engine instead of guesses; which hand, and what kind
  (forearm, handshake, star, swing).
- Elbows for Kenney's characters, if swings look too stiff.
- Bows, claps and twirls on top.
