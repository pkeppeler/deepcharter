"""Palettes, recipes and the layer operations that turn a recipe into a texture.

A palette maps colour names to "#rrggbb", or a ramp name to a list of them, dark to light ("steel.0" is the darkest). A recipe
names only palette colours, so a palette edit restyles every texture. Recipes and templates are JSON; a template's "$name" tokens
are replaced by the recipe's args. Every mistake (an unknown colour, op, template or argument, a pixel row of the wrong length) fails
loud and names the recipe.
"""
import json
import re
from dataclasses import dataclass
from math import ceil, isqrt, sqrt
from pathlib import Path
from typing import Callable

import ore_shapes
import pngio
from canvas import BAYER, CLEAR, Canvas, Colour, Rng, value_noise

# A texture is SIZE x SIZE pixels unless its recipe names another of SIZES ("size": 32, a 32x texture in a 16-unit model; 18, a
# mob effect icon, which the inventory and the HUD draw at 18 x 18 GUI pixels).
SIZE = 16
SIZES = (16, 18, 32)
KINDS = ("opaque", "cutout", "translucent")
# The directory beside each recipes directory that the source op reads hand-drawn PNGs from.
SOURCES = "sources"
_TOKEN = re.compile(r"\$([a-z_][a-z0-9_]*)")


class RecipeError(ValueError):
    pass


@dataclass(frozen=True)
class Palette:
    colours: dict[str, Colour]
    ramps: dict[str, tuple[str, ...]]

    @staticmethod
    def load(paths: list[Path]) -> "Palette":
        """The first file is the base; each later one replaces the names it lists, key by key (as the UI theme merges)."""
        merged: dict[str, object] = {}
        for path in paths:
            body = json.loads(path.read_text())
            if set(body) != {"description", "colours"}:
                raise RecipeError(f"{path}: a palette has exactly the keys description and colours, found {sorted(body)}")
            merged.update(body["colours"])
        colours: dict[str, Colour] = {}
        ramps: dict[str, tuple[str, ...]] = {}
        for name, value in merged.items():
            if isinstance(value, list):
                keys = tuple(f"{name}.{i}" for i in range(len(value)))
                ramps[name] = keys
                for key, hex_value in zip(keys, value):
                    colours[key] = _parse_hex(hex_value, key)
            else:
                colours[name] = _parse_hex(value, name)
        return Palette(colours, ramps)

    def colour(self, key: str, where: str) -> Colour:
        if key == "clear":
            return CLEAR
        if key not in self.colours:
            raise RecipeError(f"{where}: no colour {key!r} in the palette")
        return self.colours[key]

    def ramp(self, value: object, where: str) -> list[Colour]:
        """A ramp name ("steel", all its shades) or an explicit list of colour names."""
        if isinstance(value, str):
            if value not in self.ramps:
                raise RecipeError(f"{where}: no ramp {value!r} in the palette")
            return [self.colours[k] for k in self.ramps[value]]
        if isinstance(value, list) and value:
            return [self.colour(k, where) for k in value]
        raise RecipeError(f"{where}: a ramp is a ramp name or a non-empty list of colour names, got {value!r}")


def _parse_hex(value: object, name: str) -> Colour:
    if not isinstance(value, str) or not re.fullmatch(r"#[0-9a-fA-F]{6}", value):
        raise RecipeError(f"palette colour {name}: {value!r} is not #rrggbb")
    return int(value[1:3], 16), int(value[3:5], 16), int(value[5:7], 16), 255


@dataclass(frozen=True)
class Animation:
    frames: int
    frametime: int


@dataclass(frozen=True)
class Glow:
    """The texture is drawn at full light by a light_emission element. over is the texture it lies on as a glow layer, or None
    when it lies on none of its own (a shared glow layer, a lamp's lit glass): the reference sheet shows it over black."""

    over: str | None


@dataclass(frozen=True)
class Recipe:
    """One texture: its kind, its size, its layers, and optionally its animation and what it is the glow layer of. origin is the
    recipes directory it came from."""

    key: str
    kind: str
    size: int
    layers: tuple[dict, ...]
    animation: Animation | None
    glow: Glow | None
    origin: Path

    @property
    def sources(self) -> Path:
        """The directory its source op reads PNGs from: sources/ beside its recipes directory."""
        return self.origin.parent / SOURCES

    @property
    def frames(self) -> int:
        return self.animation.frames if self.animation else 1


