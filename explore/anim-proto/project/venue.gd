class_name Venue
extends Node3D
## Where the dance is.  Each venue is built here from boxes, shaders and a few
## props, and keeps to three rules, so as not to compete with the dancers:
## the middle 5 m of floor is clear and plain; the props stay at the back and
## sides, in quieter colours than the dancers; and what moves, moves slowly.
## All movement is a function of the beat, like the dancers', so films repeat.
##
## To add one: a name in KINDS, and a function of that name.

const KINDS := {
	hall = "Dance hall",
	holiday = "Holiday hall",
	fairlee = "Fairlee",
	barn = "Barn",
	reef = "Reef",
	cavern = "Lava cavern",
	blocks = "Block world",
}
## Things overhead, which the view from above leaves out.
const OVERHEAD := 2
## Ceilings, which only the low view shows: the caller's eye is above them.
const CEILING := 8
## What stands between the caller's eye and the dancers, which that view leaves out.
const BEHIND := 16

var light := {  # what main.gd sets the lights to
	sky = Color("2b2233"), ambient = Color("d8d4ff"), ambient_energy = 0.42,
	sun = Color("fff1d8"), sun_energy = 0.62, angle = Vector3(-58, -28, 0)}
var moves: Array[Callable] = []  # each called with (beat, seconds)
var rng := RandomNumberGenerator.new()

func build(kind: String) -> void:
	rng.seed = 7
	call(kind)

func animate(beat: float, seconds: float) -> void:
	for m in moves:
		m.call(beat, seconds)

# ---- The venues

func hall() -> void:
	_room(Color("e9d8b6"), Color("7a3b2e"), Color("8a5a36"))
	_bunting([Color("e0403a"), Color("3f7fd0"), Color("e8b52c"), Color("3fa34d")])
	# a clock, whose pendulum takes a beat each way
	var clock := _group(Vector3(2.5, 0, -3.36))
	_box(Vector3(0.34, 1.25, 0.18), Vector3(0, 0.625, 0), Color("6b3a24"), clock)
	_box(Vector3(0.40, 0.34, 0.22), Vector3(0, 1.36, 0), Color("7d4830"), clock)
	_box(Vector3(0.22, 0.66, 0.01), Vector3(0, 0.72, 0.095), Color("2e1a14"), clock)
	var face := _part(clock, _disc(0.13, 0.02), Vector3(0, 1.36, 0.115), Color("f6efdc"))
	face.rotation.x = PI / 2
	var hands: Array = []
	for l in [0.10, 0.065]:
		var h := _group(Vector3(0, 1.36, 0.13), clock)
		_box(Vector3(0.014, l, 0.004), Vector3(0, l / 2, 0), Color("2e1a14"), h)
		hands.append(h)
	var pend := _group(Vector3(0, 1.02, 0.11), clock)
	_box(Vector3(0.012, 0.42, 0.006), Vector3(0, -0.21, 0), Color("d9b25a"), pend)
	_part(pend, _disc(0.055, 0.015), Vector3(0, -0.44, 0), Color("e8c56a")).rotation.x = PI / 2
	moves.append(func(b, s):
		pend.rotation.z = 0.16 * cos(PI * b)
		hands[0].rotation.z = -TAU * (0.8 + s / 3600)
		hands[1].rotation.z = -TAU * (0.65 + s / 43200))

func holiday() -> void:
	light.ambient = Color("ffe9d6")
	light.sun = Color("ffe6c4")
	_room(Color("d9c6a0"), Color("2f5a45"), Color("7d4d30"))
	# snow falls outside two windows
	for x in [-1.25, 1.25]:
		_window(Vector3(x, 1.02, -3.47), Vector2(0.95, 0.85))
	_prop("holiday/wreath-decorated", Vector3(0, 0.62, -3.42), 0.95)
	# strings of lights along three walls, twinkling by turns
	var bulbs: Array = [[], [], []]
	for i in 7:
		_bulbs(Vector3(-3.05 + i * 1.02, 1.62, -3.42), 0.0, bulbs)
	for i in 6:
		_bulbs(Vector3(-3.52, 1.62, -2.9 + i * 1.02), PI / 2, bulbs)
		_bulbs(Vector3(3.52, 1.62, -2.9 + i * 1.02), -PI / 2, bulbs)
	# the tree
	var tree := _group(Vector3(-2.75, 0, -2.65))
	_prop("holiday/tree", Vector3.ZERO, 1.05, 0, tree)
	for i in 34:
		var f := i / 34.0
		var y := lerpf(0.52, 1.88, f)
		var r := lerpf(0.60, 0.10, f)
		var a := f * TAU * 5.4
		_bulb(tree, Vector3(cos(a) * r, y, sin(a) * r), i, bulbs)
	var star := _part(tree, _star(0.15), Vector3(0, 2.06, 0), Color("ffd75e"), 1.2)
	moves.append(func(b, _s): star.rotation.y = 0.35 * sin(TAU * b / 16))
	_twinkle(bulbs)
	_prop("holiday/present-a-cube", Vector3(-2.05, 0, -2.75), 0.62, 0.3)
	_prop("holiday/present-b-round", Vector3(-2.35, 0, -2.15), 0.55, 0.9)
	_prop("holiday/present-b-rectangle", Vector3(-3.05, 0, -1.95), 0.62, 0.5)
	# a table with the lights of other holidays, and stockings
	_box(Vector3(1.5, 0.05, 0.42), Vector3(2.55, 0.52, -3.18), Color("6b3a24"))
	for x in [1.9, 3.2]:
		_box(Vector3(0.06, 0.5, 0.36), Vector3(x, 0.25, -3.18), Color("5a301e"))
	_prop("holiday/hanukkah-menorah", Vector3(2.15, 0.545, -3.18), 0.62)
	_prop("holiday/kwanzaa-kinara", Vector3(2.95, 0.545, -3.18), 0.62)
	for i in 4:
		var x: float = [-0.62, -0.30, 0.30, 0.62][i]
		var sock := _prop("holiday/sock-%s" % ["red", "green"][i % 2], Vector3(x, 0.56, -3.42), 0.5)
		moves.append(func(b, _s): sock.rotation.z = 0.05 * sin(PI * b / 2 + i))
	_prop("holiday/nutcracker", Vector3(-1.45, 0, -3.2), 0.72)
	_prop("holiday/candy-cane-red", Vector3(1.35, 0, -3.25), 1.0)

func barn() -> void:
	light.sky = Color("26304f")
	light.ambient = Color("f3dfc8")
	light.sun = Color("ffe2b0")
	light.angle = Vector3(-62, 24, 0)
	var wood := Color("8c4a34")
	_floor(Color("93683f"), 0.10)
	# walls of upright planks, and the big doors open to the evening
	_planks(Vector3(-2.45, 0, -3.5), 2.3, 3.0, 0.0, wood)
	_planks(Vector3(2.45, 0, -3.5), 2.3, 3.0, 0.0, wood)
	_planks(Vector3(-3.6, 0, 1.0), 9.0, 3.0, PI / 2, wood.darkened(0.12))
	_planks(Vector3(3.6, 0, 1.0), 9.0, 3.0, -PI / 2, wood.darkened(0.12))
	var trim := Color("e8dcc6")
	for x in [-1.3, 1.3]:
		_box(Vector3(0.10, 2.3, 0.10), Vector3(x, 1.15, -3.44), trim)
	_box(Vector3(2.7, 0.10, 0.10), Vector3(0, 2.3, -3.44), trim)
	_planks(Vector3(0, 2.3, -3.5), 2.6, 0.7, 0.0, wood)
	for side in [-1.0, 1.0]:  # the doors, slid aside, with their cross-braces
		var door := _group(Vector3(side * 1.98, 0, -3.38))
		_box(Vector3(1.2, 2.15, 0.05), Vector3(0, 1.12, 0), wood.darkened(0.22), door)
		for y in [0.10, 1.12, 2.14]:
			_box(Vector3(1.2, 0.08, 0.03), Vector3(0, y, 0.04), trim, door)
		for q in [[0.61, 0.7], [1.63, -0.7]]:
			_box(Vector3(1.50, 0.07, 0.025), Vector3(0, q[0], 0.04), trim, door).rotation.z = q[1]
	# outside: dusk, a moon, hills, stars, fireflies
	_sky(Vector3(0, 1.3, -9.0), Vector2(16, 8), Color("33457c"), Color("e8a07a"))
	var moon := _part(self, _ball(0.34), Vector3(0.62, 1.52, -8.6), Color("fff4d2"), 0.9)
	moon.scale.z = 0.1
	for h in [[-2.2, 2.6, "3c4a4e"], [2.0, 2.2, "34423f"], [0, 2.0, "2c3a34"]]:
		var hill := _part(self, _ball(h[1]), Vector3(h[0], -1.75, -7.6 + h[1] * 0.2), Color(h[2]))
		hill.scale = Vector3(1.4, 0.95, 0.3)
	_box(Vector3(9, 0.02, 5), Vector3(0, -0.03, -6.0), Color("4d5a3a"))
	for i in 5:
		_prop("graveyard/fence", Vector3(-2 + i, 0, -4.9), 1.0, 0, self, Color(0.55, 0.5, 0.55))
	for i in 9:
		var fly := _part(self, _ball(0.016), Vector3.ZERO, Color("f4ff9a"), 1.5)
		var o := Vector3(rng.randf_range(-1.2, 1.2), rng.randf_range(0.4, 1.3), rng.randf_range(-4.6, -3.9))
		var p := rng.randf() * TAU
		moves.append(func(_b, s):
			fly.position = o + Vector3(0.3 * sin(s * 0.5 + p), 0.12 * sin(s * 0.8 + 2 * p), 0)
			fly.scale = Vector3.ONE * maxf(0.05, sin(s * 0.9 + 3 * p)))
	# hay, barrels, pumpkins
	for h in [[-2.95, 0, -2.75, 0.1], [-2.15, 0, -2.95, -0.08], [-2.6, 0.42, -2.85, 0.05],
			[-3.15, 0, -1.6, 1.5], [3.15, 0, -0.5, 1.62]]:
		_prop("graveyard/hay-bale" + ("-bundled" if h[1] > 0 else ""), Vector3(h[0], h[1], h[2]), 1.25, h[3])
	_prop("pirate/barrel", Vector3(3.15, 0, 0.35), 0.36, 0.4)
	_prop("graveyard/pumpkin", Vector3(-1.62, 0, -3.05), 0.85, 0.4)
	_prop("graveyard/pumpkin", Vector3(-1.32, 0, -2.85), 0.6, 1.4)
	# a stall on the right, and one on the left, with an audience
	for i in 2:
		_prop("graveyard/fence", Vector3(1.75 + i * 0.95, 0, -2.15), 0.95).scale.y = 0.55
	_animal("Horse", Vector3(2.70, 0, -2.95), 0.125, -0.30)
	_animal("Cow", Vector3(1.72, 0, -2.95), 0.118, -0.10)
	_animal("Sheep", Vector3(-3.05, 0, -0.55), 0.115, 1.45)
	_animal("Pig", Vector3(3.05, 0, -1.45), 0.085, -1.2)
	# lanterns, swinging a little with the dance
	_box(Vector3(7.2, 0.14, 0.14), Vector3(0, 2.02, -2.75), Color("5f3526"), null, OVERHEAD)
	for i in 5:
		var x := -2.6 + i * 1.3
		var l := _group(Vector3(x, 1.95, -2.75))
		_prop("holiday/lantern-hanging", Vector3(0, 0, -0.10), 0.62, 0, l, Color.WHITE, OVERHEAD)
		_part(l, _ball(0.05), Vector3(0, -0.22, 0.02), Color("ffd27a"), 1.4, OVERHEAD)
		moves.append(func(b, _s): l.rotation.z = 0.09 * sin(PI * b / 2 + i * 0.7))

