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
	barn = "Barn",
	reef = "Reef",
	cavern = "Lava cavern",
	blocks = "Block world",
}
## Things overhead, which the view from above leaves out.
const OVERHEAD := 2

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

func _sky(at: Vector3, size: Vector2, top: Color, bottom: Color) -> void:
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

func _flagstones(color: Color) -> ImageTexture:
	# nearest and second nearest of scattered points: cells with dark joints
	var size := 256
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
