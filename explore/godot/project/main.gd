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
## Beats and steps: a *beat* is the MIDI file's, a *step* is the dance's
## (one foot-fall), and the game keeps time in steps.  Miss Sawyer's MIDI
## says 240 BPM; a dance is about 120 steps a minute.  SONGS gives each
## song's beats per step.  The ball, the light and the counter follow
## steps; the tempo slider and the recordings' "bpm" stay in beats.
## SDR_BEATS_PER_STEP overrides SONGS, and so does the "÷" drop-down.
##
## Songs: setup.sh puts recordings and their beat maps (see ../../music) in
## data/songs.  They, and hearing the microphone in step with the music, need
## SdrAudio.  `-- --song NAME` picks one.  Their beats are the dance's steps.
##
## `-- --echo NAME` picks the echo canceller; `-- --asr none` listens and
## records without a recognizer, as it does when there is no model.
##
## Headless check: godot --headless --path . -- --wav FILE.wav [--seconds N]
## recognizes the file, prints the beat clock for N seconds, and quits.
##
## `-- --grammar MODE` (on the web, `?grammar=MODE`) picks the grammar mode.
##
## Recording: the Record button saves the microphone, the music it heard
## and the echo canceller's output, with the calls asked for and heard, to
## user://recordings (and, on the web, downloads them).  `-- --record N`
## (on the web, `?record=N` in the URL) records N seconds at start, then
## quits (except on the web).  The calls asked for are at random from the
## grammar, or one of the sequences in sequences.txt (the "Calls"
## drop-down, or `-- --calls NAME` / `?calls=NAME`), which ends the
## recording at its last call.

const DATA := "res://data/"
const MIDI := "(MIDI)"
const MODEL := "vosk-model-small-en-us-0.15"
## MIDI beats per step, by song file; 1 for songs not listed.
const SONGS := {
	"miss-sawyer.midi": 2,
}

## SdrAudio (the sound device opened by our own code), or, on the web and
## with `-- --audio godot`, SdrMusic (played by Godot).  They have the same
## methods.
var music
## The SdrAudio, or null.  (No type: the web build has no such class.)
var own
## Null with SdrAudio.
var player: AudioStreamPlayer
## Recordings in data/songs, without .track; "" is the MIDI file.
var song := ""
var listener: SdrListener

var status_label: Label
var partial_label: Label
var heard_label: Label
var stats_label: Label
var bpm_label: Label
var sound_label: Label
var tempo_slider: HSlider
## MIDI beats per step.
var beats_per_step := 1
var heard_lines: Array[String] = []

## What a recording was made with, for its metadata.
const SETUPS := [
	"desktop: built-in speakers + mic",
	"desktop: wired headset",
	"desktop: USB headset",
	"desktop: bluetooth headset",
	"desktop: external speakers + mic",
	"mobile: speakerphone",
	"mobile: wired headset",
	"mobile: bluetooth headset",
	"other (say in notes)",
]
var setup_option: OptionButton
var notes_edit: LineEdit
var record_button: Button
var prompt_label: Label
var prompt := ""
var prompt_since := 0.0
## Seconds until the next prompt.
var prompt_left := 0.0
var record_started := ""
## Call sequences to ask for, by name (from sequences.txt).
var sequences := {}
## "random", or the sequence being asked for.
var calls := "random"
## The next call of the sequence.
var sequence_at := 0
var recordings_saved := 0
## The music's lag when last labeled in a recording (ms): see the README,
## "The music clock".  A new synth starts again from 0.
var labeled_lag_ms := 0.0

const BALL_X := 160.0
const FLOOR_Y := 470.0
const BOUNCE := 220.0


func _env(name: String, fallback: String) -> String:
	var v := OS.get_environment(name)
	return v if v != "" else fallback