class Book:
    """Every recipe and template, from one or more directories; a later directory replaces recipes and templates by name."""

    def __init__(self, palette: Palette, directories: list[Path]):
        self.palette = palette
        self.templates: dict[str, dict] = {}
        raw: dict[str, tuple[dict, Path]] = {}
        for directory in directories:
            seen_here: dict[str, Path] = {}
            for path in sorted(directory.glob("*.json")):
                body = json.loads(path.read_text())
                if not isinstance(body, dict) or set(body) - {"templates", "recipes"}:
                    raise RecipeError(f"{path}: a recipe file is an object with templates and/or recipes")
                for name, template in body.get("templates", {}).items():
                    self.templates[name] = template
                for key, recipe in body.get("recipes", {}).items():
                    if key in seen_here:
                        raise RecipeError(f"recipe {key} is in both {seen_here[key]} and {path}")
                    seen_here[key] = path
                    raw[key] = (recipe, directory)
        self.recipes: dict[str, Recipe] = {key: self._build(key, body, origin) for key, (body, origin) in sorted(raw.items())}
        self._cache: dict[str, list[Canvas]] = {}
        self._sources: dict[Path, list[Canvas]] = {}

    def _build(self, key: str, body: dict, origin: Path) -> Recipe:
        if "template" in body:
            if set(body) - {"template", "args"}:
                raise RecipeError(f"{key}: a templated recipe has only template and args, found {sorted(body)}")
            body = self.expand(body["template"], body.get("args", {}), key)
        allowed = {"kind", "size", "layers", "animation", "glow"}
        if set(body) - allowed or not {"kind", "layers"} <= set(body):
            raise RecipeError(f"{key}: a recipe has kind and layers, and may have size, animation and glow; found {sorted(body)}")
        if body["kind"] not in KINDS:
            raise RecipeError(f"{key}: kind {body['kind']!r} is not one of {KINDS}")
        size = body.get("size", SIZE)
        if size not in SIZES:
            raise RecipeError(f"{key}: size {size!r} is not one of {SIZES}")
        animation = None
        if "animation" in body:
            spec = body["animation"]
            if set(spec) != {"frames", "frametime"} or spec["frames"] < 2 or spec["frametime"] < 1:
                raise RecipeError(f"{key}: animation is {{frames >= 2, frametime >= 1}}, got {spec}")
            animation = Animation(spec["frames"], spec["frametime"])
        glow = None
        if "glow" in body:
            if set(body["glow"]) != {"over"}:
                raise RecipeError(f"{key}: glow is {{over: <texture> or null}}, got {body['glow']}")
            glow = Glow(body["glow"]["over"])
        return Recipe(key, body["kind"], size, tuple(body["layers"]), animation, glow, origin)

    def expand(self, name: str, args: dict, where: str) -> dict:
        if name not in self.templates:
            raise RecipeError(f"{where}: no template {name!r}")
        template = self.templates[name]
        params = set(template.get("params", []))
        if set(args) != params:
            raise RecipeError(f"{where}: template {name} takes {sorted(params)}, got {sorted(args)}")
        return _substitute(template["recipe"], args, f"{where} (template {name})")

    def render(self, key: str) -> list[Canvas]:
        """The frames of the texture, each its recipe's size square."""
        if key not in self._cache:
            if key not in self.recipes:
                raise RecipeError(f"no recipe {key!r}")
            recipe = self.recipes[key]
            frames = []
            for frame in range(recipe.frames):
                canvas = Canvas.blank(recipe.size, recipe.size)
                self.draw(canvas, recipe.layers, Context(self, key, frame))
                frames.append(canvas)
            _check_kind(recipe, frames)
            self._cache[key] = frames
        return self._cache[key]

    def source(self, path: Path, size: int, where: str) -> list[Canvas]:
        """The size x size frames of a committed source PNG, stacked top to bottom in the file as an animation is."""
        if path not in self._sources:
            if not path.is_file():
                raise RecipeError(f"{where}: no source PNG {path}")
            try:
                image = pngio.decode(path.read_bytes(), str(path))
            except ValueError as error:
                raise RecipeError(f"{where}: {error}") from error
            if image.width != size or image.height % size:
                raise RecipeError(f"{where}: {path} is {image.width} x {image.height}; a source is {size} wide and a whole number of "
                                  f"{size} x {size} frames")
            whole = Canvas.from_rgba(image)
            frames = []
            for top in range(0, image.height, size):
                frame = Canvas.blank(size, size)
                for y in range(size):
                    for x in range(size):
                        frame.put(x, y, whole.get(x, top + y))
                frames.append(frame)
            self._sources[path] = frames
        return self._sources[path]

    def image(self, key: str) -> Canvas:
        """The frames stacked top to bottom, as Minecraft reads an animated texture."""
        frames = self.render(key)
        size = self.recipes[key].size
        out = Canvas.blank(size, size * len(frames))
        for i, frame in enumerate(frames):
            out.paste(frame, 0, i * size)
        return out

    def draw(self, canvas: Canvas, layers, ctx: "Context") -> None:
        for index, layer in enumerate(layers):
            where = f"{ctx.key} layer {index}"
            if not isinstance(layer, dict) or "op" not in layer:
                raise RecipeError(f"{where}: a layer is an object with an op")
            op = layer["op"]
            if op not in OPS:
                raise RecipeError(f"{where}: unknown op {op!r}; ops are {sorted(OPS)}")
            OPS[op](canvas, layer, ctx.at(where))


def _substitute(value, args: dict, where: str):
    if isinstance(value, str):
        whole = _TOKEN.fullmatch(value)
        if whole:
            return _arg(args, whole.group(1), where)
        return _TOKEN.sub(lambda m: str(_arg(args, m.group(1), where)), value)
    if isinstance(value, list):
        return [_substitute(v, args, where) for v in value]
    if isinstance(value, dict):
        return {k: _substitute(v, args, where) for k, v in value.items()}
    return value


def _arg(args: dict, name: str, where: str):
    if name not in args:
        raise RecipeError(f"{where}: ${name} has no argument")
    return args[name]


def _check_kind(recipe: Recipe, frames: list[Canvas]) -> None:
    for i, frame in enumerate(frames):
        alphas = {p[3] for p in frame.data}
        if recipe.kind == "opaque" and alphas != {255}:
            raise RecipeError(f"{recipe.key} frame {i}: an opaque texture has a pixel that is not fully opaque")
        if recipe.kind == "cutout" and not alphas <= {0, 255}:
            raise RecipeError(f"{recipe.key} frame {i}: a cutout texture has a half-transparent pixel (it would render translucent)")


@dataclass(frozen=True)
class Context:
    book: Book
    key: str
    frame: int
    where: str = ""

    def at(self, where: str) -> "Context":
        return Context(self.book, self.key, self.frame, where)

    @property
    def size(self) -> int:
        """The width and height of the texture being drawn."""
        return self.book.recipes[self.key].size

    def colour(self, name: str) -> Colour:
        return self.book.palette.colour(name, self.where)

    def ramp(self, value) -> list[Colour]:
        return self.book.palette.ramp(value, self.where)

    def need(self, layer: dict, *names: str) -> None:
        missing = [n for n in names if n not in layer]
        if missing:
            raise RecipeError(f"{self.where}: op {layer['op']} needs {missing}")


def _rect(layer: dict, ctx: Context) -> tuple[int, int, int, int]:
    x, y, w, h = layer.get("rect", [0, 0, ctx.size, ctx.size])
    if w <= 0 or h <= 0:
        raise RecipeError(f"{ctx.where}: rect {layer['rect']} is empty")
    return x, y, w, h


def _cells(layer: dict, ctx: Context):
    x0, y0, w, h = _rect(layer, ctx)
    for y in range(y0, y0 + h):
        for x in range(x0, x0 + w):
            yield x, y


