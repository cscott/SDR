class_name AnimDancer
extends Node3D
## One dancer: puts a character's bones where Motion says, for any beat.
## Two kinds of rig: Kenney's mini characters (one bone for each arm and leg,
## which swing and stretch) and Quaternius's big monsters (elbows and knees, by
## two-bone IK).  The characters' own animations are not used.
##
## "Skeleton space" below is the model's: +Z ahead, +X to its left, Y up.

const FOLLOW := 0.25      # beats the head turns ahead of the body
enum { LEFT, RIGHT }

var motion: Motion
var data: Motion.Dancer
var index: int
var others: Array         # of AnimDancer, by index
var kenney: bool
var sk: Skeleton3D
var size: float           # metres per skeleton unit
var bones := {}
var rest := {}
var shift := Vector3.ZERO # skeleton space: from the model's origin to its feet's
# results, for the checks and the debug overlay
var reach := [Vector3.ZERO, Vector3.ZERO]
var holding := [0.0, 0.0]
var foot_state := [{}, {}]

const KENNEY := {hips = "root", torso = "torso", head = "head",
	leg = ["leg-left", "leg-right"], arm = ["arm-left", "arm-right"]}
const BIG := {hips = "Body", torso = "Torso", head = "Head",
	leg = ["UpperLeg.L", "UpperLeg.R"], shin = ["LowerLeg.L", "LowerLeg.R"],
	foot = ["Foot.L", "Foot.R"], arm = ["UpperArm.L", "UpperArm.R"],
	fore = ["LowerArm.L", "LowerArm.R"], palm = ["Middle1.L", "Middle1.R"]}

func setup(m: Motion, i: int, scene: PackedScene, all: Array) -> void:
	motion = m
	index = i
	data = m.dancers[i]
	others = all
	var model: Node3D = scene.instantiate()
	add_child(model)
	for ap in model.find_children("*", "AnimationPlayer"):
		ap.queue_free()
	sk = model.find_children("*", "Skeleton3D")[0]
	kenney = sk.find_bone("leg-left") >= 0
	size = 1.0 if kenney else 0.27
	model.scale = Vector3.ONE * size
	var names: Dictionary = KENNEY if kenney else BIG
	for k in names:
		var v = names[k]
		bones[k] = [sk.find_bone(v[0]), sk.find_bone(v[1])] if v is Array \
			else sk.find_bone(v)
	for b in sk.get_bone_count():
		rest[b] = sk.get_bone_global_rest(b)
	sk.reset_bone_poses()
	if kenney:
		shift.z = -rest[bones.leg[0]].origin.z
	else:
		shift.z = -rest[bones.foot[0]].origin.z
	for mi: MeshInstance3D in model.find_children("*", "MeshInstance3D"):
		for s in mi.mesh.get_surface_count():
			var mat := mi.mesh.surface_get_material(s).duplicate() as StandardMaterial3D
			mat.diffuse_mode = BaseMaterial3D.DIFFUSE_TOON
			mat.roughness = 0.9
			mat.metallic = 0.0
			mat.specular_mode = BaseMaterial3D.SPECULAR_DISABLED
			mi.set_surface_override_material(s, mat)

func _put(b: int, xf: Transform3D) -> void:
	sk.set_bone_global_pose(b, xf)

func _local(world: Vector3) -> Vector3:
	return (global_transform.affine_inverse() * world) / size

## Turn `from` onto `to` by the shortest way.
static func _arc(from: Vector3, to: Vector3) -> Basis:
	return Basis(Quaternion(from.normalized(), to.normalized()))

