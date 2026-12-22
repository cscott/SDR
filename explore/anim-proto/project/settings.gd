class_name Settings
extends RefCounted
## What the player chooses before the dance.  Remembered between runs.

const FILE := "user://settings.cfg"
const SLOWEST := 80
const FASTEST := 140

var cast := "people"
## The four couples' names, in order.  Empty: whichever `mix` picks.
var couples: Array = []
## {name of couple: Color}, where the player has changed it.
var colors := {}
## Eight dancers who don't match, instead of couples.
var random := false
## Shuffles the couples, or the random dancers.
var mix := 0
var place := "hall"
var sequence := 0
var tempo := 120          # beats a minute
var checkers := true      # markers under the dancers
var inset := "dancers"    # the small view from above; see INSETS
var calls := true         # captions
var rate := false         # frames a second

const SAVED := ["cast", "couples", "colors", "random", "mix", "place", "sequence",
	"tempo", "checkers", "inset", "calls", "rate"]
## Checkers only is the easiest to read: the shape of the formation, and who is a
## boy and who a girl.
const INSETS := {off = "Off", dancers = "Dancers", checkers = "Checkers only"}

func save() -> void:
	var f := ConfigFile.new()
	for k in SAVED:
		f.set_value("settings", k, get(k))
	f.save(FILE)

func restore() -> void:
	var f := ConfigFile.new()
	if f.load(FILE) != OK:
		return
	for k in SAVED:
		var v = f.get_value("settings", k, get(k))
		if typeof(v) == typeof(get(k)):
			set(k, v)
	# the file may be from another version
	if not Casts.ALL.has(cast):
		cast = "people"
	if not Venue.KINDS.has(place):
		place = "hall"
	if not INSETS.has(inset):
		inset = "dancers"
	if couples.size() != 4 or couples.any(func(n): return Casts.named(cast, n).is_empty()):
		couples = []
	tempo = clampi(tempo, SLOWEST, FASTEST)

## The dancers these settings ask for.
func square() -> Array:
	if random:
		return Casts.pick_strangers(cast, mix)
	var four: Array = Casts.pick_couples(cast, mix) if couples.is_empty() \
		else couples.map(func(n): return Casts.named(cast, n))
	four = four.duplicate(true)
	for c in four:
		c.color = colors.get(c.name, c.color)
	return four

func shuffle() -> void:
	mix += 1
	couples = []

func choose_cast(c: String) -> void:
	cast = c
	couples = []
	mix = 1 if random else 0

func choose_couple(i: int, name: String) -> void:
	couples = square().map(func(c): return c.name)
	couples[i] = name

## Without their partners' checkers to go by, unless asked for.
func choose_random(on: bool) -> void:
	random = on
	checkers = not on
	if on and mix == 0:
		mix = 1
