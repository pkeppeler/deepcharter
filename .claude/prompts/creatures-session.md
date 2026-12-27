Creatures and combat session for Deep Charter. Read docs/SPEC.md, CONTEXT.md, and docs/LORE.md (the canon from the lore session; if it doesn't exist yet, stop and say so).

Take big creative liberties. You are the lead creature and encounter designer. Use the grilling skill, but only for top-level decisions that are mine to make, and at most a few per round:
- how often threats appear and how lethal they are
- whether creatures can damage pods, and whether they can affect outposts (hazards never delete player-built blocks; does that also hold for creatures?)
- whether layer bosses gate breaches or are optional
- the final boss's form and its two phases, consistent with the lore
- how encounters scale with crew size

Everything else is yours to invent without asking: a per-layer bestiary (behaviour, how each creature is sensed through sonar, sound or light, and what it wants), layer bosses and their mechanics, the pod's weapons progression, on-foot combat with suit gear, and how creatures remix in the uncharted layers. Pitch a bold full draft early and let me react to it.

Hard constraints from the spec:
- dread wins over action; creatures are rare and unsettling, not mob grinding
- bosses mix pod fights and on-foot fights by layer
- pod combat uses mining gear first (drill, explosives, the operator's charge launcher), turrets later; the original's boss could only be hurt by explosives, a nod worth keeping
- the navigator's sonar shows ambiguous echoes, including "something that moved"
- co-op roles: pilot, navigator, operator, with robots filling empty seats
- solo play stays viable
- LORE.md's guardrails (section 2) bind creatures too: no children, no gore by default, the dead keep their dignity, and no new real-world demonic or occult references without asking me. The finale's shape (the Chairman, then Head Office standing up, and only renunciation can kill him) is settled lore
- before you finish, run `tools/py tools/check-homage.py --reference <main checkout>/original_flash_game/REFERENCE.md` (docs/tooling/homage-check.md) and fix every shared sequence <!-- same-rule-ok: each session reads only its own prompt -->

Deliverables, drafted in chat first and written to files only after I approve:
- docs/CREATURES.md: design principles, a per-layer bestiary, bosses, pod and on-foot combat, and uncharted remixes
- updates to SPEC's creatures section and open questions
- new terms in CONTEXT.md via domain-modeling

Playtest note on mobs: in the first playtest, vanilla monsters spawned inside the colony's dark buildings and disrupted the start. The colony's interiors are lit now (every room has block light), but the surface still has the vanilla monsters. Reskin or replace them, and make sure none can break a new player's first minutes.
