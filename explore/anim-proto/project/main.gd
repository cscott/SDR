extends Node3D
## The hall, the beat clock and the controls.  See ../README.md for the
## command line.

const SEQUENCES := ["1-walking", "2-turning", "3-hands", "4-busy"]
const BPM := 120.0
const LEAD_IN := 4.0  # beats before the first call, and after the last

var motion: Motion
var dancers: Array = []
var markers: Array = []
var stage: Node3D
var sequence := 0
var cast := "people"
var hard := false      # strangers, and no help from the markers
var mix := 0           # which couples (0: the first four)
var square: Array = [] # the four couples, numbered from 0
var pickers: Array = []
var view := 0
var opts := {}

var movie := false
var frame := 0
var fps := 60.0
var playing := true
var speed := 1.0
var beat := -LEAD_IN
var player: AudioStreamPlayer
var camera: Camera3D
var inset: SubViewportContainer
var caption: Label
var slider: HSlider
var debug_mesh: MeshInstance3D
var debug := false
var extent := PackedVector2Array()  # half width and depth to show, per half beat
var top_camera: Camera3D

func _ready() -> void:
	for a in OS.get_cmdline_user_args():
		var kv := a.trim_prefix("--").split("=")
		opts[kv[0]] = kv[1] if kv.size() > 1 else "1"
	cast = opts.get("cast", "people")
	hard = opts.has("hard")
	mix = int(opts.get("mix", "1" if hard else "0"))
	movie = opts.has("movie") or opts.has("shot") or opts.has("parade")
	fps = float(opts.get("fps", "60"))
	debug = opts.has("debug")
	for i in SEQUENCES.size():
		if SEQUENCES[i].begins_with(opts.get("seq", "1")):
			sequence = i
	_build_hall()
	_build_ui()
	_cast_square()
	player = AudioStreamPlayer.new()
	add_child(player)
	load_sequence()
	set_view(int(opts.get("view", "0")))
	if opts.has("check"):
		_check()
		get_tree().quit()
	elif opts.has("shot"):
		_shots()
	elif opts.has("parade"):
		_parade()

func load_sequence() -> void:
	if stage:
		stage.queue_free()
	stage = Node3D.new()
	add_child(stage)
	motion = Motion.new("res://data/%s.json" % SEQUENCES[sequence],
		Casts.ALL[cast].stance)
	dancers = []
	markers = []
	for i in motion.dancers.size():
		var d: Motion.Dancer = motion.dancers[i]
		var couple: Dictionary = square[d.couple - 1]
		var who: Dictionary = couple.boy if d.boy else couple.girl
		var a: AnimDancer = Casts.ALL[cast].rig.new()
		stage.add_child(a)
		a.setup(motion, i, load(Casts.ALL[cast].path % who.model), dancers,
			cast, who, couple)
		dancers.append(a)
		if not hard:
			markers.append(_marker(d))
	debug_mesh = MeshInstance3D.new()
	debug_mesh.mesh = ImmediateMesh.new()
	stage.add_child(debug_mesh)
	_measure()
	beat = -LEAD_IN
	slider.max_value = motion.beats + LEAD_IN
	player.stream = _band(motion.beats)
	player.play()
	player.stream_paused = not playing
	_pose()

func _cast_square() -> void:
	square = Casts.pick_strangers(cast, mix) if hard else Casts.pick_couples(cast, mix)
	square = square.duplicate(true)
	if opts.has("colors"):
		var given: PackedStringArray = opts.colors.split(",")
		for i in mini(4, given.size()):
			square[i].color = Color(given[i])
	for i in pickers.size():
		pickers[i].color = square[i].color
		pickers[i].tooltip_text = "Couple %d: %s" % [i + 1, square[i].name]
		pickers[i].disabled = hard

## New dancers or colours, at the same point in the dance.
func _recast() -> void:
	var b := beat
	load_sequence()
	beat = b
	if playing:
		player.seek((b + LEAD_IN) * 60 / BPM)
	_pose()

# ---- Clock