func _ready() -> void:
	var args := OS.get_cmdline_user_args()
	if not OS.has_feature("web") and _user_arg(args, "audio") != "godot":
		own = ClassDB.instantiate("SdrAudio")
		own.status.connect(_on_sound)
		own.repeat_figures = 1
		if _user_arg(args, "preset") != "":
			own.preset = _user_arg(args, "preset")
		if _user_arg(args, "bursts") != "":
			own.bursts = int(_user_arg(args, "bursts"))
		song = _user_arg(args, "song")
		_set_song_paths()
		add_child(own)
		music = own
	else:
		music = SdrMusic.new()
	music.midi_path = _env("SDR_MIDI", DATA + "miss-sawyer.midi")
	music.soundfont_path = _env("SDR_SF2", DATA + "TimGM6mb.sf2")
	beats_per_step = int(_env("SDR_BEATS_PER_STEP", str(SONGS.get(music.midi_path.get_file(), 1))))
	if song != "":
		beats_per_step = 1
	if own == null:
		player = AudioStreamPlayer.new()
		player.stream = music
		add_child(player)

	listener = SdrListener.new()
	if own:
		listener.set("audio", own)
	else:
		listener.music = music
	listener.grammar_path = DATA + "calls.gram"
	listener.status.connect(_on_status)
	listener.partial.connect(func(t): partial_label.text = t)
	listener.heard.connect(_on_heard)
	listener.recorded.connect(_on_recorded)
	add_child(listener)
	if _user_arg(args, "grammar") != "":
		listener.grammar_mode = _user_arg(args, "grammar")
	sequences = _read_sequences(DATA + "sequences.txt")
	if _user_arg(args, "echo") != "":
		listener.echo_canceller = _user_arg(args, "echo")
	if _user_arg(args, "calls") in sequences:
		calls = _user_arg(args, "calls")

	_build_ui()

	if _user_arg(args, "asr") == "none" or not (OS.has_feature("web") or DirAccess.dir_exists_absolute(DATA + MODEL)):
		# Only listens and records.
		listener.model_path = ""
	elif OS.has_feature("web"):
		listener.model_path = MODEL + ".tar.gz"
	elif OS.has_feature("editor"):
		listener.model_path = DATA + MODEL
		listener.vosk_library = "res://bin/linux/libvosk.so"
	else:
		listener.model_path = _extract(DATA + MODEL, "user://" + MODEL)
		if OS.has_feature("linuxbsd"):
			listener.vosk_library = OS.get_executable_path().get_base_dir() + "/libvosk.so"
		# Android: libvosk.so is in the APK, found by name.

	var wav := args.find("--wav")
	if wav >= 0:
		_headless_check(args[wav + 1], int(args[args.find("--seconds") + 1]) if args.has("--seconds") else 4)
		return
	if OS.has_feature("android") and not "android.permission.RECORD_AUDIO" in OS.get_granted_permissions():
		get_tree().on_request_permissions_result.connect(_on_permission)
		OS.request_permissions()
	_play()
	listener.start()
	var secs := float(_user_arg(args, "record"))
	if secs > 0:
		# Once the recognizer is loaded, or near enough.
		await get_tree().create_timer(5.0).timeout
		_toggle_recording()
		var saved := recordings_saved
		var end := Time.get_ticks_msec() + secs * 1000
		# (A sequence can end it first.)
		while listener.is_recording() and Time.get_ticks_msec() < end:
			await get_tree().create_timer(0.25).timeout
		if listener.is_recording():
			_toggle_recording()
		# The web page stays, to download it.
		if not OS.has_feature("web"):
			while recordings_saved == saved:
				await listener.recorded
			get_tree().quit()


## `--name VALUE` after `--` on the command line, or `?name=VALUE` in the
## web page's URL; empty if neither.
func _user_arg(args: PackedStringArray, name: String) -> String:
	if args.has("--" + name):
		return args[args.find("--" + name) + 1]
	if OS.has_feature("web"):
		var q = JavaScriptBridge.eval("new URLSearchParams(location.search).get('%s') || ''" % name)
		return q if q != null else ""
	return ""


## "= NAME" starts a sequence; then a call a line.  "#" comments.
func _read_sequences(path: String) -> Dictionary:
	var out := {}
	var name := ""
	for line in FileAccess.get_file_as_string(path).split("\n"):
		line = line.get_slice("#", 0).strip_edges()
		if line.begins_with("="):
			name = line.substr(1).strip_edges()
			out[name] = PackedStringArray()
		elif line != "" and name != "":
			out[name].append(line)
	return out