func reef() -> void:
	light.sky = Color("1d6a8c")
	light.ambient = Color("bfe6ee")
	light.ambient_energy = 0.52
	light.sun = Color("e9fbff")
	light.sun_energy = 0.55
	light.angle = Vector3(-70, -20, 0)
	light.fog = Color("2a86a6")
	var sand := ShaderMaterial.new()
	sand.shader = _shader(SAND)
	_plane(Vector2(26, 22), Vector3(0, -0.002, -3), sand)
	moves.append(func(_b, s): sand.set_shader_parameter("t", s))
	_sky(Vector3(0, 3, -12.5), Vector2(34, 14), Color("4fb3cf"), Color("2a86a6"))
	_prop("pirate/ship-wreck", Vector3(-1.9, -0.55, -8.2), 0.46, 1.1, self, Color(0.55, 0.75, 0.8))
	# rocks and coral, in a ring round the floor
	for r in [["a", -3.6, -3.3, 0.34, 0.3], ["b", 3.5, -3.6, 0.36, 1.2], ["c", 0.4, -4.9, 0.30, 2.0],
			["c", -4.3, -0.9, 0.30, 0.8], ["a", 4.4, -1.0, 0.30, 2.2]]:
		_prop("pirate/rocks-" + r[0], Vector3(r[1], -0.05, r[2]), r[3], r[4], self, Color(0.72, 0.85, 0.95))
	var pinks := [Color("d9868f"), Color("d8a06a"), Color("a98bc4"), Color("d5bd74"), Color("7fb8a4")]
	for i in 15:
		var a := lerpf(-0.18, PI + 0.18, i / 14.0)
		var p := Vector3(-cos(a) * rng.randf_range(3.2, 3.9), 0, -0.4 - sin(a) * rng.randf_range(2.7, 3.4))
		var c: Color = pinks[i % 5]
		match i % 3:
			0: _coral(p, rng.randf_range(0.45, 0.7), c)
			1: _fan(p, rng.randf_range(0.4, 0.6), c)
			2: _brain(p, rng.randf_range(0.16, 0.26), c)
	for i in 16:  # seaweed
		var a := rng.randf_range(-0.15, PI + 0.15)
		_weed(Vector3(-cos(a) * rng.randf_range(3.3, 4.3), 0, -0.6 - sin(a) * rng.randf_range(2.9, 4.0)),
			rng.randf_range(0.7, 1.35))
	_prop("pirate/chest", Vector3(2.35, 0, -3.05), 0.34, -0.5)
	# fish, round and round at the back
	for i in 13:
		var kind: String = ["Fish1", "Fish2", "Fish3"][i % 3]
		_swimmer(kind, 0.022 + 0.008 * rng.randf(), Vector3(0, rng.randf_range(0.55, 1.6), -4.4),
			Vector2(rng.randf_range(2.6, 4.2), rng.randf_range(0.5, 1.2)),
			(1 if i % 2 else -1) * rng.randf_range(22, 34), rng.randf())
	_swimmer("Mantaray", 0.10, Vector3(0, 2.5, -6.5), Vector2(5.5, 1.5), 70, 0.35)
	for i in 26:  # bubbles, from three places
		var bub := _part(self, _ball(rng.randf_range(0.012, 0.03)), Vector3.ZERO, Color("d9f6ff"), 0.4)
		var x: float = [-2.9, 2.3, 0.6][i % 3] + rng.randf_range(-0.12, 0.12)
		var z: float = [-2.9, -3.1, -4.3][i % 3]
		var o := rng.randf() * 8
		moves.append(func(_b, s):
			var h := fposmod(s * 0.45 + o, 3.2)
			bub.position = Vector3(x + 0.05 * sin(h * 5 + o), h, z))

func cavern() -> void:
	light.sky = Color("1b1420")
	light.ambient = Color("cdbfe0")
	light.ambient_energy = 0.42
	light.sun = Color("ffe0c8")
	light.sun_energy = 0.6
	# the lava is dull, slow, and well away from the dancers
	var lava := ShaderMaterial.new()
	lava.shader = _shader(LAVA)
	_plane(Vector2(20, 18), Vector3(0, -0.22, -2.5), lava)
	moves.append(func(b, s):
		lava.set_shader_parameter("t", s)
		lava.set_shader_parameter("glow", 0.5 + 0.5 * sin(TAU * b / 16)))
	# an island of flagstones
	var stone := StandardMaterial3D.new()
	stone.albedo_texture = _flagstones(Color("6f6678"))
	stone.roughness = 1
	var isle := CylinderMesh.new()
	isle.top_radius = 1.0
	isle.bottom_radius = 1.03
	isle.height = 0.4
	isle.radial_segments = 40
	var under := _part(self, isle, Vector3(0, -0.205, 0.6), Color("4a4252"))
	under.scale = Vector3(3.35, 1, 3.7)
	var disc := CylinderMesh.new()
	disc.top_radius = 1.0
	disc.bottom_radius = 1.0
	disc.height = 0.004
	disc.radial_segments = 40
	var slab := MeshInstance3D.new()
	slab.mesh = disc
	stone.uv1_triplanar = true
	stone.uv1_world_triplanar = true
	stone.uv1_scale = Vector3(0.42, 0.42, 0.42)
	slab.material_override = stone
	slab.position = Vector3(0, -0.003, 0.6)
	slab.scale = Vector3(3.32, 1, 3.67)
	add_child(slab)
	# rock all round
	var dusk := Color(0.62, 0.52, 0.66)
	for r in [["b", -4.4, -4.4, 0.62, 0.3], ["a", -2.3, -5.6, 0.60, 1.2], ["c", 0.2, -6.2, 0.66, 2.0],
			["b", 2.6, -5.5, 0.62, 2.8], ["a", 4.6, -4.2, 0.62, 0.9], ["c", -5.4, -1.8, 0.60, 0.8],
			["b", 5.5, -1.4, 0.60, 2.2]]:
		_prop("pirate/rocks-" + r[0], Vector3(r[1], -0.3, r[2]), r[3], r[4], self, dusk)
	_box(Vector3(24, 8, 0.1), Vector3(0, 3, -8.2), Color("33273c"))
	for i in 15:  # stalactites
		var h := rng.randf_range(0.7, 1.7)
		var c := CylinderMesh.new()
		c.top_radius = h * 0.2
		c.bottom_radius = 0.01
		c.height = h
		c.radial_segments = 7
		_part(self, c, Vector3(-5.2 + i * 0.75, 3.35 - h / 2, rng.randf_range(-6.8, -4.6)), Color("4d3f58"), 0, OVERHEAD)
	# crystals, which breathe with the phrase
	for i in 9:
		var a := lerpf(0.12, PI - 0.12, i / 8.0)
		var col: Color = [Color("7fb6c9"), Color("a58fd0"), Color("86c2a4")][i % 3]
		var at := Vector3(-cos(a) * 3.0, 0, 0.35 - sin(a) * 3.15)
		for k in 3:
			var c := CylinderMesh.new()
			c.top_radius = 0.0
			c.bottom_radius = 0.055
			c.height = rng.randf_range(0.22, 0.48)
			c.radial_segments = 5
			var m := _part(self, c, at + Vector3(k * 0.08 - 0.08, c.height / 2 - 0.02, 0.05 * (k % 2)), col, 0.35)
			m.rotation.z = (1 - k) * 0.28
			var mat: StandardMaterial3D = m.mesh.material
			moves.append(func(b, _s): mat.emission_energy_multiplier = 0.3 + 0.22 * sin(TAU * b / 8 + i))
	for i in 12:  # a few sparks
		var sp := _part(self, _ball(0.013), Vector3.ZERO, Color("ffab5e"), 1.2)
		var o := Vector3(rng.randf_range(-4.5, 4.5), 0, rng.randf_range(-5.2, -3.8))
		var p := rng.randf() * 7
		moves.append(func(_b, s):
			var h := fposmod(s * 0.28 + p, 2.0)
			sp.position = o + Vector3(0.15 * sin(h * 3 + p), h, 0)
			sp.scale = Vector3.ONE * (1 - h / 2))

