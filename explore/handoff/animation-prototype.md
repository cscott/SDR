# Handoff: a prototype of the dancing animation (Godot)

**Round one is built (2026-12-22): see
[`../anim-proto/README.md`](../anim-proto/README.md).**  It departs from
this brief in places: Kenney's Mini Characters are the main cast, not
blobs; all motion is procedural, with no walk cycles; and Kenney's
characters have no knees or elbows, so the "hybrid" below doesn't apply to
them.  Still open: frame rate on the Pixel, and Scott's verdict.

For an agent starting cold.  [`../PLAN.md`](../PLAN.md) has the
context; this part stands alone.  **Goal:** see whether cartoony 3D
dancers that bounce to the beat and take steps read well, and feel
right, *before* any of the real game exists.  No speech, no Rust, no
live Java: a Godot project that plays back dance timelines exported
once from the Java engine, against a beat clock.

**Where:** `explore/anim-proto/` on `engine-exploration`: a Godot 4.6
project (4.6 or later: it brought back 3D IK), and a small Java
exporter beside it.

## The look

Rayman-style blobs: a body, a face that shows which way it is facing,
and floating hands and feet, with no limbs.  That needs almost no
rigging: every part is placed by code from the beat and the dancer's
path.  Noodle arms (a tube along a curve from shoulder to hand) can come
later.

- **Boys and girls** follow the convention of checker diagrams: boys
  slightly boxy (a rounded cube), girls round.  A couple number on top.
  One colour per couple.
- **Facing must be readable** from the caller's camera: big eyes, and a
  nose or a stripe down the front.
- **Toon look, built in:** `StandardMaterial3D` with the toon diffuse
  and specular modes; an outline as a `next_pass` material that culls
  front faces and uses `grow`.  No plugins.
- **Size:** dancers stand 2 units apart (see units below); keep a body's
  radius at or under about 0.4 units, so dancers passing by right
  shoulders don't overlap.  Check visually in "pass thru" and
  "right and left grand".

### Assets

Start with **primitive meshes** (`SphereMesh`, `CapsuleMesh`, a rounded
`BoxMesh`): no licences, and exactly the style.  Then try CC0 packs.
CC0 suits the GPL repository; credit them anyway.  Download them by hand
(the build sandbox can't reach these sites).

**What to look for, in this order:** besides a forward walk, cycles for
**walking sideways** (strafe; sashay calls), **turning in place**
(rolls, partner trade, U-turn back), **walking backwards**, and an
**idle**.  Square dancing is mostly not forward walking, so a pack with
those cycles beats a prettier pack without them.  Before choosing,
list each pack's animations in a table here (names, loop length,
stride).  Candidates:

- **Kenney, Mini Characters:** 12 humanoid characters with 32 animations,
  CC0, made to work in Godot.  Check for sideways and turning cycles.
  A good second look: "cute people" rather than "blobs".
- **KayKit, Adventurers** (Kay Lousberg, CC0, in the Godot asset
  library): rigged and animated, with a big shared animation pack that
  works on other humanoids through retargeting.  Check the pack for
  strafe and turn cycles; it is also the place for flourishes (bows,
  twirls).
- **Quaternius, Ultimate Monsters:** 50 monsters in .blend, FBX, OBJ and
  glTF, CC0; several are blobs with arms (the slimes and the like).
  Their animations are mostly walk/run/attack; likely meshes only,
  driven by the procedural model.
- **Quaternius, Cute Monsters** (21 animated monsters, CC0): the same
  idea, more variety.
- Avoid Mixamo: free to use, but its terms don't let you redistribute
  the files, which an open-source repository does.

