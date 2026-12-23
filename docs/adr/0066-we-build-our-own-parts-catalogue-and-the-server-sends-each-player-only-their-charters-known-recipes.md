---
status: accepted
---

# We build our own parts catalogue, and the server sends each player only their charter's known recipes

An EMI-style recipe viewer is a mod we cannot take as it is, so we build one: the Company parts catalogue. A recipe is known per charter, and the server sends each player only the recipes their charter knows. A spec sheet is an item's catalogue page.

## Context

Research, 2026-11-21:

- Official EMI stops at 1.21.1, and its author has no porting plan.
- PF-EMI (bostonstuddard/PF-EMI, MIT) ports it to 26.3: about 35k lines.
- EMI has no public API to hide things per player at runtime. That needs its internal reload and static filter code.
- JEI on 26.3 has public `hideRecipes` and `unhideRecipes`, but its builds there are mostly beta, it would add a mod to the modpack and it looks off-theme.
- Our item count is dozens.

## Decision

- **Viewer and known recipes**: our own, closely modelled on EMI, with a recipe known per charter. Rules in [SPEC §5](../SPEC.md#parts-catalogue). A quest step makes a recipe known ([ADR 0065](0065-the-handbooks-directives-are-a-quest-map-and-earlier-miners-pencil-paths-continue-it-past-layer-2.md)).
- **Server filter**: the server sends each player only their charter's known recipes. It uses Minecraft's recipe book and its add and remove packets ([ADR 0070](0070-the-server-recipe-book-holds-exactly-the-known-recipes-and-the-vanilla-recipe-packets-carry-it.md)).
- **Spec sheet**: each item's catalogue page ([SPEC](../SPEC.md#the-world-is-a-mystery-the-rules-never-are)).
- **Copied code**: EMI's search and recipe-tree code may be copied from the PF-EMI port (MIT, keeping EMI's notice), with an audit page in the PR that copies it. Never copy `com/unascribed/qdcss`: it has no licence header, and its source licence could not be confirmed.

## Considered Options

- **Fork PF-EMI**: rejected. 35k lines to audit and to follow through every 26.x release, mostly built for problems we do not have: thousands of items, many loaders and no per-player hiding.
- **JEI as a dependency**: rejected, for the reasons in Context.

## Amendment: rescue gear and greyed search results (#2261)

A friends playtest ended with a wrecked pod and no way to learn how to make a tow cable: a search for it showed nothing.

- **Rescue gear is known from the start**: the tow cable, the lead, string from salvage cloth, iron from scrap iron, and the crafting table and furnace (`KnownRecipes.RESCUE_GEAR`). The set is added as known recipes are read and is never saved, so older saves have it too. This is the one exception to "a recipe is known per charter".
- **A search names unknown items, greyed**: an item a recipe makes, and whose recipe the charter does not know, is listed after the known ones while there is a search. Looking it up uses the line of #1955. Only that a recipe exists is shown, never its shape.
- **The item tag `deepcharter:catalogue_unnamed`** holds what is from below layer 1. A search does not name these, nor an item only they teach, and a tag cell lists and cycles them only when it takes nothing nearer. `catalogue_layer_1` holds what is first found in layer 1. The thing to carry is the shallowest ingredient that teaches the recipe. `ObtainableItemsTest` derives the list from the world and fails a tag that differs.
- **Rejected**: greyed items in the unsearched list, which would turn the catalogue into a list of everything; a per-charter depth gate, since a deeper item's recipe becomes known as soon as an ingredient is carried anyway.
