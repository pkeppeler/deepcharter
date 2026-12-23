# The Employee Handbook: text and revisions

Settled 2026-10-07. Canon and context: [LORE.md](../LORE.md); the handbook's rules and scope: [SPEC.md section 5](../SPEC.md#5-employee-handbook-and-teaching-the-rules). Text inside quote blocks is **player-facing**.

## How the handbook speaks

- **The Company's voice:** cheerful, second person, short sentences, an exclamation mark per paragraph at most. Screwtape's office manners: never raises its voice, always has a policy.
- **Euphemisms are the joke:** "relocated", "retained", "Continuity Event", "unavailable", "Long-Term Staff". Never explain them.
- **The rules are always true and explicit.** The Company lies about what the deep *is*, never about how the game *works*. A revision may change tone, add clauses or stamp a page; it never changes a rule. (Guardrail 3 in [LORE.md](../LORE.md#guardrails).)
- **Margin notes** are Roz's handwriting, signed "—R.", the same in every copy. She wrote them alone on the night of the Night Shift (CY 23), so they know only what was true that night. The Company can rewrite its printed text remotely; it can't touch her ink.
- **Directives** are imperative, one action each, and complete automatically. The lists below are drafts; the implementation owns the final wording and triggers.
- **Visibility** follows the spec: the current chapter in full, the next chapter's title and Directives, everything further CLASSIFIED.
- **Spec sheets** (the first time something is bought or crafted) use plain technical language on Company letterhead and carry no story, for example: *"PAD, PAIRED. Power cost rises with depth and mass. Carries players and pods with empty cargo bays. Mined materials cannot be transported."*

## The handbook stops teaching

The handbook is a reference ([ADR 0208](../adr/0208-one-objective-line-says-what-is-next-and-the-handbook-is-a-reference.md)). What to do next is the objective line's job. Each page arrives after the step it covers, so it reads as the Company writing up what you have already done. A page is at most 60 words.

## Front matter (Rev. 1)

**Cover**
> EMPLOYEE HANDBOOK
> H. Colom & Co. — Extraction · Refining · Personnel
> *Deeper Together!*

**Issue slip**
> Issued to: [PLAYER], [CHARTER]
> This handbook is reissued Company stock. Personnel apologises for any annotations left by previous staff. They could not be removed.
>
> *Margin:* There were 400 of us. Count the bunks. —R.

**A letter from the Founder**
> Welcome to Prosperity!
>
> Every great company is built by hands like yours. Here at H. Colom & Co. we ask only for honest work, and we give back everything we can. The ground beneath you is rich, the work is plentiful, and every ore you bring up makes Prosperity a little brighter.
>
> I look forward to meeting you personally one day.
>
> Warmly,
> H. Colom, Chairman
>
> *Margin:* Twenty years here and nobody knows what the H stands for. —R.

## The chapters

The pages ship from `src/lang/en_us/handbook.json`, which owns the wording; the lines below are those pages. A `%s` is filled in by the game (a price, a key, a figure).

### 1. Welcome to Prosperity

*Directives:* Sign on. · Power the town. · Board your Mole.

> Signed! Welcome to the family. Prosperity went dark on the Night Shift. Its previous workforce has been relocated.
>
> *Margin, beside the page:* They change this page. They always change this page. —R.
>
> *Bound after:* welcome/join_charter

> One fuse, and Prosperity shines for every crew. The pumps and the counters are yours to use. The Company thanks you for your initiative.
>
> *Bound after:* back_online/power_town

> One Mole each, free and fuelled. Wreck her and she keeps your place: tow her home, and the HANGAR restores her for $100, by far the cheapest way back. Scrap her and a bare one costs the same. Each pod wears its own paint: PAINT POD at the HANGAR picks yours.
>
> *Margin, beside the page:* The Mole. She's carried more of us than the bunkhouse has. Be good to her. —R.
>
> *Bound after:* meet_the_mole/board_mole

*Margin:* One screen stayed lit the night they all went dark. Why that one? —R.

### 2. Fuel Is Life

*Directives:* Fly her. · Drill down to ore. · Fly back to town.

> Your Mole burns fuel while anyone is aboard, most while drilling. She drills down or sideways, never up. Watch the F bar and turn for home at the low-fuel tone. A dry pod is Stranded until refuelled or towed. Nobody else is coming.
>
> *Bound after:* fuel_is_life/fly_mole

> Coal, charcoal and biofuel feed her anywhere, even Stranded: hold one and use her. Coal and charcoal soot the engine, and a clogged one won't launch from town. The repair station services it. A bare account may scrape the flue there, free, and wait a minute.
>
> *Bound after:* fuel_is_life/fly_mole

> Keep the climb home in the tank: about %1$s L for each %2$s m straight up with an empty hold, more with ore, a sprint or the drill. A return gauge from the upgrade terminal marks it on her fuel bar, and its second tier chimes as you near it.
>
> *Bound after:* fuel_is_life/drill_down

> If you will not bring a wreck home, write her off at the HANGAR: $2,000 goes on the charter's debt and a bare Mole arrives at once. A restore or tug the account can't pay goes on the debt too. Half of every sale pays it off.
>
> *Bound after:* fuel_is_life/drill_down

> A tow cable hooks a working pod to a stranded pod or a wreck. It is six iron round a lead. No crewmate? The HANGAR sells a rescue tug for $%s: one seat, no drill, tows only wrecks. A wreck locator from the upgrade terminal points to yours.
>
> *Bound after:* fuel_is_life/drill_down

*Margin:* Don't let her go dark in the Workings. —R.

### 3. Every Sale Counts

*Directives:* Sell your ore. · Buy a part. · Fill her tank.

> Ore is heavy, so the Mole is your hauler. The ore processor buys it, and every sale is credited to your charter (half goes to debt first). Ore gets richer the farther down you go! The cheap kinds thin out below.
>
> *Margin, beside the page:* Put your ear to the processor. Refineries don't sound like that. —R.
>
> *Bound after:* every_sale_counts/sell_ore

> Crates on the plains hold wood, cloth and scrap. Pale crater stalks smelt into charcoal. Smelt scrap for iron and copper, and carry a lantern on foot. Only the Mole's drill frees the junk buried in layer 1: it rides in her cargo, weightless.
>
> *Bound after:* every_sale_counts/sell_ore

> The upgrade terminal sells every part from tier 1. Each tier trades in the one below, up to your pod's cap, shown at the top. Parts belong to your charter and carry a Company serial number.
>
> *Bound after:* every_sale_counts/buy_component

*Margin:* Ask where it goes after. The Conduit only runs one way. —R.

### 4. Seeing Below

*Directives:* Buy a scanner. · Find ore on the scanner.

> Your scanner shows a slice of ground around the pod. Higher tiers see farther and show more: ore dots, then lava and hidden hazards. The cockpit window shows the middle of a wide scan, the full view all of it. Look before you dig.
>
> *Bound after:* seeing_below/install_scanner

> Tier 2 glints at finds buried in rock, and tier 3 names them. Sell them, or set one of each of a layer's six on a plinth in town, for good: the charter shares it, and a whole set pays a reward the Notes describe.
>
> *Bound after:* seeing_below/find_ore

> Company deep crates lie in small sealed caves, glinting cyan from tier 2. Break one open for slips and spare units. A survey slip marks a find on your scanner.
>
> *Bound after:* seeing_below/find_ore

*Margin:* If a shape on the scanner moves, it isn't ore. —R.

### 5. Staying Safe on the Claim

*Directives:* Repair your hull. · Buy a spoil hopper. · Make slag brick. · Line a slab. · Reach the Deep Claim.

> Watch for undiggable rock, lava, gas pockets, hard landings and your colleagues: two pods meeting fast both lose hull. A falling whoop means your hull is low. Accidents happen! The Continuity Plan returns you to work at no cost.
>
> *Bound after:* staying_safe/repair_hull

> Tier 1 scanners do not show lava. Tier 2 does, and marks a VOID under you with the hull a landing costs. Brake with the rotor. A seep sounder hisses at gas below the drill, quicker as it nears.
>
> *Bound after:* staying_safe/fit_hopper

> A spoil hopper keeps your drilled stone, and the ore processor fuses two spoil into one slag brick. Stop at lava and press %s: the pod bricks beside and under, and a second press lines the ring. A lined shaft stays lined for everyone.
>
> *Bound after:* staying_safe/line_slab

> A liner lines a ring as you drill. A heat shield burns brick to soak lava, and a radiator cuts its damage. A coolant system quenches lava into rock, %s cells a canister, loaded at the fuel pump, after a short burn.
>
> *Bound after:* staying_safe/reach_deep_claim

> Near each layer's floor something gets on the line: scanner noise, false gauges, then darkness. The hull and burning lamps and the hull alarm never lie. A console from the upgrade terminal pushes the trouble back.
>
> *Bound after:* staying_safe/reach_deep_claim

> Below the Claim the rock hardens: each few dozen feet takes twice as long by hand. By the Old Workings no pick bites. The repair station sells a hand drill and a rock drill, which neither cut crust nor Densestone.
>
> *Bound after:* staying_safe/reach_deep_claim

> An outpost hall is only as safe as its shell. Seal it, keep lamps lit, and the pump reads SEALED AND QUIET. Deeper, line it with rated blocks. Fungal felt across a hatch muffles what listens in the Hollows.
>
> *Bound after:* staying_safe/reach_deep_claim

> Some things hunt by sound. A ping shows the navigator what is near, and everything listening hears it. A passive listener hears what moves fast and makes no sound. Stop drilling, and a Drifter may pass.
>
> *Bound after:* staying_safe/reach_deep_claim

> A light tower (Einsteinium, Cobaltium, Platinium, a lantern, a fuel valve) burns coal, charcoal or biofuel: %s minutes a tank, lighting %s m. The Retained and the Tallies will not enter. Noise hunters do not care.
>
> *Bound after:* staying_safe/reach_deep_claim

*Margin:* Not listed: what's in the Workings. —R.

### 6. Your First Breach

*Directives:* Breach to the Workings.

> You breached the crust: hard, slow, and rough on hull and heat. Top up fuel and repair before the next. A breach brace from the upgrade terminal patches the hull there. Below lie the Old Workings, Prosperity's original levels and a proud part of our heritage.
>
> *Bound after:* first_breach/breach_workings

*Margin:* Every breach is a door. We didn't put the doors there. —R.

### 7. Recovering Company Property

*Directives:* Find the Prospector. · Tow her to town. · Restore her. · Reach the Workings floor.

> The Prospector seats two, with a navigator. Restoring her costs $2,500 and one Einsteinium, which waits in the locker in her bay: take it before you tow her. Six iron round a lead makes a tow cable.
>
> *Margin, beside the page:* If you hear the song and there's no radio, leave. —R.
>
> *Bound after:* company_property/find_prospector

> Park the Prospector and your Mole within 24 blocks of the HANGAR console, empty, and press MOVE PARTS to swap the better ones over. Down in the Fungal Hollows lies the Badger: three seats, four wide. Personnel asks for the pod, not the crew.
>
> *Bound after:* company_property/restore_prospector

*Margin:* Ines's pod. Read her log, then decide if you still want the job. —R.

### The end of the official chapters

> Further documentation is restricted to Senior Personnel.
>
> *Margin:* Nobody's ever been promoted. —R.

After this, the handbook's back section fills only with Notes ([notes.md](notes.md)).

## Appendix A: Your Employment Contract

Present from Rev. 1, with three clauses redacted until Rev. 2.

> **§1 Term.** Employment begins on signature and continues until the Company decides otherwise.
>
> **§4 Wages.** Wages are paid in Company credit, redeemable at Company terminals.
>
> **§7 Property.** All pods, components and tools supplied by the Company remain Company property and carry its serial number. Removing a serial number is theft.
>
> **§9 Retirement.** ████████████████████████████
>
> **§14 Continuity.** ████████████████████████████████████████
>
> **§17 Advancement.** ███████████████████████████████
>
> **§21 Authorised depth.** Employee works only at depths the Company has authorised. The Company authorises depths as it sees fit.
>
> **§22 Termination.** The Company may end Employee's employment at any depth.
>
> *NIHIL REDDITUR. Nothing given to the Company is returned.*
>
> *Margin, beside the redactions:* They'll unredact these when you're too deep to quit. —R.
>
> *Margin, beside §17:* Read this one twice. —R.

The redacted clauses, as Rev. 2 reveals them:

> **§9 Retirement.** Employee may retire on any Friday approved by the Company.
>
> **§14 Continuity.** Employee's obligations survive the death of Employee, and any number of subsequent deaths. Continuity Events are recorded for training purposes.
>
> **§17 Advancement.** An Employee who reaches the bottom of the Company's operations may be offered a seat on the Board.

## Revisions

Each revision arrives with a notice at the top of the handbook (*"Your Employee Handbook has been updated (Rev. N). Changes are marked ▸."*) and a mark beside each changed passage.

| Rev. | Trigger | Changes |
|------|---------|---------|
| 1 | Employment Contract signed | As written above. |
| 2 | Breach 2→3 (announced in transmission T18) | Appendix A's §9, §14 and §17 are unredacted. In chapter 1, "relocated" becomes "retained." |
| 3 | Layer 6, Checkpoint | The cover is stamped UNDER REVIEW. A new first page: the Notice of Disciplinary Action (below). This is the Chairman's third notice. |
| 4 | Breach 7→8 | The cover is stamped RECALLED. Every chapter title gets a VOID prefix ("VOID — 2. Fuel Is Life"). Rules text is untouched. |
| 5a | Controlling Interest burned | The letterhead burns off. Every Company header, the logo, the slogan, the stamps and the Founder's signature are gone. The rules, Roz's margin notes and the Notes remain. The restricted section opens on **The Chairmen's Book**. |
| 5b | Controlling Interest signed | The restricted section opens on **The Ledger**. |

### Rev. 3: Notice of Disciplinary Action

> NOTICE OF DISCIPLINARY ACTION
> To: [CHARTER]
>
> Your charter has been observed working below its authorised depth. This is a serious breach of your Employment Contract (see §21). You are directed to return to the surface and await further instruction.
>
> This notice will be placed on your file. Your file is permanent.
>
> H. Colom, Chairman

### Rev. 5a: The Chairmen's Book

Entries in many hands, oldest first. Each hand is smaller and plainer than the one before, until the last few are barely writing at all.

> *(an old hand, elaborate)* I was promised the heart. I have been given a chair. I am told it is the same thing.

> *(a later hand)* The fire must be fed. I no longer remember my name. The Company remembers it for me.

> *(a hand that has stopped joining its letters)* More.

> *(A. Fell, CY 0)* I have signed. The old one went onto the heap of masks. He looked relieved.

> *(A. Fell, CY 23)* The Night Shift is called. Four hundred pairs of hands. It will not be enough. It is never enough.

> *(A. Fell, CY 61)* It was never ore. Ore does not grow back. I have spent sixty-one years feeding the fire, and the fire has given me nothing back. Below the Ramp, older mouths than mine are eating what I could never reach. If you are reading this, you have done what none of us would. Further documentation is restricted to—
>
> *(the rest of the page is burned away)*

### Rev. 5b: The Ledger

> THE LEDGER
> Chairmen of H. Colom & Co.
>
> ▒▒▒▒▒▒▒▒
> ▒▒▒▒▒▒
> ▒▒▒▒▒▒▒▒▒▒
> *(the list runs on for pages, every name worn away)*
> A. Fell, CY 0–61
> [DIRECTOR], CY 61–

The next page:

> QUOTA
>
> *(the rest of the page is blank)*