def op_fill(canvas: Canvas, layer: dict, ctx: Context) -> None:
    ctx.need(layer, "colour")
    colour = ctx.colour(layer["colour"])
    for x, y in _cells(layer, ctx):
        canvas.put(x, y, colour)


def op_noise(canvas: Canvas, layer: dict, ctx: Context) -> None:
    """Tiling value noise mapped onto a ramp, with optional ordered dither (0 to 1) between neighbouring shades."""
    ctx.need(layer, "ramp", "seed", "cell")
    ramp = ctx.ramp(layer["ramp"])
    size = ctx.size
    field = value_noise(size, layer["seed"], layer["cell"], layer.get("octaves", 2))
    dither = layer.get("dither", 0.0)
    lo, hi = layer.get("range", [0.0, 1.0])
    for x, y in _cells(layer, ctx):
        v = (field[y % size][x % size] - lo) / (hi - lo)
        v += (BAYER[y % 4][x % 4] / 16 - 0.5) * dither / len(ramp)
        canvas.put(x, y, ramp[max(0, min(len(ramp) - 1, int(v * len(ramp))))])


def op_speckle(canvas: Canvas, layer: dict, ctx: Context) -> None:
    """Single pixels of the given colours, scattered at the given density (share of pixels)."""
    ctx.need(layer, "colours", "density", "seed")
    colours = ctx.ramp(layer["colours"])
    rng = Rng(layer["seed"])
    for x, y in _cells(layer, ctx):
        roll = rng.unit()
        pick = rng.below(len(colours))
        if roll < layer["density"]:
            canvas.over(x, y, colours[pick])


def op_rect(canvas: Canvas, layer: dict, ctx: Context) -> None:
    """A rectangle's outline (outline: true) or its fill."""
    ctx.need(layer, "rect", "colour")
    colour = ctx.colour(layer["colour"])
    x0, y0, w, h = _rect(layer, ctx)
    for x, y in _cells(layer, ctx):
        if not layer.get("outline") or x in (x0, x0 + w - 1) or y in (y0, y0 + h - 1):
            canvas.over(x, y, colour)


def op_bevel(canvas: Canvas, layer: dict, ctx: Context) -> None:
    """A raised (or, with inset: true, sunken) edge: light on the top and left, dark on the bottom and right."""
    ctx.need(layer, "rect", "light", "dark")
    light, dark = ctx.colour(layer["light"]), ctx.colour(layer["dark"])
    if layer.get("inset"):
        light, dark = dark, light
    x0, y0, w, h = _rect(layer, ctx)
    for x in range(x0, x0 + w):
        canvas.over(x, y0, light)
        canvas.over(x, y0 + h - 1, dark)
    for y in range(y0 + 1, y0 + h - 1):
        canvas.over(x0, y, light)
        canvas.over(x0 + w - 1, y, dark)


def op_rivets(canvas: Canvas, layer: dict, ctx: Context) -> None:
    """2 x 2 rivet heads lit from the top left: light, two mid pixels, a dark shadow; rust (optional) stains below each."""
    ctx.need(layer, "at", "ramp")
    dark, mid, light = ctx.ramp(layer["ramp"])
    rust = ctx.colour(layer["rust"]) if "rust" in layer else None
    for x, y in layer["at"]:
        canvas.over(x, y, light)
        canvas.over(x + 1, y, mid)
        canvas.over(x, y + 1, mid)
        canvas.over(x + 1, y + 1, dark)
        if rust:
            canvas.over(x + 1, y + 2, rust)


def op_pixels(canvas: Canvas, layer: dict, ctx: Context) -> None:
    """Hand-drawn pixels: rows of characters, each a key of the legend ("." and " " leave the pixel as it is). With scale n, each
    character is an n x n block, so 16x art can be drawn into a 32x texture."""
    ctx.need(layer, "rows", "legend")
    ox, oy = layer.get("at", [0, 0])
    scale = layer.get("scale", 1)
    legend = {ch: ctx.colour(name) for ch, name in layer["legend"].items()}
    for dy, row in enumerate(layer["rows"]):
        if len(row) * scale > ctx.size:
            raise RecipeError(f"{ctx.where}: pixel row {dy} is {len(row) * scale} wide, more than {ctx.size}")
        for dx, ch in enumerate(row):
            if ch in ". ":
                continue
            if ch not in legend:
                raise RecipeError(f"{ctx.where}: pixel row {dy} uses {ch!r}, which the legend does not name")
            for sy in range(scale):
                for sx in range(scale):
                    canvas.put(ox + dx * scale + sx, oy + dy * scale + sy, legend[ch])


