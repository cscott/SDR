class_name Casts
extends RefCounted
## Who can dance.  A square is filled from a repertoire of COUPLES, not of
## single dancers: partners match in some way (both wear suits, or glasses, or
## green), each couple in its own, so the player can see who belongs together.
## In hard mode dancers are picked from different couples, and don't match.
##
## A couple:
##   name     how they match
##   color    of the markers under them, and of anything painted "couple";
##            the player can change it
##   boy, girl:
##     model  the character
##     paint  {[column, row] of a swatch in its texture: a colour, or "couple"}
##     paint_head  the same for the head, where that is a mesh of its own
##            (Kenney's): faces and shirts share swatches
##     wear   {what: colour}; see AnimDancer.wear()
##     prop   what they carry in the pick-up game; see Prop.ITEMS
## To add a cast, add it to ALL; if its skeleton is new, write a rig for it.

const DARK := Color("3f3d45")
## For the checkers of random dancers, who have no colour of their own.
const PLAIN := [Color("d8463c"), Color("3f7fd0"), Color("e8b52c"), Color("4aa65a")]

const ALL := {
	people = {
		title = "People",
		rig = preload("res://rig_kenney.gd"),
		path = "res://assets/kenney/character-%s.glb",
		cell = Vector2(1 / 8.0, 1 / 4.0),
		stance = 0.078,
		label = 0.88,
		couples = [
			# Kenney's own pairs: the letters go together.  (Not a: female-a's
			# arms are one piece with her crutches, so she can't take hands.)
			{name = "Suits", color = Color("40414f"),
				boy = {model = "male-d"},
				girl = {model = "female-d", paint = {[1, 3]: Color("45454e")}}},
			{name = "In blue", color = Color("4a74d8"),
				boy = {model = "male-c"},
				girl = {model = "female-c"}},
			{name = "Lab coats", color = Color("f1f1f6"),
				boy = {model = "male-e"},
				girl = {model = "female-e"}},
			{name = "Red shirts", color = Color("e0483a"),
				boy = {model = "male-b", paint = {[7, 2]: "couple"}},
				girl = {model = "female-b", paint = {[0, 3]: "couple", [2, 1]: Color("5f73ca")},
					paint_head = {[0, 3]: "couple"}}},
			{name = "Green and braces", color = Color("3fa66a"),
				boy = {model = "male-f", paint = {[4, 2]: "couple"}},
				girl = {model = "female-f", paint = {[3, 3]: "couple", [0, 3]: Color("d67f58")}}},
			# Others
			{name = "Cowboy hats", color = Color("b0783f"),
				boy = {model = "male-a", paint = {[4, 2]: Color("e9d9b8")}, wear = {hat = "couple"}},
				girl = {model = "female-c", paint = {[0, 1]: Color("e9d9b8"), [7, 2]: Color("8a5a34")},
					paint_head = {[1, 3]: DARK}, wear = {hat = "couple"}}},
			{name = "Sunglasses", color = Color("44434d"),
				boy = {model = "male-b", paint = {[7, 2]: DARK}, wear = {sunglasses = null}},
				girl = {model = "female-f", wear = {sunglasses = null}}},
			{name = "Dark hair, purple", color = Color("9a63dc"),
				boy = {model = "male-a", paint = {[4, 2]: "couple"}},
				girl = {model = "female-e", paint = {[7, 3]: "couple", [2, 3]: Color("f4f4f8"), [0, 1]: Color("dba07c")}}},
			{name = "Bandanas", color = Color("e88a2c"),
				boy = {model = "male-d", paint = {[3, 3]: Color("5b6a8c"), [7, 2]: Color("5b6a8c")}, wear = {bandana = "couple"}},
				girl = {model = "female-b", paint = {[0, 3]: Color("8fa3c8"), [2, 1]: Color("5b6a8c")},
					paint_head = {[0, 3]: Color("8fa3c8")}, wear = {bandana = "couple"}}},
			{name = "Glasses", color = Color("35b0a7"),
				boy = {model = "male-a", paint = {[4, 2]: "couple"}},
				girl = {model = "female-d", paint = {[1, 3]: "couple"}, wear = {glasses = null}}},
		],
	},
	blocky = {
		title = "Blocky",
		rig = preload("res://rig_blocky.gd"),
		path = "res://assets/blocky/character-%s.glb",
		stance = 0.056,
		label = 0.90,
		couples = [
			{name = "Green", color = Color("45b07c"),
				boy = {model = "c"}, girl = {model = "f"}},
			{name = "Purple", color = Color("8a6be0"),
				boy = {model = "p"}, girl = {model = "e"}},
			{name = "Crash lab", color = Color("f0b63a"),
				boy = {model = "i"}, girl = {model = "d"}},
			{name = "In black", color = Color("44434d"),
				boy = {model = "q"}, girl = {model = "r"}},
			{name = "Robots", color = Color("a9adc6"),
				boy = {model = "g"}, girl = {model = "h"}},
			{name = "Teal", color = Color("1fc0a0"),
				boy = {model = "o"}, girl = {model = "n"}},
			{name = "Jeans", color = Color("5f7fd8"),
				boy = {model = "b"}, girl = {model = "f"}},
			{name = "Leather", color = Color("b0693a"),
				boy = {model = "k"}, girl = {model = "e"}},
			{name = "Night shift", color = Color("353f63"),
				boy = {model = "j"}, girl = {model = "l"}},
		],
	},
	monsters = {
		title = "Monsters",
		rig = preload("res://rig_monster.gd"),
		path = "res://assets/quaternius/%s.gltf",
		cell = Vector2(1 / 32.0, 1 / 32.0),
		stance = 0.085,
		label = 1.18,
		# The boy is the taller, or has something on his head or face.
		couples = [
			{name = "Red", color = Color("c93a33"),
				boy = {model = "Tribal", prop = "lantern"},
				girl = {model = "Demon", prop = "trident"}},
			{name = "Green", color = Color("83b84a"),
				boy = {model = "Cactoro", prop = "bucket"},
				girl = {model = "Monkroose", prop = "mushroom"}},
			{name = "Blue", color = Color("3f86cf"),
				boy = {model = "Fish", prop = "paddle"},
				girl = {model = "Birb", prop = "flag"}},
			{name = "White", color = Color("eef2ef"),
				boy = {model = "Bunny", prop = "carrot"},
				girl = {model = "Yeti", prop = "snowflake"}},
			{name = "Mohawks", color = Color("5c8f3a"),
				boy = {model = "Orc_Skull", prop = "pumpkin"},
				girl = {model = "Orc", prop = "weapon"}},
			{name = "Purple", color = Color("8a4aa3"),
				boy = {model = "Alien", prop = "cow"},
				girl = {model = "Dino", prop = "palm", paint = {[2, 6]: "couple"}}},
			{name = "Gold", color = Color("dfae2c"),
				boy = {model = "Monkroose", prop = "pickaxe", paint = {[2, 9]: "couple"}},
				girl = {model = "Frog", prop = "lily"}},
		],
	},
}

