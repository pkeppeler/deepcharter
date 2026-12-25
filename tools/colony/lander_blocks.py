"""The blockstates and models of the crashed lander's own blocks (surface/LanderBlocks, #471): the hull, by look; the strut, by the
way it runs; and the canopy cloth. build.py writes them with the rest of tools/colony's files. Their textures are the block/lander
recipes in tools/textures/recipes/salvage.json. None has an item: a wreck breaks into salvage, not into its own plates."""
import math

from models import Box, Model, cube_all

TEX = "deepcharter:block/lander/"
HULL_LOOKS = ("pale", "red", "sooty", "scorched", "hazard", "frame", "porthole", "lamp")
GLOWING = ("porthole", "lamp")
PAINTS = ("steel", "red", "pale")
COLOURS = ("orange", "pale")
# A strut's run: whether it is drawn along the block or along its diagonal, and the turn that points it. A diagonal is drawn rising
# to the north; the flat one from the north-west corner to the south-east.
RUNS = {
    "y": ("straight", {}), "z": ("straight", {"x": 90}), "x": ("straight", {"x": 90, "y": 90}),
    "up_north": ("rising", {}), "up_east": ("rising", {"y": 90}), "up_south": ("rising", {"y": 180}), "up_west": ("rising", {"y": 270}),
    "south_east": ("flat", {}), "north_east": ("flat", {"y": 90}),
}
# Half a diagonal in model units.
HALF_DIAGONAL = 8 * math.sqrt(2)


def _model(name: str) -> str:
    return f"deepcharter:block/colony/{name}"


def _hull(look: str) -> Model:
    if look not in GLOWING:
        return cube_all(TEX + look)
    textures = {"side": TEX + look, "glow": TEX + look + "_glow", "particle": TEX + "pale"}
    return Model(textures, [Box((0, 0, 0), (16, 16, 16), {"*": "#side"}, cull=True),
                            Box((-0.01, -0.01, -0.01), (16.01, 16.01, 16.01), {"*": "#glow"}, glow=True, full_uv=True)])


def _strut(shape: str, paint: str, heavy: bool) -> Model:
    half = 4 if heavy else 2
    lo, hi = 8 - half, 8 + half
    textures = {"side": TEX + "strut_" + paint, "particle": TEX + "strut_" + paint}
    if shape == "straight":
        return Model(textures, [Box((lo, 0, lo), (hi, 16, hi), {"*": "#side"}, cull=True)], ambient_occlusion=False)
    turn = (45, 0, 0) if shape == "rising" else (0, 45, 0)
    # Each end runs on by the strut's half thickness, so the elbow with the next strut has no notch in it.
    long = HALF_DIAGONAL + half * 0.4
    return Model(textures, [Box((lo, lo, 8 - long), (hi, hi, 8 + long), {"*": "#side"}, rotation=turn)], ambient_occlusion=False)


def _canopy(colour: str, heap: bool) -> Model:
    textures = {"cloth": TEX + "canopy_" + colour, "particle": TEX + "canopy_" + colour}
    return Model(textures, [Box((0, 0, 0), (16, 16 if heap else 1, 16), {"*": "#cloth"}, cull=True)])


def files() -> tuple[dict[str, dict], dict[str, dict]]:
    """The blockstate files and the model files, by name."""
    models = {f"lander_hull_{look}": _hull(look) for look in HULL_LOOKS}
    states = {"lander_hull": {f"look={look}": {"model": _model(f"lander_hull_{look}")} for look in HULL_LOOKS}}
    struts = {}
    for paint in PAINTS:
        for heavy in (True, False):
            for shape in ("straight", "rising", "flat"):
                models[f"lander_strut_{shape}_{paint}{'' if heavy else '_thin'}"] = _strut(shape, paint, heavy)
            for run, (shape, turn) in RUNS.items():
                name = f"lander_strut_{shape}_{paint}{'' if heavy else '_thin'}"
                struts[f"heavy={str(heavy).lower()},paint={paint},run={run}"] = {"model": _model(name), **turn}
    states["lander_strut"] = struts
    cloth = {}
    for colour in COLOURS:
        for heap in (True, False):
            name = f"lander_canopy_{colour}{'' if heap else '_flat'}"
            models[name] = _canopy(colour, heap)
            cloth[f"colour={colour},heap={str(heap).lower()}"] = {"model": _model(name)}
    states["lander_canopy"] = cloth
    return ({name: {"variants": variants} for name, variants in states.items()},
            {name: model.json(f"{name} model") for name, model in models.items()})
