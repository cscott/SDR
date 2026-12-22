class_name Menu
extends PanelContainer
## The settings, on the left of the screen; the square and the venue they give
## show behind.  Rows are at least 64 high, of 720: about 7 mm on a phone.

signal changed(what: String)  # "square", "place", "sequence", "tempo" or "display"
signal start

const WIDTH := 580
const INK := Color("2b2233")
const PAPER := Color("fbf5e9")
const ACCENT := Color("c2452d")

var settings: Settings
var tabs: TabContainer
var couple_pick: Array = []
var couple_color: Array = []
var updates: Array[Callable] = []  # bring the controls into line with the settings
var updating := false

func _init(s: Settings) -> void:
	settings = s

func _ready() -> void:
	theme = _theme()
	set_anchors_and_offsets_preset(Control.PRESET_LEFT_WIDE)
	offset_left = 16
	offset_top = 16
	offset_bottom = -16
	offset_right = 16 + WIDTH
	var all := VBoxContainer.new()
	all.add_theme_constant_override("separation", 12)
	add_child(all)
	tabs = TabContainer.new()
	tabs.size_flags_vertical = Control.SIZE_EXPAND_FILL
	all.add_child(tabs)
	_dancers(_page("Dancers"))
	_venue(_page("Venue"))
	_dance(_page("Dance"))
	_display(_page("Display"))
	var go := Button.new()
	go.name = "Start"
	go.text = "Start dancing"
	go.custom_minimum_size.y = 76
	for st in ["normal", "hover", "pressed"]:
		go.add_theme_stylebox_override(st, _box(ACCENT.darkened(0.15 if st == "pressed" else 0.0)))
	for c in ["font_color", "font_hover_color", "font_pressed_color", "font_focus_color"]:
		go.add_theme_color_override(c, Color.WHITE)
	go.pressed.connect(func(): start.emit())
	all.add_child(go)
	refresh()

func refresh() -> void:
	updating = true
	for u in updates:
		u.call()
	updating = false

## Something was chosen: show it, and say so.
func _chose(what: String) -> void:
	refresh()
	changed.emit(what)

# ---- Pages

func _dancers(page: Control) -> void:
	_choice(page, Casts.ALL.keys(), Casts.ALL.values().map(func(c): return c.title), 3,
		func(): return settings.cast,
		func(c): settings.choose_cast(c); _chose("square"))
	_switch(page, "Random dancers", func(): return settings.random,
		func(on): settings.choose_random(on); _chose("square"))
	for i in 4:
		var row := HBoxContainer.new()
		page.add_child(row)
		var n := Label.new()
		n.text = str(i + 1)
		n.custom_minimum_size.x = 28
		row.add_child(n)
		var p := OptionButton.new()
		p.name = "Couple%d" % (i + 1)
		p.custom_minimum_size.y = 64
		p.size_flags_horizontal = Control.SIZE_EXPAND_FILL
		p.item_selected.connect(func(k):
			settings.choose_couple(i, p.get_item_text(k))
			_chose("square"))
		row.add_child(p)
		couple_pick.append(p)
		var c := ColorPickerButton.new()
		c.custom_minimum_size = Vector2(72, 64)
		c.edit_alpha = false
		c.popup_closed.connect(func():
			settings.colors[settings.square()[i].name] = c.color
			_chose("square"))
		row.add_child(c)
		couple_color.append(c)
	updates.append(_show_couples)
	var b := Button.new()
	b.name = "Shuffle"
	b.text = "Shuffle"
	b.custom_minimum_size.y = 64
	b.pressed.connect(func(): settings.shuffle(); _chose("square"))
	page.add_child(b)

func _show_couples() -> void:
	var four := settings.square()
	for i in 4:
		var p: OptionButton = couple_pick[i]
		p.clear()
		p.disabled = settings.random
		couple_color[i].disabled = settings.random
		couple_color[i].color = four[i].color
		if settings.random:
			p.add_item("Random")
			continue
		for c in Casts.ALL[settings.cast].couples:
			p.add_item(c.name)
			var k := p.item_count - 1
			if c.name == four[i].name:
				p.select(k)
			# not one who is here already, nor a double
			for j in 4:
				if j != i and Casts.lookalikes(c, four[j]):
					p.set_item_disabled(k, true)

