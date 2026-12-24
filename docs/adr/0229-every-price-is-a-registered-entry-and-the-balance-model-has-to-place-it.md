---
status: accepted
---

# Every price is a registered entry, and the balance model has to place it

Issue [#2315](https://github.com/pkeppeler/deepcharter/issues/2315), part of [#2193](https://github.com/pkeppeler/deepcharter/issues/2193). Builds on [ADR 0222](0222-the-balance-is-a-model-of-the-games-own-values-with-its-answer-committed.md) and replaces its list of payments.

## Context

A price was a bare `long`, and any class could move any number in or out of an account. What the balance model covered was a list kept by hand and checked by a scan of the source, which missed calls. The user asked (2026-12-23) for something structural: "it shouldn't be up to an agent to 'detect model changes'. It should be structural, where something fails".

## Decision

**No entry, no money.** The `economy` package holds one registry. What pays a charter is a `Gain` (a `Payout` paid whole, or a `Ware` sold by the item), what costs one is a `Cost` (a `Charge` bought whole, or a `Rate` sold by the unit).

- A gain makes an `Income` and a cost makes a `Price`, and nothing else can. `Charters.deposit` and `sell` take an `Income`; `spend`, `spendOnDebt` and `borrow` take a `Price`. So a bare number does not compile, nor does paying a price in. `refund` takes a `Refund`, which only a `Charge` makes, for one of it: what a thing cost that is taken back. The model does not count it. The same verbs of `CharterData` are private to their package.
- An `Income` and a `Price` carry what they are made of: each entry, how many of it, and what those come to there (an outpost's share, a rounded part of a unit). The dollars are the sum of the parts. `CharterEvents.ACCOUNT_CHANGED` hands that on with what went to the account and what to the debt, so whoever listens there hears of all money and what it was for (user, 2026-12-24, [#2350](https://github.com/pkeppeler/deepcharter/issues/2350)).
- The one free amount is the operator's `/deepcharter charter account` command, so that command lives in `economy`. It names an entry of its own, `operator/deposit` or `operator/spend`, which is not in the registry. What a world started late has on its account ([ADR 0232](0232-a-new-world-can-start-at-a-later-stage-with-the-kit-the-balance-model-gives.md)) is an operator's money too, `operator/later_start`: `LaterStartMoney` takes the stage and looks the amount up in the generated file, so no caller names one.
- **An entry is its feature's own.** Its field is private to the package, and other features read its dollars and cannot charge them. What more than one feature sells (an ore, a find) stays open.
- **Every method where money moves is listed** in `balance/money-moves.txt`, with the entries it names and any number written into the call. `EconomyTest` reads that from the class files, so no way of writing a call hides it. Otherwise 700 litres of fuel could be a new fee: an entry's price says what the money is for only while nothing else is sold at it.
- The amounts stay in the tuning records. A feature's `XPrices`, or an enum whose constants have a price, reads them into entries.
- The registry closes at the end of start-up. `EconomyTest` finds every class that registers in the mod's own class files and fails on one that was not loaded by then. A class that was, and registers again from a method called later, still throws in play.
- What a player reads is the entry's `dollars()`. `tools/tests/test_shown_prices.py` fails a class that reads the tuning's number instead.

**The model reads the registry.** `Rules.of` switches over the kinds of entry with no default, so a new kind does not compile until it is handled, and a new entry with no rule fails with its name, the file to edit and the command to run.

**A rule has to be true.**

- **Counted:** the test halves and doubles the price. More income has to be sooner, a higher price later. An entry wired to nothing moves nothing and fails. A whole climb is too noisy for this, because a purchase that falls on another landing moves it by more than most prices do. So a lasting thing is probed on the way to it alone, and anything else on one pass through a layer. All of them take about a second.
- **Even:** a payment for something a player gives up (a work order's ore, the catalyst a restore takes) is worth nothing extra as long as the two really are even. What is given up comes from the game's data and cannot be stated.
- **Left out:** the most it can be worth, in dives of its layer, stays under `balance/limits.txt`. Income that repeats is always counted.
- **A loss** is priced in minutes of digging for each layer. The range those minutes have to stay in comes with [#2316](https://github.com/pkeppeler/deepcharter/issues/2316).
- **Out of reach** (a tier that no built pod takes) is worked out from the pods. No rule can state it.

**More of what already sells counts too.** A new vein, chest, drop or recipe raises income with no new price. `ObtainableItemsTest` walks every source of every item, and each pair of a thing that sells and a place it comes from needs a rule as well.

**A new upgrade needs no user decision** while it keeps the pace (user, 2026-12-23). Only a changed line in `balance/limits.txt` does: the merge gate wants a link to a comment of this repo that starts with `**User decision`. It cannot prove that the user wrote it, because every session posts as them. A change to a file of the model or to the list of places wants a `Balance rules: <why>` line, for a reviewer to read.

## Considered

- **A runtime check of the direction** (income in, price out). It would throw on the server in front of a player; two types cost the same and fail at the compiler.
- **One entry a unit, any number of units, for everything.** A $1 entry times 700 is a bare number by another name. So only a `Rate` or a `Ware` can be multiplied, its rule says how many a dive can take, and the list of places shows a new use of it.

## Consequences

- A thing with a price costs one registration and, for a choice or a loss, one line in `Rules`.
- The list of places shows an amount only when it is a number right at the call: `count * 10`, a tuning value or a variable does not show, so ten units where it was one can pass in a line that is there already. Nor can it see that a line was added without a thought.
- It cannot judge a wrong kind: an upgrade registered as a choice is caught only when it passes the limit. The layer and the most-in-a-dive of a rule are stated by whoever adds it, so read them in review.
- An ore that a structure places by hand is missed when the rock around it holds the same ore: the walk reads structures off the ground and cannot tell them apart.
- `Often` is stated and never compared with the code that pays: a payment said to come once is held to the limit for one-time payments, whether or not anything stops the second.
- A chest or a shrine counts as found once by a crew, with the most that one roll of its table gave in the walk. A second one placed in the world is not seen here, nor a prize too rare for the walk's rolls.
- All of this stops a careless change, not a hostile one.
- A loss has no range to stay in until #2316: today it is only priced.
- Only money and a restore's catalyst are entries. What else is paid in items (a recipe, spoil pressed into crates) is not. The catalyst is worth what its ore sells for, and nobody can pay it in money.
- A pass over one zone proves that the ore in it counts through the ore's own price, not zone by zone.