func _on_permission(permission: String, granted: bool) -> void:
	if granted and permission.ends_with("RECORD_AUDIO"):
		if own:
			own.start()
			return
		# The listener reads the microphone from the AudioServer, which
		# counts a start that failed (no permission) as started.
		AudioServer.set_input_device_active(false)
		AudioServer.set_input_device_active(true)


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
	bpm_label.custom_minimum_size = Vector2(170, 0)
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
	tempo_slider = bpm
	_option(row, "÷", PackedStringArray(["1", "2", "4"]), str(beats_per_step),
		func(v): beats_per_step = int(v))
	var restart := Button.new()
	restart.text = "Restart song"
	restart.pressed.connect(func(): music.restart())
	row.add_child(restart)

	row = HBoxContainer.new()
	panel.add_child(row)
	_option(row, "Grammar", listener.grammar_modes(), listener.grammar_mode,
		func(v): listener.grammar_mode = v; _restart())
	_option(row, "Echo", listener.echo_cancellers(), listener.echo_canceller,
		func(v): listener.echo_canceller = v; _restart())
	if own == null:
		_option(row, "Synth", PackedStringArray(["tsf", "rustysynth"]), music.synth,
			func(v): _set_synth(v))
	var early := CheckBox.new()
	early.text = "End on complete call"
	early.button_pressed = listener.early_commit
	early.toggled.connect(func(on): listener.early_commit = on; _restart())
	row = HBoxContainer.new()
	panel.add_child(row)
	row.add_child(early)
	# A call whose least sure word is below this is not taken (fst mode).
	_option(row, "Min confidence", PackedStringArray(["0", "0.5", "0.6", "0.7", "0.8", "0.9"]),
		str(snappedf(listener.min_confidence, 0.1)),
		func(v): listener.min_confidence = float(v); _restart())

	row = HBoxContainer.new()
	panel.add_child(row)
	if own:
		_option(row, "Song", PackedStringArray([MIDI] + _songs()), song if song != "" else MIDI,
			func(v): _change_song("" if v == MIDI else v))
		_option(row, "Mic", own.presets(), own.preset,
			func(v): own.preset = v; own.start())
		_option(row, "Bursts", PackedStringArray(["1", "2", "3", "4", "8"]), str(own.bursts),
			func(v): own.bursts = int(v); own.start())
		var steady := CheckBox.new()
		steady.text = "Even beat"
		steady.toggled.connect(func(on): own.steady = on; own.start())
		row.add_child(steady)
	else:
		_godot_devices(row)

	row = HBoxContainer.new()
	panel.add_child(row)
	record_button = Button.new()
	record_button.text = "● Record"
	record_button.pressed.connect(_toggle_recording)
	row.add_child(record_button)
	setup_option = OptionButton.new()
	for s in SETUPS:
		setup_option.add_item(s)
	setup_option.select(5 if OS.has_feature("mobile") else 0)
	row.add_child(setup_option)
	_option(row, "Calls", PackedStringArray(["random"] + sequences.keys()), calls,
		func(v): calls = v)
	notes_edit = LineEdit.new()
	notes_edit.placeholder_text = "notes: device, room, ..."
	notes_edit.custom_minimum_size = Vector2(200, 0)
	row.add_child(notes_edit)
	prompt_label = Label.new()
	prompt_label.add_theme_font_size_override("font_size", 28)
	prompt_label.add_theme_color_override("font_color", Color(1.0, 0.8, 0.3))
	panel.add_child(prompt_label)

	sound_label = Label.new()
	sound_label.autowrap_mode = TextServer.AUTOWRAP_WORD
	sound_label.add_theme_font_size_override("font_size", 12)
	panel.add_child(sound_label)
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


func _godot_devices(row: HBoxContainer) -> void:
	_option(row, "In", AudioServer.get_input_device_list(), AudioServer.input_device,
		func(v): AudioServer.input_device = v)
	_option(row, "Out", AudioServer.get_output_device_list(), AudioServer.output_device,
		func(v): AudioServer.output_device = v)

## Starts the music.
func _play() -> void:
	if own:
		own.play()
		own.start()
	else:
		player.play()


func _songs() -> Array:
	var out := []
	for f in DirAccess.get_files_at(DATA + "songs"):
		if f.ends_with(".track"):
			out.append(f.get_basename())
	return out