func blocks() -> void:
	light.sky = Color("8cc4ea")
	light.ambient = Color("e4ecff")
	light.ambient_energy = 0.5
	light.sun = Color("fff3d6")
	light.sun_energy = 0.62
	light.angle = Vector3(-56, -32, 0)
	var world := {}  # where: what
	var hill := FastNoiseLite.new()
	hill.seed = 5
	hill.frequency = 0.09
	var top := {}
	for x in range(-21, 22):
		for z in range(-24, 13):
			var away := maxi(absi(x) - 9, -z - 9)
			var h := 0
			if away > 0:
				h = clampi(roundi(away * 0.28 + hill.get_noise_2d(x, z) * 3.0), 0, 6)
			top[Vector2i(x, z)] = h
			var floor_ := absi(x) <= 7 and z >= -7
			for y in range(-1, h + 1):
				var what := "dirt"
				if y == h:
					what = "wood" if floor_ else ("grass" if h < 4 else "stone")
				elif h >= 3 and y < h - 1:
					what = "stone"
					var luck := rng.randf()
					if luck < 0.16:
						what = ["stone_coal", "stone_gold", "stone_diamond"][int(luck * 18.7) % 3]
				world[Vector3i(x, y, z)] = what
	# a pond on the left, its water a little low and lapping
	var water: Array = []
	for x in range(-14, -8):
		for z in range(-9, -3):
			if Vector2((x + 11) / 3.0, (z + 6) / 3.2).length() < 1.05:
				for y in range(0, 7):
					world.erase(Vector3i(x, y, z))
				world[Vector3i(x, -1, z)] = "sand"
				world.erase(Vector3i(x, 0, z))
				water.append(Vector3i(x, 0, z))
	# a house at the back on the right
	for x in range(4, 10):
		for z in range(-14, -10):
			for y in range(1, 7):
				world.erase(Vector3i(x, y, z))
			world[Vector3i(x, 0, z)] = "stone"
			for y in range(1, 4):
				if x in [4, 9] or z in [-14, -11]:
					world[Vector3i(x, y, z)] = "trunk" if x in [4, 9] and z == -11 else "brick_red"
	world.erase(Vector3i(6, 1, -11))
	world.erase(Vector3i(6, 2, -11))
	for x in range(3, 11):
		for z in range(-15, -9):
			for y in range(1, 4):
				if z in [-15, -10] or x in [3, 10]:
					world.erase(Vector3i(x, y, z))
			world[Vector3i(x, 4, z)] = "brick_grey"
			if x in range(4, 10) and z in range(-14, -10):
				world[Vector3i(x, 5, z)] = "brick_grey"
	world[Vector3i(8, 2, -11)] = "glass_frame"
	# trees
	for t in [[-6, -11, 3, "leaves"], [0, -13, 4, "leaves_orange"], [-13, -12, 3, "leaves"],
			[11, -7, 3, "leaves"], [13, -14, 4, "leaves_orange"], [-10, -1, 3, "leaves"], [-3, -17, 3, "leaves"]]:
		var g: int = top[Vector2i(t[0], t[1])]
		for y in range(1, t[2] + 2):
			world[Vector3i(t[0], g + y, t[1])] = "trunk"
		for y in range(0, 4):
			var w: int = [2, 2, 1, 1][y]
			for x in range(-w, w + 1):
				for z in range(-w, w + 1):
					var at := Vector3i(t[0] + x, g + t[2] + y, t[1] + z)
					if not world.has(at) and not (absi(x) == w and absi(z) == w and (y > 0)):
						world[at] = t[3]
	_mesh(world)
	var pond := {}
	for w in water:
		pond[w] = "water"
	var lake := _mesh(pond)
	moves.append(func(b, _s): lake.position.y = -0.07 + 0.025 * sin(TAU * b / 8))
	# grass and mushrooms, nodding
	for i in 40:
		var x := rng.randi_range(-15, 15)
		var z := rng.randi_range(-15, 0)
		var at := Vector3i(x, top[Vector2i(x, z)] + 1, z)
		if (absi(x) <= 8 and z >= -8) or world.has(at) or world.get(at - Vector3i(0, 1, 0)) != "grass" or water.has(at - Vector3i(0, 1, 0)):
			continue
		_sprig(["grass1", "grass2", "grass1", "mushroom_red"][i % 4], at, i)
	# animals, who hop in time, each to its own phrase
	for a in [["cow", -4.3, -9.0, 0.5, 2.0], ["pig", -7.6, -8.6, 0.7, 4.0], ["chick", 8.7, -4.4, -1.1, 1.0],
			["dog", 1.7, -8.9, -0.1, 2.0], ["bunny", -8.4, -2.0, 1.2, 1.0], ["chick", 9.3, -3.2, -1.3, 1.0]]:
		var where := Vector3(a[1], 0.5, a[2]) * BLOCK
		var small: float = {"chick": 0.10, "bunny": 0.13}.get(a[0], 0.21)
		where.y = 0
		var pet := _prop("pets/animal-" + a[0], where, small, a[3])
		var every: float = a[4]
		moves.append(func(b, _s):
			var p := fposmod(b / every, 1.0) * every  # beats since it landed
			var up := maxf(0, sin(PI * (p - (every - 1)))) if p > every - 1 else 0.0
			var squat := 0.10 * exp(-6 * p) if every > 1 else 0.05 * cos(TAU * p)
			pet.position.y = where.y + 0.07 * up
			pet.scale = Vector3(1 + squat / 2, 1 - squat, 1 + squat / 2) * small)
	# clouds go by
	for i in 7:
		var cloud := _group(Vector3.ZERO)
		var n := rng.randi_range(2, 4)
		for k in n:
			var puff := _box(Vector3(1.6, 0.4, 1.2), Vector3(k * 1.2, (k % 2) * 0.2, (k % 2) * 0.4), Color.WHITE, cloud, OVERHEAD)
			puff.mesh.material.shading_mode = BaseMaterial3D.SHADING_MODE_UNSHADED
			puff.mesh.material.albedo_color = Color("f4f9ff")
		var from := i * 4.0
		var high := 3.5 + 0.7 * (i % 3)
		moves.append(func(_b, s): cloud.position = Vector3(fposmod(from + s * 0.12, 28.0) - 15, high, -15 - i % 3))

## The hall in Fairlee, Vermont, from photographs: 15.5 by 9.3 m.  Walls, doors,
## windows, posts, fireplace and furniture are where they really are, at PLAN;
## doors and such are a little smaller, to suit the dancers.  The caller stands
## at the kitchen end, so sees the doors to the lawn ahead, the windows and the
## fireplace to the right, and the piano and dining room to the left.
const PLAN := 0.68
const NEAR_WALL := 6.94  # behind the caller
const FAR_WALL := -3.6
const SIDE := 3.15
const CEILING_AT := 2.1
## Where the square is, in metres of the real room from the doors: the row
## nearest the caller, whose table is at 13.8.  Two more would go behind it, at 6.3
## and 2.3.  (Really six fit, two across and three deep, but it is tight.)
const SQUARE_AT := 10.3