## Where a joint goes so that two bones of length l1 and l2 reach from a to b.
static func _joint(a: Vector3, b: Vector3, l1: float, l2: float, pole: Vector3) -> Vector3:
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
	var fl := motion.foot(data, LEFT, t)
	var fr := motion.foot(data, RIGHT, t)
	var feet := [fl, fr]
	# lean over the foot that carries the weight
	var weight: float = fr.lift - fl.lift
	var lean := Basis.from_euler(Vector3(0.07 * clampf(ahead, -1.5, 2.0), 0,
		-0.05 * clampf(left, -2.0, 2.0) - 0.05 * weight))
	var body := Transform3D(lean, Vector3(0.012 * weight / size, height / size, 0) + shift)
	var hip: Transform3D = body * rest[bones.hips]
	if kenney:
		hip.basis = rest[bones.hips].basis  # legs are placed below, not carried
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
		if kenney:
			_kenney_leg(f, body, p, turn, lift)
		else:
			_big_leg(f, body, p, turn, lift, s.phase)
		foot_state[f] = s

	# --- Torso: shoulders turn against the hips; squash as the weight lands
	var twist := clampf(stride * size * 0.9, -0.3, 0.3)
	var sq := 1.0 + 0.05 * (up - 0.5) * lerpf(0.6, 1.4, moving)
	var torso: Transform3D = body * rest[bones.torso]
	torso.basis = lean * Basis(Vector3.UP, twist) * rest[bones.torso].basis
	if kenney:
		torso.basis = torso.basis * Basis.from_scale(Vector3(1 / sqrt(sq), sq, 1 / sqrt(sq)))
	_put(bones.torso, torso)
	var turned: Basis = torso.basis.orthonormalized() * rest[bones.torso].basis.inverse()
	var carry := func(b: int) -> Vector3:
		return torso * (rest[bones.torso].affine_inverse() * rest[b].origin)

	# --- Head: looks where the dancer is about to face
	var look := clampf(motion.yaw(data, t + FOLLOW) - yaw, -0.7, 0.7)
	var nod := 0.05 * sin(TAU * t) * lerpf(0.5, 1.0, moving)
	_put(bones.head, Transform3D(
		Basis(Vector3.UP, -look) * Basis(Vector3.RIGHT, nod) * lean.slerp(Basis(), 0.5)
			* rest[bones.head].basis * Basis.from_scale(Vector3.ONE * (0.88 if kenney else 1.0)),
		carry.call(bones.head)))

	# --- Hands
	for h in 2:
		var out := 1.0 if h == LEFT else -1.0
		var sh: Vector3 = carry.call(bones.arm[h])
		var swing := clampf((-stride if h == RIGHT else stride) * size * 1.6, -0.8, 0.8)
		var length := 0.284 if kenney else _arm_length(h)
		var loose := sh + turned * (Vector3(out * (0.62 if kenney else 0.38), -0.75,
			swing + 0.12).normalized() * length * 0.9)
		var target := loose
		holding[h] = 0.0
		for o in motion.holds(data, h, t):
			var goal := _hold_target(o[1], h, t)
			# let go rather than stretch too far
			var far := (goal - sh).length() / length
			var k: float = o[0] * (1 - smoothstep(1.12, 1.35, far))
			target = target.lerp(goal, k)
			holding[h] = maxf(holding[h], k)
		reach[h] = global_transform * (target * size)
		if kenney:
			_kenney_arm(h, sh, target, turned, length)
		else:
			_big_arm(h, sh, target, turned)

## Where the sole of a foot, or a hand, really is, going by the skeleton.
func _skinned(bone: int, at_rest: Vector3) -> Vector3:
	return sk.global_transform * (sk.get_bone_global_pose(bone)
		* (rest[bone].affine_inverse() * at_rest))

func sole(f: int) -> Vector3:
	var b: int = bones.leg[f] if kenney else bones.foot[f]
	var p: Vector3 = rest[b].origin
	return _skinned(b, Vector3(p.x, 0, p.z))

func hand(h: int) -> Vector3:
	if kenney:
		return _skinned(bones.arm[h], rest[bones.arm[h]].origin
			+ Vector3(0.284 if h == LEFT else -0.284, 0, 0))
	return _skinned(bones.fore[h], rest[bones.palm[h]].origin)

## Half way between the two dancers' shoulders, a bit below them.
func _hold_target(o: Motion.Hold, h: int, t: float) -> Vector3:
	var high := 0.215 if kenney else 0.30
	if o.partner < 0:
		var c := motion.star_center(o, t)
		var to := c - motion.pos(data, t)
		# hands meet round the centre, not in it
		c -= to.normalized() * 0.03
		return _local(Vector3(c.x, high + 0.07, c.y))
	var q: AnimDancer = others[o.partner]
	var a := _shoulder(self, h, t)
	var b := _shoulder(q, o.partner_hand, t)
	var bob := 0.012 * cos(TAU * t)
	return _local(Vector3((a.x + b.x) / 2, high - bob, (a.y + b.y) / 2))

