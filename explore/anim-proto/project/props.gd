class_name Prop
extends Node3D
## Something a dancer carries, can drop and pick up again, or pass on.
## Where it is depends only on the beat, given `drops`.

const REACH := 0.45    # units from the item within which its owner can grab it, if easy
const FALL := 1.5      # beats from the hand to the floor
const GRAB := 0.75     # and back

## How each is held.  `own` is a mesh that comes with the character, already in
## the left hand.  Others stand upright in it: `tall` is their height in metres,
## and `grip` how far up they are held (0 to 1).  One with a `stem` is held by
## that, over the model's origin, and not by its middle.
const ITEMS := {
	carrot = {own = "Carrot"},
	trident = {own = "Trident"},
	weapon = {own = "Orc_Weapon"},
	bucket = {path = "survival/bucket", tall = 0.20, grip = 0.95},
	pickaxe = {path = "survival/tool-pickaxe", tall = 0.36, grip = 0.3},
	paddle = {path = "pirate/tool-paddle", tall = 0.52, grip = 0.4},
	flag = {path = "pirate/flag-pirate-pennant", tall = 0.62, grip = 0.25, stem = true},
	palm = {path = "pirate/palm-bend", tall = 0.44, grip = 0.2, stem = true},
	snowflake = {path = "holiday/snowflake-a", tall = 0.30, grip = 0.1},
	pumpkin = {path = "graveyard/pumpkin-carved", tall = 0.20, grip = 0.9},
	lantern = {path = "graveyard/lantern-candle", tall = 0.24, grip = 0.97},
	mushroom = {path = "nature/mushroom_red", tall = 0.24, grip = 0.25},
	lily = {path = "nature/lily_large", wide = 0.30, grip = 0.0},
	cow = {path = "pets/animal-cow", tall = 0.21, grip = 0.0},
}

var item := {}
var owner_: AnimDancer
var mesh := Node3D.new()
## Small checkers of its owner's shape and colour, to lie under it: on the floor,
## and in the small view.
var checkers: Array[Node3D] = []
var low := 0.0            # the item's lowest point, below the grip
## [{at: beat, spot: Vector2 in units, back: beat it is grabbed, or INF}]
var drops: Array = []
## [{at: beat, who: AnimDancer, hand: int}]
var passes: Array = []

func setup(a: AnimDancer, what: String) -> void:
	owner_ = a
	item = ITEMS[what]
	add_child(mesh)
	if item.has("own"):
		var from: MeshInstance3D = a.find_children(item.own, "MeshInstance3D", true, false)[0]
		var mi := MeshInstance3D.new()
		mi.mesh = from.mesh
		# The mesh is as modelled, with the arms straight out; at rest they hang.
		mi.transform = Transform3D(Basis.from_scale(Vector3.ONE * a.size)) \
			* Transform3D(Basis(), -a.grip_at_rest(AnimDancer.LEFT)) \
			* a.modelled_to_rest(from.skin, AnimDancer.LEFT)
		mi.set_surface_override_material(0, _matte(from.mesh.surface_get_material(0)))
		mesh.add_child(mi)
	else:
		var n: Node3D = load("res://assets/props/%s.glb" % item.path).instantiate()
		mesh.add_child(n)
		for mi: MeshInstance3D in n.find_children("*", "MeshInstance3D", true, false):
			for s in mi.mesh.get_surface_count():
				mi.set_surface_override_material(s, _matte(mi.mesh.surface_get_material(s)))
		var b := bounds(n)
		var k: float = item.tall / b.size.y if item.has("tall") else item.wide / b.size.x
		n.scale = Vector3.ONE * k
		var middle := b.get_center()
		if item.has("stem"):
			middle = Vector3(0, middle.y, 0)
		n.position = -k * (middle + Vector3(0, (item.grip - 0.5) * b.size.y, 0))
	low = bounds(mesh).position.y

## Metres from the hand to the nearest point of it, when held.
func gap() -> float:
	var best := INF
	for mi: MeshInstance3D in mesh.find_children("*", "MeshInstance3D", true, false):
		var xf := mi.transform
		var p := mi.get_parent()
		while p != mesh:
			xf = p.transform * xf
			p = p.get_parent()
		var v := mi.mesh.get_faces()
		for i in range(0, v.size(), 3):
			best = minf(best, Geometry3D.get_closest_point_to_segment(Vector3.ZERO,
				xf * v[i], xf * v[i + 1]).length())
	return best