func fairlee() -> void:
	light.sky = Color("b9cfe0")
	light.ambient = Color("f2e6d8")
	light.ambient_energy = 0.46
	light.sun = Color("fff0d8")
	light.angle = Vector3(-60, 34, 0)
	light.low = [Vector3(-2.3, 1.15, -3.9), Vector3(0.3, 0.5, 0.8)]
	position.z = -_real(SQUARE_AT)  # everything below is as if the square were 5.3 m from the doors
	var pine := Color("93603c")
	var green := Color("1f4a3a")
	_floor_in(Rect2(-SIDE, FAR_WALL, 2 * SIDE, NEAR_WALL - FAR_WALL), Color("5f5751"), 0.09)

	# --- Ahead: two pairs of doors, one standing open
	var ahead := _group(Vector3(0, 0, FAR_WALL))
	var doors := [[-1.71, -0.42], [0.50, 1.79]]
	var holes: Array = doors.map(func(d): return Rect2(d[0], 0, d[1] - d[0], 1.22))
	_wall(ahead, -SIDE, SIDE, pine, holes, green)
	for d in doors:
		_frame(ahead, Rect2(d[0], 0, d[1] - d[0], 1.22), Color("b5794a"), false)
	var w := 0.63
	_door(ahead, Vector3(-1.71, 0, 0), w, green, 0.0)
	var open := _door(ahead, Vector3(-0.42, 0, 0), w, green, -1.9, true)
	open.set_meta("moves", true)
	moves.append(func(b, _s): open.rotation.y = -1.9 + 0.05 * sin(TAU * b / 16))
	_door(ahead, Vector3(0.50, 0, 0), w, green, 0.0)
	_door(ahead, Vector3(1.79, 0, 0), w, green, 0.0, true)
	_plaques(ahead, -SIDE + 0.1, SIDE - 0.1, holes, 38)
	_post(Vector3(2.35, 0, FAR_WALL + 0.05), Color("6e4a30"))

	# --- Right: windows, posts, fireplace, side door, closets
	var right := _group(Vector3(SIDE, 0, 0))
	right.rotation.y = -PI / 2  # x is now along the room, away from the doors
	var one := Rect2(_real(0.8), 0.55, 1.5 * PLAN, 0.62)
	var two := Rect2(_real(3.15), 0.50, 2.15 * PLAN, 0.72)
	var side_door := Rect2(_real(9.35), 0, 0.62, 1.2)
	_wall(right, FAR_WALL, NEAR_WALL, pine, [one, two, side_door], green)
	for r in [one, two]:
		_frame(right, r, Color("c98f55"), true)
	_frame(right, side_door, Color("b5794a"), false)
	_door(right, Vector3(side_door.position.x, 0, 0), 0.62, green, 0.0)
	_plaques(right, FAR_WALL + 0.1, _real(5.7), [one, two], 18)
	for at in [2.8, 5.75, 9.0]:
		_post(Vector3(SIDE - 0.05, 0, _real(at)), Color("b0713f") if at < 9 else Color("6e4a30"))
	_fireplace(right, _real(7.2))
	_box(Vector3(0.62, 1.2, 0.03), Vector3(_real(11.75), 0.6, 0.02), Color("c99a5e"), right)  # closet
	for x in [10.8, 12.75, 13.1]:  # boards of names, too small to read
		_box(Vector3(0.22, 1.5, 0.02), Vector3(_real(x), 0.95, 0.02), Color("7d5836"), right)
	_box(Vector3(2.0 * PLAN, CEILING_AT, 0.5 * PLAN), Vector3(_real(14.5), CEILING_AT / 2, 0.17), pine.darkened(0.05), right)

	# --- Left: a side door, the green doorway, the piano, and the dining room
	var left := _group(Vector3(-SIDE, 0, 0))
	left.rotation.y = PI / 2  # x is along the room towards the doors: minus z
	var doorway := Rect2(-_real(5.0), 0, 1.7 * PLAN, 1.3)
	var dining := Rect2(-_real(11.3), 0, 4.3 * PLAN, 1.55)
	var old_door := Rect2(-_real(1.9), 0, 0.62, 1.2)
	_wall(left, -NEAR_WALL, -FAR_WALL, pine, [doorway, dining], green)
	_frame(left, doorway, green, false, 0.12)
	_box(Vector3(0.62, 1.2, 0.04), Vector3(old_door.get_center().x, 0.6, 0.02), Color("b98248"), left)
	_box(Vector3(0.30, 0.26, 0.02), Vector3(old_door.get_center().x, 0.86, 0.045), Color("dfe6d8"), left)
	_plaques(left, -_real(7.0), -FAR_WALL - 0.1, [doorway, old_door, Rect2(-_real(7.0), 0, 1.1, 0.85)], 16)
	for at in [3.0, 5.3, 9.15]:
		_post(Vector3(-SIDE + 0.05, 0, _real(at)), Color("b0713f") if at < 9 else Color("6e4a30"))
	_piano(left, -_real(6.2))
	_coat_rack(Vector3(-SIDE + 0.32, 0, _real(2.35)))
	_dining_room()
	# the stairs, and the wall that hides them
	var first := get_child_count()
	var part := _real(11.3 + 0.1)
	var deep := 1.3 * PLAN
	_box(Vector3(0.05, CEILING_AT, NEAR_WALL - part), Vector3(-SIDE + deep, CEILING_AT / 2, (NEAR_WALL + part) / 2), pine)
	for i in 6:
		_box(Vector3(deep - 0.1, 0.12, 0.16), Vector3(-SIDE + deep / 2, 0.06 + i * 0.12, part + 0.1 + i * 0.15), Color("6b4a33"))
	_box(Vector3(0.14, CEILING_AT, 0.14), Vector3(-SIDE + deep, CEILING_AT / 2, part), pine)

	# --- Behind the caller: the kitchen counter, the hatch and a door
	var behind := _group(Vector3(0, 0, NEAR_WALL))
	behind.rotation.y = PI
	_wall(behind, -SIDE, SIDE, pine, [], green)
	_plaques(behind, -SIDE + 0.5, SIDE - 1.1, [Rect2(-1.9, 0, 1.9, 0.75), Rect2(0.25, 0, 1.2, 1.05)], 18)
	_box(Vector3(1.15, 0.5, 0.34), Vector3(-1.25, 0.27, 0.18), Color("cf9a55"), behind)
	_box(Vector3(1.75, 0.04, 0.38), Vector3(-0.97, 0.54, 0.19), Color("b9bcc0"), behind)
	_box(Vector3(0.55, 0.5, 0.36), Vector3(-0.36, 0.27, 0.19), Color("a3a7ac"), behind)
	_box(Vector3(0.34, 0.18, 0.2), Vector3(-0.72, 0.65, 0.18), Color("2b2b30"), behind)
	_box(Vector3(0.95, 0.42, 0.03), Vector3(0.85, 0.80, 0.02), Color("6f7f8c"), behind)
	_frame(behind, Rect2(0.375, 0.59, 0.95, 0.42), Color("c98f55"), false)
	_box(Vector3(1.1, 0.03, 0.2), Vector3(0.85, 0.57, 0.12), Color("c98f55"), behind)
	_box(Vector3(0.6, 1.2, 0.04), Vector3(1.85, 0.6, 0.02), Color("c99a5e"), behind)
	_caller(Vector3(0.05, 0, NEAR_WALL - 1.15))
	for i in range(first, get_child_count()):
		for mi in get_child(i).find_children("*", "MeshInstance3D", true, false) + [get_child(i)]:
			if mi is MeshInstance3D:
				mi.layers = BEHIND

	# --- The corner with the flip chart
	_table(Vector3(2.35, 0, -2.75), Vector2(0.85, 0.42), Color("2e3f78"), 0.1)
	_box(Vector3(0.05, 0.07, 0.05), Vector3(2.35, 0.47, -2.72), Color("e9dcc0"))
	_flip_chart(Vector3(2.62, 0, -1.85), -0.95)

	# --- Overhead, seen only from low down: boards, beams, lamps
	var c := PlaneMesh.new()
	c.size = Vector2(2 * SIDE, NEAR_WALL - FAR_WALL)
	c.flip_faces = true
	_part(self, c, Vector3(0, CEILING_AT, (NEAR_WALL + FAR_WALL) / 2), Color("9a6b44"), 0, CEILING)
	for at in [2.8, 5.75, 9.0, 12.0]:
		_box(Vector3(2 * SIDE, 0.12, 0.10), Vector3(0, CEILING_AT - 0.06, _real(at)), Color("b0713f"), null, CEILING)
		for x in [-1.6, 0.0, 1.6]:
			var lamp := _part(self, _ball(0.13), Vector3(x, CEILING_AT, _real(at) - 0.95), Color("ffe2ae"), 0.9, CEILING)
			lamp.scale.y = 0.45
	_outdoors()
	_merge()

## Metres along the real room from the doors, to here.
static func _real(m: float) -> float:
	return FAR_WALL + m * PLAN

## Planks from x0 to x1, with holes, and a skirting board.
func _wall(g: Node3D, x0: float, x1: float, color: Color, holes: Array, skirt: Color) -> void:
	# cut at the edges of holes, so that planks end there
	var cuts: Array = [x0, x1]
	for h: Rect2 in holes:
		cuts.append_array([h.position.x, h.end.x])
	cuts.sort()
	for k in cuts.size() - 1:
		var wide: float = cuts[k + 1] - cuts[k]
		var n := maxi(1, roundi(wide / 0.17))
		var here: Array = holes.filter(func(h): return h.has_point(Vector2(cuts[k] + wide / 2, h.get_center().y)))
		for i in n:
			var x: float = cuts[k] + (i + 0.5) * wide / n
			var shade := color.lightened(rng.randf_range(0, 0.09)).darkened(rng.randf_range(0, 0.06))
			var spans: Array = [[0.0, 2.45]] if here.is_empty() else [[0.0, here[0].position.y], [here[0].end.y, 2.45]]
			for s in spans:
				if s[1] - s[0] > 0.01:
					_box(Vector3(wide / n - 0.007, s[1] - s[0], 0.05), Vector3(x, (s[0] + s[1]) / 2, -0.025), shade, g)
					_box(Vector3(wide / n, s[1] - s[0], 0.01), Vector3(x, (s[0] + s[1]) / 2, -0.035), color.darkened(0.45), g)
		if here.is_empty() or here[0].position.y > 0.1:
			_box(Vector3(wide, 0.11, 0.02), Vector3(cuts[k] + wide / 2, 0.055, 0.01), skirt, g)

## Round a hole; a window has a post and two rails as well.
func _frame(g: Node3D, r: Rect2, color: Color, window: bool, thick := 0.06) -> void:
	for x in [r.position.x - thick / 2, r.end.x + thick / 2]:
		_box(Vector3(thick, r.size.y + thick, 0.05), Vector3(x, r.get_center().y + (0.0 if window else thick / 2), 0.015), color, g)
	_box(Vector3(r.size.x + 2 * thick, thick, 0.05), Vector3(r.get_center().x, r.end.y + thick / 2, 0.015), color, g)
	if window:
		_box(Vector3(r.size.x + 2 * thick, thick, 0.09), Vector3(r.get_center().x, r.position.y - thick / 2, 0.03), color, g)
		for q in [[0.25, 0.018], [0.5, 0.07], [0.75, 0.018]]:
			_box(Vector3(q[1], r.size.y, 0.04), Vector3(r.position.x + q[0] * r.size.x, r.get_center().y, -0.01), color, g)

## A half-glazed door, hung at `at`.  Leans right of its hinge, or left.
func _door(g: Node3D, at: Vector3, wide: float, color: Color, turn: float, left := false) -> Node3D:
	var d := _group(at, g)
	d.rotation.y = turn
	var m := -1.0 if left else 1.0
	var tall := 1.2
	var glass := Rect2(0.13, 0.60, wide - 0.26, 0.46)
	for b in [[0.0, wide, 0.0, glass.position.y], [0.0, wide, glass.end.y, tall],
			[0.0, glass.position.x, glass.position.y, glass.end.y], [glass.end.x, wide, glass.position.y, glass.end.y]]:
		_box(Vector3(b[1] - b[0] - 0.004, b[3] - b[2], 0.035), Vector3(m * (b[0] + b[1]) / 2, (b[2] + b[3]) / 2, -0.02), color, d)
	for x in [0.31, 0.69]:
		_box(Vector3(wide * 0.26, 0.36, 0.01), Vector3(m * x * wide, 0.30, 0.0), color.lightened(0.05), d)
	_part(d, _ball(0.02), Vector3(m * (wide - 0.06), 0.55, 0.01), Color("c9a85a"))
	return d

func _post(at: Vector3, color: Color) -> void:
	_box(Vector3(0.15, 2.45, 0.15), at + Vector3(0, 1.225, 0), color)

## Painted signs all over the walls.  They are only patches of colour and simple
## shapes: the real ones are other people's work, and have names on them.
func _plaques(g: Node3D, x0: float, x1: float, holes: Array, count: int) -> void:
	var colors := [Color("4f6d8a"), Color("7a4038"), Color("39604c"), Color("c9b48a"), Color("8b5a34"),
		Color("b08a4a"), Color("5b4a6a"), Color("d8d0bc"), Color("6e4a30"), Color("47808a")]
	var taken: Array = holes.map(func(h): return h.grow(0.09))
	for i in count:
		for _try in 40:
			var size := Vector2(rng.randf_range(0.16, 0.34), rng.randf_range(0.11, 0.22))
			var r := Rect2(Vector2(rng.randf_range(x0, x1 - size.x), rng.randf_range(0.62, 1.95 - size.y)), size)
			if taken.any(func(t): return t.intersects(r)):
				continue
			taken.append(r.grow(0.025))
			var c: Color = colors[rng.randi() % colors.size()]
			var at := Vector3(r.get_center().x, r.get_center().y, 0.012)
			var ink := c.lightened(0.35) if c.v < 0.6 else c.darkened(0.45)
			if i % 5 == 0:
				var d := _part(g, _disc(size.y * 0.6, 0.02), at, c)
				d.rotation.x = PI / 2
				var e := _part(g, _disc(size.y * 0.3, 0.02), at + Vector3(0, 0, 0.004), ink)
				e.rotation.x = PI / 2
			else:
				_box(Vector3(size.x, size.y, 0.02), at, c, g).rotation.z = rng.randf_range(-0.03, 0.03)
				match i % 4:
					0: _box(Vector3(size.x * 0.7, 0.012, 0.02), at + Vector3(0, 0, 0.004), ink, g)
					1:
						var p := PrismMesh.new()
						p.size = Vector3(size.y * 0.6, size.y * 0.55, 0.02)
						_part(g, p, at + Vector3(0, 0, 0.004), ink)
					2:
						for y in [-0.2, 0.2]:
							_box(Vector3(size.x * 0.6, 0.012, 0.02), at + Vector3(0, y * size.y, 0.004), ink, g)
			break

