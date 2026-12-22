extends "res://rig_kenney.gd"
## Kenney's blocky characters: the same seven parts as his mini characters, but
## separate boxes rather than a skinned mesh, and with arms that hang.

func rig() -> void:
	super()
	size = 0.27
	head_size = 1.0
	hold_height = 0.27
	arm_out = 0.16
	arm_size = 1.0
	shoulder_height = 0.47
	lowest_hold = 0.17
	foot_size = Vector2(0.2, 0.2)
	arm_rest = [Vector3.DOWN, Vector3.DOWN]

## Give the boxes a skeleton, so that they can be posed like the others.
func skeleton(model: Node3D) -> Skeleton3D:
	var s := Skeleton3D.new()
	model.add_child(s)
	_bone(s, model.find_child("root", true, false), -1)
	return s

func _bone(s: Skeleton3D, n: Node3D, parent: int) -> void:
	var b := s.add_bone(n.name)
	s.set_bone_parent(b, parent)
	s.set_bone_rest(b, n.transform)
	for c in n.get_children():
		if c is Node3D:
			_bone(s, c, b)
	if n is MeshInstance3D:
		var a := BoneAttachment3D.new()
		s.add_child(a)
		a.bone_idx = b
		n.owner = null
		n.get_parent().remove_child(n)
		a.add_child(n)
		n.transform = Transform3D()
