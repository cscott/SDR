#!/usr/bin/env python3
"""Find the beats of a square dance record, for the game to dance to.

    pip install librosa soundfile
    ./beatmap.py RECORDING [-o MAP.json] [--first S] [--form N] [--figures N]
                 [--tempo BPM] [--clicks OUT.wav]

RECORDING is any audio file.  The map says when every beat falls, in seconds,
which one starts the first figure, and how many beats a figure has.  Check
it by ear with --clicks: a high click on the first beat of each figure,
a middling one on every eighth beat after it, a low one on the others.
If the clicks are on the beat but the high ones are in the wrong place, give
--first, the time in seconds of the first figure's first beat (the nearest
beat is used), or --form.

How: square dance music goes boom-chuck, with a chuck halfway between beats.
So its onsets come at a nearly steady rate, twice a beat.  That
rate is found over the whole record, and then the *phase* of the onsets against it
is followed through the record, averaged over a second or two either way.  That
gives a tempo that may wander, but smoothly, as a band's does.
The booms are where the bass is.  The form is the lag at which the
harmony best repeats itself; the first figure follows a cadence or a
turnaround, and is where the record begins to repeat itself.  That last is a guess,
tried on only three records: do listen.
"""
import argparse, json, os, sys, warnings
import numpy as np, librosa
from scipy.ndimage import gaussian_filter1d, maximum_filter1d
warnings.filterwarnings("ignore")

HOP, WINDOW, RATE = 64, 1024, 44100
BIAS = 0.0064  # s: onsets are seen this early; measured on synthetic music


def onsets(y):
    """How much sound begins at each hop, overall and in the bass."""
    S = np.abs(librosa.stft(y, n_fft=WINDOW, hop_length=HOP, dtype=np.complex64))
    f = librosa.fft_frequencies(sr=RATE, n_fft=WINDOW)
    L = np.log1p(50 * S)
    D = np.pad(np.maximum(0, L[:, 3:] - L[:, :-3]), ((0, 0), (3, 0)))
    fps = RATE / HOP
    out = []
    for e in (D.sum(0), D[f < 180].sum(0)):
        e = np.maximum(0, e - gaussian_filter1d(e, .12 * fps))
        e /= np.sqrt(gaussian_filter1d(e**2, 3 * fps)) + 1e-6 * e.max() + 1e-9
        out.append(np.minimum(e, 8))
    return out[0], out[1], fps


def find_tempo(e, fps, low=105, high=150):
    n = 2**21
    P = np.abs(np.fft.rfft(e - e.mean(), n))**2
    B = np.fft.rfftfreq(n, 1 / fps) * 60
    w = int(1 / B[1])  # add up 1 BPM's width, since the tempo wanders
    P = np.convolve(P, np.ones(w) / w, "same")
    i = np.where((B > low) & (B < high))[0]
    return B[i[(P[i] + P[2 * i]).argmax()]]


def follow(e, fps, rate, widths=(2.5, 1.5, 1.5)):
    """Count pulses along the record, so that they fall on whole numbers."""
    n = rate * np.arange(len(e)) / fps
    for w in widths:
        z = e * np.exp(-2j * np.pi * n)
        z = gaussian_filter1d(z.real, w * fps) + 1j * gaussian_filter1d(z.imag, w * fps)
        n = n + np.unwrap(np.angle(z)) / (2 * np.pi)
    return n, np.abs(z) / (gaussian_filter1d(e, widths[-1] * fps) + 1e-9)


def find_beats(y, tempo=None):
    e, bass, fps = onsets(y)
    tempo = tempo or find_tempo(e, fps)
    n, sure = follow(e, fps, 2 * tempo / 60)
    t = np.arange(len(e)) / fps
    boom = [bass[np.abs((n - p + 1) % 2 - 1) < .12].mean() for p in (0, 1)]
    odd = int(boom[1] > boom[0])
    first = np.ceil((n[0] - odd) / 2) * 2 + odd
    k = np.arange(first, n[-1], 2)
    beats = np.interp(k, n, t) + BIAS
    # how well it fits: how near the strong onsets are to it
    top = np.where((e == maximum_filter1d(e, int(.06 * fps))) & (e > 3))[0]
    off = np.interp(top / fps, t, n)
    off = np.abs(off - np.round(off)) * 30 / tempo
    return beats, dict(tempo=tempo, sure=np.interp(beats, t, sure),
                       fit=float(np.median(off)), bass=max(boom) / min(boom))