static func _shoulder(d: AnimDancer, h: int, t: float) -> Vector2:
	return d.motion.pos(d.data, t) \
		+ Motion.side(d.motion.yaw(d.data, t), h) * 0.10

# ---- Kenney: one bone per limb

## The leg swings from the hip and stretches a little.  The foot is part of it,
## so it rolls from heel to toe as the body passes over; raise it so that it
## rolls on the floor and not through it.
func _kenney_leg(f: int, body: Transform3D, p: Vector3, turn: Basis, lift: float) -> void:
	var r: Transform3D = rest[bones.leg[f]]
	var hip := body * r.origin
	var a := p + Vector3(0, lift, 0)
	var dir := Vector3.DOWN
	for i in 3:
		dir = (a - hip).normalized()
		var fd := turn.inverse() * dir
		a.y = lift + 0.100 * absf(fd.z) + 0.062 * absf(fd.x)
	var y := -dir
	var z := (turn.z - y * turn.z.dot(y)).normalized()
	var b := Basis(y.cross(z), y, z)
	_put(bones.leg[f], Transform3D(b * r.basis * Basis.from_scale(
		Vector3(1, clampf((a - hip).length() / r.origin.y, 0.6, 1.8), 1)), hip))

func _kenney_arm(h: int, sh: Vector3, target: Vector3, turned: Basis, length: float) -> void:
	var r: Transform3D = rest[bones.arm[h]]
	var out := Vector3.RIGHT if h == LEFT else Vector3.LEFT
	var to := target - sh
	var s := clampf(to.length() / length, 0.7, 1.25)
	_put(bones.arm[h], Transform3D(_arc(turned * out, to) * turned * r.basis
		* Basis.from_scale(Vector3(s, 1, 1)), sh))

# ---- Big monsters: elbows and knees

func _big_leg(f: int, body: Transform3D, p: Vector3, turn: Basis, lift: float, phase: float) -> void:
	var rh: Transform3D = rest[bones.leg[f]]
	var rk: Transform3D = rest[bones.shin[f]]
	var rf: Transform3D = rest[bones.foot[f]]
	var hip := body * rh.origin
	var ankle := Vector3(p.x, rf.origin.y + lift, p.z)
	# toe down as it leaves, up as it lands
	var pitch := 0.0 if phase < 0 else 0.5 * cos(PI * phase) * sin(PI * phase) * 2
	_put(bones.foot[f], Transform3D(turn * Basis(Vector3.RIGHT, pitch) * rf.basis, ankle))
	var top := ankle + Vector3(0, 0.06, 0)
	var rtop := rf.origin + Vector3(0, 0.06, 0)
	var knee := _joint(hip, top, rh.origin.distance_to(rk.origin),
		rk.origin.distance_to(rtop), Vector3(0, 0.2, 1))
	_put(bones.leg[f], Transform3D(_arc(rk.origin - rh.origin, knee - hip) * rh.basis, hip))
	_put(bones.shin[f], Transform3D(_arc(rtop - rk.origin, top - knee) * rk.basis, knee))

func _arm_length(h: int) -> float:
	return rest[bones.arm[h]].origin.distance_to(rest[bones.fore[h]].origin) \
		+ rest[bones.fore[h]].origin.distance_to(rest[bones.palm[h]].origin)

func _big_arm(h: int, sh: Vector3, target: Vector3, turned: Basis) -> void:
	var rs: Transform3D = rest[bones.arm[h]]
	var re: Transform3D = rest[bones.fore[h]]
	var rp: Transform3D = rest[bones.palm[h]]
	var l1 := rs.origin.distance_to(re.origin)
	var l2 := re.origin.distance_to(rp.origin)
	var out := 0.5 if h == LEFT else -0.5
	var elbow := _joint(sh, target, l1, l2, turned * Vector3(out, -0.6, -0.8))
	var end := elbow + (target - elbow).normalized() * l2
	_put(bones.arm[h], Transform3D(_arc(turned * (re.origin - rs.origin), elbow - sh)
		* turned * rs.basis, sh))
	_put(bones.fore[h], Transform3D(_arc(turned * (rp.origin - re.origin), end - elbow)
		* turned * re.basis, elbow))