If no pack has the cycles, retargeting one humanoid animation set onto
all the characters (Godot's retargeting, `RetargetModifier3D`) is the
fallback, or the procedural model alone.

## The input: dance timelines from the Java engine

The game today turns calls into timed paths in
`ChoreoEngine.DanceThread`: the evaluator (`Evaluator.breathedEval`)
fills a `DanceState`; then for each dancer, `ds.movements(d)` gives
`DancerPath`s, and `dp.bezier(startTime)` a `DancerBezierPath` (start
time and duration in beats, a Bezier for location, one for direction).
PMSD evaluates transcript lines the same way.

Write a small tool, `explore/anim-proto/export/ExportTimeline.java`,
built against the engine's jar (no change to `main`), that takes a
program level and a list of calls (one per line) and writes JSON:

```json
{
  "dancers": [{"id": "1B", "couple": 1, "gender": "boy"}, ...],
  "calls":   [{"text": "heads square thru four", "start": 0, "end": 8}, ...],
  "samples": {"rate": 8, "1B": [[x, y, facing], ...], ...},
  "segments": [{"dancer": "1B", "start": 0, "duration": 2,
                "still": false, "rotation": null,
                "flags": ["SASHAY_START"]}, ...]
}
```

- **`samples`:** position and facing at 8 samples per beat, from the
  Beziers (`DancerBezierPath.evaluateX/Y/Angle` show how).  Sampling
  keeps Bezier maths out of GDScript and loses nothing visible.
- **`segments`:** the `DancerPath` boundaries, for the step planner:
  - `still`: `DancerPath.isStandStill()`.
  - `rotation`: `pointOfRotation` (`SINGLE_DANCER` means turning in
    place, as in a roll).
  - `flags`: `SASHAY_START` / `SASHAY_FINISH` (side steps rather than
    forward steps).
- **Units and directions** (check against one test): one unit is half
  the distance between dancers; nominal speed is 1 unit per beat (a box
  pass thru is 2 units in 2 beats).  In the squared set, couple 1 stands
  at (−1, −3) and (+1, −3) facing north; heads at y = ±3, sides at
  x = ±3.  `ExactRotation`: NORTH = 0 (+y), EAST = 1/4 (+x),
  in fractions of a turn, clockwise.  In Godot: x → X, y → −Z.
- **The size of a unit is ours to choose.**  For the blobs, about
  0.5 m.  For characters with walk cycles, **make one unit the cycle's
  stride per step**, so that at nominal speed (1 unit per beat) a cycle
  played at one step per beat covers exactly the path, and the feet
  don't skate.  Scale the characters to match, so dancers 2 units apart
  look a natural distance apart and don't overlap when passing.

Export a few sequences, chosen to stress different things:
1. Lots of walking: heads square thru four, right and left grand,
   promenade.
2. Turning in place and side steps: trade and roll, sashay calls,
   partner trade.
3. Hand holds: allemande left, stars (right and left hand star),
   waves (swing thru, spin the top).
4. Tight and busy: spin chain thru, or a Plus sequence from the
   transcript tests.

## The motion model

Everything is a function of the beat `t` (a float) and the dancer's
samples, computed fresh each frame: no physics, no state but the clock.
Put it in one script, so it can move to Rust or C# later if wanted.

- **Root:** position `p(t)` and facing `θ(t)`, interpolated from the
  samples (unwrap angles).  Velocity from differences.
- **Steps, one per beat** (square dancers step about once per beat):
  - Feet alternate, the left landing on even beats, say.  A foot lands
    at `p(k) ± w·right(θ(k))` (half a stance width to that side), at
    integer beat `k`, and is in the air for the beat before.  It swings
    in an arc of height `h·sin(π·phase)` from its last landing to its
    next.
  - A planted foot doesn't move.  Show any drift in a debug overlay; it
    should be under 2 cm.
  - **Side steps** (`SASHAY_*`): the same rule; only the feet keep
    pointing along the facing, not the velocity.
  - **Turning in place** (`SINGLE_DANCER`): landings rotate around the
    body's centre.
  - **Standing still:** feet settle under the body; just a heel lift on
    the beat.
- **Bounce:** lowest when a foot lands (on the beat),
  `y = base + A·(1 − cos 2πt)/2`.  Squash on landing (`scale_y` dips,
  `scale_xz = 1/√scale_y`, so the volume stays the same), stretch and
  lean a little along the velocity.  Smaller bounce when standing.
- **Hands:**
  - Loose: swing opposite to the feet.
  - Holding: both hands go to the point between them.  Guess holds from
    the formation:
    - two dancers side by side, within about 2.2 units: hold inside
      hands (same facing: a couple; opposite facing: a wave, right or
      left hands by side);
    - four dancers turning about a common centre: a star (later).
  - Blend into and out of a hold over a quarter beat; drop it beyond
    about 2.6 units.
  - Later the engine could export holds; it knows the formations.
- **Looking ahead:** the face turns towards `θ(t + 0.25)`, so turns read
  as intended.
- **Wobble:** antennae or a tuft on a hand-written spring (a critically
  damped spring following the head); no skeleton needed.
  `SpringBoneSimulator3D` if a skinned asset is used.

### Characters with walk cycles: the hybrid

For skinned characters (the Kenney or KayKit humanoids), the cycles
give the body, hips and arms their character, and the step planner
above keeps the feet exact:

1. **Lock the cycles to the beat.**  Godot lets us drive an animation's
   clock: put the `AnimationTree` in manual processing and advance it
   from the beat clock, or seek to (beat mod 2) × (cycle length / 2),
   since one cycle is two steps.  Add a per-cycle offset so the frame
   where a foot touches down falls on the beat.  (Ordinary walking is
   about 100–120 steps a minute; square-dance music is 120–130 beats,
   so one step per beat looks natural.)
2. **Blend by direction.**  A `BlendSpace2D` on the velocity in the
   dancer's own frame (forward/back, left/right), with sync on so the
   cycles stay in step, plus the turn-in-place cycle when
   `rotation` is `SINGLE_DANCER`, and idle when `still`.
3. **Correct the feet with IK.**  The unit size (see "Units") makes the
   stride right at nominal speed; breathing, arcs and faster moves still
   change the speed a little.  `TwoBoneIK3D` on each leg pulls a planted
   foot onto the step planner's landing spot, with the influence
   fading out while the foot is in the air.  The drift overlay should
   show the same < 2 cm as for the blobs.

## The beat clock

- A `BeatClock` node: a tempo (slider, 100–140 BPM; square-dance music
  is around 120–130) and a metronome click through an
  `AudioStreamPlayer`, or any music file at a known tempo.
- Compensate for audio latency the way Godot's docs describe (playback
  position, plus `AudioServer.get_time_since_last_mix()`, less
  `AudioServer.get_output_latency()`).  The real game will take its
  clock from the sound crate instead; keep the clock behind one
  function.

## UI

- Sequence picker; play, pause, scrub along the timeline; speed ×0.25 to
  ×1 (for checking steps).
- Camera presets: the caller's view (raised, from the head of the hall),
  top down, a dancer's eye; orbit with the mouse or touch.
- The current call as a caption.
- Debug toggles: paths, foot landings, hand-hold links, planted-foot
  drift.
- A floor with the grid marked every 2 units; plain walls.

## Done when

- All four sequences play, 8 dancers, at 60 fps on Linux and on the
  Pixel 7 (Mobile renderer).  The Godot Android export from
  `explore/godot` shows how to build for it.
- Feet land on the click, by eye and ear, at ×0.25 and ×1.
- No visible foot sliding; no dancers overlapping.
- From the caller's camera, Scott can tell who faces where and who holds
  hands without the debug overlays.
- A short note in this file on what worked, what didn't, and how the
  blobs compared with a humanoid pack driven by the hybrid (beat-locked
  cycles plus IK feet), including the table of each pack's cycles.

## Out of scope

Speech, the sound crate, live calls, the scheduler, and art beyond what
judging the look needs.
