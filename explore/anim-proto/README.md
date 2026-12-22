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
godot --path project                       # play: settings, then the dance
godot --headless --path project -- --check --seq=1 --cast=people   # numbers
GODOT=godot ./render.sh 1 people out.mp4   # film it (needs ffmpeg)
```

`--seq` is 1 to 4; `--cast` is `people`, `blocky` or `monsters`;
`--venue` is `hall`, `holiday`, `fairlee`, `barn`, `reef`, `cavern` or `blocks`; `--mix=N` picks other
couples (0, the default, is the first four); `--hard` is random dancers
without checkers (`--checkers` puts them back); `--tempo` is beats a minute;
`--props=3` gives the monsters their props, and has three of them drop theirs
(`--easy` lets them grab it in passing); `--pass=1G` hands that dancer's prop on in
every handhold;
`--inset` is `dancers`, `checkers` or `off`, for the small view from above;
`--nocalls` hides the captions;
`--colors=e0483a,3fa66a,...` sets the couples' colours; `--view` is 0
(caller), 1 (from above) or 2 (close); `--debug` shows landings and holds;
`--parade --out=DIR` saves pictures of every couple in the cast.  These go over the saved
settings; `--play` skips the settings screen.  When filming,
`--tour=barn:people,reef:monsters,...` moves on every eight beats.  Drag to move the camera in views 1 and 2.

### On Android

```sh
GODOT=/path/to/godot ./android.sh          # makes build/sdr-dancers.apk (31 MB, arm64)
adb install -r build/sdr-dancers.apk       # or save it to Google Drive, and install from there
```

The top of `android.sh` says what it needs: Godot 4.6.1, its Android template,
Java and `apksigner`; not the whole Android SDK.  It signs with a key that it makes
in `~/.android/sdr-dancers.keystore`.  A phone won't update an APK signed with a
different key: uninstall the old one first.  Back goes to the settings.  "Show the
frame rate", under Display, is there to measure with.  It uses the Compatibility
renderer (OpenGL ES 3), the one that everything here has been looked at with.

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
- `project/rig_kenney.gd` (110, half of it hats and glasses),
  `project/rig_blocky.gd` (45, mostly measurements) and `project/rig_monster.gd` (56): how one kind of skeleton bends its limbs to
  do so.  A new kind of character needs one of these.
- `project/casts.gd`: the couples.
- `project/venue.gd`: the places.
- `project/settings.gd` and `project/menu.gd`: what the player can choose, and
  the screen where they do.
- `project/props.gd`: things to carry, drop and pick up; a sketch for a game (see
  "Square games" in `../PLAN.md`).
- `project/live_test.gd`: clicks through that screen and starts a dance.
- `project/main.gd`: lights, clock, camera, sound, controls, checks.

## Couples, and hard mode

A square is filled from a repertoire of *couples*, who match in some way, each
couple in its own: 10 of people, 9 blocky, 7 of monsters, in `casts.gd`.  Any four are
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
- **Hard mode** picks the boys and the girls one by one from all the couples,
  dressed as they are there, and leaves out the markers and numbers, so the
  player has to remember who is with whom.  The rule is only that no two look
  the same: one character can come twice in different colours, and Monkroose is
  a girl when green and a boy when gold.  No known couple dances together.

## Props

In Quaternius's monsters a weapon or a carrot is a mesh of its own, weighted to
one bone (`Middle1.L`, in the left hand), so it can be taken out, dropped and
put back.  (It is modelled with the arms straight out, and the resting pose has
them hanging, so it needs the skin's bind pose as well.)  Four of the monsters used here have one.  Two more, BlueDemon and
Ninja, have theirs built into the body.  Props for the others are models from
Kenney's kits (all CC0), held upright.  Like the rest, where a prop is depends
only on the beat.  In a handhold it is between the two hands.
While it lies on the floor it has a small checker under it, of its owner's shape and
colour, if checkers are on; the small view of checkers always shows it.

To pick one up, `dancer.gd` bends at the waist and knees and reaches for the
exact spot.  The calls have no gaps, so `Motion` can insert a pause at the end of one.

## Settings

Chosen before the dance, with the square and the venue showing behind, and
remembered between runs: the cast; each of the four couples and its colour, or
random dancers; the venue; the dance and its tempo (80 to 140); and whether to
show the checkers, the small view from above, and the calls.

- The small view can show the dancers or checkers only, on a plain ground.  That is
  the easiest to read: the shape of the formation, and boys and girls by
  square and disc.  It doesn't depend on the checkers on the floor.
- A couple can't be picked if either of them would look the same as someone
  already in the square.
- Random dancers and checkers are separate.  Turning on random dancers turns the
  checkers off, which is hard mode; turning them back on makes a middle level,
  where the dancers don't match but the checkers say who is with whom.
- "Dance" picks one of the four exported sequences.  The level and the song will
  go there once there is a live engine and a sound crate.
- Rows are at least 64 of 720 high, about 7 mm on a phone.

## Venues

| Venue | What moves |
|---|---|
| Dance hall | bunting stirs; the clock's pendulum swings a beat each way |
| Holiday hall | lights twinkle by turns; snow outside; stockings sway |
| Fairlee | a fire in the grate; leaves falling outside; curtains and coats stir; one door swings a little |
| Barn | cow, horse, pig and sheep idle; lanterns swing; fireflies in the dusk |
| Reef | fish and a ray circle at the back; weed and fans sway; bubbles; faint nets of light on the sand |
| Lava cavern | lava creeps, dull and well away from the floor; crystals glow with the phrase; a few sparks |
| Block world | animals hop, each to its own phrase; the pond laps; clouds go by |

Any cast can dance in any of them.  Three rules keep a venue behind the dancers:
the middle 5 m of floor is clear and plain; props stay at the back and sides, in
quieter colours than the dancers; what moves, moves slowly.  All movement is a
function of the beat, so it follows the tempo, stops when the dance is paused,
and films repeat exactly.  There is no physics and there are no particles.

A venue is one function in `venue.gd` (30 to 110 lines, but some 400 for Fairlee): boxes, a shader or two,
and a few props.  The block world is a small mesher over a dictionary of blocks:
only the faces that show, one surface per picture.  All build in under 100 ms on
two CPU cores, except Fairlee (200 ms) and the cavern (400 ms, mostly for drawing its flagstones; save that
as a picture if it matters).

**Fairlee** is a real hall in Vermont, laid out from Scott's photographs (not in
this repository).  Ten of them make a full turn on the spot; with the lens's
angle, and doors for scale, they give a room about 15.5 by 9.3 m, good to
perhaps half a metre.  Walls, doors, windows, posts, fireplace, piano, dining room, kitchen
and the caller's table are in their places, at 0.68 of full size; doors and
furniture are at nearer 0.58, to suit the dancers.  The signs on the walls are only patches of
colour: the real ones are other people's work, and have names on them.  The square
is in the row nearest the caller's table (`SQUARE_AT`), with room for two more behind it.  What stands between the caller's eye and the square is left out of that view
(`BEHIND`): the table, the speakers and the stair wall show in the others.  Its thousand planks are merged into one mesh, which
the other venues could do too (`_merge`; mark what moves).
`--look=x,y,z,x,y,z` takes a picture from anywhere, towards anywhere.

The props are all CC0: Kenney's Holiday, Graveyard, Pirate, Voxel and Cube Pets
packs, and Quaternius's farm animals and fish.  Luanti (Minetest) has a player model and
skins of its own under CC BY-SA 3.0, if more than the 18 blocky characters are
ever wanted.

The camera now tilts so that the nearest dancer is near the bottom of the
picture, which shows more of the place and less empty floor.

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

| | People | Blocky | Monsters |
|---|---|---|---|
| Planted feet drift, 99% of the time | under 5 mm | under 1 mm | 0 |
| Planted feet drift, worst | 111 mm | under 1 mm | 0 |
| Closest two bodies come | 373 mm | 373 mm | 373 mm |

In the filmed sound the clicks are within 2 ms of the beat.  On
Scott's phone (2026-12-22, version 0.1) every venue runs at 60 frames a second, the slowest
frame 17 ms.  That is the screen's own rate, so it says the demo keeps up, not
how much time is left over, and nothing else was running: no microphone, speech
recognition or synthesizer.

## The characters

- **Kenney's Mini Characters** (CC0): seven bones; no elbows or knees, so no
  two-bone IK.  Each leg swings from the hip, stretches a little, and rolls
  from heel to toe; each arm swings and stretches.  At this scale it looks
  right.  Straight arms are fine for couples, waves and stars; a swing or a
  courtesy turn would need elbows.
- **Kenney's Blocky Characters** (CC0): the shape of a Minecraft player.  The
  same seven parts as the mini characters, under the same names, but separate
  boxes; the rig gives them a skeleton and otherwise only measurements differ.
  Hands joined at arm's length are up to 10 cm apart (2 cm on average), as the arm turns about its
  inner edge; it doesn't show.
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

- On the phone, the same with music, echo cancelling and speech recognition at once, as
  in `../godot`: frame rate, underruns, and how late a call is heard.  Show the time
  spent on each frame too, not only the rate, to see what is left over.  (`live_test.gd` has clicked them all with a mouse.)
- The kind of hold (forearm, handshake, swing), which the engine doesn't say.
- Elbows for Kenney's characters, if swings look too stiff.
- Bows, claps and twirls on top.
- Musicians in the venue, playing the song.  They would have to follow the
  tune's notes, so this waits for the sound crate.
