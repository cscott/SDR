class_name Main
extends Node3D
## The hall, the beat clock and the controls.  See ../README.md for the
## command line.

const SEQUENCES := ["1-walking", "2-turning", "3-hands", "4-busy"]
## What only the small view shows, when it shows checkers only.
const DIAGRAM := 4
const LEAD_IN := 4.0  # beats before the first call, and after the last

var motion: Motion
var dancers: Array = []
var markers: Array = []
var diagram: Array = [] # the same, for the small view alone
var props: Array = []  # with --props
var drop_plan: Array = []
var stage: Node3D
var settings := Settings.new()
var menu: Menu         # while it is open
var bar: Control       # the controls during the dance
var idle := 0.0        # beats, while the menu is open
var square: Array = [] # the four couples, numbered from 0
var view := 0
var opts := {}

var movie := false
var frame := 0
var fps := 60.0
var playing := true
var speed := 1.0
var beat := -LEAD_IN
var player: AudioStreamPlayer
var venue: Venue
var env: Environment
var sun: DirectionalLight3D
var camera: Camera3D
var inset: SubViewportContainer
var caption: Label
var rate: Label
var slowest := 0.0     # seconds, of the frames in the last second
var counted := 0.0
var ui: CanvasLayer
var slider: HSlider
var debug_mesh: MeshInstance3D
var debug := false
var extent := PackedVector2Array()  # half width and depth to show, per half beat
var top_camera: Camera3D
var paper: Environment  # behind the checkers

func _ready() -> void:
	for a in OS.get_cmdline_user_args():
		var kv := a.trim_prefix("--").split("=")
		opts[kv[0]] = kv[1] if kv.size() > 1 else "1"
	movie = opts.has("movie") or opts.has("shot") or opts.has("parade")
	fps = float(opts.get("fps", "60"))
	debug = opts.has("debug")
	_options()
	_build_hall()
	load_venue()
	_build_ui()
	_cast_square()
	player = AudioStreamPlayer.new()
	add_child(player)
	load_sequence()
	set_view(int(opts.get("view", "0")))
	if opts.has("look"):  # --look=x,y,z,at x,y,z: from anywhere, for pictures
		var p: PackedFloat64Array = opts.look.split_floats(",")
		view = 2
		camera.cull_mask = ~DIAGRAM if p[1] < 2 else ~(DIAGRAM | Venue.CEILING)
		camera.fov = 54
		camera.position = Vector3(p[0], p[1], p[2])
		camera.look_at(Vector3(p[3], p[4], p[5]))
	if opts.has("check"):
		_check()
		get_tree().quit()
	elif opts.has("shot"):
		_shots()
	elif opts.has("parade"):
		_parade()
	elif not movie and not opts.has("play"):
		open_menu()

## The command line's settings go over the saved ones.  Checks and films don't
## look at the saved ones.
func _options() -> void:
	if not movie and not opts.has("check"):
		settings.restore()
	settings.cast = opts.get("cast", settings.cast)
	if opts.has("cast"):
		settings.couples = []
	if opts.has("hard"):
		settings.choose_random(true)
	if opts.has("mix"):
		settings.mix = int(opts.mix)
		settings.couples = []
	if opts.has("checkers"):
		settings.checkers = opts.checkers != "0"
	settings.inset = "off" if opts.has("noinset") else opts.get("inset", settings.inset)
	if opts.has("nocalls"):
		settings.calls = false
	settings.place = opts.get("venue", settings.place)
	settings.tempo = int(opts.get("tempo", settings.tempo))
	for i in SEQUENCES.size():
		if opts.has("seq") and SEQUENCES[i].begins_with(opts.seq):
			settings.sequence = i

