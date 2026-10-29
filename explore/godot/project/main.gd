extends Node2D
## The freestyle demo: music, a ball bouncing on the beat, and calls heard
## from the microphone.
##
## The song, SoundFont, grammar and Vosk model are in res://data, which
## ../setup.sh fills.  SDR_SF2 and SDR_MIDI override the first two.
##
## Vosk reads its model from real files, so an exported build (where
## res:// is a package) copies it out to user:// the first time.  On the
## web, vosk-browser downloads it as a .tar.gz from next to the page.
##
## Headless check: godot --headless --path . -- --wav FILE.wav [--seconds N]
## recognizes the file, prints the beat clock for N seconds, and quits.

const DATA := "res://data/"
const MODEL := "vosk-model-small-en-us-0.15"

var music: SdrMusic
var player: AudioStreamPlayer
var mic: AudioStreamPlayer
var listener: SdrListener

var status_label: Label
var partial_label: Label
var heard_label: Label
var stats_label: Label
var bpm_label: Label
var heard_lines: Array[String] = []

const BALL_X := 160.0
const FLOOR_Y := 470.0
const BOUNCE := 220.0


func _env(name: String, fallback: String) -> String:
	var v := OS.get_environment(name)
	return v if v != "" else fallback


func _ready() -> void:
	music = SdrMusic.new()
	music.midi_path = _env("SDR_MIDI", DATA + "miss-sawyer.midi")
	music.soundfont_path = _env("SDR_SF2", DATA + "TimGM6mb.sf2")
	player = AudioStreamPlayer.new()
	player.stream = music
	add_child(player)

	mic = AudioStreamPlayer.new()
	mic.stream = AudioStreamMicrophone.new()
	mic.bus = &"Mic"
	add_child(mic)

	listener = SdrListener.new()
	listener.music = music
	listener.grammar_path = DATA + "calls.gram"
	listener.status.connect(_on_status)
	listener.partial.connect(func(t): partial_label.text = t)
	listener.heard.connect(_on_heard)
	add_child(listener)

	_build_ui()

	if OS.has_feature("web"):
		listener.model_path = MODEL + ".tar.gz"
	elif OS.has_feature("editor"):
		listener.model_path = DATA + MODEL
		listener.vosk_library = "res://bin/linux/libvosk.so"
	else:
		listener.model_path = _extract(DATA + MODEL, "user://" + MODEL)
		if OS.has_feature("linuxbsd"):
			listener.vosk_library = OS.get_executable_path().get_base_dir() + "/libvosk.so"
		# Android: libvosk.so is in the APK, found by name.

	var args := OS.get_cmdline_user_args()
	var wav := args.find("--wav")
	if wav >= 0:
		_headless_check(args[wav + 1], int(args[args.find("--seconds") + 1]) if args.has("--seconds") else 4)
		return
	if OS.has_feature("android") and not "android.permission.RECORD_AUDIO" in OS.get_granted_permissions():
		get_tree().on_request_permissions_result.connect(_on_permission)
		OS.request_permissions()
	player.play()
	mic.play()
	listener.start()


func _on_permission(permission: String, granted: bool) -> void:
	if granted and permission.ends_with("RECORD_AUDIO"):
		mic.play()


## Copies the directory `from` (in the package) to `to` (on disk) unless
## that was done already, and returns `to`.
func _extract(from: String, to: String) -> String:
	var done := to + "/.extracted"
	if FileAccess.file_exists(done):
		return to
	_copy_dir(from, to)
	FileAccess.open(done, FileAccess.WRITE).store_string(from)
	return to


func _copy_dir(from: String, to: String) -> void:
	DirAccess.make_dir_recursive_absolute(to)
	for f in DirAccess.get_files_at(from):
		var bytes := FileAccess.get_file_as_bytes(from + "/" + f)
		FileAccess.open(to + "/" + f, FileAccess.WRITE).store_buffer(bytes)
	for d in DirAccess.get_directories_at(from):
		_copy_dir(from + "/" + d, to + "/" + d)


