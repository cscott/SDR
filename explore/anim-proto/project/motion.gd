class_name Motion
extends RefCounted
## Turns the engine's timeline (see ../export) into everything an animated
## dancer needs, as functions of the beat: where the body is and faces, where
## each foot is, and what each hand holds.  No nodes and no state: ask for any
## beat in any order.  Positions are in metres on the floor: engine x -> X,
## engine y -> -Z.  Angles are radians clockwise from north, as in the engine.

## Metres per engine unit.  Dancers stand 2 units apart.
const UNIT := 0.34
## Bodies closer than this (in units) are pushed apart.
const MIN_GAP := 1.35
## A dancer covering more units than this in a beat takes two steps in it.
const LONG_STEP := 1.25
## ... or turning by more than this (radians).
const LONG_TURN := 2.2
## The part of a step's time the foot is in the air: walking, and hurrying
## (over 1, both feet are off the floor for a moment).
const AIR := 0.85
const AIR_FAST := 1.1
const HOLD_RANGE := 2.45   # units
const HOLD_RAMP := 0.45    # beats
enum { LEFT, RIGHT }

class Step:
	var from_time: float   # leaves the floor
	var time: float        # lands, on the beat (or half way between)
	var pos: Vector2
	var yaw: float

class Hold:
	var start: float
	var end: float
	var partner: int       # another dancer, or -1 for a star
	var partner_hand: int
	var center: PackedVector2Array  # star only: where, from `start`, per sample

class Dancer:
	var id: String
	var couple: int
	var boy: bool
	var pos: PackedVector2Array
	var yaw: PackedFloat32Array
	var steps: Array = [[], []]   # of Step, per foot
	var holds: Array = [[], []]   # of Hold, per hand

var beats: float
var rate: int
var calls: Array
var dancers: Array[Dancer] = []
var stance := 0.075  # half the distance between the feet
var separated: Array = []

func _init(path: String, half_stance := 0.075) -> void:
	stance = half_stance
	var g: Dictionary = JSON.parse_string(FileAccess.get_file_as_string(path))
	beats = g.beats
	rate = int(g.rate)
	calls = g.calls
	for j in g.dancers:
		var d := Dancer.new()
		d.id = j.id
		d.couple = int(j.couple)
		d.boy = j.boy
		var last := 0.0
		for s in g.samples[d.id]:
			d.pos.append(Vector2(s[0], -s[1]) * UNIT)
			var a: float = s[2]
			if d.yaw.size() > 0:
				a = last + wrapf(a - last, -PI, PI)
			last = a
			d.yaw.append(a)
		# The Beziers start and stop, and turn, rather abruptly.
		d.pos = _smooth2(d.pos, 0.3 * rate)
		d.yaw = _smooth1(d.yaw, 0.18 * rate)
		dancers.append(d)
	for i in 3:
		_separate()
	for d in dancers:
		_plan_steps(d)
	_find_holds(g.segments)

# ---- Sampling

func _at(t: float, n: int) -> Array:
	var f := clampf(t * rate, 0.0, n - 1.0)
	var i := mini(int(f), n - 2)
	return [i, f - i]

func pos(d: Dancer, t: float) -> Vector2:
	var q := _at(t, d.pos.size())
	var i: int = q[0]
	var n := d.pos.size()
	return d.pos[i].cubic_interpolate(d.pos[i + 1], d.pos[maxi(i - 1, 0)],
		d.pos[mini(i + 2, n - 1)], q[1])

func yaw(d: Dancer, t: float) -> float:
	var q := _at(t, d.yaw.size())
	return lerpf(d.yaw[q[0]], d.yaw[q[0] + 1], q[1])

## Metres per beat.
func velocity(d: Dancer, t: float) -> Vector2:
	return (pos(d, t + 0.15) - pos(d, t - 0.15)) / 0.3

static func forward(a: float) -> Vector2:
	return Vector2(sin(a), -cos(a))

## To the dancer's right (LEFT gives the left).
static func side(a: float, which := RIGHT) -> Vector2:
	var r := Vector2(cos(a), sin(a))
	return r if which == RIGHT else -r

# ---- Passing without walking through each other