func load_sequence(sound := true) -> void:
	if stage:
		stage.queue_free()
	stage = Node3D.new()
	add_child(stage)
	motion = Motion.new("res://data/%s.json" % SEQUENCES[settings.sequence],
		Casts.ALL[settings.cast].stance)
	var pauses := _plan_drops()
	if pauses:
		motion = Motion.new("res://data/%s.json" % SEQUENCES[settings.sequence],
			Casts.ALL[settings.cast].stance, pauses)
	dancers = []
	markers = []
	diagram = []
	props = []
	for i in motion.dancers.size():
		var d: Motion.Dancer = motion.dancers[i]
		var couple: Dictionary = square[d.couple - 1]
		var who: Dictionary = couple.boy if d.boy else couple.girl
		var a: AnimDancer = Casts.ALL[settings.cast].rig.new()
		stage.add_child(a)
		a.setup(motion, i, load(Casts.ALL[settings.cast].path % who.model), dancers,
			settings.cast, who, couple)
		dancers.append(a)
		if settings.checkers:
			markers.append(_marker(d))
		diagram.append(_marker(d, DIAGRAM))
	if opts.has("props") or opts.has("pass"):
		_give_props()
	debug_mesh = MeshInstance3D.new()
	debug_mesh.mesh = ImmediateMesh.new()
	stage.add_child(debug_mesh)
	_measure()
	beat = -LEAD_IN
	slider.max_value = motion.beats + LEAD_IN
	if not sound:
		return
	player.stream = _band(motion.beats)
	player.play()
	player.stream_paused = not playing
	_pose()

func _cast_square() -> void:
	square = settings.square()
	if opts.has("colors"):
		var given: PackedStringArray = opts.colors.split(",")
		for i in mini(4, given.size()):
			square[i].color = Color(given[i])

## --tour=hall:people,barn:people,...: one dance, eight beats in each place.
func _tour() -> void:
	if not opts.has("tour"):
		return
	var stops: PackedStringArray = opts.tour.split(",")
	var n := clampi(int((beat + LEAD_IN) / 8), 0, stops.size() - 1)
	var stop := stops[n].split(":")
	if stop[0] == settings.place and stop[1] == settings.cast and frame > 0:
		return
	settings.place = stop[0]
	settings.cast = stop[1]
	load_venue()
	_cast_square()
	var b := beat
	load_sequence(false)
	beat = b

## Sketches of two games.  --props gives those who have one their prop.
## --props=N: N of them drop it, and have to be called back exactly on top of it,
## where there is a pause for them to pick it up; with --easy, passing close by is
## enough.  In the game the spot would be any that can be reached.  Here the calls
## are fixed, so it is one that the dancer will come to.
## --pass=4B: only that dancer has theirs, and it goes on in every handhold.
func _give_props() -> void:
	for i in dancers.size():
		var d: Motion.Dancer = motion.dancers[i]
		var couple: Dictionary = square[d.couple - 1]
		var who: Dictionary = couple.boy if d.boy else couple.girl
		if who.has("prop") and opts.get("pass", _name(i)) == _name(i):
			var p := Prop.new()
			stage.add_child(p)
			p.setup(dancers[i], who.prop)
			props.append(p)
			if settings.checkers:
				p.add_checker(_small_checker(d, 1))
			p.add_checker(_small_checker(d, DIAGRAM))
			if opts.has("pass"):
				p.pass_along(dancers)
				print("%s: %s" % [_name(i), ", ".join(p.passes.map(
					func(q): return "%.1f to %s" % [q.at, _name(q.who.index)]))])
			for plan in drop_plan:
				if plan.dancer == i:
					var drop := {at = plan.at, spot = plan.spot, back = plan.back, easy = opts.has("easy")}
					p.drops.append(drop)
					if not opts.has("easy"):
						p.pick_up(drop, plan.back)

func _name(i: int) -> String:
	return "%d%s" % [motion.dancers[i].couple, "B" if motion.dancers[i].boy else "G"]

## Who drops theirs, when and where; and the pauses that needs.
func _plan_drops() -> Array:
	drop_plan = []
	var rng := RandomNumberGenerator.new()
	rng.seed = settings.mix + 1
	var turn := range(8)
	Casts._shuffle(turn, rng)
	var ends := motion.ends_of_calls()
	for i in mini(int(opts.get("props", "0")), 8):
		var d: Motion.Dancer = motion.dancers[turn[i]]
		for _try in 200:
			var at := float(rng.randi_range(1, int(motion.beats) - 8))
			var spot := motion.exact(d, ends[rng.randi_range(0, ends.size() - 1)])
			var back := Prop.close(motion, d, spot, at + Prop.FALL) if opts.has("easy") \
				else Prop.on_top(motion, d, spot, at + Prop.FALL)
			if back < INF and back > at + 4 and drop_plan.all(
					func(o): return o.spot.distance_to(spot) > 0.9 and absf(o.at - at) > 1.5):
				drop_plan.append({dancer = turn[i], at = at, spot = spot, back = back})
				break
	var pauses: Array = []
	if not opts.has("easy"):
		for t in ends:
			if drop_plan.any(func(p): return p.back == t):
				pauses.append([t, AnimDancer.STOOP + 1, "pick up what you dropped"])
	pauses.reverse()  # from the last, so that each beat still means what it did
	for p in drop_plan:
		var b: float = p.back
		p.at += _paused(pauses, p.at + 0.01)  # not during a pause
		p.back += _paused(pauses, b)
		print("%s drops it at beat %.0f, at %s; back at %.1f" % [_name(p.dancer), p.at, p.spot, p.back])
	return pauses