## The one place that says what beat it is.  The real game will ask the sound
## crate instead.
func _now() -> float:
	if movie:
		return frame / fps * BPM / 60 - LEAD_IN
	if not playing:
		return beat
	var s := player.get_playback_position() + AudioServer.get_time_since_last_mix() * speed \
		- AudioServer.get_output_latency() * speed
	return s * BPM / 60 - LEAD_IN

func _process(_dt: float) -> void:
	if opts.has("shot") or opts.has("parade"):
		return
	beat = _now()
	if movie:
		if frame == 0:
			player.play()
		frame += 1
	elif beat > motion.beats + LEAD_IN - 0.05:
		player.play()
	if not movie:
		slider.set_value_no_signal(beat)
	_pose()
	if movie and (beat > motion.beats + LEAD_IN or beat > float(opts.get("until", "1e9"))):
		get_tree().quit()

func _pose() -> void:
	for i in dancers.size():
		var a: AnimDancer = dancers[i]
		a.pose(beat)
		if hard:
			continue
		var m: Node3D = markers[i]
		m.position = Vector3(a.position.x, 0.002, a.position.z)
		m.rotation.y = a.rotation.y
	caption.text = motion.call_at(beat)
	_frame()
	_draw_debug()

# ---- Camera: draws back as the formation spreads

func _measure() -> void:
	extent.clear()
	var raw := PackedVector2Array()
	for k in int(motion.beats * 2) + 1:
		var e := Vector2(1.1, 1.1)
		for d in motion.dancers:
			e = e.max(motion.pos(d, k / 2.0).abs())
		raw.append(e)
	# the widest within 2 beats, then smoothed
	var wide := raw.duplicate()
	for k in raw.size():
		for j in range(maxi(0, k - 4), mini(raw.size(), k + 5)):
			wide[k] = wide[k].max(raw[j])
	extent = Motion._smooth2(wide, 3.0)

func _frame() -> void:
	var f := clampf(beat * 2, 0, extent.size() - 1.001)
	var e := extent[int(f)].lerp(extent[int(f) + 1], f - int(f))
	top_camera.size = 2 * maxf(e.x, e.y) + 0.7
	if view != 0:
		return
	# the caller's view, from the stage
	var far := maxf((e.x + 0.45) * 2.05 + e.y, e.y * 2.6 + 0.9)
	var dir := Vector3(0, 0.5, 1).normalized()
	var at := Vector3(0, 0.3, 0.12)
	camera.position = at + dir * far
	camera.look_at(at)

# ---- Pictures