def harmony(y, beats):
    C = librosa.feature.chroma_cqt(y=librosa.effects.harmonic(y[::2]), sr=RATE // 2, hop_length=512, bins_per_octave=36)
    at = lambda t: int(t * RATE / 2 / 512)
    ends = np.append(beats, 2 * beats[-1] - beats[-2])
    C = np.stack([C[:, at(a):max(at(b), at(a) + 1)].mean(1) for a, b in zip(ends, ends[1:])])
    C -= C.mean(1, keepdims=True)
    return C / (np.linalg.norm(C, axis=1, keepdims=True) + 1e-9)


def sound(y, beats):
    """What each beat sounds like: notes, octaves and all, unlike harmony()."""
    X = np.log1p(20 * np.abs(librosa.cqt(y[::4], sr=RATE // 4, hop_length=64, n_bins=72, filter_scale=.6)))
    at = lambda t: int(t * RATE / 4 / 64)
    V = np.stack([X[:, at(a):max(at(b), at(a) + 1)].mean(1) for a, b in zip(beats, beats[1:])])
    V -= V.mean(0)
    return V / (np.linalg.norm(V, axis=1, keepdims=True) + 1e-9)


def find_form(C):
    same = {L: float(np.mean(np.sum(C[L:] * C[:-L], 1))) for L in (32, 48, 64) if L < len(C) / 2}
    L = max(same, key=same.get)
    return (64 if L == 32 else L), same  # half-figures of 32 make 64


def find_start(C, V, form):
    """The beat, early on, that most often starts on I after a cadence (V I)
    or a turnaround (I V), one form apart; from which each beat sounds like the one
    a form later, as those before it don't; and which leaves room for the most figures."""
    chord = np.zeros((12, 12))
    for r in range(12):
        chord[r, [r, (r + 4) % 12, (r + 7) % 12]] = 1
    chord -= .25
    chord /= np.linalg.norm(chord[0])
    X = C @ chord.T  # beat by chord
    change = np.zeros(len(C))
    for i in range(2, len(C) - 2):
        a, b = C[i - 2:i].sum(0), C[i:i + 2].sum(0)
        change[i] = 1 - a @ b / (np.linalg.norm(a) * np.linalg.norm(b))
    again = np.sum(V[form:] * V[:-form], 1)
    scores = {}
    for s in range(0, 24):
        best = 0
        for w in (2, 4, 8):
            at = [s + k * form for k in range(1, (len(C) - s) // form + 1)]
            last, before = (np.mean([X[a - (k + 1) * w:a - k * w] for a in at], axis=(0, 1)) for k in (0, 1))
            then = np.mean([X[a - form:a - form + w] for a in at], axis=(0, 1))
            for r in range(12):
                v = (r + 7) % 12
                best = max(best, max(last[r] + before[v], last[v] + before[r]) + .5 * then[r] + .02 * w)  # the longest, or half of a long I will do
        figures = (len(C) - s) // form
        # nearly all of the next eight repeat, and the last few don't
        begins = max(0, np.quantile(again[s:s + 8], .2) - again[s - 4:s].mean()) if s >= 4 else 0
        scores[s] = best + begins + change[s % 4::4].mean() + 2 * figures - .005 * s
    s = max(scores, key=scores.get)
    others = [v for k, v in scores.items() if k != s]
    return s, scores[s] - max(others)


def clicks(y, beats, first, form):
    y = .2 * y / (np.abs(y).max() + 1e-9)  # well down, or its own beat hides them
    t = np.arange(int(.08 * RATE)) / RATE
    for i, b in enumerate(beats):
        k = i - first
        hz, g = (2800, .8) if k >= 0 and k % form == 0 else (1800, .65) if k >= 0 and k % 8 == 0 else (1100, .5)
        a = int(b * RATE)
        w = g * np.sin(2 * np.pi * hz * t) * np.exp(-t * 45)
        y[a:a + len(w)] += w[:len(y) - a]
    return y


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("recording")
    p.add_argument("-o", "--output")
    p.add_argument("--first", type=float, help="when the first figure starts (s)")
    p.add_argument("--form", type=int, help="beats in a figure")
    p.add_argument("--figures", type=int)
    p.add_argument("--tempo", type=float, help="about how fast, if it guesses wrong")
    p.add_argument("--clicks", help="write the recording with clicks on it")
    a = p.parse_args()
    y, _ = librosa.load(a.recording, sr=RATE)
    beats, how = find_beats(y, a.tempo)
    C = harmony(y, beats)
    form, same = find_form(C)
    form = a.form or form
    if a.first is not None:
        first, margin = int(np.abs(beats - a.first).argmin()), None
    else:
        first, margin = find_start(C, sound(y, beats), form)
    figures = a.figures or (len(beats) - first) // form
    local = 60 * 16 / (beats[16:] - beats[:-16])
    body = beats[first:first + form * figures + 1]
    print(f"{len(beats)} beats, {60 * (len(body) - 1) / (body[-1] - body[0]):.1f} a minute"
          f" ({local.min():.1f} to {local.max():.1f} over 16 beats)")
    print(f"strong onsets are {1000 * how['fit']:.0f} ms from the beat or half-beat, typically;"
          f" the bass is {how['bass']:.1f} times as strong on the beat")
    print(f"{first} beats, then {figures} figures of {form}, then {len(beats) - first - form * figures};"
          f" the first figure starts at {beats[first]:.2f} s")
    print("likeness at each lag: " + ", ".join(f"{k}: {v:.2f}" for k, v in same.items()))
    if how["sure"].min() < .15 or how["fit"] > .02 or how["bass"] < 1.3:
        print("CHECK: the beat is unclear in places")
    if margin is not None and margin < .1:
        print("CHECK: the start of the figures is a close guess")
    out = a.output or os.path.splitext(a.recording)[0] + ".beats.json"
    with open(out, "w") as f:
        json.dump(dict(recording=os.path.basename(a.recording), first=first, form=form, figures=figures,
                       beats=[round(float(b), 4) for b in beats]), f)
        f.write("\n")
    if a.clicks:
        import soundfile
        soundfile.write(a.clicks, clicks(y, beats, first, form), RATE)


if __name__ == "__main__":
    main()