static func _paused(pauses: Array, before: float) -> float:
	return pauses.reduce(func(sum, q): return sum + (q[1] if q[0] < before else 0.0), 0.0)

# ---- The menu

func open_menu() -> void:
	playing = false
	player.stream_paused = true
	if bar:
		bar.hide()
	menu = Menu.new(settings)
	menu.changed.connect(_changed)
	menu.start.connect(start)
	ui.add_child(menu)
	_cast_square()
	load_sequence(false)
	set_view(0)

func _changed(what: String) -> void:
	match what:
		"square":
			_cast_square()
			load_sequence(false)
		"place":
			load_venue()
	set_view(0)

func start() -> void:
	settings.save()
	if menu:
		menu.queue_free()
		menu = null
	bar.show()
	playing = true
	load_sequence()
	set_view(0)

# ---- Clock

## The one place that says what beat it is.  The real game will ask the sound
## crate instead.
func _now() -> float:
	if movie:
		return frame / fps * settings.tempo / 60 - LEAD_IN
	if not playing:
		return beat
	var s := player.get_playback_position() + AudioServer.get_time_since_last_mix() * speed \
		- AudioServer.get_output_latency() * speed
	return s * settings.tempo / 60 - LEAD_IN

## The phone's back button: to the settings, and from there out.
func _notification(what: int) -> void:
	if what == NOTIFICATION_WM_GO_BACK_REQUEST:
		if menu:
			get_tree().quit()
		else:
			open_menu()

func _show_rate(dt: float) -> void:
	rate.visible = settings.rate and not menu
	slowest = maxf(slowest, dt)
	counted += dt
	if counted >= 1:
		rate.text = "%d frames a second, the slowest %.0f ms\n%d objects drawn, %dk triangles; %s" % [
			Engine.get_frames_per_second(), slowest * 1000,
			Performance.get_monitor(Performance.RENDER_TOTAL_DRAW_CALLS_IN_FRAME),
			Performance.get_monitor(Performance.RENDER_TOTAL_PRIMITIVES_IN_FRAME) / 1000,
			RenderingServer.get_video_adapter_name()]
		slowest = 0
		counted = 0

func _process(dt: float) -> void:
	if rate:
		_show_rate(dt)
	if opts.has("shot") or opts.has("parade"):
		return
	if menu:  # the square waits, bouncing; the place carries on
		idle += dt * settings.tempo / 60
		_pose()
		return
	beat = _now()
	if movie:
		_tour()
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
	if menu:
		beat = -LEAD_IN + fmod(idle, 2.0)
	for i in dancers.size():
		var a: AnimDancer = dancers[i]
		a.pose(beat)
		for m: Node3D in [diagram[i]] + ([] if markers.is_empty() else [markers[i]]):
			m.position = Vector3(a.position.x, 0.002, a.position.z)
			m.rotation.y = a.rotation.y
	for p in props:
		p.animate(beat)
	caption.text = motion.call_at(beat) if settings.calls else ""
	var now := idle if menu else beat
	venue.animate(now, now * 60 / settings.tempo)
	_frame()
	_draw_debug()

# ---- Camera: draws back as the formation spreads