func _build_ui() -> void:
	var panel := VBoxContainer.new()
	panel.position = Vector2(340, 16)
	panel.custom_minimum_size = Vector2(600, 0)
	add_child(panel)

	var row := HBoxContainer.new()
	panel.add_child(row)
	bpm_label = Label.new()
	bpm_label.custom_minimum_size = Vector2(90, 0)
	row.add_child(bpm_label)
	var bpm := HSlider.new()
	bpm.min_value = 60
	bpm.max_value = 300
	bpm.step = 1
	# The song's own tempo is only known once it plays.
	(func(): bpm.set_value_no_signal(music.get_tempo())).call_deferred()
	bpm.custom_minimum_size = Vector2(300, 0)
	bpm.value_changed.connect(func(v): music.set_tempo(v))
	row.add_child(bpm)
	var restart := Button.new()
	restart.text = "Restart song"
	restart.pressed.connect(func(): music.restart())
	row.add_child(restart)

	row = HBoxContainer.new()
	panel.add_child(row)
	_option(row, "Grammar", listener.grammar_modes(), listener.grammar_mode,
		func(v): listener.grammar_mode = v; listener.start())
	_option(row, "Echo", listener.echo_cancellers(), listener.echo_canceller,
		func(v): listener.echo_canceller = v; listener.start())
	_option(row, "Synth", PackedStringArray(["tsf", "rustysynth"]), music.synth,
		func(v): _set_synth(v))
	var early := CheckBox.new()
	early.text = "End on complete call"
	early.button_pressed = listener.early_commit
	early.toggled.connect(func(on): listener.early_commit = on; listener.start())
	panel.add_child(early)

	status_label = Label.new()
	status_label.autowrap_mode = TextServer.AUTOWRAP_WORD
	panel.add_child(status_label)
	partial_label = Label.new()
	partial_label.add_theme_color_override("font_color", Color(0.6, 0.6, 0.6))
	panel.add_child(partial_label)
	heard_label = Label.new()
	heard_label.add_theme_font_size_override("font_size", 20)
	panel.add_child(heard_label)
	stats_label = Label.new()
	stats_label.add_theme_font_size_override("font_size", 12)
	panel.add_child(stats_label)


func _option(row: HBoxContainer, label: String, items: PackedStringArray, current: String, on_pick: Callable) -> void:
	var l := Label.new()
	l.text = label
	row.add_child(l)
	var o := OptionButton.new()
	for i in items.size():
		o.add_item(items[i])
		if items[i] == current:
			o.select(i)
	o.item_selected.connect(func(i): on_pick.call(items[i]))
	row.add_child(o)


## A new synth means a new playback, and with it a new echo reference.
func _set_synth(name: String) -> void:
	music.synth = name
	player.play()
	listener.start()


func _on_status(text: String) -> void:
	status_label.text = text
	print("status: ", text)


func _on_heard(call: String, text: String, alternatives: PackedStringArray, lag_ms: float, early: bool) -> void:
	var line := ("✔ " + call) if call != "" else ("✘ (" + text + ")")
	line += "   %d ms%s" % [lag_ms, " early" if early else ""]
	print("heard: ", line, "  ", alternatives)
	heard_lines.push_front(line)
	heard_lines.resize(mini(heard_lines.size(), 8))
	heard_label.text = "\n".join(heard_lines)
	partial_label.text = ""


func _process(_delta: float) -> void:
	bpm_label.text = "%d BPM" % roundi(music.get_tempo())
	var m := music.stats()
	var l := listener.stats()
	stats_label.text = "synth %s @ %d Hz, block %d, render %.0f µs (max %.0f)\n" % [
		m.get("synth", ""), m.get("mix_rate", 0), m.get("block_frames", 0),
		m.get("render_us_last", 0.0), m.get("render_us_max", 0.0)]
	if l.has("audio_s"):
		stats_label.text += "listener: %.0f s heard, AEC load %.1f%%, ASR load %.1f%% (worst %.0f ms), echo delay %d ms\n" % [
			l.audio_s, 100 * l.aec_load, 100 * l.asr_load, l.asr_ms_max, l.aec_delay_ms]
	stats_label.text += "%d fps" % Engine.get_frames_per_second()
	queue_redraw()


func _draw() -> void:
	var beat := music.beat_now()
	var phase := fposmod(beat, 1.0)
	# A ball that lands on every beat...
	var y := FLOOR_Y - BOUNCE * 4.0 * phase * (1.0 - phase)
	draw_line(Vector2(BALL_X - 80, FLOOR_Y + 30), Vector2(BALL_X + 80, FLOOR_Y + 30), Color.GRAY, 2)
	draw_circle(Vector2(BALL_X, y), 30, Color(0.9, 0.4, 0.2))
	# ...and a light that flashes on it, brighter on the downbeat.
	var accent := 1.0 if posmod(floori(beat), 4) == 0 else 0.6
	var glow := accent * exp(-6.0 * phase)
	draw_circle(Vector2(BALL_X, 90), 40, Color(glow, glow, 0.2 * glow))
	draw_string(ThemeDB.fallback_font, Vector2(BALL_X - 40, 160), "beat %.2f" % beat)


func _headless_check(wav: String, seconds: int) -> void:
	listener.start()
	player.play()
	var t0 := Time.get_ticks_usec()
	var b0 := music.beat_now()
	for i in seconds * 4:
		await get_tree().create_timer(0.25).timeout
		var t := (Time.get_ticks_usec() - t0) / 1e6
		var b := music.beat_now() - b0
		print("clock: t=%.2f s beat=%.3f (expect %.3f at %d BPM) mixed=%.3f" % [
			t, b, t * music.get_tempo() / 60.0, music.get_tempo(), music.beat_mixed()])
		if i == 3:
			listener.recognize_file(wav)
	print("music stats: ", music.stats())
	print("listener stats: ", listener.stats())
	get_tree().quit()