func _build_hall() -> void:
	var env := WorldEnvironment.new()
	var e := Environment.new()
	e.background_mode = Environment.BG_COLOR
	e.background_color = Color("2b2233")
	e.ambient_light_source = Environment.AMBIENT_SOURCE_COLOR
	e.ambient_light_color = Color("d8d4ff")
	e.ambient_light_energy = 0.42
	env.environment = e
	add_child(env)
	var sun := DirectionalLight3D.new()
	sun.rotation_degrees = Vector3(-58, -28, 0)
	sun.light_color = Color("fff1d8")
	sun.light_energy = 0.62
	sun.shadow_enabled = true
	sun.directional_shadow_mode = DirectionalLight3D.SHADOW_ORTHOGONAL
	sun.directional_shadow_max_distance = 12
	sun.shadow_blur = 1.2
	add_child(sun)

	# floor boards, and a faint grid every 2 units
	var img := Image.create(256, 256, true, Image.FORMAT_RGB8)
	var rng := RandomNumberGenerator.new()
	rng.seed = 7
	for row in 8:
		var cut := rng.randi_range(0, 255)
		var c1 := Color("8a5a36").lightened(rng.randf_range(0, 0.13))
		var c2 := Color("8a5a36").lightened(rng.randf_range(0, 0.13))
		for y in range(row * 32, row * 32 + 32):
			for x in 256:
				var c := c1 if x < cut else c2
				if y % 32 == 0 or absi(x - cut) < 1:
					c = c.darkened(0.3)
				img.set_pixel(x, y, c)
	img.generate_mipmaps()
	var boards := StandardMaterial3D.new()
	boards.albedo_texture = ImageTexture.create_from_image(img)
	boards.uv1_scale = Vector3(6, 6, 1)
	boards.texture_filter = BaseMaterial3D.TEXTURE_FILTER_LINEAR_WITH_MIPMAPS_ANISOTROPIC
	boards.roughness = 0.8
	_box(Vector3(7.2, 0.02, 9.0), Vector3(0, -0.012, 1.0), boards, true)
	for wall in [[Vector3(7.2, 2.6, 0.05), Vector3(0, 1.3, -3.5)],
			[Vector3(0.05, 2.6, 9.0), Vector3(-3.6, 1.3, 1)],
			[Vector3(0.05, 2.6, 9.0), Vector3(3.6, 1.3, 1)]]:
		_box(wall[0], wall[1], _flat(Color("e9d8b6")))
		var skirt: Vector3 = wall[0]
		skirt.y = 0.5
		_box(skirt * Vector3(1, 1, 1) + Vector3(0.02, 0, 0.02),
			Vector3(wall[1].x, 0.25, wall[1].z), _flat(Color("7a3b2e")))
	# bunting along the back wall
	for i in 27:
		var x := -3.4 + i * 0.26
		var tri := PrismMesh.new()
		tri.size = Vector3(0.18, 0.2, 0.01)
		var mi := MeshInstance3D.new()
		mi.mesh = tri
		mi.material_override = _flat([Color("e0403a"), Color("3f7fd0"), Color("e8b52c"), Color("3fa34d")][i % 4])
		mi.position = Vector3(x, 1.15 - 0.12 * sin(PI * fmod(i, 9) / 8.0), -3.44)
		mi.rotation.z = PI
		add_child(mi)

	camera = Camera3D.new()
	camera.fov = 30
	add_child(camera)

func _flat(c: Color) -> StandardMaterial3D:
	var m := StandardMaterial3D.new()
	m.albedo_color = c
	m.roughness = 1
	return m

func _box(size: Vector3, at: Vector3, mat: Material, _floor := false) -> void:
	var mi := MeshInstance3D.new()
	var b := BoxMesh.new()
	b.size = size
	mi.mesh = b
	mi.material_override = mat
	mi.position = at
	mi.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF
	add_child(mi)

## As on checkers: a square for a boy, a disc for a girl, with a nose to show
## the facing, in the couple's colour, with its number.
func _marker(d: Motion.Dancer) -> Node3D:
	var n := Node3D.new()
	stage.add_child(n)
	var color: Color = square[d.couple - 1].color
	var mat := _flat(color)
	mat.shading_mode = BaseMaterial3D.SHADING_MODE_UNSHADED
	var mi := MeshInstance3D.new()
	if d.boy:
		var b := BoxMesh.new()
		b.size = Vector3(0.38, 0.003, 0.38)
		mi.mesh = b
	else:
		var c := CylinderMesh.new()
		c.top_radius = 0.22
		c.bottom_radius = 0.22
		c.height = 0.003
		mi.mesh = c
	mi.material_override = mat
	mi.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF
	n.add_child(mi)
	var nose := MeshInstance3D.new()
	var p := PrismMesh.new()
	p.size = Vector3(0.10, 0.05, 0.003)
	nose.mesh = p
	nose.rotation = Vector3(PI / 2, 0, 0)
	nose.position.z = 0.225 if d.boy else 0.24
	nose.material_override = mat
	nose.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF
	n.add_child(nose)
	var l := Label3D.new()
	l.text = str(d.couple)
	l.font_size = 64
	l.pixel_size = 0.0022
	l.outline_size = 16
	l.modulate = Color.WHITE
	l.outline_modulate = color.darkened(0.5)
	l.billboard = BaseMaterial3D.BILLBOARD_ENABLED
	l.position.y = 0.88 if cast == "people" else 1.18
	n.add_child(l)
	return n