func _measure() -> void:
	extent.clear()
	var raw := PackedVector2Array()
	for k in int(motion.beats * 2) + 1:
		var e := Vector2(1.1, 0.5)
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
	camera.h_offset = 0
	if view != 0:
		return
	# the caller's view, from the stage
	var deep := maxf(e.y, 1.1)
	var far := maxf((e.x + 0.45) * 2.05 + deep, deep * 2.6 + 0.9)
	var dir := Vector3(0, 0.5, 1).normalized()
	var at := Vector3(0, 0.3, 0.12)
	if menu:  # room for the menu beside the square
		far *= 1.6
		camera.h_offset = -(Menu.WIDTH + 16) / 720.0 * far * tan(deg_to_rad(camera.fov / 2))
	camera.position = at + dir * far
	# no lower than it takes to see the nearest dancer's feet, so that the
	# rest of the picture is of the place, not the floor
	var c := camera.position
	var feet := atan2(c.y, c.z - e.y - 0.4)
	var middle := atan2(c.y - at.y, c.z - at.z)
	camera.rotation = Vector3(-minf(middle, feet - deg_to_rad(camera.fov / 2) * 0.93), 0, 0)

# ---- Pictures

func _build_hall() -> void:
	var we := WorldEnvironment.new()
	env = Environment.new()
	env.background_mode = Environment.BG_COLOR
	env.ambient_light_source = Environment.AMBIENT_SOURCE_COLOR
	we.environment = env
	add_child(we)
	sun = DirectionalLight3D.new()
	sun.shadow_enabled = true
	sun.directional_shadow_mode = DirectionalLight3D.SHADOW_ORTHOGONAL
	sun.directional_shadow_max_distance = 12
	sun.shadow_blur = 1.2
	add_child(sun)
	camera = Camera3D.new()
	camera.fov = 30
	camera.cull_mask = ~DIAGRAM
	add_child(camera)

func load_venue() -> void:
	var began := Time.get_ticks_msec()
	if venue:
		venue.queue_free()
	venue = Venue.new()
	add_child(venue)
	venue.build(settings.place)
	var l: Dictionary = venue.light
	env.background_color = l.sky
	env.ambient_light_color = l.ambient
	env.ambient_light_energy = l.ambient_energy
	env.fog_enabled = l.has("fog")
	if l.has("fog"):
		env.fog_light_color = l.fog
		env.fog_mode = Environment.FOG_MODE_DEPTH
		env.fog_depth_begin = 7.0
		env.fog_depth_end = 20.0
	sun.light_color = l.sun
	sun.light_energy = l.sun_energy
	sun.rotation_degrees = l.angle
	if opts.has("check"):
		print("%s: built in %d ms, %d meshes" % [settings.place, Time.get_ticks_msec() - began,
			venue.find_children("*", "MeshInstance3D", true, false).size()])

func _flat(c: Color) -> StandardMaterial3D:
	var m := StandardMaterial3D.new()
	m.albedo_color = c
	m.roughness = 1
	return m

## As on checkers: a square for a boy, a disc for a girl, with a nose to show
## the facing, in the couple's colour, with its number.
func _marker(d: Motion.Dancer, layer := 1) -> Node3D:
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
	l.position.y = Casts.ALL[settings.cast].label
	n.add_child(l)
	if layer == DIAGRAM:
		l.font_size = 125
		n.scale = Vector3.ONE * 1.3
		nose.scale = Vector3(1.7, 1.7, 1)
		nose.position.z += 0.015
		for part: MeshInstance3D in [mi, nose]:  # outlined, or white is lost
			var edge := part.duplicate() as MeshInstance3D
			edge.material_override = _flat(Menu.INK)
			edge.material_override.shading_mode = BaseMaterial3D.SHADING_MODE_UNSHADED
			edge.scale *= Vector3(1.14, 1.14, 1.14)
			edge.position.y -= 0.02
			n.add_child(edge)
	for v: VisualInstance3D in n.find_children("*", "VisualInstance3D", true, false):
		v.layers = layer
	return n

## For under a dropped prop: like its owner's checker, but small, and with no nose
## or number.
func _small_checker(d: Motion.Dancer, layer: int) -> Node3D:
	var n := Node3D.new()
	var color: Color = square[d.couple - 1].color
	for edge in [true, false]:
		var c := CylinderMesh.new()  # with four sides, a square
		c.radial_segments = 32 if not d.boy else 4
		c.rings = 1
		var r := 0.125 if not d.boy else 0.11 * sqrt(2)
		c.top_radius = r * (1.18 if edge else 1.0)
		c.bottom_radius = c.top_radius
		c.height = 0.002
		var mi := MeshInstance3D.new()
		mi.mesh = c
		mi.material_override = _flat(Menu.INK if edge else color)
		mi.material_override.shading_mode = BaseMaterial3D.SHADING_MODE_UNSHADED
		mi.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF
		mi.rotation.y = PI / 4 if d.boy else 0.0
		mi.position.y = 0.0 if edge else 0.003
		mi.layers = layer
		n.add_child(mi)
	return n