func _fireplace(g: Node3D, x: float) -> void:
	var stone := StandardMaterial3D.new()
	stone.albedo_texture = _flagstones(Color("8a857c"), 128)
	stone.uv1_triplanar = true
	stone.uv1_scale = Vector3(1.1, 1.1, 1.1)
	stone.roughness = 1
	var f := _group(Vector3(x, 0, 0), g)
	for b in [[-0.60, 0.30, 0.45], [0.60, 0.30, 0.45], [0.0, 1.5, 0.98]]:
		var tall: float = 0.92 if absf(b[0]) > 0 else 0.20
		_box(Vector3(b[1], tall, 0.26), Vector3(b[0], tall / 2 if absf(b[0]) > 0 else 0.82, 0.13), Color.WHITE, f).material_override = stone
	var hood := CylinderMesh.new()  # four-sided, and narrower towards the top
	hood.radial_segments = 4
	hood.rings = 1
	hood.height = 1.1
	hood.top_radius = 0.50 * sqrt(2)
	hood.bottom_radius = 0.72 * sqrt(2)
	var top := _part(f, hood, Vector3(0, 0.96 + 0.55, 0.0), Color.WHITE)
	top.rotation.y = PI / 4
	top.material_override = stone
	var squash := _group(Vector3.ZERO, f)
	squash.scale.z = 0.33
	top.reparent(squash, false)
	_box(Vector3(1.6, 0.05, 0.36), Vector3(0, 0.945, 0.17), Color("77736c"), f)
	_box(Vector3(0.9, 0.74, 0.02), Vector3(0, 0.37, 0.02), Color("17120f"), f)
	_box(Vector3(1.5, 0.03, 0.55), Vector3(0, 0.005, 0.28), Color("6d6962"), f)
	for i in 3:
		var log_ := _part(f, _disc(0.045, 0.55), Vector3(0, 0.07 + 0.07 * (i / 2), 0.10 + 0.07 * (i % 2)), Color("4a3222"))
		log_.rotation = Vector3(0, 0.2 * (i - 1), PI / 2)
	for i in 5:  # a small fire
		var c := CylinderMesh.new()
		c.top_radius = 0.0
		c.bottom_radius = 0.055
		c.height = 0.26
		c.radial_segments = 6
		var flame := _part(f, c, Vector3(-0.2 + i * 0.1, 0.22, 0.12), [Color("ff9a3c"), Color("ffc65a")][i % 2], 0.9)
		var o := i * 1.9
		moves.append(func(_b, s):
			var k := 0.75 + 0.2 * sin(s * 3.1 + o) + 0.12 * sin(s * 5.3 + 2 * o)
			flame.scale = Vector3(1, k, 1)
			flame.position.y = 0.11 + 0.13 * k)
	for i in 13:  # autumn leaves along the mantel
		var leaf := _part(f, _ball(rng.randf_range(0.025, 0.045)), Vector3(-0.5 + i * 0.083, 0.99, 0.2 + 0.03 * (i % 2)),
			[Color("c4552a"), Color("d98a32"), Color("a83a2a")][i % 3])
		leaf.scale.y = 0.6
	for s in [-1, 1]:  # snowshoes, crossed
		var tilt := _group(Vector3(0, 1.42, 0.27 + s * 0.012), f)
		tilt.rotation = Vector3(-0.12, 0, s * 0.5)
		for q in [[0.085, "8a5a2e", 0.0], [0.065, "c9a06a", 0.006]]:
			var shoe := _part(tilt, _disc(q[0], 0.014), Vector3(0, 0, q[2]), Color(q[1]))
			shoe.rotation.x = PI / 2
			shoe.scale = Vector3(1, 1, 3.0)
	# wood, and a bucket
	_box(Vector3(0.36, 0.2, 0.26), Vector3(1.05, 0.10, 0.2), Color("2f2a28"), f)
	for i in 5:
		_part(f, _disc(0.04, 0.24), Vector3(0.92 + 0.065 * i, 0.22, 0.2), Color("8a6442")).rotation.x = PI / 2

func _piano(g: Node3D, x: float) -> void:
	var wood := Color("4a2a22")
	var p := _group(Vector3(x, 0, 0.0), g)
	_box(Vector3(1.02, 0.80, 0.26), Vector3(0, 0.42, 0.15), wood, p)
	_box(Vector3(1.06, 0.03, 0.30), Vector3(0, 0.83, 0.16), wood.lightened(0.08), p)
	_box(Vector3(1.02, 0.09, 0.18), Vector3(0, 0.44, 0.36), wood, p)
	_box(Vector3(0.90, 0.015, 0.10), Vector3(0, 0.492, 0.39), Color("efe9dc"), p)
	for i in 21:
		if i % 7 not in [2, 6]:
			_box(Vector3(0.018, 0.012, 0.06), Vector3(-0.42 + i * 0.042, 0.503, 0.37), Color("1c1a1c"), p)
	for s in [-0.48, 0.48]:
		_box(Vector3(0.06, 0.42, 0.06), Vector3(s, 0.21, 0.42), wood, p)
	_box(Vector3(0.5, 0.05, 0.2), Vector3(0, 0.30, 0.66), Color("241d1f"), p)
	for s in [-0.2, 0.2]:
		_box(Vector3(0.04, 0.28, 0.16), Vector3(s, 0.14, 0.66), Color("241d1f"), p)

func _coat_rack(at: Vector3) -> void:
	var c := _group(at)
	for z in [-0.35, 0.35]:
		_box(Vector3(0.05, 1.0, 0.05), Vector3(0, 0.5, z), Color("7a4c30"), c)
		_box(Vector3(0.36, 0.05, 0.06), Vector3(0, 0.03, z), Color("7a4c30"), c)
	_box(Vector3(0.05, 0.05, 0.85), Vector3(0, 1.0, 0), Color("7a4c30"), c)
	for i in 4:
		var coat := _group(Vector3(0, 0.97, -0.24 + i * 0.15), c)
		_box(Vector3(0.26, 0.42, 0.07), Vector3(0, -0.24, 0), [Color("3d4f6b"), Color("6b3b3b"), Color("4b5b42"), Color("7a6a4a")][i], coat)
		coat.set_meta("moves", true)
		moves.append(func(b, _s): coat.rotation.x = 0.03 * sin(TAU * b / 8 + i))

func _table(at: Vector3, size: Vector2, color: Color, turn := 0.0, tall := 0.43) -> Node3D:
	var t := _group(at)
	t.rotation.y = turn
	_box(Vector3(size.x, 0.03, size.y), Vector3(0, tall, 0), color, t)
	for x in [-0.42, 0.42]:
		for z in [-0.38, 0.38]:
			_box(Vector3(0.025, tall, 0.025), Vector3(x * size.x, tall / 2, z * size.y), Color("8d9096"), t)
	return t

## The caller's table, with a laptop, a mixer and a microphone, between two speakers.
func _caller(at: Vector3) -> void:
	for x in [-0.72, 0.72]:
		_table(at + Vector3(x, 0, 0), Vector2(1.42, 0.45), Color("e6e4df"))
	var t := _group(at + Vector3(0, 0.445, 0))
	_box(Vector3(0.26, 0.015, 0.18), Vector3(-0.05, 0.01, 0.02), Color("3a3d44"), t)
	_box(Vector3(0.26, 0.17, 0.012), Vector3(-0.05, 0.09, -0.08), Color("3a3d44"), t).rotation.x = -0.25
	_box(Vector3(0.22, 0.04, 0.16), Vector3(0.35, 0.02, 0.0), Color("24262b"), t)
	_part(t, _disc(0.012, 0.13), Vector3(-0.35, 0.05, 0), Color("33353b")).rotation.x = PI / 2
	_part(t, _ball(0.028), Vector3(-0.35, 0.05, -0.07), Color("8d9096"))
	for x in [-1.75, 1.75]:
		var s := _group(at + Vector3(x, 0, -0.25))
		_part(s, _disc(0.014, 0.95), Vector3(0, 0.48, 0), Color("d8d8d8"))
		for i in 3:
			var foot := _box(Vector3(0.34, 0.014, 0.014), Vector3.ZERO, Color("d8d8d8"), s)
			foot.rotation = Vector3(0, i * TAU / 3, 0.75)
			foot.position = Vector3(0.12 * cos(i * TAU / 3), 0.12, -0.12 * sin(i * TAU / 3))
		var box := _box(Vector3(0.13, 0.62, 0.10), Vector3(0, 1.2, 0), Color("d9d4cb"), s)
		_box(Vector3(0.09, 0.56, 0.01), Vector3(0, 1.2, -0.052), Color("a89f96"), s)
		box.set_meta("moves", true)
		moves.append(func(b, _s): box.scale.z = 1 + 0.03 * exp(-5 * fposmod(b, 1.0)))

## With a formation on it, as if someone had been explaining a call.
func _flip_chart(at: Vector3, turn: float) -> void:
	var e := _group(at)
	e.rotation.y = turn
	for x in [-0.22, 0.22]:
		_box(Vector3(0.02, 0.72, 0.02), Vector3(x, 0.34, 0.04), Color("6f737a"), e).rotation.x = 0.12
	_box(Vector3(0.02, 0.95, 0.02), Vector3(0, 0.45, -0.18), Color("6f737a"), e).rotation.x = -0.3
	var pad := _group(Vector3(0, 0.68, 0.02), e)
	pad.rotation.x = -0.14
	_box(Vector3(0.54, 0.72, 0.03), Vector3(0, 0.33, -0.02), Color("5c6068"), pad)
	_box(Vector3(0.48, 0.05, 0.02), Vector3(0, 0.64, 0.0), Color("e0b83a"), pad)
	var sheet := _group(Vector3(0, 0.61, 0.005), pad)
	_box(Vector3(0.46, 0.56, 0.006), Vector3(0, -0.28, 0), Color("f3ede2"), sheet)
	for i in 8:
		var p := Vector3((i % 4 - 1.5) * 0.10, -0.20 - 0.12 * (i / 4), 0.005)
		var ink := Color("3a4a7a")
		if i % 2:
			_part(sheet, _disc(0.03, 0.006), p, ink).rotation.x = PI / 2
		else:
			_box(Vector3(0.055, 0.055, 0.006), p, ink, sheet)
	sheet.set_meta("moves", true)
	moves.append(func(b, _s): sheet.rotation.x = -0.02 - 0.02 * sin(TAU * b / 8))