func set_view(v: int) -> void:
	view = v % 3
	match view:
		0:
			_frame()
		1:  # from above
			camera.position = Vector3(0, 7.5, 0)
			camera.rotation_degrees = Vector3(-90, 0, 0)
		2:  # low, close by
			camera.position = Vector3(1.9, 0.75, 2.9)
			camera.look_at(Vector3(0, 0.25, 0))
	if inset:
		inset.visible = view != 1 and not opts.has("noinset")

func _build_ui() -> void:
	var ui := CanvasLayer.new()
	add_child(ui)
	inset = SubViewportContainer.new()
	inset.stretch = true
	inset.set_anchors_and_offsets_preset(Control.PRESET_TOP_RIGHT)
	inset.offset_left = -226
	inset.offset_top = 16
	inset.offset_right = -16
	inset.offset_bottom = 226
	ui.add_child(inset)
	var sv := SubViewport.new()
	sv.size = Vector2i(210, 210)
	sv.msaa_3d = Viewport.MSAA_2X
	inset.add_child(sv)
	top_camera = Camera3D.new()
	var top := top_camera
	top.projection = Camera3D.PROJECTION_ORTHOGONAL
	top.size = 3.9
	sv.add_child(top)
	top.position = Vector3(0, 5, 0)
	top.rotation_degrees = Vector3(-90, 0, 0)
	caption = Label.new()
	caption.add_theme_font_size_override("font_size", 40)
	caption.add_theme_constant_override("outline_size", 12)
	caption.add_theme_color_override("font_outline_color", Color("2b2233"))
	caption.set_anchors_and_offsets_preset(Control.PRESET_TOP_LEFT)
	caption.position = Vector2(24, 14)
	ui.add_child(caption)
	slider = HSlider.new()
	if movie or opts.has("check"):
		return
	var bar := HBoxContainer.new()
	bar.set_anchors_and_offsets_preset(Control.PRESET_BOTTOM_WIDE)
	bar.offset_top = -56
	bar.offset_left = 12
	bar.offset_right = -12
	ui.add_child(bar)
	var pick := OptionButton.new()
	for s in SEQUENCES:
		pick.add_item(s)
	pick.selected = sequence
	pick.item_selected.connect(func(i): sequence = i; load_sequence())
	bar.add_child(pick)
	var who := OptionButton.new()
	for c in Casts.ALL:
		who.add_item(Casts.ALL[c].title)
	who.selected = Casts.ALL.keys().find(cast)
	who.item_selected.connect(func(i):
		cast = Casts.ALL.keys()[i]
		_cast_square()
		_recast())
	bar.add_child(who)
	for i in 4:  # the couples' colours
		var p := ColorPickerButton.new()
		p.custom_minimum_size.x = 36
		p.edit_alpha = false
		p.popup_closed.connect(func(): square[i].color = p.color; _recast())
		pickers.append(p)
		bar.add_child(p)
	_button(bar, "New couples", func(): mix += 1; _cast_square(); _recast())
	var h := CheckButton.new()
	h.text = "Hard"
	h.button_pressed = hard
	h.toggled.connect(func(on):
		hard = on
		mix = maxi(mix, 1) if on else mix
		_cast_square()
		_recast())
	bar.add_child(h)
	_button(bar, "Play / pause", func():
		playing = not playing
		if playing:
			player.play((beat + LEAD_IN) * 60 / BPM)
		player.stream_paused = not playing)
	slider.min_value = -LEAD_IN
	slider.step = 0.01
	slider.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	slider.size_flags_vertical = Control.SIZE_FILL
	slider.value_changed.connect(func(v):
		beat = v
		if playing:
			player.seek((v + LEAD_IN) * 60 / BPM)
		_pose())
	bar.add_child(slider)
	var sp := OptionButton.new()
	for s in ["x1", "x0.5", "x0.25"]:
		sp.add_item(s)
	sp.item_selected.connect(func(i):
		speed = [1.0, 0.5, 0.25][i]
		player.pitch_scale = speed)
	bar.add_child(sp)
	_button(bar, "View", func(): set_view(view + 1))
	_button(bar, "Debug", func(): debug = not debug; _draw_debug())

