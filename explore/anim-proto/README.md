# Animation prototype (2026-12-22)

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
godot --headless --path project -- --check --seq=1 --cast=people   # numbers
GODOT=godot ./render.sh 1 people out.mp4   # film it (needs ffmpeg)
```

`--seq` is 1 to 4; `--cast` is `people` or `monsters`; `--mix=N` picks other
couples (0, the default, is the first four); `--hard` is hard mode;
`--colors=e0483a,3fa66a,...` sets the couples' colours; `--view` is 0
(caller), 1 (from above) or 2 (close); `--debug` shows landings and holds;
`--parade --out=DIR` saves pictures of every couple in the cast.  All but the
last two are in the controls as well.  Drag to move the camera in views 1 and 2.

To export again, or to add a sequence (a file in `sequences/`, and its
name in `SEQUENCES` in `main.gd`), build the engine with `ant jar`, then
`export/export.sh /path/to/SDR`.  The data here came from `main` at
167ffd9.

## What is where

- `export/ExportTimeline.java`: calls in, JSON out: positions, facings and
  handholds 8 times a beat, and the `DancerPath` segments.
- `project/motion.gd` (about 320 lines): the choreography of the body.  Plans
  every step when a timeline is loaded, then answers "where is this foot at
  beat t?".  No nodes, no state: this is the part to move to Rust, if any.
- `project/dancer.gd` (200): puts a character's body, head, feet and hands
  where `motion.gd` says.  Common to all characters.
- `project/rig_kenney.gd` (100, half of it hats and glasses) and
  `project/rig_monster.gd` (56): how one kind of skeleton bends its limbs to
  do so.  A new kind of character needs one of these.
- `project/casts.gd`: the couples.
- `project/main.gd`: hall, clock, camera, sound, controls, checks.

## Couples, and hard mode

A square is filled from a repertoire of *couples*, who match in some way, each
couple in its own: 10 of people, 7 of monsters, in `casts.gd`.  Any four are
picked so that nobody dances twice and the colours differ.

- Kenney's characters come in pairs, by the letter in their names: both d's
  wear suits, the e's lab coats, the c's blue, the f's braces, and the a's have
  dark hair (the b's are a looser match).  The rest of the repertoire is made by
  repainting swatches of the texture and lending out glasses, sunglasses, hats
  and bandanas.
- The a's aren't used as a pair: female-a walks with crutches, modelled as part
  of her arms, so she can't take hands.  She deserves a rig of her own.
- The monsters pair up by colour, or by their mohawks.  The boy is the taller, or
  the one with something on his head or face.  Their weapons are hidden.  BlueDemon and Ninja are left out: theirs can't be taken away.
- The markers follow the couple's colour.  They are a square for a boy and a
  disc for a girl, with a nose, as on checkers.
- **Hard mode** picks eight dancers one by one, avoiding known couples, and
  leaves out the markers and numbers, so the player has to remember who is with
  whom.

## How the dancers move

- **All of it is procedural.**  The characters' own animations aren't used.
  Forward, sideways, backward and turning steps come from one rule: a foot
  lands on each beat, on alternate feet, where the body will be half way
  through the time that foot carries it.  A foot already in the right place
  stays put.
- **Two steps in a beat** when a dancer has over 1.15 units to go, or turns
  more than about 125 degrees.  That is 4% to 29% of the steps,
  depending on the sequence.
- **Hands** come from the engine (`DanceState.handholds`).  Many holds last
  only a moment, as in a square thru; the hands start to reach half a beat
  before.  Two holds that cross are a star.
- **A unit is 0.38 m**, a bit under half of a Kenney character's height.
- Kenney's heads are drawn at 88% of their size, or they bump.

## Measured (`--check`)

| | People | Monsters |
|---|---|---|
| Planted feet drift, 99% of the time | under 5 mm | 0 |
| Planted feet drift, worst | 111 mm | 0 |
| Closest two bodies come | 373 mm | 373 mm |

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

The first round exported `DanceState.movements()` as it was, and guessed the
handholds.  Both were wrong: like `SvgExport`, an animation should use
`FormationExpansion.expandedMovements()`, which spaces the dancers for the eye,
and `DanceState.handholds()`.  With those, the bursts of speed in sequence 4
went from 6.4 units a beat to 3.3, and there are fewer double steps.

One collision is left, and it is in the engine's own paths (`main` at 167ffd9),
before and after the expansion.  In Plus, from a squared set:

    heads square thru ; touch ; acey deucey ; extend ; acey deucey ; extend ;
    swing thru ; girls trade

From waves with the girls on one end and one centre, facing the same way (from
the top of the right-hand wave: 2G>, 4B<, 1G>, 3B<), "girls trade" takes 1G to
3,2 facing north and 2G to 3,2 facing south at the same time, half way through.
"Boys trade" from there does the same.  It looks as if the breather doesn't
resolve this one to right hands, as it does from "heads square thru ; swing thru
; girls trade".  `motion.gd` still pushes apart any two dancers who come too
close, so in the prototype they pass right shoulders.

`motion.gd` also smooths positions and facings (Gaussian, sigma 0.3 and 0.18
beats), which cuts corners slightly.

## Next

- On a real GPU and the Pixel: frame rate, and the feel of the live
  controls.
- The kind of hold (forearm, handshake, swing), which the engine doesn't say.
- Elbows for Kenney's characters, if swings look too stiff.
- Bows, claps and twirls on top.