func set_view(v: int) -> void:
	view = v % 3
	camera.cull_mask = ~(DIAGRAM | [Venue.CEILING | Venue.BEHIND, Venue.CEILING, 0][view])
	match view:
		0:
			_frame()
		1:  # from above
			camera.position = Vector3(0, 7.5, 0)
			camera.rotation_degrees = Vector3(-90, 0, 0)
		2:  # low, close by
			var low: Array = venue.light.get("low", [Vector3(1.9, 0.75, 2.9), Vector3(0, 0.25, 0)])
			camera.position = low[0]
			camera.look_at(low[1])
	if inset:
		inset.visible = view != 1 and settings.inset != "off"
		var only := settings.inset == "checkers"
		top_camera.cull_mask = DIAGRAM if only else ~(Venue.OVERHEAD | Venue.CEILING | DIAGRAM)
		top_camera.environment = paper if only else null

func _build_ui() -> void:
	ui = CanvasLayer.new()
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
	paper = Environment.new()
	paper.background_mode = Environment.BG_COLOR
	paper.background_color = Menu.PAPER
	paper.ambient_light_source = Environment.AMBIENT_SOURCE_COLOR
	paper.ambient_light_color = Color.WHITE
	paper.ambient_light_energy = 0.6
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
	rate = Label.new()
	rate.add_theme_font_size_override("font_size", 26)
	rate.add_theme_constant_override("outline_size", 10)
	rate.add_theme_color_override("font_outline_color", Color("2b2233"))
	rate.set_anchors_and_offsets_preset(Control.PRESET_TOP_LEFT)
	rate.position = Vector2(24, 68)
	ui.add_child(rate)
	slider = HSlider.new()
	if movie or opts.has("check"):
		return
	bar = HBoxContainer.new()
	bar.theme = Menu._theme()
	bar.set_anchors_and_offsets_preset(Control.PRESET_BOTTOM_WIDE)
	bar.offset_top = -76
	bar.offset_left = 12
	bar.offset_right = -12
	bar.offset_bottom = -12
	ui.add_child(bar)
	_button(bar, "Settings", open_menu)
	_button(bar, "Play / pause", func():
		playing = not playing
		if playing:
			player.play((beat + LEAD_IN) * 60 / settings.tempo)
		player.stream_paused = not playing)
	slider.min_value = -LEAD_IN
	slider.step = 0.01
	slider.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	slider.size_flags_vertical = Control.SIZE_FILL
	slider.value_changed.connect(func(v):
		beat = v
		if playing:
			player.seek((v + LEAD_IN) * 60 / settings.tempo)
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
	if debug:
		_button(bar, "Debug", func(): debug = not debug; _draw_debug())

func _button(to: Control, text: String, f: Callable) -> void:
	var b := Button.new()
	b.text = text
	b.pressed.connect(f)
	to.add_child(b)

func _unhandled_input(e: InputEvent) -> void:
	if view != 0 and not menu and e is InputEventMouseMotion and e.button_mask & MOUSE_BUTTON_MASK_LEFT:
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
	var spb := 60.0 / settings.tempo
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
	for p in props:
		print("  %s: %.0f mm from the hand" % [p.item.get("own", p.item.get("path")), p.gap() * 1000])
	print("%s, %s: %.0f beats" % [SEQUENCES[settings.sequence], settings.cast, motion.beats])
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
	var all: Array = Casts.ALL[settings.cast].couples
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
			opts.get("out", "/tmp") + "/parade-%s-%d.png" % [settings.cast, n / 4])
	get_tree().quit()

## --shot=beat,beat,...: a still of each, to shot-<beat>.png
func _shots() -> void:
	if opts.has("menu"):
		open_menu()
		menu.tabs.current_tab = int(opts.menu)
	for b in opts.shot.split(","):
		beat = float(b)
		_pose()
		for i in 3:
			await RenderingServer.frame_post_draw
		get_viewport().get_texture().get_image().save_png(
			opts.get("out", "/tmp") + "/shot-%s.png" % b)
	get_tree().quit()