func _button(bar: Control, text: String, f: Callable) -> void:
	var b := Button.new()
	b.text = text
	b.pressed.connect(f)
	bar.add_child(b)

func _unhandled_input(e: InputEvent) -> void:
	if e is InputEventMouseMotion and e.button_mask & MOUSE_BUTTON_MASK_LEFT:
		camera.position = camera.position.rotated(Vector3.UP, -e.relative.x * 0.005)
		camera.position.y = clampf(camera.position.y + e.relative.y * 0.01, 0.2, 6)
		camera.look_at(Vector3(0, 0.12, 0))

## Landings (yellow, coming), planted feet (white), holds (green).
func _draw_debug() -> void:
	var im: ImmediateMesh = debug_mesh.mesh
	im.clear_surfaces()
	if not debug:
		return
	var m := StandardMaterial3D.new()
	m.shading_mode = BaseMaterial3D.SHADING_MODE_UNSHADED
	m.vertex_color_use_as_albedo = true
	m.no_depth_test = true
	im.surface_begin(Mesh.PRIMITIVE_LINES, m)
	for a: AnimDancer in dancers:
		for f in 2:
			var s: Dictionary = a.foot_state[f]
			var c := Color.WHITE if s.phase < 0 else Color.YELLOW
			for v in [Vector3(0.05, 0, 0), Vector3(0, 0, 0.05)]:
				for g in [-1, 1]:
					im.surface_set_color(c)
					im.surface_add_vertex(Vector3(s.pos.x, 0.01, s.pos.y) + v * g)
			if a.holding[f] > 0.3:
				im.surface_set_color(Color.GREEN)
				im.surface_add_vertex(a.position + Vector3(0, 0.3, 0))
				im.surface_set_color(Color.GREEN)
				im.surface_add_vertex(a.reach[f])
	im.surface_end()

# ---- Sound: a click, with a boom-chuck under it, so steps can be judged

func _band(beats: float) -> AudioStreamWAV:
	var hz := 22050
	var spb := 60.0 / BPM
	var n := int((beats + 2 * LEAD_IN) * spb * hz)
	var mix := PackedFloat32Array()
	mix.resize(n)
	var bass := [98.0, 73.4, 98.0, 73.4, 130.8, 98.0, 73.4, 98.0]
	var rng := RandomNumberGenerator.new()
	rng.seed = 1
	for b in int(beats + 2 * LEAD_IN):
		var at := int(b * spb * hz)
		var phrase := (b - int(LEAD_IN)) % 8 == 0
		for i in mini(int(0.03 * hz), n - at):  # click
			var t := i / float(hz)
			mix[at + i] += 0.45 * exp(-t * 180) * sin(TAU * (2100 if phrase else 1500) * t)
		for i in mini(int(0.28 * hz), n - at):  # boom
			var t := i / float(hz)
			var f: float = bass[posmod(b - int(LEAD_IN), 8)]
			mix[at + i] += 0.38 * exp(-t * 9) * (sin(TAU * f * t) + 0.4 * sin(TAU * 2 * f * t))
		var off := at + int(spb / 2 * hz)
		for i in mini(int(0.05 * hz), n - off):  # chuck
			var t := i / float(hz)
			mix[off + i] += 0.12 * exp(-t * 80) * rng.randf_range(-1, 1)
	var bytes := PackedByteArray()
	bytes.resize(n * 2)
	for i in n:
		bytes.encode_s16(i * 2, int(clampf(mix[i], -1, 1) * 32000))
	var w := AudioStreamWAV.new()
	w.format = AudioStreamWAV.FORMAT_16_BITS
	w.mix_rate = hz
	w.data = bytes
	return w

# ---- Checks