static func bounds(n: Node3D) -> AABB:
	var all := AABB()
	var first := true
	for mi: MeshInstance3D in n.find_children("*", "MeshInstance3D", true, false):
		var xf := mi.transform
		var p := mi.get_parent()
		while p != n and p is Node3D:
			xf = p.transform * xf
			p = p.get_parent()
		var b := xf * mi.get_aabb()
		all = b if first else all.merge(b)
		first = false
	return all

static func _matte(from: Material) -> StandardMaterial3D:
	var m := from.duplicate() as StandardMaterial3D
	m.metallic = 0
	m.roughness = 0.9
	m.specular_mode = BaseMaterial3D.SPECULAR_DISABLED
	m.diffuse_mode = BaseMaterial3D.DIFFUSE_TOON
	return m

func add_checker(c: Node3D) -> void:
	c.top_level = true
	c.hide()
	add_child(c)
	checkers.append(c)

func _in_hand(a: AnimDancer, h: int) -> Transform3D:
	var hand := a.grip(h)
	if not item.has("own"):
		hand.basis = Basis(Vector3.UP, a.rotation.y)
	return hand

## In the hand, even in a handhold: then it is between the two hands, which is
## how it gets passed on.
func _carried(t: float) -> Transform3D:
	var at := _in_hand(owner_, AnimDancer.LEFT)
	for p in passes:
		if t > p.at - 0.2:
			at = at.interpolate_with(_in_hand(p.who, p.hand), smoothstep(p.at - 0.2, p.at + 0.2, t))
	return at

## Call after the dancers are posed.
func animate(t: float) -> void:
	var carried := _carried(t)
	for c in checkers:
		c.hide()
	transform = carried
	for d in drops:
		if t < d.at or t > d.back + GRAB:
			continue
		var rest := _lying(d, t)
		if t < d.at + FALL:  # thrown up, then a small bounce
			var u: float = (t - d.at) / FALL
			transform = _fly(carried, rest, minf(1, u / 0.7), 0.45)
			if u > 0.7:
				transform.origin.y += 0.07 * sin(PI * (u - 0.7) / 0.3)
		elif t < d.back:
			transform = rest
			for c in checkers:  # just above the dancers' own, in case it is on one
				c.show()
				c.global_transform = Transform3D(
					Basis.from_scale(Vector3.ONE * smoothstep(0, 0.4, t - d.at - FALL)),
					Vector3(rest.origin.x, 0.006, rest.origin.z))
		else:
			transform = _fly(rest, carried, (t - d.back) / GRAB, 0.15 if d.get("easy", false) else 0.0)

func _lying(d: Dictionary, t: float) -> Transform3D:
	var bob := 0.03 + 0.02 * sin(PI * t)
	return Transform3D(Basis(Vector3.UP, TAU * t / 8),
		Vector3(d.spot.x * Motion.UNIT, bob - low, d.spot.y * Motion.UNIT))

## Have the owner reach down for it at this beat, and tell the drop when.
func pick_up(d: Dictionary, at: float) -> void:
	d.back = at + AnimDancer.HAS_IT
	owner_.stoops.append({at = at, spot = _lying(d, d.back).origin})
	owner_.motion.busy.append([owner_.index, AnimDancer.LEFT, at, at + AnimDancer.STOOP])

static func _fly(a: Transform3D, b: Transform3D, u: float, high: float) -> Transform3D:
	var x := a.interpolate_with(b, u)
	x.origin.y += high * 4 * u * (1 - u)
	return x

## Easy: when the owner next passes close to the spot, or INF.
static func close(m: Motion, d: Motion.Dancer, spot: Vector2, after: float) -> float:
	var t := after
	while t <= m.beats:
		if m.pos(d, t).distance_to(spot * Motion.UNIT) < REACH * Motion.UNIT:
			return t
		t += 0.125
	return INF

## Otherwise: the end of the next call that leaves the owner exactly on it.
static func on_top(m: Motion, d: Motion.Dancer, spot: Vector2, after: float) -> float:
	for t in m.ends_of_calls():
		if t >= after and m.exact(d, t).distance_to(spot) < 0.05:
			return t
	return INF

## Hand it on in every handhold it is in, stars apart.
func pass_along(all: Array) -> void:
	passes = []
	var who := owner_
	var hand: int = AnimDancer.LEFT
	var t := -INF
	while true:
		var next: Motion.Hold = null
		for o: Motion.Hold in who.data.holds[hand]:
			if not o.star and o.start > t and (next == null or o.start < next.start):
				next = o
		if next == null:
			return
		t = (maxf(next.start, 0) + minf(next.end, who.motion.beats)) / 2
		who = all[next.partner]
		hand = next.partner_hand
		passes.append({at = t, who = who, hand = hand})