func _dining_room() -> void:
	var x0 := -8.2
	_floor_in(Rect2(x0, FAR_WALL, -SIDE - x0, _real(11.4) - FAR_WALL), Color("665e57"), 0.09)
	var far := _group(Vector3(x0, 0, 0))
	far.rotation.y = PI / 2
	var holes: Array = []
	for i in 4:
		holes.append(Rect2(-_real(11.0) + 0.25 + i * 1.9, 0.55, 1.15, 0.7))
	_wall(far, -_real(11.4), -FAR_WALL, Color("925c3a"), holes, Color("1f4a3a"))
	for h: Rect2 in holes:
		_frame(far, h, Color("8a5a38"), true)
		for s in [-1, 1]:  # curtains
			var c := _group(Vector3(h.get_center().x + s * 0.60, h.end.y + 0.05, 0.06), far)
			_box(Vector3(0.24, 0.8, 0.02), Vector3(0, -0.4, 0), Color("a9b894"), c)
			for y in 4:
				_box(Vector3(0.24, 0.03, 0.022), Vector3(0, -0.1 - y * 0.2, 0), Color("6f8a68"), c)
			c.set_meta("moves", true)
			moves.append(func(b, _s): c.rotation.x = 0.03 + 0.03 * sin(TAU * b / 8 + h.position.x + s))
	for end in [FAR_WALL, _real(11.4)]:
		_box(Vector3(-SIDE - x0, 2.1, 0.05), Vector3((x0 - SIDE) / 2, 1.05, end), Color("925c3a"))
	for i in 6:
		var at := Vector3(-4.5 - 1.9 * (i % 2), 0, -2.3 + 2.2 * (i / 2))
		_box(Vector3(1.0, 0.05, 0.6), at + Vector3(0, 0.43, 0), Color("b87a42"))
		_box(Vector3(0.12, 0.42, 0.4), at + Vector3(0, 0.21, 0), Color("6b4630"))
		for k in 4:
			var chair := _group(at + Vector3(-0.28 + 0.56 * (k % 2), 0, 0.48 if k < 2 else -0.48))
			chair.rotation.y = 0.0 if k < 2 else PI
			_box(Vector3(0.24, 0.03, 0.22), Vector3(0, 0.26, 0), Color("c29a62"), chair)
			for s in [-0.1, 0.1]:
				_box(Vector3(0.025, 0.60, 0.025), Vector3(s, 0.30, 0.10), Color("7a5236"), chair)
				_box(Vector3(0.025, 0.26, 0.025), Vector3(s, 0.13, -0.10), Color("7a5236"), chair)
			for y in [0.40, 0.48, 0.56]:
				_box(Vector3(0.2, 0.035, 0.015), Vector3(0, y, 0.10), Color("7a5236"), chair)
	for i in 14:  # a string of bulbs
		var z := lerpf(-3.2, 3.8, i / 13.0)
		_part(self, _ball(0.03), Vector3(-3.7, 1.62 - 0.07 * absf(sin(i * PI / 4)), z), Color("ffd890"), 1.0)

func _outdoors() -> void:
	var grass := Color("5f7340")
	_box(Vector3(34, 0.02, 14), Vector3(0, -0.05, FAR_WALL - 7.05), grass)
	_box(Vector3(14, 0.02, 40), Vector3(SIDE + 7.05, -0.06, 2), grass)
	_box(Vector3(6.4, 0.03, 1.6), Vector3(-0.4, -0.03, FAR_WALL - 0.85), Color("8f8a82"))  # terrace
	_sky(Vector3(0, 3, -16), Vector2(44, 12), Color("cfe0ec"), Color("a9a08c"))
	_sky(Vector3(16, 3, 2), Vector2(44, 12), Color("cfe0ec"), Color("a9a08c")).rotation.y = -PI / 2
	for i in 34:  # bare woods
		var far := i % 2 == 0
		var at := Vector3(-13 + i * 0.85, 0, -14.5 + rng.randf()) if far else Vector3(14.5 + rng.randf(), 0, -14 + i * 0.85)
		_box(Vector3(0.12, 5, 0.12), at + Vector3(0, 2.5, 0), Color("7d7263").lightened(rng.randf_range(0, 0.2)))
	# a cabin over the lawn, and a birch
	var cabin := _group(Vector3(11.5, 0, -1.2))
	_box(Vector3(1.6, 1.3, 5.5), Vector3(0, 0.65, 0), Color("8a4a34"), cabin)
	_box(Vector3(2.4, 0.12, 6.0), Vector3(-0.2, 1.45, 0), Color("55483f"), cabin)
	for z in [-2.4, -0.8, 0.8, 2.4]:
		_box(Vector3(0.08, 1.4, 0.08), Vector3(-1.2, 0.7, z), Color("b98a58"), cabin)
		_box(Vector3(0.02, 0.5, 0.5), Vector3(-0.82, 0.75, z), Color("2f5a4a"), cabin)
	for q in [[-0.5, 0.05], [0.25, -0.10], [0.5, 0.03]]:
		var trunk := _part(self, _disc(0.09, 3.2), Vector3(7.6, 1.5, -0.1 + q[0]), Color("ece8df"))
		trunk.rotation.x = q[1]
	for i in 7:  # a fence, far off
		_box(Vector3(0.06, 0.5, 0.06), Vector3(-6 + i * 2, 0.25, -11), Color("8f8574"))
	for y in [0.25, 0.42]:
		_box(Vector3(12, 0.04, 0.03), Vector3(0, y, -11), Color("8f8574"))
	for i in 5:  # the chairs outside
		_box(Vector3(0.2, 0.42, 0.03), Vector3(-1.9 + i * 0.4, 0.3, FAR_WALL - 1.2), Color("b98a58"))
		_box(Vector3(0.2, 0.03, 0.2), Vector3(-1.9 + i * 0.4, 0.25, FAR_WALL - 1.1), Color("b98a58"))
	for i in 26:  # leaves coming down
		var leaf := _box(Vector3(0.05, 0.006, 0.04), Vector3.ZERO, [Color("c4552a"), Color("d99a3a"), Color("b0702e")][i % 3])
		var from := Vector3(rng.randf_range(-2.4, 2.6), 0, FAR_WALL - rng.randf_range(0.5, 3.0)) if i % 2 \
			else Vector3(SIDE + rng.randf_range(0.5, 3.0), 0, rng.randf_range(-3.2, 0.6))
		var o := rng.randf() * 9
		leaf.set_meta("moves", true)
		moves.append(func(_b, s):
			var h := 2.4 - fposmod(s * 0.28 + o, 2.4)
			leaf.position = from + Vector3(0.16 * sin(s * 1.3 + o), h, 0.10 * cos(s * 1.1 + o))
			leaf.rotation = Vector3(sin(s * 1.7 + o), s * 0.8 + o, cos(s * 1.4 + o)))
	for i in 60:  # and those already down
		var a := i % 2 == 0
		_box(Vector3(0.06, 0.006, 0.05), Vector3(rng.randf_range(-5, 5), -0.03, FAR_WALL - rng.randf_range(1.8, 6)) if a
			else Vector3(SIDE + rng.randf_range(0.4, 5), -0.04, rng.randf_range(-6, 5)),
			[Color("b0602e"), Color("c98f3a")][i % 2])

## Make one mesh of everything plain that keeps still, with its colours in the
## vertices.  A thousand planks are otherwise a thousand things to draw.
func _merge() -> void:
	var into := {}  # layer: arrays
	var gone: Array = []
	_gather(self, Transform3D(), into, gone)
	for n in gone:
		n.free()
	for layer in into:
		var a: Array = []
		a.resize(Mesh.ARRAY_MAX)
		a[Mesh.ARRAY_VERTEX] = into[layer][0]
		a[Mesh.ARRAY_NORMAL] = into[layer][1]
		a[Mesh.ARRAY_COLOR] = into[layer][2]
		a[Mesh.ARRAY_INDEX] = into[layer][3]
		var mesh := ArrayMesh.new()
		mesh.add_surface_from_arrays(Mesh.PRIMITIVE_TRIANGLES, a)
		var m := StandardMaterial3D.new()
		m.vertex_color_use_as_albedo = true
		m.vertex_color_is_srgb = true
		m.roughness = 1
		mesh.surface_set_material(0, m)
		var mi := MeshInstance3D.new()
		mi.mesh = mesh
		mi.layers = layer
		mi.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF
		add_child(mi)

func _gather(from: Node3D, xf: Transform3D, into: Dictionary, gone: Array) -> void:
	for n in from.get_children():
		if n.has_meta("moves"):
			continue
		var here: Transform3D = xf * n.transform
		_gather(n, here, into, gone)
		if n is not MeshInstance3D or n.material_override or n.get_child_count():
			continue
		var m := n.mesh.material as StandardMaterial3D
		if m.emission_enabled or m.albedo_texture or m.shading_mode == BaseMaterial3D.SHADING_MODE_UNSHADED:
			continue
		if not into.has(n.layers):
			into[n.layers] = [PackedVector3Array(), PackedVector3Array(), PackedColorArray(), PackedInt32Array()]
		var to: Array = into[n.layers]
		var a: Array = n.mesh.get_mesh_arrays()
		var first: int = to[0].size()
		var turn: Basis = here.basis.inverse().transposed()
		for v in a[Mesh.ARRAY_VERTEX]:
			to[0].append(here * v)
			to[2].append(m.albedo_color)
		for v in a[Mesh.ARRAY_NORMAL]:
			to[1].append((turn * v).normalized())
		for i in a[Mesh.ARRAY_INDEX]:
			to[3].append(first + i)
		gone.append(n)

