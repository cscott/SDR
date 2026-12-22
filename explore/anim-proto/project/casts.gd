class_name Casts
extends RefCounted
## Who can dance.  A square is filled from a repertoire of COUPLES, not of
## single dancers: partners match in some way (both wear suits, or glasses, or
## green), each couple in its own, so the player can see who belongs together.
## In hard mode they are picked one by one, and don't match.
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
## To add a cast, add it to ALL; if its skeleton is new, write a rig for it.

const DARK := Color("3f3d45")

const ALL := {
	people = {
		title = "People",
		rig = preload("res://rig_kenney.gd"),
		path = "res://assets/kenney/character-%s.glb",
		cell = Vector2(1 / 8.0, 1 / 4.0),
		stance = 0.078,
		couples = [
			# Kenney's own pairs: the letters go together.  (Not a: female-a's
			# arms are one piece with her crutches, so she can't take hands.)
			{name = "Suits", color = Color("40414f"),
				boy = {model = "male-d"},
				girl = {model = "female-d"}},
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
	monsters = {
		title = "Monsters",
		rig = preload("res://rig_monster.gd"),
		path = "res://assets/quaternius/%s.gltf",
		cell = Vector2(1 / 32.0, 1 / 32.0),
		stance = 0.085,
		couples = [
			{name = "Red", color = Color("c93a33"),
				boy = {model = "Tribal"},
				girl = {model = "Demon"}},
			{name = "Green", color = Color("83b84a"),
				boy = {model = "Monkroose"},
				girl = {model = "Cactoro"}},
			{name = "Blue", color = Color("3f86cf"),
				boy = {model = "Birb"},
				girl = {model = "Fish"}},
			{name = "White", color = Color("eef2ef"),
				boy = {model = "Yeti"},
				girl = {model = "Bunny"}},
			{name = "Big hats", color = Color("e2913c"),
				boy = {model = "Cactoro"},
				girl = {model = "MushroomKing", paint = {[3, 10]: "couple"}}},
			{name = "Mohawks", color = Color("5c8f3a"),
				boy = {model = "Orc"},
				girl = {model = "Orc_Skull"}},
			{name = "Purple", color = Color("8a4aa3"),
				boy = {model = "Alien"},
				girl = {model = "Dino", paint = {[2, 6]: "couple"}}},
			{name = "Gold", color = Color("dfae2c"),
				boy = {model = "Frog"},
				girl = {model = "Monkroose", paint = {[2, 9]: "couple"}}},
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

static func _distinct(a: Dictionary, b: Dictionary) -> bool:
	for x in [a.boy.model, a.girl.model]:
		if x == b.boy.model or x == b.girl.model:
			return false
	var d := Vector3(a.color.r, a.color.g, a.color.b) - Vector3(b.color.r, b.color.g, b.color.b)
	return d.length() > 0.38

## Hard mode: four boys and four girls picked one by one, as they come: nothing
## painted or borrowed to match, and no couple from the repertoire together.
static func pick_strangers(cast: String, seed: int) -> Array:
	var boys: Array = []
	var girls: Array = []
	var pairs := {}
	for c in ALL[cast].couples:
		pairs[[c.boy.model, c.girl.model]] = true
		if not (c.boy.model in boys or c.boy.model in girls):
			boys.append(c.boy.model)
		if not (c.girl.model in boys or c.girl.model in girls):
			girls.append(c.girl.model)
	var rng := RandomNumberGenerator.new()
	rng.seed = seed
	var square: Array = []
	for _try in 200:
		_shuffle(boys, rng)
		_shuffle(girls, rng)
		square = []
		for i in 4:
			square.append({name = "", color = Color.GRAY,
				boy = {model = boys[i]}, girl = {model = girls[i]}})
		if range(4).all(func(i): return not pairs.has([boys[i], girls[i]])):
			break
	return square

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