func _venue(page: Control) -> void:
	_choice(page, Venue.KINDS.keys(), Venue.KINDS.values(), 2,
		func(): return settings.place,
		func(v): settings.place = v; _chose("place"), 104)

func _dance(page: Control) -> void:
	# In the game this will be the level and the song.
	_choice(page, range(Main.SEQUENCES.size()), Main.SEQUENCES.map(func(s):
			return s.substr(2).capitalize()), 2,
		func(): return settings.sequence,
		func(i): settings.sequence = i; _chose("sequence"), 84)
	var l := Label.new()
	page.add_child(l)
	var t := HSlider.new()
	t.name = "Tempo"
	t.min_value = Settings.SLOWEST
	t.max_value = Settings.FASTEST
	t.step = 2
	t.custom_minimum_size.y = 64
	page.add_child(t)
	updates.append(func():
		t.set_value_no_signal(settings.tempo)
		l.text = "Tempo: %d beats a minute" % settings.tempo)
	t.value_changed.connect(func(v): settings.tempo = int(v); _chose("tempo"))

func _display(page: Control) -> void:
	_switch(page, "Checkers under the dancers", func(): return settings.checkers,
		func(on): settings.checkers = on; _chose("square"))
	_switch(page, "Show the calls", func(): return settings.calls,
		func(on): settings.calls = on; _chose("display"))
	_switch(page, "Show the frame rate", func(): return settings.rate,
		func(on): settings.rate = on; _chose("display"))
	var l := Label.new()
	l.text = "Small view from above"
	page.add_child(l)
	_choice(page, Settings.INSETS.keys(), Settings.INSETS.values(), 3,
		func(): return settings.inset,
		func(v): settings.inset = v; _chose("display"))

# ---- Pieces

func _page(title: String) -> VBoxContainer:
	var m := MarginContainer.new()
	m.name = title
	for side in ["left", "right", "top", "bottom"]:
		m.add_theme_constant_override("margin_" + side, 12 if side == "top" else 4)
	tabs.add_child(m)
	var v := VBoxContainer.new()
	v.add_theme_constant_override("separation", 8)
	m.add_child(v)
	return v

func _switch(page: Control, text: String, now: Callable, choose: Callable) -> void:
	var c := CheckButton.new()
	c.name = text
	c.text = text
	c.custom_minimum_size.y = 64
	c.toggled.connect(func(on):
		if not updating:
			choose.call(on))
	updates.append(func(): c.set_pressed_no_signal(now.call()))
	page.add_child(c)

## One of several, all in view.
func _choice(page: Control, keys: Array, titles: Array, columns: int,
		now: Callable, choose: Callable, height := 64) -> void:
	var g := GridContainer.new()
	g.columns = columns
	g.add_theme_constant_override("h_separation", 8)
	g.add_theme_constant_override("v_separation", 8)
	page.add_child(g)
	var group := ButtonGroup.new()
	for i in keys.size():
		var b := Button.new()
		b.name = str(titles[i])
		b.text = titles[i]
		b.toggle_mode = true
		b.button_group = group
		b.custom_minimum_size.y = height
		b.size_flags_horizontal = Control.SIZE_EXPAND_FILL
		b.pressed.connect(func(): choose.call(keys[i]))
		updates.append(func(): b.set_pressed_no_signal(now.call() == keys[i]))
		g.add_child(b)

static func _box(c: Color, margin := 12) -> StyleBoxFlat:
	var s := StyleBoxFlat.new()
	s.bg_color = c
	s.set_corner_radius_all(12)
	s.set_content_margin_all(margin)
	return s

