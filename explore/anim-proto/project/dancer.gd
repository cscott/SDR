class_name AnimDancer
extends Node3D
## One dancer: puts a character's bones where Motion says, for any beat.
## This part is common to all characters: body, bounce, lean, head, and where
## the feet and hands should go.  How a limb gets there depends on the skeleton:
## see rig_kenney.gd, rig_blocky.gd and rig_monster.gd.  The characters' own animations are not
## used.
##
## "Skeleton space" below is the model's: +Z ahead, +X to its left, Y up.

const FOLLOW := 0.25      # beats the head turns ahead of the body
enum { LEFT, RIGHT }
## Not on the dance floor.
const PROPS := ["Trident", "Orc_Weapon", "Carrot"]

var motion: Motion
var data: Motion.Dancer
var index: int
var others: Array         # of AnimDancer, by index
var sk: Skeleton3D
var size := 1.0            # metres per skeleton unit
var bones := {}
var rest := {}
var shift := Vector3.ZERO # skeleton space: from the model's origin to its feet's
# results, for the checks and the debug overlay
var reach := [Vector3.ZERO, Vector3.ZERO]
var holding := [0.0, 0.0]
var foot_state := [{}, {}]
## Reaching down for something: [{at: beat, spot: world position}].
var stoops: Array = []
const STOOP := 3.0        # beats; it has it after 1.25
const HAS_IT := 1.25

# What a rig says about itself
var names := {}           # part -> bone, or [left, right]
var head_size := 1.0
var hold_height := 0.2    # metres, of joined hands
var arm_out := 0.5        # how far loose arms stand off the body

## Set the above.
func rig() -> void: pass
## The model's skeleton.
func skeleton(model: Node3D) -> Skeleton3D: return model.find_children("*", "Skeleton3D")[0]
## Once the bones are known.
func measure() -> void: pass
## Put foot f at p, facing by `turn`, `lift` off the floor.
func leg(_f: int, _body: Transform3D, _p: Vector3, _turn: Basis, _lift: float, _phase: float) -> void: pass
## Reach from the shoulder to the target.  `turned` is how the torso is turned.
func arm(_h: int, _shoulder: Vector3, _target: Vector3, _turned: Basis) -> void: pass
func arm_length() -> float: return 1.0
## Put on glasses, a hat...
func wear(_what: String, _color: Color) -> void: pass
## Height for joined hands, in metres, when each is this far from the shoulder.
func hold_at(_across: float) -> float: return hold_height
## Squash and stretch the torso by k, if the skeleton allows it.
func squash(b: Basis, _k: float) -> Basis: return b
## Where the sole of a foot, or a hand, really is, going by the skeleton.
func sole(_f: int) -> Vector3: return Vector3.ZERO
func hand(_h: int) -> Vector3: return Vector3.ZERO
## For something carried in a hand: where that is in the resting model, and in
## the world.
func grip_at_rest(_h: int) -> Vector3: return Vector3.ZERO
func modelled_to_rest(_skin: Skin, _h: int) -> Transform3D: return Transform3D()
func grip(_h: int) -> Transform3D: return Transform3D()