## Four couples who can't be mistaken for each other: nobody dances twice, and
## the colours differ.  `seed` 0 gives the first four.
static func pick_couples(cast: String, seed: int) -> Array:
	var all: Array = ALL[cast].couples.duplicate()
	if seed == 0:
		return all.slice(0, 4)
	var rng := RandomNumberGenerator.new()
	rng.seed = seed
	for _try in 200:
		_shuffle(all, rng)
		var square: Array = []
		for c in all:
			if square.all(func(o): return _distinct(c, o)):
				square.append(c)
			if square.size() == 4:
				return square
	return ALL[cast].couples.slice(0, 4)

static func named(cast: String, name: String) -> Dictionary:
	for c in ALL[cast].couples:
		if c.name == name:
			return c
	return {}

## Whether anyone in one couple looks the same as anyone in the other.
static func lookalikes(a: Dictionary, b: Dictionary) -> bool:
	for x in [a.boy, a.girl]:
		for y in [b.boy, b.girl]:
			if str(_dressed(x, a)) == str(_dressed(y, b)):
				return true
	return false

static func _distinct(a: Dictionary, b: Dictionary) -> bool:
	for x in [a.boy.model, a.girl.model]:
		if x == b.boy.model or x == b.girl.model:
			return false
	var d := Vector3(a.color.r, a.color.g, a.color.b) - Vector3(b.color.r, b.color.g, b.color.b)
	return d.length() > 0.38

## Hard mode: four boys and four girls picked one by one from all the couples,
## dressed as they are there.  No two look the same (one character may come
## twice, in different colours), and no couple stays together.
static func pick_strangers(cast: String, seed: int) -> Array:
	var all: Array = ALL[cast].couples.duplicate()
	var rng := RandomNumberGenerator.new()
	rng.seed = seed
	var square: Array = []
	for _try in 200:
		var boys := all.duplicate()
		var girls := all.duplicate()
		_shuffle(boys, rng)
		_shuffle(girls, rng)
		square = []
		var looks := {}
		var partners := false
		for i in 4:
			square.append({name = "", color = PLAIN[i],
				boy = _dressed(boys[i].boy, boys[i]), girl = _dressed(girls[i].girl, girls[i])})
			looks[str(square[i].boy)] = true
			looks[str(square[i].girl)] = true
			var pair := str(square[i].boy) + str(square[i].girl)
			partners = partners or all.any(func(c):
				return pair == str(_dressed(c.boy, c)) + str(_dressed(c.girl, c)))
		if looks.size() == 8 and not partners:
			break
	return square

## The same dancer, no longer in need of the couple's colour.
static func _dressed(who: Dictionary, couple: Dictionary) -> Dictionary:
	var d := who.duplicate(true)
	for part in ["paint", "paint_head", "wear"]:
		for k in d.get(part, {}):
			if d[part][k] is String:
				d[part][k] = couple.color
	return d

static func _shuffle(a: Array, rng: RandomNumberGenerator) -> void:
	for i in range(a.size() - 1, 0, -1):
		var j := rng.randi_range(0, i)
		var x = a[i]
		a[i] = a[j]
		a[j] = x

static func color_of(c, couple: Dictionary) -> Color:
	return couple.color if c is String else c

## A copy of the character's texture with some swatches repainted, keeping the
## shading in them.
static func paint(from: Texture2D, cast: String, who: Dictionary, couple: Dictionary, part := "paint") -> Texture2D:
	if not who.has(part):
		return from
	var img: Image = from.get_image()
	if img.is_compressed():
		img.decompress()
	img.clear_mipmaps()
	img.convert(Image.FORMAT_RGBA8)
	var cell: Vector2 = ALL[cast].cell * Vector2(img.get_size())
	for c in who[part]:
		var want := color_of(who[part][c], couple)
		var x0 := int(c[0] * cell.x)
		var y0 := int(c[1] * cell.y)
		var top := img.get_pixel(x0 + 2, y0 + 2).v
		for y in range(y0, y0 + int(cell.y)):
			for x in range(x0, x0 + int(cell.x)):
				var k := clampf(img.get_pixel(x, y).v / top, 0.6, 1.1)
				img.set_pixel(x, y, Color(want.r * k, want.g * k, want.b * k))
	img.generate_mipmaps()
	return ImageTexture.create_from_image(img)