static func _theme() -> Theme:
	var t := Theme.new()
	t.default_font_size = 26
	t.set_stylebox("panel", "PanelContainer", _box(Color(PAPER, 0.94), 16))
	t.set_color("font_color", "Label", INK)
	for type in ["Button", "OptionButton", "CheckButton"]:
		var plain := PAPER.darkened(0.09)
		t.set_stylebox("normal", type, _box(plain))
		t.set_stylebox("hover", type, _box(plain.darkened(0.04)))
		t.set_stylebox("pressed", type, _box(INK if type == "Button" else plain))
		t.set_stylebox("hover_pressed", type, _box(INK if type == "Button" else plain))
		t.set_stylebox("disabled", type, _box(Color(plain, 0.5)))
		t.set_stylebox("focus", type, StyleBoxEmpty.new())
		for c in ["font_color", "font_hover_color", "font_focus_color"]:
			t.set_color(c, type, INK)
		for c in ["font_pressed_color", "font_hover_pressed_color"]:
			t.set_color(c, type, PAPER if type == "Button" else INK)
		t.set_color("font_disabled_color", type, Color(INK, 0.45))
	t.set_stylebox("panel", "TabContainer", StyleBoxEmpty.new())
	t.set_stylebox("tab_selected", "TabContainer", _box(INK, 16))
	t.set_stylebox("tab_unselected", "TabContainer", _box(Color(PAPER, 0), 16))
	t.set_stylebox("tab_hovered", "TabContainer", _box(PAPER.darkened(0.09), 16))
	t.set_stylebox("tab_focus", "TabContainer", StyleBoxEmpty.new())
	t.set_color("font_selected_color", "TabContainer", PAPER)
	t.set_color("font_unselected_color", "TabContainer", INK)
	t.set_color("font_hovered_color", "TabContainer", INK)
	for state in ["", "_disabled", "_mirrored", "_disabled_mirrored"]:
		t.set_icon("checked" + state, "CheckButton", _pill(68, 38, ACCENT, 30))
		t.set_icon("unchecked" + state, "CheckButton", _pill(68, 38, Color(INK, 0.35), 0))
	for icon in ["grabber", "grabber_highlight", "grabber_disabled"]:
		t.set_icon(icon, "HSlider", _pill(44, 44, ACCENT, -1))
	t.set_stylebox("slider", "HSlider", _box(Color(INK, 0.25), 5))
	for filled in ["grabber_area", "grabber_area_highlight"]:
		t.set_stylebox(filled, "HSlider", _box(ACCENT, 5))
	t.set_stylebox("panel", "PopupMenu", _box(PAPER, 12))
	t.set_stylebox("hover", "PopupMenu", _box(PAPER.darkened(0.12), 4))
	t.set_color("font_color", "PopupMenu", INK)
	t.set_color("font_hover_color", "PopupMenu", INK)
	t.set_color("font_disabled_color", "PopupMenu", Color(INK, 0.35))
	t.set_icon("radio_checked", "PopupMenu", _pill(20, 20, ACCENT, -1))
	t.set_icon("radio_unchecked", "PopupMenu", _pill(20, 20, Color(INK, 0), -1))
	t.set_icon("radio_unchecked_disabled", "PopupMenu", _pill(20, 20, Color(INK, 0), -1))
	t.set_constant("v_separation", "PopupMenu", 26)
	t.set_font_size("font_size", "PopupMenu", 26)
	return t

## A rounded bar, with a white knob whose left edge is at `knob` (none if < 0).
static func _pill(w: int, h: int, c: Color, knob: int) -> ImageTexture:
	var img := Image.create(w, h, false, Image.FORMAT_RGBA8)
	var r := h / 2.0
	for y in h:
		for x in w:
			var p := Vector2(x + 0.5, y + 0.5)
			var inside := r - p.distance_to(Vector2(clampf(p.x, r, w - r), r))
			var col := Color(c, c.a * clampf(inside + 0.5, 0, 1))
			if knob >= 0:
				var k := r - 4 - p.distance_to(Vector2(knob + r, r))
				col = col.blend(Color(1, 1, 1, clampf(k + 0.5, 0, 1)))
			img.set_pixel(x, y, col)
	return ImageTexture.create_from_image(img)
