---
status: accepted
---

# A press names the pod its page showed

[#2518](https://github.com/pkeppeler/deepcharter/issues/2518): a terminal worked out its pod again at the press, so a press could paint, repair, fuel or upgrade another pod than the one on the screen. [#2553](https://github.com/pkeppeler/deepcharter/issues/2553): a double click could press a button twice where the second press meant something else.

## Decision

- **Every press carries the pod its page showed** (`TerminalActionPayload.pod`). The server only compares it with the pod the action would act on. It never picks or looks up a pod by it, so every check of reach and ownership stands.
- **An action on a pod registers with `TerminalActions.registerOnPod`.** `Terminals` finds its pod, refuses a press that named another while one is served (`TerminalRefusal.POD_CHANGED`) and hands the pod to the handler (`TerminalAction.Context.pod()`). A plain action cannot ask for the served pod: `Context.pod()` and `PodPick.served` throw while it runs. One that finds a pod some other way is not caught.
- **A button that shows another pod than the served one says which** (RESTORE names the wreck whose price it shows).
- **A page's button is held until its answer** (`TerminalViewScreen.press`), and the second click of a double click on it does nothing, however soon the answer came. A button is free only if its label, price, target and meaning are the same after the answer: goods that are used up, sold by the piece, use `pressForEach`, and the pod switch, which cycles as vanilla's option button does, is free too. A kept tool (`Consumable.Kind.TOOL`) is held: a second one is not wanted. The click that changes a page or sheet holds its spot ([ADR 0292](0292-a-click-that-changes-the-page-holds-its-spot-for-a-double-click.md)). Every press goes through `TerminalScreens.press`. The arming press of a confirm that sends nothing calls `spend`.
- **Holding does not order the answers.** A free press, another held button and a button that only turns the page stay live, so a second press can follow before the first answer. The client matches answers to presses in order (`TerminalPresses`).
- **A press is answered when its action throws a `RuntimeException` too**, so its button does not stay held. A throw while the view is sent is not covered.

## Consequences

- A new action that asks `PodPick` or `Context.pod()` but registers with `register` fails at its first press.
- Two presses of a held button within vanilla's 250 ms count as one, on purpose.
- Scrap and write-off keep their own check: their presses name the pod in their args, and the server holds the first press.
