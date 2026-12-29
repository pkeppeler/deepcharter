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
> Reissued Company stock. Previous staff's notes could not be removed.
>
> *Margin:* There were 400 of us. Count the bunks. —R.

**A letter from the Founder**
> Welcome to Prosperity!
>
> Every great company is built by hands like yours. We ask only honest work, and give back all we can.
>
> I look forward to meeting you personally one day.
>
> Warmly,
> H. Colom, Chairman
>
> *Margin:* Twenty years here and nobody knows what the H stands for. —R.

## The chapters

Each chapter's text and margin notes are in `src/lang/en_us/handbook.json`, and its chapter file says what binds each page. The controls sheets, behind the chapters, are in the lang file too.

### 1. Welcome to Prosperity

*Directives:* Sign on. · Power the town. · Board your Mole.

### 2. Fuel Is Life

*Directives:* Fly her. · Drill down to ore. · Fly back to town.

### 3. Every Sale Counts

*Directives:* Sell your ore. · Buy a part. · Fill her tank.

### 4. Seeing Below

*Directives:* Buy a scanner. · Find ore on the scanner.

### 5. Staying Safe on the Claim

*Directives:* Repair your hull. · Buy a spoil hopper. · Make slag brick. · Line a slab. · Reach the Deep Claim.

### 6. Your First Breach

*Directives:* Breach to the Workings.

### 7. Recovering Company Property

*Directives:* Find the Prospector. · Tow her to town. · Restore her. · Reach the Workings floor.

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

Each revision arrives with a transmission ("Your Employee Handbook has been updated (Rev. N)"), a line at the top of the cover that says where to look (Rev. 2: *"see ▸ in Chapter 1 and Appendix A"*) and a red ▸ beside each changed passage.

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