func _set_song_paths() -> void:
	own.recording_path = "" if song == "" else DATA + "songs/" + song + ".track"
	own.beat_map_path = "" if song == "" else DATA + "songs/" + song + ".beats.json"


func _change_song(name: String) -> void:
	song = name
	_set_song_paths()
	beats_per_step = 1 if song != "" else SONGS.get(music.midi_path.get_file(), 1)
	own.change_song(own.recording_path, own.beat_map_path)
	tempo_slider.set_value_no_signal(own.get_tempo())


## A new synth means a new playback, and with it a new echo reference.
func _set_synth(name: String) -> void:
	music.synth = name
	player.play()
	_restart()


## A restart loses a recording, so save it first.
func _restart() -> void:
	if listener.is_recording():
		_toggle_recording()
	listener.start()


func _toggle_recording() -> void:
	if not listener.is_recording():
		listener.start_recording()
		if not listener.is_recording():
			return
		record_started = Time.get_datetime_string_from_system(false, true)
		record_button.text = "■ Stop"
		sequence_at = 0
		_next_prompt()
		return
	listener.label("stop")
	var slug := "%s-%s-%s" % [
		record_started.replace(":", "").replace(" ", "-"), OS.get_name().to_lower(),
		SETUPS[setup_option.selected].get_slice(":", 1).strip_edges().replace(" ", "-").replace("+", "and")]
	var meta := {
		"setup": SETUPS[setup_option.selected],
		"calls": calls,
		"notes": notes_edit.text,
		"started": record_started,
		"os": OS.get_name(),
		"os_version": OS.get_version(),
		"device_model": OS.get_model_name(),
		"processor": OS.get_processor_name(),
		"godot": Engine.get_version_info().string,
		"audio_driver": AudioServer.get_driver_name() if AudioServer.has_method("get_driver_name") else "",
		"input_device": AudioServer.input_device,
		"output_device": AudioServer.output_device,
		"mix_rate": AudioServer.get_mix_rate(),
		"output_latency_s": AudioServer.get_output_latency(),
		"music": song if song != "" else music.midi_path.get_file(),
		"synth": music.stats().get("synth", ""),
		"sound": music.stats() if own else {},
		"mic_preset": own.preset if own else "",
		"bpm": music.get_tempo(),
		"beats_per_step": beats_per_step,
		"music_volume_db": player.volume_db if player else 0.0,
		"late_renders": music.stats().get("late_renders", 0),
		"lag_ms": music.stats().get("lag_ms", 0.0),
	}
	if OS.has_feature("web"):
		meta["user_agent"] = JavaScriptBridge.eval("navigator.userAgent")
	listener.stop_recording("user://recordings/" + slug, JSON.stringify(meta, "  "))
	record_button.text = "● Record"
	prompt_label.text = ""


## Asks for a call, and labels the recording with it; at the end of a
## sequence, stops recording.
func _next_prompt() -> void:
	if calls == "random":
		prompt = listener.random_call()
	elif sequence_at < sequences[calls].size():
		prompt = sequences[calls][sequence_at]
		sequence_at += 1
	else:
		_toggle_recording()
		prompt_label.text = "Done: " + calls
		return
	prompt_label.text = "Say: " + prompt
	prompt_since = 0.0
	prompt_left = 6.0
	listener.label("prompt: " + prompt)


func _on_recorded(wav: String) -> void:
	recordings_saved += 1
	_on_status("saved " + wav.get_basename() + ".{wav,txt,json}")
	if OS.has_feature("web"):
		for ext: String in ["wav", "txt", "json"]:
			var path := wav.get_basename() + "." + ext
			var mime: String = {"wav": "audio/wav", "txt": "text/plain", "json": "application/json"}[ext]
			JavaScriptBridge.download_buffer(FileAccess.get_file_as_bytes(path), path.get_file(), mime)


func _on_sound(text: String) -> void:
	sound_label.text = text
	print(text)


func _on_status(text: String) -> void:
	status_label.text = text
	print("status: ", text)