func _separate() -> void:
	var n := dancers[0].pos.size()
	var gap := MIN_GAP * UNIT
	for a in dancers.size():
		for b in range(a + 1, dancers.size()):
			var p := dancers[a].pos
			var q := dancers[b].pos
			var push := PackedVector2Array()
			push.resize(n)
			var i := 0
			var any := false
			while i < n:
				if p[i].distance_to(q[i]) >= gap:
					i += 1
					continue
				var j := i
				var m := i
				while j < n and p[j].distance_to(q[j]) < gap:
					if p[j].distance_to(q[j]) < p[m].distance_to(q[m]):
						m = j
					j += 1
				any = true
				var dmin := p[m].distance_to(q[m])
				if dmin < 0.6 * gap:
					# Nearly a collision.  Pass right shoulders: each moves
					# to the left of the way they are going.
					separated.append([dancers[a].id, dancers[b].id,
						float(m) / rate, dmin / UNIT])
					var k0 := maxi(m - 1, 0)
					var k1 := mini(m + 1, n - 1)
					var rel := (p[k1] - p[k0]) - (q[k1] - q[k0])
					var away := Vector2(rel.y, -rel.x).normalized()
					if dmin > 0.2 * gap:  # they do pass on one side: keep it
						away = (p[m] - q[m]).normalized()
					var w := int(1.5 * rate)
					for k in range(maxi(0, m - w), mini(n, m + w + 1)):
						push[k] += away * (gap - dmin) / 2 \
							* (0.5 + 0.5 * cos(PI * (k - m) / float(w)))
				else:
					for k in range(i, j):
						push[k] += (p[k] - q[k]).normalized() \
							* (gap - p[k].distance_to(q[k])) / 2
				i = j
			if any:
				push = _smooth2(push, 0.25 * rate)
				for k in n:
					p[k] += push[k]
					q[k] -= push[k]
				dancers[a].pos = p
				dancers[b].pos = q

# ---- Feet

func _spot(d: Dancer, t: float, foot: int) -> Step:
	var s := Step.new()
	s.yaw = yaw(d, t)
	s.pos = pos(d, t) + side(s.yaw, foot) * stance
	return s

## One step on every beat, on alternate feet; two when there is far to go.  A
## foot lands ahead of the body, where the body will be half way through the
## time it carries the weight.  A foot already in the right place stays put.
func _plan_steps(d: Dancer) -> void:
	for foot in [LEFT, RIGHT]:
		var s := _spot(d, 0, foot)
		s.time = -100
		s.from_time = -100
		d.steps[foot].append(s)
	var times: Array[float] = []
	for k in range(0, ceili(beats) + 3):
		times.append(k)
		var far := 0.0
		for i in 4:
			far += pos(d, k + i / 4.0).distance_to(pos(d, k + (i + 1) / 4.0))
		if far > LONG_STEP * UNIT or absf(yaw(d, k + 1) - yaw(d, k)) > LONG_TURN:
			times.append(k + 0.5)
	var next_foot := LEFT
	for i in range(1, times.size() - 1):
		var t := times[i]
		var dt := t - times[i - 1]
		var after := times[i + 1] - t
		# it lifts again AIR into the other foot's step
		var lifts := t + after + (times[mini(i + 2, times.size() - 1)] - times[i + 1]) \
			* (1 - (AIR if after > 0.6 else AIR_FAST))
		var s := _spot(d, (t + lifts) / 2, next_foot)
		var last: Step = d.steps[next_foot][-1]
		if s.pos.distance_to(last.pos) > 0.02 or absf(s.yaw - last.yaw) > 0.12:
			s.time = t
			s.from_time = t - dt * (AIR if dt > 0.6 else AIR_FAST)
			d.steps[next_foot].append(s)
		next_foot = 1 - next_foot

## Where a foot is: {pos, yaw, lift (0..1), phase (0..1 in the air, or -1),
## step (length of the step in metres)}.
func foot(d: Dancer, which: int, t: float) -> Dictionary:
	var ss: Array = d.steps[which]
	var lo := 0
	var hi := ss.size() - 1
	while lo < hi:  # the last step that has begun
		var mid := (lo + hi + 1) / 2
		if ss[mid].from_time <= t:
			lo = mid
		else:
			hi = mid - 1
	var s: Step = ss[lo]
	if t >= s.time:
		return {pos = s.pos, yaw = s.yaw, lift = 0.0, phase = -1.0, step = 0.0}
	var from: Step = ss[lo - 1]
	var f := (t - s.from_time) / (s.time - s.from_time)
	var e := f * f * (3 - 2 * f)
	return {pos = from.pos.lerp(s.pos, e), yaw = lerpf(from.yaw, s.yaw, e),
		lift = sin(PI * f), phase = f, step = from.pos.distance_to(s.pos)}

# ---- Hands