## Boards running down the room.
func _floor_in(r: Rect2, color: Color, vary: float) -> void:
	var m := StandardMaterial3D.new()
	m.albedo_texture = _boards(color, vary)
	m.uv1_triplanar = true
	m.uv1_scale = Vector3(0.83, 0.83, 0.83)
	m.texture_filter = BaseMaterial3D.TEXTURE_FILTER_LINEAR_WITH_MIPMAPS_ANISOTROPIC
	m.roughness = 0.8
	var b := _box(Vector3(r.size.y, 0.02, r.size.x), Vector3(r.get_center().x, -0.012, r.get_center().y), color)
	b.rotation.y = PI / 2
	b.material_override = m

# ---- Pieces

const BLOCK := 0.4
const FACES := [Vector3i.UP, Vector3i.DOWN, Vector3i.LEFT, Vector3i.RIGHT, Vector3i.FORWARD, Vector3i.BACK]

## Blocks: only the faces that show, one surface for each picture.  Block
## (x, 0, z) has its top at y = 0.
func _mesh(world: Dictionary) -> MeshInstance3D:
	var by := {}
	for at: Vector3i in world:
		for f in FACES:
			if world.has(at + f) or f == Vector3i.DOWN and at.y < 0:
				continue
			var pic: String = world[at]
			if pic == "grass":
				pic = "grass_top" if f == Vector3i.UP else "dirt_grass"
			elif pic == "trunk":
				pic = "trunk_top" if f.y else "trunk_side"
			if not by.has(pic):
				by[pic] = SurfaceTool.new()
				by[pic].begin(Mesh.PRIMITIVE_TRIANGLES)
			var n := Vector3(f)
			var up := Vector3.FORWARD if f.y else Vector3.UP
			var right := up.cross(n)
			var c := Vector3(at) + Vector3(0, -0.5, 0) + n / 2
			var st: SurfaceTool = by[pic]
			for q in [[-1, 1], [1, 1], [1, -1], [-1, 1], [1, -1], [-1, -1]]:
				st.set_normal(n)
				st.set_uv(Vector2(0.5 + q[0] * 0.496, 0.5 - q[1] * 0.496))
				st.add_vertex((c + right * q[0] / 2.0 + up * q[1] / 2.0) * BLOCK)
	var mesh := ArrayMesh.new()
	for pic in by:
		by[pic].set_material(_picture(pic))
		by[pic].commit(mesh)
	var mi := MeshInstance3D.new()
	mi.mesh = mesh
	add_child(mi)
	return mi

## The kit's pictures, less bright than they come.
func _picture(name_: String) -> StandardMaterial3D:
	var m := StandardMaterial3D.new()
	m.albedo_texture = load("res://assets/venue/blocks/%s.png" % name_)
	m.albedo_color = Color(0.80, 0.80, 0.80)
	if name_ in ["grass_top", "leaves"]:
		m.albedo_color = Color(0.86, 0.74, 0.72)
	elif name_ == "water":
		m.albedo_color = Color(0.42, 0.62, 0.78)
	elif name_ == "wood":
		m.albedo_color = Color(0.72, 0.75, 0.86)
	m.roughness = 1
	m.specular_mode = BaseMaterial3D.SPECULAR_DISABLED
	return m

## Two crossed pictures.
func _sprig(name_: String, at: Vector3i, i: int) -> void:
	var g := _group(Vector3(at.x, at.y - 1, at.z) * BLOCK)
	for turn in [PI / 4, -PI / 4]:
		var q := QuadMesh.new()
		q.size = Vector2(BLOCK, BLOCK)
		var mi := _part(g, q, Vector3(0, BLOCK / 2, 0), Color.WHITE)
		mi.rotation.y = turn
		var m := _picture(name_)
		m.transparency = BaseMaterial3D.TRANSPARENCY_ALPHA_SCISSOR
		m.cull_mode = BaseMaterial3D.CULL_DISABLED
		q.material = m
	moves.append(func(b, _s): g.rotation.z = 0.07 * sin(TAU * b / 8 + i))

func _group(at: Vector3, to: Node3D = null) -> Node3D:
	var n := Node3D.new()
	n.position = at
	(to if to else self).add_child(n)
	return n

func _part(to: Node3D, mesh: PrimitiveMesh, at: Vector3, color: Color, glow := 0.0, layer := 1) -> MeshInstance3D:
	var m := StandardMaterial3D.new()
	m.albedo_color = color
	m.roughness = 1
	if glow > 0:
		m.emission_enabled = true
		m.emission = color
		m.emission_energy_multiplier = glow
	mesh.material = m
	var mi := MeshInstance3D.new()
	mi.mesh = mesh
	mi.position = at
	mi.layers = layer
	mi.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF
	to.add_child(mi)
	return mi

func _box(size: Vector3, at: Vector3, color: Color, to: Node3D = null, layer := 1) -> MeshInstance3D:
	var b := BoxMesh.new()
	b.size = size
	return _part(to if to else self, b, at, color, 0, layer)

static func _ball(r: float) -> SphereMesh:
	var s := SphereMesh.new()
	s.radius = r
	s.height = 2 * r
	s.radial_segments = 16
	s.rings = 8
	return s

static func _disc(r: float, h: float) -> CylinderMesh:
	var c := CylinderMesh.new()
	c.top_radius = r
	c.bottom_radius = r
	c.height = h
	return c

static func _star(r: float) -> PrimitiveMesh:
	var p := SphereMesh.new()  # eight-sided, rather than five-pointed
	p.radius = r
	p.height = r * 2.6
	p.radial_segments = 4
	p.rings = 1
	return p

func _plane(size: Vector2, at: Vector3, mat: Material) -> void:
	var p := PlaneMesh.new()
	p.size = size
	p.material = mat
	var mi := MeshInstance3D.new()
	mi.mesh = p
	mi.position = at
	mi.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF
	add_child(mi)

## One of the kits' models.
func _prop(path: String, at: Vector3, size: float, turn := 0.0, to: Node3D = null,
		tint := Color.WHITE, layer := 1) -> Node3D:
	var n: Node3D = load("res://assets/venue/%s.glb" % path).instantiate()
	n.position = at
	n.rotation.y = turn
	n.scale = Vector3.ONE * size
	(to if to else self).add_child(n)
	for mi: MeshInstance3D in n.find_children("*", "MeshInstance3D", true, false):
		mi.layers = layer
		for s in mi.mesh.get_surface_count():
			var m := mi.mesh.surface_get_material(s).duplicate() as BaseMaterial3D
			m.metallic = 0
			m.roughness = 1
			m.albedo_color = m.albedo_color * tint
			mi.set_surface_override_material(s, m)
	return n

func _animated(name_: String, at: Vector3, size: float, turn: float, clip: String) -> Array:
	var n := _prop("animals/" + name_, at, size, turn)
	var ap: AnimationPlayer = n.find_children("*", "AnimationPlayer", true, false)[0]
	ap.callback_mode_process = AnimationMixer.ANIMATION_CALLBACK_MODE_PROCESS_MANUAL
	for a in ap.get_animation_list():
		if a.contains(clip):
			ap.play(a)
			return [n, ap, ap.get_animation(a).length]
	return [n, ap, 1.0]

func _animal(name_: String, at: Vector3, size: float, turn: float) -> void:
	var a := _animated(name_, at, size, turn, "Idle")
	var o := rng.randf() * 5
	moves.append(func(b, s):
		a[1].seek(fposmod(s + o, a[2]), true)
		a[0].scale.y = size * (1 + 0.012 * cos(TAU * b)))  # they feel the beat

## Round an ellipse, once in `period` seconds.
func _swimmer(name_: String, size: float, at: Vector3, radii: Vector2, period: float, start: float) -> void:
	var a := _animated(name_, at, size, 0, "Swim")
	moves.append(func(_b, s):
		var u: float = TAU * (s / period + start)
		a[0].position = at + Vector3(radii.x * cos(u), 0.12 * sin(3 * u), radii.y * sin(u))
		var v := Vector2(-radii.x * sin(u), radii.y * cos(u)) * signf(period)
		a[0].rotation.y = atan2(v.x, v.y)
		a[1].seek(fposmod(s + start * 9, a[2]), true))

func _boards(color: Color, vary: float) -> ImageTexture:
	var img := Image.create(256, 256, true, Image.FORMAT_RGB8)
	for row in 8:
		var cut := rng.randi_range(0, 255)
		var length := rng.randi_range(90, 166)
		var c1 := color.lightened(rng.randf_range(0, vary))
		var c2 := color.lightened(rng.randf_range(0, vary))
		for y in range(row * 32, row * 32 + 32):
			for x in 256:
				var along := posmod(x - cut, 256)
				var c := c1 if along < length else c2
				if y % 32 == 0 or along == 0 or along == length:
					c = c.darkened(0.3)
				img.set_pixel(x, y, c)
	img.generate_mipmaps()
	return ImageTexture.create_from_image(img)

func _floor(color: Color, vary := 0.13) -> void:
	var m := StandardMaterial3D.new()
	m.albedo_texture = _boards(color, vary)
	m.uv1_scale = Vector3(6, 6, 1)
	m.texture_filter = BaseMaterial3D.TEXTURE_FILTER_LINEAR_WITH_MIPMAPS_ANISOTROPIC
	m.roughness = 0.8
	var b := _box(Vector3(7.2, 0.02, 9.0), Vector3(0, -0.012, 1.0), color)
	b.material_override = m

func _room(wall: Color, skirt: Color, boards: Color) -> void:
	_floor(boards)
	for w in [[Vector3(7.2, 2.6, 0.05), Vector3(0, 1.3, -3.5)],
			[Vector3(0.05, 2.6, 9.0), Vector3(-3.6, 1.3, 1)],
			[Vector3(0.05, 2.6, 9.0), Vector3(3.6, 1.3, 1)]]:
		_box(w[0], w[1], wall)
		_box(Vector3(w[0].x + 0.02, 0.5, w[0].z + 0.02), Vector3(w[1].x, 0.25, w[1].z), skirt)

func _bunting(colors: Array) -> void:
	for i in 27:
		var pin := _group(Vector3(-3.4 + i * 0.26, 1.25 - 0.12 * sin(PI * fmod(i, 9) / 8.0), -3.44))
		var tri := PrismMesh.new()
		tri.size = Vector3(0.18, 0.2, 0.01)
		_part(pin, tri, Vector3(0, -0.1, 0), colors[i % 4]).rotation.z = PI
		moves.append(func(b, _s): pin.rotation.x = 0.10 + 0.10 * sin(TAU * b / 8 - i * 0.45))