func setup(m: Motion, i: int, scene: PackedScene, all: Array, cast: String,
		who: Dictionary, couple: Dictionary) -> void:
	rig()
	motion = m
	index = i
	data = m.dancers[i]
	others = all
	var model: Node3D = scene.instantiate()
	add_child(model)
	for ap in model.find_children("*", "AnimationPlayer"):
		ap.queue_free()
	sk = skeleton(model)
	model.scale = Vector3.ONE * size
	for k in names:
		var v = names[k]
		bones[k] = [sk.find_bone(v[0]), sk.find_bone(v[1])] if v is Array \
			else sk.find_bone(v)
	for b in sk.get_bone_count():
		rest[b] = sk.get_bone_global_rest(b)
	sk.reset_bone_poses()
	measure()
	for prop in PROPS:
		for n in model.find_children(prop, "MeshInstance3D"):
			n.visible = false
	for mi: MeshInstance3D in model.find_children("*", "MeshInstance3D", true, false):
		for s in mi.mesh.get_surface_count():
			var mat := mi.mesh.surface_get_material(s).duplicate() as StandardMaterial3D
			mat.albedo_texture = Casts.paint(mat.albedo_texture, cast, who, couple,
				"paint_head" if mi.name.begins_with("head") else "paint")
			mat.diffuse_mode = BaseMaterial3D.DIFFUSE_TOON
			mat.roughness = 0.9
			mat.metallic = 0.0
			mat.specular_mode = BaseMaterial3D.SPECULAR_DISABLED
			mi.set_surface_override_material(s, mat)
	for w in who.get("wear", {}):
		wear(w, Casts.color_of(who.wear[w], couple) if who.wear[w] != null else Color.WHITE)

func _put(b: int, xf: Transform3D) -> void:
	sk.set_bone_global_pose(b, xf)

func _local(world: Vector3) -> Vector3:
	return (global_transform.affine_inverse() * world) / size

## Turn `from` onto `to` by the shortest way.
static func arc(from: Vector3, to: Vector3) -> Basis:
	return Basis(Quaternion(from.normalized(), to.normalized()))

## Where a joint goes so that two bones of length l1 and l2 reach from a to b.
static func joint(a: Vector3, b: Vector3, l1: float, l2: float, pole: Vector3) -> Vector3:
	var ab := b - a
	var d := clampf(ab.length(), absf(l1 - l2) + 0.001, l1 + l2 - 0.001)
	var n := ab.normalized()
	var x := (d * d + l1 * l1 - l2 * l2) / (2 * d)
	var p := (pole - n * pole.dot(n)).normalized()
	return a + n * x + p * sqrt(maxf(0, l1 * l1 - x * x))