func _find_holds(segments: Array) -> void:
	var n := dancers[0].pos.size()
	var index := {}
	for i in dancers.size():
		index[dancers[i].id] = i
	# who turns about the centre of four, when
	var four: Array = []
	for i in dancers.size():
		var row := PackedByteArray()
		row.resize(n)
		four.append(row)
	for s in segments:
		if s.rotation == "FOUR_DANCERS" or s.rotation == "SQUARE_CENTER":
			for k in range(ceili(s.start * rate),
					mini(n, floori((s.start + s.duration) * rate) + 1)):
				four[index[s.dancer]][k] = 1
	# raw[dancer][hand][sample] = partner * 2 + partner's hand, -1, or STAR
	const STAR := 1000
	var raw: Array = []
	var centers := PackedVector2Array()
	centers.resize(n)
	for i in dancers.size():
		var l := PackedInt32Array()
		l.resize(n)
		l.fill(-1)
		raw.append([l, l.duplicate()])
	for k in n:
		var ring: Array = []
		var c := Vector2.ZERO
		for i in dancers.size():
			if four[i][k]:
				ring.append(i)
				c += dancers[i].pos[k]
		if ring.size() == 4:
			c /= 4
			centers[k] = c
			for i in ring:
				var d := dancers[i]
				var to := c - d.pos[k]
				if to.length() > 1.9 * UNIT:
					continue
				for h in [LEFT, RIGHT]:
					if to.normalized().dot(side(d.yaw[k], h)) > 0.6:
						raw[i][h][k] = STAR
		# Beside each other: inside hands.  Nearest pairs first.
		var pairs: Array = []
		for a in dancers.size():
			for b in range(a + 1, dancers.size()):
				var ab := dancers[b].pos[k] - dancers[a].pos[k]
				if ab.length() > HOLD_RANGE * UNIT:
					continue
				for ha in [LEFT, RIGHT]:
					for hb in [LEFT, RIGHT]:
						var u := ab.normalized()
						if u.dot(side(dancers[a].yaw[k], ha)) > 0.75 \
								and -u.dot(side(dancers[b].yaw[k], hb)) > 0.75:
							pairs.append([ab.length(), a, ha, b, hb])
		pairs.sort_custom(func(x, y): return x[0] < y[0])
		for p in pairs:
			if raw[p[1]][p[2]][k] == -1 and raw[p[3]][p[4]][k] == -1:
				raw[p[1]][p[2]][k] = p[3] * 2 + p[4]
				raw[p[3]][p[4]][k] = p[1] * 2 + p[2]
	for i in dancers.size():
		for h in [LEFT, RIGHT]:
			var row: PackedInt32Array = raw[i][h]
			var k := 0
			while k < n:
				var v := row[k]
				var j := k
				while j < n and row[j] == v:
					j += 1
				# Too short to take hands?
				if v != -1 and j - k >= 0.6 * rate:
					var o := Hold.new()
					o.start = float(k) / rate if k > 0 else -100.0
					o.end = float(j - 1) / rate if j < n else beats + 100
					if v == STAR:
						o.partner = -1
						o.center = centers
					else:
						o.partner = v / 2
						o.partner_hand = v % 2
					dancers[i].holds[h].append(o)
				k = j

## How strongly each hold of this hand applies: [[weight, Hold], ...]
func holds(d: Dancer, hand: int, t: float) -> Array:
	var r: Array = []
	for o: Hold in d.holds[hand]:
		var w := minf(smoothstep(o.start - HOLD_RAMP, o.start + 0.1, t),
			1 - smoothstep(o.end - 0.1, o.end + HOLD_RAMP, t))
		if w > 0:
			r.append([w, o])
	return r

func star_center(o: Hold, t: float) -> Vector2:
	var k := clampi(roundi(clampf(t, o.start, o.end) * rate), 0,
		o.center.size() - 1)
	return o.center[k]

func call_at(t: float) -> String:
	for c in calls:
		if t >= c.start - 1 and t < c.end - 1:
			return c.text
	return ""

# ---- Smoothing (Gaussian, sigma in samples; ends held)

static func _kernel(sigma: float) -> PackedFloat32Array:
	var r := ceili(sigma * 2.5)
	var w := PackedFloat32Array()
	var sum := 0.0
	for i in range(-r, r + 1):
		w.append(exp(-0.5 * i * i / (sigma * sigma)))
		sum += w[-1]
	for i in w.size():
		w[i] /= sum
	return w

static func _smooth2(v: PackedVector2Array, sigma: float) -> PackedVector2Array:
	var w := _kernel(sigma)
	var r := w.size() / 2
	var o := v.duplicate()
	for i in v.size():
		var s := Vector2.ZERO
		for k in w.size():
			s += w[k] * v[clampi(i + k - r, 0, v.size() - 1)]
		o[i] = s
	return o

static func _smooth1(v: PackedFloat32Array, sigma: float) -> PackedFloat32Array:
	var w := _kernel(sigma)
	var r := w.size() / 2
	var o := v.duplicate()
	for i in v.size():
		var s := 0.0
		for k in w.size():
			s += w[k] * v[clampi(i + k - r, 0, v.size() - 1)]
		o[i] = s
	return o