## Upright planks: `at` is the middle of the wall's foot.
func _planks(at: Vector3, width: float, height: float, turn: float, color: Color) -> void:
	var g := _group(at)
	g.rotation.y = turn
	var n := roundi(width / 0.23)
	for i in n:
		var w := width / n
		_box(Vector3(w - 0.012, height, 0.05), Vector3((i + 0.5) * w - width / 2, height / 2, 0),
			color.lightened(rng.randf_range(0, 0.10)), g)
	_box(Vector3(width, height, 0.02), Vector3(0, height / 2, -0.02), color.darkened(0.5), g)

func _window(at: Vector3, size: Vector2) -> void:
	var night := _box(Vector3(size.x, size.y, 0.01), at + Vector3(0, 0, 0.005), Color("27406b"))
	night.mesh.material.shading_mode = BaseMaterial3D.SHADING_MODE_UNSHADED
	var hill := _box(Vector3(size.x, size.y * 0.24, 0.01), at + Vector3(0, -size.y * 0.38, 0.008), Color("cfdcee"))
	hill.mesh.material.shading_mode = BaseMaterial3D.SHADING_MODE_UNSHADED
	for i in 26:
		var f := _part(self, _ball(rng.randf_range(0.007, 0.013)), Vector3.ZERO, Color.WHITE, 0.8)
		var x := rng.randf_range(-0.46, 0.46) * size.x
		var o := rng.randf()
		var v := rng.randf_range(0.10, 0.17)
		moves.append(func(_b, s):
			var h := fposmod(o - s * v, 1.0)
			f.position = at + Vector3(clampf(x + 0.03 * sin(s + o * 9), -0.48 * size.x, 0.48 * size.x),
				(h - 0.5) * size.y, 0.02))
	var frame := Color("f2ead8")
	for y in [-0.5, 0.0, 0.5]:
		_box(Vector3(size.x + 0.08, 0.05 if y else 0.03, 0.06), at + Vector3(0, y * size.y, 0.03), frame)
	for x in [-0.5, 0.0, 0.5]:
		_box(Vector3(0.05 if x else 0.03, size.y + 0.05, 0.06), at + Vector3(x * size.x, 0, 0.03), frame)

const BULBS := [Color("ff5a4a"), Color("ffd05a"), Color("58c07a"), Color("5aa0ff")]

func _bulb(to: Node3D, at: Vector3, i: int, sets: Array) -> void:
	sets[i % 3].append(_part(to, _ball(0.027), at, BULBS[i % 4], 0.8).mesh.material)

## A swag of lights, 1 m long.
func _bulbs(at: Vector3, turn: float, sets: Array) -> void:
	var g := _group(at)
	g.rotation.y = turn
	var last := Vector3(-0.51, 0, 0)
	for i in 9:
		var x := -0.51 + (i + 1) * 0.1133
		var p := Vector3(x, -0.16 * (1 - pow(x / 0.51, 2)), 0)
		var wire := _box(Vector3((p - last).length(), 0.012, 0.012), (p + last) / 2, Color("26382e"), g)
		wire.rotation.z = atan2(p.y - last.y, p.x - last.x)
		if i < 8:
			_bulb(g, p + Vector3(0, -0.035, 0), i, sets)
		last = p

## A third of the bulbs at a time, changing gently every two beats.
func _twinkle(sets: Array) -> void:
	moves.append(func(b, _s):
		for k in 3:
			var e := 0.35 + 0.95 * pow(0.5 + 0.5 * cos(TAU * (b / 6.0 - k / 3.0)), 2)
			for m in sets[k]:
				m.emission_energy_multiplier = e)

func _sky(at: Vector3, size: Vector2, top: Color, bottom: Color) -> MeshInstance3D:
	var g := Gradient.new()
	g.set_color(0, top)
	g.set_color(1, bottom)
	var t := GradientTexture2D.new()
	t.gradient = g
	t.fill_from = Vector2(0, 0.1)
	t.fill_to = Vector2(0, 0.75)
	var q := QuadMesh.new()
	q.size = size
	var mi := _part(self, q, at, Color.WHITE)
	var m: StandardMaterial3D = q.material
	m.albedo_texture = t
	m.shading_mode = BaseMaterial3D.SHADING_MODE_UNSHADED
	m.disable_fog = true
	return mi

func _coral(at: Vector3, size: float, color: Color) -> void:
	var g := _group(at)
	for i in 7:
		var c := CylinderMesh.new()
		c.top_radius = size * 0.045
		c.bottom_radius = size * 0.09
		c.height = size * rng.randf_range(0.6, 1.0)
		c.radial_segments = 7
		var arm := _group(Vector3.ZERO, g)
		arm.rotation = Vector3(rng.randf_range(-0.6, 0.6), 0, rng.randf_range(-0.75, 0.75))
		_part(arm, c, Vector3(0, c.height / 2, 0), color)
		_part(arm, _ball(size * 0.06), Vector3(0, c.height, 0), color.lightened(0.25))

func _fan(at: Vector3, size: float, color: Color) -> void:
	var g := _group(at)
	g.rotation.y = rng.randf_range(-0.5, 0.5)
	for i in 9:
		var c := CylinderMesh.new()
		c.top_radius = size * 0.03
		c.bottom_radius = size * 0.03
		c.height = size * (1 - 0.35 * absf(i - 4) / 4)
		c.radial_segments = 6
		var arm := _group(Vector3.ZERO, g)
		arm.rotation.z = (i - 4) * 0.24
		_part(arm, c, Vector3(0, c.height / 2, 0), color)
	moves.append(func(b, _s): g.rotation.x = 0.06 * sin(TAU * b / 8 + at.x))

func _brain(at: Vector3, size: float, color: Color) -> void:
	for i in 3:
		var b := _part(self, _ball(size * (1 - i * 0.22)), at + Vector3(i * size * 0.95 - size * 0.6, 0, (i % 2) * size * 0.5), color.darkened(i * 0.05))
		b.scale.y = 0.75

func _weed(at: Vector3, height: float) -> void:
	var joints: Array = []
	var to := _group(at)
	to.rotation.y = rng.randf() * PI
	var color := Color("4f9a72").lerp(Color("8aa850"), rng.randf())
	var n := 6
	for i in n:
		var j := _group(Vector3(0, 0 if i == 0 else height / n, 0), to)
		_box(Vector3(0.10 * (1 - i / 8.0), height / n * 1.05, 0.02), Vector3(0, height / n / 2, 0), color.lightened(i * 0.03), j)
		joints.append(j)
		to = j
	var o := rng.randf() * TAU
	moves.append(func(b, _s):
		for i in n:
			joints[i].rotation.z = 0.13 * sin(TAU * b / 8 - i * 0.6 + o))

func _flagstones(color: Color, size := 256) -> ImageTexture:
	# nearest and second nearest of scattered points: cells with dark joints
	var pts: Array = []
	for gx in 5:
		for gy in 5:
			pts.append(Vector2((gx + rng.randf_range(0.15, 0.85)) * size / 5.0, (gy + rng.randf_range(0.15, 0.85)) * size / 5.0))
	var shades: Array = pts.map(func(_p): return color.lightened(rng.randf_range(0, 0.12)))
	var img := Image.create(size, size, true, Image.FORMAT_RGB8)
	for y in size:
		for x in size:
			var a := 1e9
			var b := 1e9
			var who := 0
			for i in pts.size():
				var d: Vector2 = (pts[i] - Vector2(x, y)).abs()
				d = d.min(Vector2(size, size) - d)
				var l := d.length()
				if l < a:
					b = a
					a = l
					who = i
				elif l < b:
					b = l
			img.set_pixel(x, y, shades[who] if b - a > 4 else color.darkened(0.28))
	img.generate_mipmaps()
	return ImageTexture.create_from_image(img)

static func _shader(code: String) -> Shader:
	var s := Shader.new()
	s.code = code
	return s

const NOISE := """
float hash(vec2 p) { return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453); }
float noise(vec2 p) {
	vec2 i = floor(p), f = fract(p);
	f = f * f * (3.0 - 2.0 * f);
	return mix(mix(hash(i), hash(i + vec2(1, 0)), f.x),
		mix(hash(i + vec2(0, 1)), hash(i + vec2(1, 1)), f.x), f.y);
}
"""
## Sand, with faint nets of light moving over it.
const SAND := "shader_type spatial;\nuniform float t = 0.0;\nvarying vec3 w;\n" + NOISE + """
void vertex() { w = (MODEL_MATRIX * vec4(VERTEX, 1.0)).xyz; }
void fragment() {
	vec2 p = w.xz;
	float ripple = 0.5 + 0.5 * sin(p.y * 9.0 + 2.5 * noise(p * 0.9));
	vec2 q = p * 1.5 + 0.7 * vec2(noise(p * 1.3 + t * 0.12), noise(p * 1.3 - t * 0.10 + 7.0));
	float a = abs(noise(q + t * 0.10) - 0.5), b = abs(noise(q * 1.3 - t * 0.08 + 3.0) - 0.5);
	float net = smoothstep(0.12, 0.0, min(a, b));
	vec3 c = mix(vec3(0.50, 0.46, 0.38), vec3(0.55, 0.51, 0.42), ripple);
	ALBEDO = c + 0.05 * net * vec3(0.8, 1.0, 1.0);
	ROUGHNESS = 1.0;
	SPECULAR = 0.0;
}
"""
## A dark crust, with dull red showing through the cracks.
const LAVA := "shader_type spatial;\nrender_mode unshaded;\nuniform float t = 0.0;\nuniform float glow = 0.5;\nvarying vec3 w;\n" + NOISE + """
void vertex() { w = (MODEL_MATRIX * vec4(VERTEX, 1.0)).xyz; }
void fragment() {
	vec2 p = w.xz * 0.75 + vec2(t * 0.02, t * 0.012);
	p += 0.5 * vec2(noise(p * 1.7 + t * 0.03), noise(p * 1.7 + 9.0 - t * 0.03));
	float n = noise(p) * 0.65 + noise(p * 2.3 + 4.0) * 0.35;
	float crack = smoothstep(0.16, 0.0, abs(n - 0.5));
	vec3 crust = mix(vec3(0.15, 0.09, 0.11), vec3(0.23, 0.12, 0.12), n);
	vec3 hot = mix(vec3(0.55, 0.16, 0.07), vec3(0.85, 0.38, 0.13), crack * crack);
	ALBEDO = mix(crust, hot, crack * (0.72 + 0.12 * glow));
}
"""
