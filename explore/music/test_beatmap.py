#!/usr/bin/env python3
"""beatmap.py, on made-up music with known beats: a boom-chuck band that wanders
by 1%, each note up to a few ms early or late, playing I IV V I."""
import numpy as np
import beatmap as bm

R = bm.RATE
rng = np.random.default_rng(1)
FIRST, FORM, FIGURES = 4, 64, 3
n = FIRST + FORM * FIGURES + 6
k = np.arange(n)
bpm = 126 * (1 + .008 * np.sin(k / 30) + .004 * np.sin(k / 7))
true = .4 + np.concatenate([[0], np.cumsum(60 / bpm)])
y = np.zeros(int((true[-1] + 1) * R))
t = np.arange(int(.22 * R)) / R
tune = [0] * 8 + [5] * 8 + [0] * 8 + [7] * 8 + [0] * 8 + [5] * 8 + [7] * 8 + [0] * 8
note = lambda semis, decay: np.sin(2 * np.pi * 220 * 2**(semis / 12) * t) * np.exp(-t * decay)
for i in range(n):
    root = tune[(i - FIRST) % FORM]
    boom = note(root - 12, 14) + .2 * note(root, 14)
    chuck = .3 * rng.standard_normal(len(t)) * np.exp(-t * 60) + sum(.25 * note(root + q, 20) for q in (0, 4, 7))
    for at, w in ((true[i], boom), ((true[i] + true[i + 1]) / 2, chuck)):
        a = int((at + .005 * rng.standard_normal()) * R)
        y[a:a + len(w)] += w
beats, how = bm.find_beats(y)
# it may not find quite the first or last
off = np.array([beats[np.abs(beats - b).argmin()] - b for b in true[2:n - 2]]) * 1000
print(f"{len(beats)} beats of {n}; {how['tempo']:.1f} a minute; off by {off.mean():.1f} ms, sd {off.std():.1f}, at most {abs(off).max():.1f}")
assert abs(off.mean()) < 2 and off.std() < 3 and abs(off).max() < 8
C = bm.harmony(y, beats)
form, _ = bm.find_form(C)
first, _ = bm.find_start(C, bm.sound(y, beats), form)
print(f"figures of {form} from beat {first}, at {beats[first]:.2f} s; really {true[FIRST]:.2f}")
assert form == FORM and abs(beats[first] - true[FIRST]) < .01
print("ok")