## Numbers for what the eye should not see.
func _check() -> void:
	var drift := 0.0
	var drifts := PackedFloat32Array()
	var sink := 0.0
	var landings := 0
	var off_beat := 0
	var gap := 0.0
	var gap_n := 0
	var gap_max := 0.0
	var near := 9.0
	var near_at := 0.0
	var stretch := 0.0
	var where := ""
	var last := []
	for a in dancers:
		last.append([null, null])
	var t := -1.0
	while t < motion.beats + 1:
		for a: AnimDancer in dancers:
			a.pose(t)
		for i in dancers.size():
			var a: AnimDancer = dancers[i]
			for f in 2:
				var planted: bool = a.foot_state[f].phase < 0
				var s: Vector3 = a.sole(f)
				var p := Vector2(s.x, s.z)
				if planted:
					var want: Vector2 = a.foot_state[f].pos
					drifts.append(p.distance_to(want))
					if drifts[-1] > drift:
						drift = p.distance_to(want)
						where = "%s at beat %.2f" % [a.data.id, t]
					sink = maxf(sink, -s.y)
				var o: Array = motion.holds(a.data, f, t)
				if a.holding[f] > 0.95 and o.size() == 1 and o[0][1].partner > i:
					var q: AnimDancer = dancers[o[0][1].partner]
					var g: float = a.hand(f).distance_to(q.hand(o[0][1].partner_hand))
					gap += g
					gap_n += 1
					gap_max = maxf(gap_max, g)
			for j in range(i + 1, dancers.size()):
				var g2 := a.position.distance_to(dancers[j].position)
				if g2 < near:
					near = g2
					near_at = t
		t += 1.0 / 30
	for d in motion.dancers:
		for f in 2:
			for s: Motion.Step in d.steps[f]:
				if s.time < 0:
					continue
				landings += 1
				if absf(s.time - roundf(s.time)) > 0.001:
					off_beat += 1
	print("%s, %s: %.0f beats" % [SEQUENCES[sequence], cast, motion.beats])
	drifts.sort()
	print("  planted feet drift: 95%% under %.1f mm, 99%% under %.1f, at most %.1f (%s)" % [
		drifts[int(drifts.size() * 0.95)] * 1000, drifts[int(drifts.size() * 0.99)] * 1000,
		drift * 1000, where])
	print("  soles sink at most %.0f mm" % (sink * 1000))
	print("  %d steps, %d of them on the half beat" % [landings, off_beat])
	print("  hands in a hold %.0f mm apart on average, %.0f at most" % [
		gap / maxi(gap_n, 1) * 1000, gap_max * 1000])
	print("  bodies never closer than %.0f mm (beat %.1f); near collisions separated: %s" % [
		near * 1000, near_at, motion.separated])

## --parade: every couple of the cast in a row, to look them over.
func _parade() -> void:
	var all: Array = Casts.ALL[cast].couples
	for n in range(0, all.size(), 4):
		square = []
		for i in 4:
			square.append(all[(n + i) % all.size()])
		load_sequence()
		beat = -2
		for i in 8:
			var d: Motion.Dancer = motion.dancers[i]
			var x := (d.couple - 2.5) * 0.98 + (-0.22 if d.boy else 0.22)
			for k in d.pos.size():
				d.pos[k] = Vector2(x, 0.4)
				d.yaw[k] = PI
			for f in 2:
				var s: Motion.Step = d.steps[f][0]
				s.pos = d.pos[0] + Motion.side(PI, f) * motion.stance
				s.yaw = PI
				d.steps[f] = [s]
				d.holds[f] = []
		_pose()
		camera.fov = 24
		camera.position = Vector3(0, 0.85, 5.6)
		camera.look_at(Vector3(0, 0.36, 0.4))
		caption.text = "   ".join(square.map(func(c): return c.name))
		for i in 3:
			await RenderingServer.frame_post_draw
		get_viewport().get_texture().get_image().save_png(
			opts.get("out", "/tmp") + "/parade-%s-%d.png" % [cast, n / 4])
	get_tree().quit()

## --shot=beat,beat,...: a still of each, to shot-<beat>.png
func _shots() -> void:
	for b in opts.shot.split(","):
		beat = float(b)
		_pose()
		for i in 3:
			await RenderingServer.frame_post_draw
		get_viewport().get_texture().get_image().save_png(
			opts.get("out", "/tmp") + "/shot-%s.png" % b)
	get_tree().quit()
