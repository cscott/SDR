extends AnimDancer
## Kenney's mini characters: seven bones.  An arm or a leg is one bone, which
## swings and stretches.

# in skeleton units
var arm_size := 0.284        # shoulder to hand
var foot_size := Vector2(0.062, 0.100)  # half its width and length
var arm_rest := [Vector3.RIGHT, Vector3.LEFT]  # how the model holds its arms
# in metres
var shoulder_height := 0.29
var lowest_hold := 0.09

func rig() -> void:
	names = {hips = "root", torso = "torso", head = "head",
		leg = ["leg-left", "leg-right"], arm = ["arm-left", "arm-right"]}
	size = 1.0
	head_size = 0.88  # or they bump
	hold_height = 0.215
	arm_out = 0.62

func measure() -> void:
	shift.z = -rest[bones.leg[0]].origin.z

func arm_length() -> float:
	return arm_size

## A straight arm can't fold: the closer the partner, the lower the hands.
func hold_at(across: float) -> float:
	var reach := 0.85 * arm_size * size
	if across >= reach:
		return hold_height
	return clampf(shoulder_height - sqrt(reach * reach - across * across), lowest_hold, hold_height)

## Accessories, placed on the resting model.
func wear(what: String, color: Color) -> void:
	match what:
		"glasses", "sunglasses":
			var g: Node3D = load("res://assets/kenney/aid-%s.glb" % what).instantiate()
			_attach(g, bones.head, Vector3(0, 0.485, 0.115))
		"hat":
			var hat := Node3D.new()
			_part(hat, _cylinder(0.33, 0.30, 0.016), Vector3.ZERO, color)
			_part(hat, _cylinder(0.172, 0.178, 0.035), Vector3(0, 0.022, 0), color.darkened(0.45))
			_part(hat, _cylinder(0.12, 0.168, 0.13), Vector3(0, 0.10, 0), color)
			_attach(hat, bones.head, Vector3(0, 0.655, -0.005))
			hat.rotation.x = -0.10
		"bandana":
			var b := Node3D.new()
			var tri := PrismMesh.new()
			tri.size = Vector3(0.17, 0.10, 0.03)
			var t := _part(b, tri, Vector3(0, -0.035, 0.125), color)
			t.rotation = Vector3(0.15, 0, PI)
			_part(b, _cylinder(0.125, 0.14, 0.035), Vector3(0, 0.02, 0), color)
			_attach(b, bones.torso, Vector3(0, 0.325, 0.0))

func _attach(n: Node3D, bone: int, at: Vector3) -> void:
	var a := BoneAttachment3D.new()
	sk.add_child(a)
	a.bone_idx = bone
	a.add_child(n)
	n.transform = rest[bone].affine_inverse() * Transform3D(Basis(), at)

static func _cylinder(top: float, bottom: float, height: float) -> CylinderMesh:
	var c := CylinderMesh.new()
	c.top_radius = top
	c.bottom_radius = bottom
	c.height = height
	c.radial_segments = 12
	return c

static func _part(to: Node3D, mesh: PrimitiveMesh, at: Vector3, color: Color) -> MeshInstance3D:
	var mi := MeshInstance3D.new()
	var m := StandardMaterial3D.new()
	m.albedo_color = color
	m.diffuse_mode = BaseMaterial3D.DIFFUSE_TOON
	m.specular_mode = BaseMaterial3D.SPECULAR_DISABLED
	m.roughness = 0.9
	mesh.material = m
	mi.mesh = mesh
	mi.position = at
	to.add_child(mi)
	return mi

func squash(b: Basis, k: float) -> Basis:
	return b * Basis.from_scale(Vector3(1 / sqrt(k), k, 1 / sqrt(k)))

func sole(f: int) -> Vector3:
	var p: Vector3 = rest[bones.leg[f]].origin
	return _skinned(bones.leg[f], Vector3(p.x, 0, p.z))

func hand(h: int) -> Vector3:
	return _skinned(bones.arm[h], rest[bones.arm[h]].origin
		+ arm_rest[h] * arm_size)

## The leg swings from the hip and stretches a little.  The foot is part of it,
## so it rolls from heel to toe as the body passes over; raise it so that it
## rolls on the floor and not through it.
func leg(f: int, body: Transform3D, p: Vector3, turn: Basis, lift: float, _phase: float) -> void:
	var r: Transform3D = rest[bones.leg[f]]
	var hip := body * r.origin
	var a := p + Vector3(0, lift, 0)
	var dir := Vector3.DOWN
	for i in 3:
		dir = (a - hip).normalized()
		var fd := turn.inverse() * dir
		a.y = lift + foot_size.y * absf(fd.z) + foot_size.x * absf(fd.x)
	var y := -dir
	var z := (turn.z - y * turn.z.dot(y)).normalized()
	var b := Basis(y.cross(z), y, z)
	_put(bones.leg[f], Transform3D(b * r.basis * Basis.from_scale(
		Vector3(1, clampf((a - hip).length() / r.origin.y, 0.6, 1.8), 1)), hip))

func arm(h: int, sh: Vector3, target: Vector3, turned: Basis) -> void:
	var r: Transform3D = rest[bones.arm[h]]
	var to := target - sh
	var s := clampf(to.length() / arm_size, 0.7, 1.25)
	_put(bones.arm[h], Transform3D(arc(turned * arm_rest[h], to) * turned * r.basis
		* Basis.from_scale(Vector3.ONE + (s - 1) * arm_rest[h].abs()), sh))