func _on_heard(call: String, text: String, confidence: float, alternatives: PackedStringArray,
		lag_ms: float, early: bool) -> void:
	var line := ("✔ " + call) if call != "" else ("✘ (" + text + ")")
	if confidence >= 0.0:
		line += "  %.2f" % confidence
	line += "   %d ms%s" % [lag_ms, " early" if early else ""]
	print("heard: ", line, "  ", alternatives)
	heard_lines.push_front(line)
	heard_lines.resize(mini(heard_lines.size(), 8))
	heard_label.text = "\n".join(heard_lines)
	partial_label.text = ""
	# (Not what was heard of the last prompt.)
	if listener.is_recording() and prompt_since > 0.5:
		prompt_left = minf(prompt_left, 1.0)


func _process(delta: float) -> void:
	# A new call to say a second after the last was heard, or after 6 s.
	if listener.is_recording():
		prompt_since += delta
		prompt_left -= delta
		if prompt_left <= 0.0:
			_next_prompt()
	bpm_label.text = "%d BPM, %d steps/min" % [roundi(music.get_tempo()), roundi(music.get_tempo() / beats_per_step)]
	var m: Dictionary = music.stats()
	var l := listener.stats()
	var lag: float = m.get("lag_ms", 0.0)
	if absf(lag - labeled_lag_ms) >= 8.0:
		if listener.is_recording():
			listener.label("lag: %.0f ms (%d late)" % [lag, m.late_renders])
		labeled_lag_ms = lag
	stats_label.text = "synth %s @ %d Hz, block %d, render %.0f µs (max %.0f), %d late, lag %.0f ms\n" % [
		m.get("synth", ""), m.get("mix_rate", 0), m.get("block_frames", 0),
		m.get("render_us_last", 0.0), m.get("render_us_max", 0.0), m.get("late_renders", 0), lag]
	if own:
		stats_label.text += "device: out %.1f ms, mic %.1f ms, buffer %d, %d underruns, %d slips, %d reopened, callback max %.1f ms\n" % [
			m.get("output_ms", 0.0), m.get("mic_ms", 0.0), m.get("buffer_frames", 0),
			m.get("underruns", 0), m.get("slips", 0), m.get("reopened", 0), m.get("callback_ms_max", 0.0)]
	if l.has("audio_s"):
		stats_label.text += "listener: %.0f s heard, AEC load %.1f%%, ASR load %.1f%% (worst %.0f ms), echo delay %d ms\n" % [
			l.audio_s, 100 * l.aec_load, 100 * l.asr_load, l.asr_ms_max, l.aec_delay_ms]
	stats_label.text += "%d fps" % Engine.get_frames_per_second()
	queue_redraw()


func _draw() -> void:
	var step: float = music.beat_now() / beats_per_step
	var phase := fposmod(step, 1.0)
	# A ball that lands on every step...
	var y := FLOOR_Y - BOUNCE * 4.0 * phase * (1.0 - phase)
	draw_line(Vector2(BALL_X - 80, FLOOR_Y + 30), Vector2(BALL_X + 80, FLOOR_Y + 30), Color.GRAY, 2)
	draw_circle(Vector2(BALL_X, y), 30, Color(0.9, 0.4, 0.2))
	# ...and a light that flashes on it, brighter every fourth step.
	var accent := 1.0 if posmod(floori(step), 4) == 0 else 0.6
	var glow := accent * exp(-6.0 * phase)
	draw_circle(Vector2(BALL_X, 90), 40, Color(glow, glow, 0.2 * glow))
	draw_string(ThemeDB.fallback_font, Vector2(BALL_X - 40, 160), "step %.2f" % step)


func _headless_check(wav: String, seconds: int) -> void:
	listener.start()
	_play()
	var t0 := Time.get_ticks_usec()
	var b0: float = music.beat_now()
	for i in seconds * 4:
		await get_tree().create_timer(0.25).timeout
		var t := (Time.get_ticks_usec() - t0) / 1e6
		var b: float = music.beat_now() - b0
		print("clock: t=%.2f s beat=%.3f (expect %.3f at %d BPM) mixed=%.3f" % [
			t, b, t * music.get_tempo() / 60.0, music.get_tempo(), music.beat_mixed()])
		if i == 3:
			listener.recognize_file(wav)
	print("music stats: ", music.stats())
	print("listener stats: ", listener.stats())
	get_tree().quit()
