extends SceneTree
## Plays the settings screen with real mouse clicks, and says what went wrong:
##   godot --path project -s res://live_test.gd -- --out=DIR
## with pictures in DIR.  It overwrites the saved settings; set XDG_DATA_HOME
## to a scratch directory to keep them.

var game: Main
var out := ""
var failed := 0

func _init() -> void:
	for a in OS.get_cmdline_user_args():
		out = a.trim_prefix("--out=") if a.begins_with("--out=") else out
	DirAccess.remove_absolute(ProjectSettings.globalize_path(Settings.FILE))
	_run.call_deferred()

func _run() -> void:
	await _open()
	var s := game.settings
	_check("opens in the settings", game.menu != null and not game.playing)
	await _shot("1-dancers")
	await _click("Blocky")
	_check("cast", s.cast == "blocky" and game.dancers[0].data.boy != null)
	await _click("Couple1")
	await _wait(3)
	var pop: PopupMenu = _find("Couple1").get_popup()
	_check("no doubles offered", pop.is_item_disabled(1) and pop.is_item_disabled(7)
		and not pop.is_item_disabled(4))
	await _shot("2-couple")
	await _hit(Vector2(pop.position) + Vector2(150, pop.size.y * 4.5 / pop.item_count))
	await _wait(3)
	_check("couple 1", game.square[0].name == "Robots" and game.square[1].name == "Purple")
	await _tab(1)
	await _click("Block world")
	_check("venue", s.place == "blocks")
	await _shot("3-venue")
	await _tab(2)
	await _click("Hands")
	var t := _find("Tempo")
	await _hit(t.global_position + Vector2(t.size.x * 0.8, t.size.y / 2))
	_check("dance and tempo", s.sequence == 2 and s.tempo > 120)
	await _shot("4-dance")
	await _tab(3)
	await _click("Off")
	_check("small view off", not game.inset.visible)
	await _click("Checkers only")
	_check("small view of checkers", game.inset.visible and game.top_camera.cull_mask == Main.DIAGRAM)
	await _shot("5-display")
	await _tab(0)
	await _click("Random dancers")
	_check("random dancers, no checkers", s.random and game.markers.is_empty())
	await _shot("6-random")
	await _tab(3)
	await _click("Checkers under the dancers")
	_check("checkers back", s.random and game.markers.size() == 8)
	var before := str(game.square)
	await _click("Start")
	_check("dancing", game.menu == null and game.playing)
	var began := Time.get_ticks_msec()
	var from := game.beat
	while Time.get_ticks_msec() - began < 5000:
		await process_frame
	var rate := (game.beat - from) * 60000 / (Time.get_ticks_msec() - began)
	print("  measured %.1f beats a minute, set to %d" % [rate, s.tempo])
	_check("tempo", absf(rate / s.tempo - 1) < 0.03)
	await _shot("7-dancing")
	await _hit(game.bar.get_child(0).get_global_rect().get_center())
	await _wait(3)
	_check("back to the settings", game.menu != null and not game.playing)
	game.queue_free()
	await _wait(3)
	await _open()
	_check("remembered", str(game.square) == before and game.settings.place == "blocks"
		and game.settings.tempo == s.tempo and game.markers.size() == 8)
	print("%d failed" % failed)
	quit(failed)

func _open() -> void:
	game = load("res://main.tscn").instantiate()
	root.add_child(game)
	await _wait(5)

func _check(what: String, ok: bool) -> void:
	print("  ok    " if ok else "  WRONG ", what)
	failed += int(not ok)

func _wait(frames: int) -> void:
	for i in frames:
		await process_frame

func _hit(at: Vector2) -> void:
	for down in [true, false]:
		var e := InputEventMouseButton.new()
		e.button_index = MOUSE_BUTTON_LEFT
		e.pressed = down
		e.position = at
		e.global_position = at
		Input.parse_input_event(e)
		await _wait(2)
	await _wait(2)

func _find(what: String) -> Control:
	return game.ui.find_children(what, "", true, false).filter(
		func(c): return c.is_visible_in_tree())[0]

func _click(what: String) -> void:
	await _hit(_find(what).get_global_rect().get_center())

func _tab(i: int) -> void:
	var b := game.menu.tabs.get_tab_bar()
	await _hit(b.global_position + b.get_tab_rect(i).get_center())

func _shot(what: String) -> void:
	if out == "":
		return
	await _wait(3)
	await RenderingServer.frame_post_draw
	root.get_texture().get_image().save_png(out + "/%s.png" % what)