func pose(t: float) -> void:
	var yaw := motion.yaw(data, t)
	var at := motion.pos(data, t)
	position = Vector3(at.x, 0, at.y)
	rotation = Vector3(0, PI - yaw, 0)
	var vel := motion.velocity(data, t) / Motion.UNIT  # units per beat
	var ahead := vel.dot(Motion.forward(yaw))
	var left := vel.dot(Motion.side(yaw, Motion.LEFT))
	var speed := vel.length()
	var moving := smoothstep(0.1, 0.9, speed)

	# --- Body: lowest as a foot lands, on the beat
	var up := 0.5 - 0.5 * cos(TAU * t)
	var height := lerpf(0.014, 0.036, moving) * up - lerpf(0.008, 0.026, moving)
	var stoop := 0.0
	var floor_at := Vector3.ZERO
	for s in stoops:
		var u: float = t - s.at
		if u > 0 and u < STOOP:
			stoop = smoothstep(0.0, 1.0, u) * (1 - smoothstep(1.6, STOOP, u))
			floor_at = s.spot
	height -= stoop * 0.11
	var fl := motion.foot(data, LEFT, t)
	var fr := motion.foot(data, RIGHT, t)
	var feet := [fl, fr]
	# lean over the foot that carries the weight
	var weight: float = fr.lift - fl.lift
	var lean := Basis.from_euler(Vector3(0.07 * clampf(ahead, -1.5, 2.0), 0,
		-0.05 * clampf(left, -2.0, 2.0) - 0.05 * weight))
	var body := Transform3D(lean, Vector3(0.012 * weight / size, height / size, 0) + shift)
	var hip: Transform3D = body * rest[bones.hips]
	_put(bones.hips, hip)

	# --- Feet
	var stride := 0.0  # how far the right foot is ahead of the left
	for f in 2:
		var s: Dictionary = feet[f]
		var w := Vector3(s.pos.x, 0, s.pos.y)
		var p := _local(w)
		var turn := Basis(Vector3.UP, yaw - s.yaw)
		var lift: float = s.lift * clampf(s.step * 0.35, 0.025, 0.075) / size
		stride += p.z * (1 if f == RIGHT else -1)
		leg(f, body, p, turn, lift, s.phase)
		foot_state[f] = s

	# --- Torso: shoulders turn against the hips; squash as the weight lands
	var twist := clampf(stride * size * 0.9, -0.3, 0.3)
	var sq := 1.0 + 0.05 * (up - 0.5) * lerpf(0.6, 1.4, moving)
	var torso: Transform3D = body * rest[bones.torso]
	torso.basis = lean * Basis(Vector3.RIGHT, 0.85 * stoop) * Basis(Vector3.UP, twist) * rest[bones.torso].basis
	torso.basis = squash(torso.basis, sq)
	_put(bones.torso, torso)
	var turned: Basis = torso.basis.orthonormalized() * rest[bones.torso].basis.inverse()
	var carry := func(b: int) -> Vector3:
		return torso * (rest[bones.torso].affine_inverse() * rest[b].origin)

	# --- Head: looks where the dancer is about to face
	var look := clampf(motion.yaw(data, t + FOLLOW) - yaw, -0.7, 0.7)
	var nod := 0.05 * sin(TAU * t) * lerpf(0.5, 1.0, moving)
	_put(bones.head, Transform3D(
		Basis(Vector3.UP, -look) * Basis(Vector3.RIGHT, nod + 0.6 * stoop) * lean.slerp(Basis(), 0.5)
			* rest[bones.head].basis * Basis.from_scale(Vector3.ONE * head_size),
		carry.call(bones.head)))

	# --- Hands
	for h in 2:
		var out := 1.0 if h == LEFT else -1.0
		var sh: Vector3 = carry.call(bones.arm[h])
		var swing := clampf((-stride if h == RIGHT else stride) * size * 1.6, -0.8, 0.8)
		var length := arm_length()
		var loose := sh + turned * (Vector3(out * arm_out, -0.75,
			swing + 0.12).normalized() * length * 0.9)
		var target := loose
		holding[h] = 0.0
		for o in motion.holds(data, h, t):
			var goal := _hold_target(o[1], h, t)
			# let go rather than stretch too far, both together
			var far := _shoulder(self, h, t).distance_to(
				_shoulder(others[o[1].partner], o[1].partner_hand, t)) / 2 / size / length
			var k: float = o[0] * (1 - smoothstep(1.12, 1.35, far))
			target = target.lerp(goal, k)
			holding[h] = maxf(holding[h], k)
		if h == LEFT and stoop > 0:
			target = target.lerp(_local(floor_at), smoothstep(0.0, 0.8, stoop))
		reach[h] = global_transform * (target * size)
		arm(h, sh, target, turned)

## Where a point of the resting model, moved by this bone, is now.
func _skinned(bone: int, at_rest: Vector3) -> Vector3:
	return sk.global_transform * (sk.get_bone_global_pose(bone)
		* (rest[bone].affine_inverse() * at_rest))

## Half way between the two dancers' shoulders, a bit below them.
func _hold_target(o: Motion.Hold, h: int, t: float) -> Vector3:
	var q: AnimDancer = others[o.partner]
	var a := _shoulder(self, h, t)
	var b := _shoulder(q, o.partner_hand, t)
	if o.star:  # hands high, and round the centre rather than all in it
		var c := (a + b) / 2 + (a - b).normalized() * 0.03
		return _local(Vector3(c.x, hold_height + 0.07, c.y))
	var high := hold_at(a.distance_to(b) / 2)
	var bob := 0.012 * cos(TAU * t)
	return _local(Vector3((a.x + b.x) / 2, high - bob, (a.y + b.y) / 2))

static func _shoulder(d: AnimDancer, h: int, t: float) -> Vector2:
	return d.motion.pos(d.data, t) \
		+ Motion.side(d.motion.yaw(d.data, t), h) * 0.10