def op_stripes(canvas: Canvas, layer: dict, ctx: Context) -> None:
    """Diagonal bands (hazard stripes). The pattern is in texture space, so it runs on across neighbouring blocks."""
    ctx.need(layer, "colours", "period")
    colours = ctx.ramp(layer["colours"])
    period = layer["period"]
    band = period // len(colours)
    slope = -1 if layer.get("direction", "/") == "/" else 1
    for x, y in _cells(layer, ctx):
        canvas.over(x, y, colours[((x + slope * y) % period) // band % len(colours)])


def op_ore(canvas: Canvas, layer: dict, ctx: Context) -> None:
    """Mineral nodules: each a small seeded shape, shaded from a dark rim to a lit core, with one glint pixel at the top left. With margin,
    a nodule keeps that many pixels off the tile edge instead of wrapping round it, so no nodule is cut by the seam."""
    ctx.need(layer, "seed", "count", "ramp")
    rim, dark, mid, light, glint = ctx.ramp(layer["ramp"])
    rng = Rng(layer["seed"])
    size = ctx.size
    shapes = [NODULES[name] for name in layer.get("shapes", sorted(NODULES))]
    margin = layer.get("margin", 0)
    taken: set[tuple[int, int]] = set()
    placed = 0
    for _ in range(layer["count"] * 40):
        if placed == layer["count"]:
            break
        shape = shapes[rng.below(len(shapes))]
        ox, oy = rng.below(size), rng.below(size)
        cells = {((ox + dx) % size, (oy + dy) % size) for dy, row in enumerate(shape) for dx, ch in enumerate(row) if ch != "."}
        halo = {((x + ex) % size, (y + ey) % size) for x, y in cells for ex in (-1, 0, 1) for ey in (-1, 0, 1)}
        if halo & taken:
            continue
        reach = [(ox + dx, oy + dy) for dy, row in enumerate(shape) for dx, ch in enumerate(row) if ch != "."]
        if margin and not all(margin <= x < size - margin and margin <= y < size - margin for x, y in reach):
            continue
        taken |= halo
        placed += 1
        for dy, row in enumerate(shape):
            for dx, ch in enumerate(row):
                if ch != ".":
                    canvas.put((ox + dx) % size, (oy + dy) % size, {"r": rim, "d": dark, "m": mid, "l": light, "g": glint}[ch])
    if placed < layer["count"]:
        raise RecipeError(f"{ctx.where}: only {placed} of {layer['count']} nodules fit; lower the count or change the seed")


def op_cluster(canvas: Canvas, layer: dict, ctx: Context) -> None:
    """Mineral clumps that read at a glance. A clump is lumps lumps of radius pixels round a centre: domed nuggets, or with
    "crystal": true, faceted prisms on axes near one of AXES. Its height field, lit from the top left, picks a shade of the ramp's
    rim, dark, mid and light (depth steepens it); its glints brightest pixels take glint. The rock just below and right of a clump
    takes shadow, so it stands proud of the face. A clump keeps margin pixels inside the tile, so an ore beside rock shows no cut
    edge, and a pixel apart from the next. Each clump sends veins threads of dark and mid, up to vein pixels long, out into the rock;
    a thread may run off the tile edge, and stops there. A socket, a list of [colour, share] rings out from the clump, sinks it in the
    rock: ring k is the rock k pixels out, and a share (0 to 1) of its pixels, in an ordered dither, take its colour, so a ring
    fades as its share falls. A socket keeps the margin too, so its shadow and rings never reach the tile's edge; two clumps' sockets
    may meet, but neither covers a clump."""
    ctx.need(layer, "seed", "count", "radius", "lumps", "ramp", "shadow")
    shades = ctx.ramp(layer["ramp"])
    if len(shades) != 5:
        raise RecipeError(f"{ctx.where}: a cluster ramp has 5 shades (rim, dark, mid, light, glint), got {len(shades)}")
    rim, dark, mid, light, glint = shades
    shadow = ctx.colour(layer["shadow"])
    socket = [(ctx.colour(name), share) for name, share in layer.get("socket", [])]
    rng = Rng(layer["seed"])
    size = ctx.size
    margin = layer.get("margin", 1)
    taken: set[tuple[int, int]] = set()
    clumps: list[tuple[dict[tuple[int, int], float], list[set[tuple[int, int]]]]] = []
    for _ in range(layer["count"] * 60):
        if len(clumps) == layer["count"]:
            break
        height = _clump(layer, rng, size, margin + len(socket))
        if not height:
            continue
        rings = _rings(height, len(socket))
        if not all(margin <= x < size - margin and margin <= y < size - margin for x, y in set(height).union(*rings)):
            continue
        cast = {(x + dx, y + dy) for x, y in height for dx, dy in ((1, 0), (0, 1), (1, 1))} - set(height)
        if any(not (0 <= x < size and 0 <= y < size) for x, y in cast):
            continue
        reach = set(height) | cast
        if {(x + dx, y + dy) for x, y in reach for dx in (-1, 0, 1) for dy in (-1, 0, 1)} & taken:
            continue
        taken |= reach
        clumps.append((height, rings))
    if len(clumps) < layer["count"]:
        raise RecipeError(f"{ctx.where}: only {len(clumps)} of {layer['count']} clumps fit; lower the count or radius, or change the seed")
    for k in reversed(range(len(socket))):
        colour, share = socket[k]
        for _, rings in clumps:
            for x, y in rings[k]:
                if BAYER[y % 4][x % 4] / 16 < share:
                    canvas.put(x, y, colour)
    for height, _ in clumps:
        for x, y in height:
            for dx, dy in ((1, 0), (0, 1), (1, 1)):
                if (x + dx, y + dy) not in height:
                    canvas.put(x + dx, y + dy, shadow)
    for height, _ in clumps:
        _veins(canvas, layer, rng, size, height, (dark, mid))
    depth = layer.get("depth", 1.5)
    for height, _ in clumps:
        lit: dict[tuple[int, int], float] = {}
        for (x, y), h in height.items():
            gx = height.get((x + 1, y), 0.0) - height.get((x - 1, y), 0.0)
            gy = height.get((x, y + 1), 0.0) - height.get((x, y - 1), 0.0)
            nx, ny = -gx * depth, -gy * depth
            lit[(x, y)] = (nx * LIGHT[0] + ny * LIGHT[1] + LIGHT[2]) / sqrt(nx * nx + ny * ny + 1) + 0.25 * h
        for (x, y), value in lit.items():
            below_right = (x + 1, y) not in height or (x, y + 1) not in height
            above_left = (x - 1, y) not in height or (x, y - 1) not in height
            if below_right and not above_left:
                colour = rim
            elif value < 0.45:
                colour = dark
            elif value < 0.8 or below_right:
                colour = mid
            else:
                colour = light
            canvas.put(x, y, colour)
        for x, y in sorted(lit, key=lambda p: (-lit[p], p[1], p[0]))[:layer.get("glints", 1)]:
            canvas.put(x, y, glint)


def _clump(layer: dict, rng: Rng, size: int, margin: int) -> dict[tuple[int, int], float]:
    """The height (0 to 1) of every pixel a clump covers, from its lumps; a pixel is covered where a lump's height is above 0. Its
    centre is at least margin plus its radius in from each edge."""
    lo, hi = layer["radius"]
    radius = lo + (hi - lo) * rng.unit()
    if radius <= 0:
        raise RecipeError(f"a clump's radius must be above 0, got {radius}")
    span = size - 2 * (margin + radius)
    cx, cy = size / 2 + (rng.unit() - 0.5) * span, size / 2 + (rng.unit() - 0.5) * span
    crystal = layer.get("crystal", False)
    axis = rng.below(len(AXES))
    lumps = []
    for i in range(layer["lumps"]):
        ox = cx if i == 0 else cx + (1.4 * rng.unit() - 0.7) * radius
        oy = cy if i == 0 else cy + (1.4 * rng.unit() - 0.7) * radius
        lumps.append((ox, oy, radius * (0.55 + 0.45 * rng.unit()), AXES[(axis + rng.below(3) - 1) % len(AXES)]))
    reach = int(hi * 3) + 2
    height: dict[tuple[int, int], float] = {}
    for y in range(int(cy) - reach, int(cy) + reach + 1):
        for x in range(int(cx) - reach, int(cx) + reach + 1):
            px, py = x + 0.5, y + 0.5
            best = 0.0
            for ox, oy, r, (ax, ay) in lumps:
                dx, dy = px - ox, py - oy
                if crystal:
                    along, across = abs(dx * ax + dy * ay), abs(dy * ax - dx * ay)
                    width, length = 0.5 * r, 1.6 * r
                    h = min(1 - across / width, (length - along) / width) if across < width and along < length else 0.0
                else:
                    if abs(dx) >= r or abs(dy) >= r:
                        continue
                    d2 = (dx * dx + dy * dy) / (r * r)
                    h = sqrt(1 - d2) if d2 < 1 else 0.0
                if h > best:
                    best = h
            if best > 0:
                height[(x, y)] = min(best, 1.0)
    return height


def _rings(height: dict[tuple[int, int], float], count: int) -> list[set[tuple[int, int]]]:
    """The pixels round a clump, ring by ring: ring k (from 1) is every pixel whose nearest clump pixel is more than k - 1 and at
    most k away, so ring 1 is the clump's side neighbours, its corners fall in ring 2, and the rings are round, not square."""
    rings: list[set[tuple[int, int]]] = [set() for _ in range(count)]
    reach = [(dx, dy, dx * dx + dy * dy) for dx in range(-count, count + 1) for dy in range(-count, count + 1) if dx * dx + dy * dy <= count * count]
    nearest: dict[tuple[int, int], int] = {}
    for hx, hy in height:
        for dx, dy, d2 in reach:
            spot = (hx + dx, hy + dy)
            if spot not in height and nearest.get(spot, d2 + 1) > d2:
                nearest[spot] = d2
    for spot, d2 in nearest.items():
        rings[ceil(sqrt(d2)) - 1].add(spot)
    return rings


def _veins(canvas: Canvas, layer: dict, rng: Rng, size: int, height: dict[tuple[int, int], float], colours: tuple[Colour, Colour]) -> None:
    """Threads that wander out of a clump, a step at a time, turning now and then; one stops at the tile edge."""
    start = sorted(height)
    length = layer.get("vein", 4)
    for _ in range(layer.get("veins", 0)):
        x, y = start[rng.below(len(start))]
        heading = rng.below(8)
        drawn = 0
        for _ in range(length * 3):
            if drawn == length:
                break
            turn = rng.below(4)
            heading = (heading + (1 if turn == 0 else -1 if turn == 1 else 0)) % 8
            dx, dy = HEADINGS[heading]
            x, y = x + dx, y + dy
            if not (0 <= x < size and 0 <= y < size):
                break
            if (x, y) in height:
                continue
            canvas.put(x, y, colours[drawn % 2])
            drawn += 1


def op_seams(canvas: Canvas, layer: dict, ctx: Context) -> None:
    """Mineral seams that follow the grain of a rock: count threads that cross the tile from its left edge to its right, each
    column a step up or down at the chance wander (never two columns running, so a thread runs level and steps, as a grain does), so
    they run off both edges. thickness is [thread, swell]: a thread is that many pixels thick, tapering to one pixel in the TAPER
    columns at each edge, and swells times it swells to the swell thickness over 2 * swell - 1 columns, away from the edges. Lit from
    the top, a 1-pixel thread is dark, 2 pixels are mid over dark, 3 are light, mid and dark; anything thicker than one pixel casts
    shadow on the rock under it, and its glints top pixels nearest a swell's middle take glint. Threads keep apart rows apart, and
    off the top and bottom edges with their shadows, so only their thin ends reach the tile's edge."""
    ctx.need(layer, "seed", "count", "ramp", "shadow", "thickness", "swells", "wander")
    shades = ctx.ramp(layer["ramp"])
    if len(shades) != 5:
        raise RecipeError(f"{ctx.where}: a seams ramp has 5 shades (rim, dark, mid, light, glint), got {len(shades)}")
    _, dark, mid, light, glint = shades
    lit = {1: (dark,), 2: (mid, dark), 3: (light, mid, dark)}
    shadow = ctx.colour(layer["shadow"])
    rng = Rng(layer["seed"])
    size = ctx.size
    (thread, swell), reach = layer["thickness"], layer.get("swell", 3)
    apart = layer.get("apart", 4)
    edge = max(reach, TAPER) + 1
    if not 1 <= thread <= swell <= 3 or size - 2 * edge < 1:
        raise RecipeError(f"{ctx.where}: thickness is [thread, swell], 1 <= thread <= swell <= 3, with room for a swell of {reach} "
                          f"away from the edges; got {layer['thickness']}")
    lines: list[list[int]] = []
    for _ in range(layer["count"] * 60):
        if len(lines) == layer["count"]:
            break
        y = 2 + rng.below(size - 5)
        line = []
        stepped = False
        for x in range(size):
            if x and not stepped and rng.unit() < layer["wander"]:
                step = 1 if rng.below(2) else -1
                y += step if 2 <= y + step < size - 3 else -step
                stepped = True
            else:
                stepped = False
            line.append(y)
        if all(abs(a - b) >= apart for other in lines for a, b in zip(line, other)):
            lines.append(line)
    if len(lines) < layer["count"]:
        raise RecipeError(f"{ctx.where}: only {len(lines)} of {layer['count']} seams fit; lower the count or apart, or change the seed")
    for line in lines:
        middles = [edge + rng.below(size - 2 * edge) for _ in range(layer["swells"])]
        swollen: list[tuple[int, int]] = []
        for x, y in enumerate(line):
            bulge = max(0.0, max(1 - abs(x - m) / reach for m in middles)) if middles else 0.0
            thick = 1 if min(x, size - 1 - x) < TAPER else thread + round((swell - thread) * bulge)
            top = y - (thick - 1) // 2
            for row, colour in zip(range(top, top + thick), lit[thick]):
                canvas.put(x, row, colour)
            if thick > 1:
                canvas.put(x, top + thick, shadow)
            if thick == swell > thread:
                swollen.append((x, top))
        nearest = sorted(swollen, key=lambda p: (min(abs(p[0] - m) for m in middles), p[0]))
        for x, y in nearest[:layer.get("glints", 1)]:
            canvas.put(x, y, glint)


# The columns at each edge of the tile where a seam is one pixel thick, so where it runs off the face it is a thin line.
TAPER = 2
# The unit directions a crystal's long axis lies near: 30 to 150 degrees, as literals so that every Python draws the same pixels.
AXES = ((0.866025, 0.5), (0.707107, 0.707107), (0.5, 0.866025), (-0.5, 0.866025), (-0.707107, 0.707107), (-0.866025, 0.5))
# Where the light comes from: the top left and in front of the face, (x, y down, z out), normalised.
LIGHT = (-0.57735, -0.57735, 0.57735)
# The eight steps of a vein, round the compass.
HEADINGS = ((1, 0), (1, 1), (0, 1), (-1, 1), (-1, 0), (-1, -1), (0, -1), (1, -1))


# Nodule shapes: r rim (the shadow side), d dark, m mid, l light, g glint. Drawn lit from the top left.
NODULES = {
    "nugget": [".gl.", "glmd", "lmmd", ".ddr"],
    "chunk": ["glm", "lmd", "mdr"],
    "pebble": ["gl.", "lmd", ".dr"],
    "knot": [".gl.", "lmmd", ".mdr", "..r."],
    "shard": ["..gl", ".lmd", "lmd.", "dr.."],
    "vein": ["gl...", ".lmm.", "..mdr"],
    "seam": ["glm.", ".mdr"],
    "chip": ["gm", "mr"],
    "fleck": ["g", "r"],
}


def op_fibres(canvas: Canvas, layer: dict, ctx: Context) -> None:
    """Fibres that run down a stem: every column draws its own runs of ramp shades from the top of the tile to the bottom, the runs
    wrap round, and a column's base shade follows its neighbours', so the texture streaks along its length and tiles on both axes.
    Breaks are the number of changes a column makes down the tile, and spread how many shades a run may stray from the column's base."""
    ctx.need(layer, "ramp", "seed", "breaks", "spread")
    ramp = ctx.ramp(layer["ramp"])
    size = ctx.size
    rng = Rng(layer["seed"])
    raw = [rng.below(len(ramp)) for _ in range(size)]
    base = [(raw[x - 1] + 2 * raw[x] + raw[(x + 1) % size]) // 4 for x in range(size)]
    x0, y0, w, h = _rect(layer, ctx)
    for x in range(x0, x0 + w):
        cuts = sorted({rng.below(size) for _ in range(layer["breaks"])})
        shades = [min(len(ramp) - 1, max(0, base[x % size] + rng.below(2 * layer["spread"] + 1) - layer["spread"])) for _ in cuts]
        for y in range(y0, y0 + h):
            run = max((i for i, cut in enumerate(cuts) if cut <= y % size), default=len(cuts) - 1)
            canvas.put(x, y, ramp[shades[run]])


def op_rings(canvas: Canvas, layer: dict, ctx: Context) -> None:
    """The cut end of a stem: bands of colour out from the middle of the tile. Each band is [radius, colour], the radius in half
    pixels, and a pixel takes the first band whose radius it is inside. Jitter moves each pixel's radius by up to that many half
    pixels, from a hash of its place, so the rings are ragged. Whole numbers only, so every machine draws the same pixels."""
    ctx.need(layer, "bands", "seed", "jitter")
    size = ctx.size
    bands = [(radius, ctx.colour(name)) for radius, name in layer["bands"]]
    for x, y in _cells(layer, ctx):
        dx, dy = 2 * x + 1 - size, 2 * y + 1 - size
        hashed = ((x * 73856093) ^ (y * 19349663) ^ (layer["seed"] * 83492791)) % (2 * layer["jitter"] + 1)
        reach = isqrt(dx * dx + dy * dy) + hashed - layer["jitter"]
        for radius, colour in bands:
            if reach <= radius:
                canvas.put(x, y, colour)
                break


def op_strata(canvas: Canvas, layer: dict, ctx: Context) -> None:
    """Horizontal rock beds: bands of the given ramp shades and thicknesses (summing to the texture size, so they tile), whose edges
    wobble up and down by up to wobble pixels along a tiling seeded curve (seeded by curve, default seed), so textures sharing beds and
    curve have their band edges on the same rows."""
    ctx.need(layer, "beds", "seed", "wobble")
    size = ctx.size
    beds = [(ctx.colour(name), thickness) for name, thickness in layer["beds"]]
    if sum(t for _, t in beds) != size:
        raise RecipeError(f"{ctx.where}: strata beds are {sum(t for _, t in beds)} thick, not {size}")
    rows = [colour for colour, thickness in beds for _ in range(thickness)]
    curve = value_noise(size, layer.get("curve", layer["seed"]), 4 * size // SIZE, 1)[0]
    for x, y in _cells(layer, ctx):
        shift = round((curve[x] - 0.5) * 2 * layer["wobble"])
        canvas.put(x, y, rows[(y + shift) % size])


def op_cracks(canvas: Canvas, layer: dict, ctx: Context) -> None:
    """Thin random-walk cracks, each with an optional lit lip one pixel above."""
    ctx.need(layer, "colour", "seed", "count", "length")
    colour = ctx.colour(layer["colour"])
    lip = ctx.colour(layer["lip"]) if "lip" in layer else None
    rng = Rng(layer["seed"])
    size = ctx.size
    for _ in range(layer["count"]):
        x, y = rng.below(size), rng.below(size)
        dx = 1 if rng.below(2) else -1
        for _ in range(layer["length"]):
            canvas.put(x % size, y % size, colour)
            if lip:
                canvas.put(x % size, (y - 1) % size, lip)
            if rng.below(3) == 0:
                y += 1 if rng.below(2) else -1
            else:
                x += dx


def op_grime(canvas: Canvas, layer: dict, ctx: Context) -> None:
    """Dust settled against the bottom of a surface: a pixel's chance rises from 0 at the top row of rect to density at the bottom."""
    ctx.need(layer, "colours", "density", "seed")
    colours = ctx.ramp(layer["colours"])
    rng = Rng(layer["seed"])
    _, y0, _, h = _rect(layer, ctx)
    for x, y in _cells(layer, ctx):
        roll, pick = rng.unit(), rng.below(len(colours))
        if roll < layer["density"] * (y - y0 + 1) / h:
            canvas.over(x, y, colours[pick])


def op_tint(canvas: Canvas, layer: dict, ctx: Context) -> None:
    """Blends a colour over the opaque pixels of rect at alpha (0 to 255); the result stays opaque."""
    ctx.need(layer, "colour", "alpha")
    r, g, b, _ = ctx.colour(layer["colour"])
    for x, y in _cells(layer, ctx):
        if canvas.get(x, y)[3]:
            canvas.over(x, y, (r, g, b, layer["alpha"]))


def op_include(canvas: Canvas, layer: dict, ctx: Context) -> None:
    """Composites another recipe's texture (its frame of the same number, or its last) at this point of the stack. Both are the same
    size: an include does not scale, so a 16x recipe in a 32x one fails rather than filling a quarter of it."""
    ctx.need(layer, "recipe")
    frames = ctx.book.render(layer["recipe"])
    size = frames[0].width
    if size != ctx.size:
        raise RecipeError(f"{ctx.where}: {layer['recipe']} is {size} x {size} and this texture {ctx.size} x {ctx.size}; an include does not "
                          "scale, so give both recipes the same size")
    canvas.paste(frames[min(ctx.frame, len(frames) - 1)], 0, 0)


def op_replace(canvas: Canvas, layer: dict, ctx: Context) -> None:
    """Every pixel of one colour becomes another (within rect)."""
    ctx.need(layer, "from", "to")
    source, target = ctx.colour(layer["from"]), ctx.colour(layer["to"])
    for x, y in _cells(layer, ctx):
        if canvas.get(x, y) == source:
            canvas.put(x, y, target)


def op_outline(canvas: Canvas, layer: dict, ctx: Context) -> None:
    """Gives a sprite a one-pixel edge: every clear pixel next to an opaque one (4-neighbour) takes the colour."""
    ctx.need(layer, "colour")
    colour = ctx.colour(layer["colour"])
    edge = [(x, y) for y in range(ctx.size) for x in range(ctx.size) if canvas.get(x, y)[3] == 0
            and any(canvas.inside(x + dx, y + dy) and canvas.get(x + dx, y + dy)[3] for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)))]
    for x, y in edge:
        canvas.put(x, y, colour)


def op_masked(canvas: Canvas, layer: dict, ctx: Context) -> None:
    """Draws the sub-layers on a clear canvas and keeps only the pixels the mask selects."""
    ctx.need(layer, "mask", "layers")
    inner = Canvas.blank(ctx.size, ctx.size)
    ctx.book.draw(inner, layer["layers"], ctx)
    test = _mask(layer["mask"], ctx)
    canvas.paste(inner, 0, 0, test)


def _mask(spec: dict, ctx: Context) -> Callable[[int, int], bool]:
    """edges ("tblr" letters, width), corners ("tl tr bl br", size), or any (a list of masks)."""
    if "any" in spec:
        parts = [_mask(s, ctx) for s in spec["any"]]
        return lambda x, y: any(p(x, y) for p in parts)
    n = ctx.size
    if "edges" in spec:
        sides, w = spec["edges"], spec["width"]
        return lambda x, y: ("t" in sides and y < w) or ("b" in sides and y >= n - w) or ("l" in sides and x < w) or ("r" in sides and x >= n - w)
    if "corners" in spec:
        corners, s = spec["corners"].split(), spec["size"]
        return lambda x, y: (("tl" in corners and x < s and y < s) or ("tr" in corners and x >= n - s and y < s)
                             or ("bl" in corners and x < s and y >= n - s) or ("br" in corners and x >= n - s and y >= n - s))
    raise RecipeError(f"{ctx.where}: unknown mask {spec}")


def op_template(canvas: Canvas, layer: dict, ctx: Context) -> None:
    """The layers of a template, with its args, drawn at this point of the stack."""
    ctx.need(layer, "name")
    body = ctx.book.expand(layer["name"], layer.get("args", {}), ctx.where)
    ctx.book.draw(canvas, body["layers"], ctx)


def op_scan(canvas: Canvas, layer: dict, ctx: Context) -> None:
    """A band of rows that moves down rect by step rows a frame, recolouring only the pixels of the over colours (a CRT's scan)."""
    ctx.need(layer, "rect", "colour", "rows", "step", "over")
    colour = ctx.colour(layer["colour"])
    over = {ctx.colour(name) for name in layer["over"]}
    x0, y0, w, h = _rect(layer, ctx)
    top = (ctx.frame * layer["step"]) % h
    for row in range(layer["rows"]):
        y = y0 + (top + row) % h
        for x in range(x0, x0 + w):
            if canvas.get(x, y) in over:
                canvas.put(x, y, colour)


def op_source(canvas: Canvas, layer: dict, ctx: Context) -> None:
    """A committed PNG, drawn or curated by hand, composited at this point of the stack. file is its path under the sources
    directory beside the recipe's own recipes directory. A one-frame source serves every frame; an animated one has as many frames
    as the recipe. The texture still follows its kind, so a half-transparent pixel in a cutout source fails the build."""
    ctx.need(layer, "file")
    recipe = ctx.book.recipes[ctx.key]
    frames = ctx.book.source(recipe.sources / layer["file"], recipe.size, ctx.where)
    if len(frames) not in (1, recipe.frames):
        raise RecipeError(f"{ctx.where}: source {layer['file']} has {len(frames)} frames, the recipe {recipe.frames}")
    canvas.paste(frames[ctx.frame if len(frames) > 1 else 0], 0, 0)


def op_halo(canvas: Canvas, layer: dict, ctx: Context) -> None:
    """A soft round glow centred on the texture: the colour at "alpha" (0 to 255) in the middle, fading to clear at "radius" pixels
    (default half the texture) along (1 - d / radius) ** power (default 2). For a translucent texture."""
    ctx.need(layer, "colour", "alpha")
    r, g, b, _ = ctx.colour(layer["colour"])
    peak = layer["alpha"]
    if not 0 < peak <= 255:
        raise RecipeError(f"{ctx.where}: halo alpha {peak} is not in 1 to 255")
    radius = layer.get("radius", ctx.size / 2)
    power = layer.get("power", 2)
    if radius <= 0 or power <= 0:
        raise RecipeError(f"{ctx.where}: halo radius and power must be above 0")
    mid = (ctx.size - 1) / 2
    for x, y in _cells(layer, ctx):
        d = sqrt((x - mid) ** 2 + (y - mid) ** 2)
        if d < radius:
            canvas.over(x, y, (r, g, b, round(peak * (1 - d / radius) ** power)))


def op_trace(canvas: Canvas, layer: dict, ctx: Context) -> None:
    """Follows another texture's pixels of one colour: every pixel within radius steps (up, down, left, right) of one takes a colour from the
    ramp, picked at random. The reach wraps at the texture's edges, so a line that runs on across a block's edge widens across it too. A glow or a
    widening of a drawn line (a rock's joints) is traced from the texture it follows, never drawn again by hand."""
    ctx.need(layer, "recipe", "of", "radius", "colours", "seed")
    frames = ctx.book.render(layer["recipe"])
    source = frames[min(ctx.frame, len(frames) - 1)]
    size = ctx.size
    if source.width != size:
        raise RecipeError(f"{ctx.where}: {layer['recipe']} is {source.width} x {source.width} and this texture {size} x {size}; a trace does not scale")
    line = ctx.colour(layer["of"])
    radius = layer["radius"]
    colours = ctx.ramp(layer["colours"])
    rng = Rng(layer["seed"])
    reach = [(dx, dy) for dy in range(-radius, radius + 1) for dx in range(-radius, radius + 1) if abs(dx) + abs(dy) <= radius]
    for y in range(size):
        for x in range(size):
            pick = rng.below(len(colours))
            if any(source.get((x + dx) % size, (y + dy) % size) == line for dx, dy in reach):
                canvas.put(x, y, colours[pick])


def op_frames(canvas: Canvas, layer: dict, ctx: Context) -> None:
    """The sub-layers only on the listed frames (a blink, a flicker)."""
    ctx.need(layer, "on", "layers")
    if ctx.frame in layer["on"]:
        ctx.book.draw(canvas, layer["layers"], ctx)


def _shape_op(shape: str) -> Callable[[Canvas, dict, Context], None]:
    """An op that draws one ore look of ore_shapes (#1685). It fails on any pixel but a vein's on the block edge, the rule every
    ore overlay keeps (docs/design/ores.md)."""

    def op(canvas: Canvas, layer: dict, ctx: Context) -> None:
        ctx.need(layer, "seed", "variant", "ramp", "dark", "shadow")
        ramp = ctx.ramp(layer["ramp"])
        if len(ramp) != 6:
            raise RecipeError(f"{ctx.where}: a {shape} ramp has 6 shades, dark to light and the glint last, got {len(ramp)}")
        rust = ctx.colour(layer["rust"]) if "rust" in layer else ramp[1]
        look = ore_shapes.draw(shape, ramp, layer["seed"], layer["variant"], ctx.colour(layer["dark"]),
                               ctx.colour(layer["shadow"]), rust)
        bad = look.edge_violations()
        if bad:
            raise RecipeError(f"{ctx.where}: the {shape} look puts a pixel that is not a vein on the block edge at {sorted(bad)}")
        for (x, y), colour in look.export().items():
            canvas.put(x, y, colour)

    op.__doc__ = f"The {shape} ore look (ore_shapes.{ore_shapes.SHAPES[shape].__name__})."
    return op


def ore_colours(layer: dict, palette: Palette, where: str) -> set[Colour]:
    """The colours an ore layer draws as ore, which alone may reach the block edge: a cluster's or seam's ramp, and a shape's ramp,
    its rust and its dark rim (a vein's underside)."""
    if layer["op"] in ("cluster", "seams"):
        return set(palette.ramp(layer["ramp"], where))
    if layer["op"] in ore_shapes.SHAPES:
        extra = [palette.colour(layer["dark"], where)] + ([palette.colour(layer["rust"], where)] if "rust" in layer else [])
        return set(palette.ramp(layer["ramp"], where)) | set(extra)
    return set()


def fleck_colours(layer: dict, palette: Palette, where: str) -> set[Colour]:
    """The colours of an ore layer a player sees as ore against the rock: its ramp but the darkest shade, which is the rim."""
    if layer["op"] in ("cluster", "seams") or layer["op"] in ore_shapes.SHAPES:
        return set(palette.ramp(layer["ramp"], where)[1:])
    return set()


OPS: dict[str, Callable[[Canvas, dict, Context], None]] = {
    "fill": op_fill,
    "noise": op_noise,
    "speckle": op_speckle,
    "rect": op_rect,
    "bevel": op_bevel,
    "rivets": op_rivets,
    "pixels": op_pixels,
    "stripes": op_stripes,
    "ore": op_ore,
    "cluster": op_cluster,
    "seams": op_seams,
    "fibres": op_fibres,
    "rings": op_rings,
    "strata": op_strata,
    "cracks": op_cracks,
    "grime": op_grime,
    "tint": op_tint,
    "include": op_include,
    "replace": op_replace,
    "outline": op_outline,
    "masked": op_masked,
    "template": op_template,
    "scan": op_scan,
    "halo": op_halo,
    "frames": op_frames,
    "source": op_source,
    "trace": op_trace,
    **{shape: _shape_op(shape) for shape in ore_shapes.SHAPES},
}
