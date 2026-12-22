extends AnimDancer
## Quaternius's "Big" monsters, which share one skeleton: elbows and knees, by
## two-bone IK.

func rig() -> void:
	names = {hips = "Body", torso = "Torso", head = "Head",
		leg = ["UpperLeg.L", "UpperLeg.R"], shin = ["LowerLeg.L", "LowerLeg.R"],
		foot = ["Foot.L", "Foot.R"], arm = ["UpperArm.L", "UpperArm.R"],
		fore = ["LowerArm.L", "LowerArm.R"], palm = ["Middle1.L", "Middle1.R"]}
	size = 0.27
	hold_height = 0.30
	arm_out = 0.38

func measure() -> void:
	shift.z = -rest[bones.foot[0]].origin.z

func arm_length() -> float:
	return rest[bones.arm[0]].origin.distance_to(rest[bones.fore[0]].origin) \
		+ rest[bones.fore[0]].origin.distance_to(rest[bones.palm[0]].origin)

func sole(f: int) -> Vector3:
	var p: Vector3 = rest[bones.foot[f]].origin
	return _skinned(bones.foot[f], Vector3(p.x, 0, p.z))

func hand(h: int) -> Vector3:
	return _skinned(bones.fore[h], rest[bones.palm[h]].origin)

func grip_at_rest(h: int) -> Vector3:
	return rest[bones.palm[h]].origin

## From the skin's pose to the resting one, for what the hand carries.
func modelled_to_rest(skin: Skin, h: int) -> Transform3D:
	for i in skin.get_bind_count():
		if skin.get_bind_name(i) == sk.get_bone_name(bones.palm[h]) or skin.get_bind_bone(i) == bones.palm[h]:
			return rest[bones.palm[h]] * skin.get_bind_pose(i)
	return Transform3D()

func grip(h: int) -> Transform3D:
	var b: int = bones.palm[h]
	var x: Transform3D = sk.global_transform * sk.get_bone_global_pose(b) * rest[b].affine_inverse()
	return Transform3D(x.basis.orthonormalized(), x * grip_at_rest(h))

func leg(f: int, body: Transform3D, p: Vector3, turn: Basis, lift: float, phase: float) -> void:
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
	var knee := joint(hip, top, rh.origin.distance_to(rk.origin),
		rk.origin.distance_to(rtop), Vector3(0, 0.2, 1))
	_put(bones.leg[f], Transform3D(arc(rk.origin - rh.origin, knee - hip) * rh.basis, hip))
	_put(bones.shin[f], Transform3D(arc(rtop - rk.origin, top - knee) * rk.basis, knee))

func arm(h: int, sh: Vector3, target: Vector3, turned: Basis) -> void:
	var rs: Transform3D = rest[bones.arm[h]]
	var re: Transform3D = rest[bones.fore[h]]
	var rp: Transform3D = rest[bones.palm[h]]
	var l1 := rs.origin.distance_to(re.origin)
	var l2 := re.origin.distance_to(rp.origin)
	var out := 0.5 if h == LEFT else -0.5
	var elbow := joint(sh, target, l1, l2, turned * Vector3(out, -0.6, -0.8))
	var end := elbow + (target - elbow).normalized() * l2
	_put(bones.arm[h], Transform3D(arc(turned * (re.origin - rs.origin), elbow - sh)
		* turned * rs.basis, sh))
	_put(bones.fore[h], Transform3D(arc(turned * (rp.origin - re.origin), end - elbow)
		* turned * re.basis, elbow))
