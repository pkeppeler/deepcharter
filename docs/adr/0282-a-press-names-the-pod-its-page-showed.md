---
status: accepted
---

# A press names the pod its page showed

[#2518](https://github.com/pkeppeler/deepcharter/issues/2518): a terminal worked out its pod again at the press, so a press could paint, repair, fuel or upgrade another pod than the one on the screen. [#2553](https://github.com/pkeppeler/deepcharter/issues/2553): a double click could press a button twice where the second press meant something else.

## Decision

- **Every press carries the pod its page showed** (`TerminalActionPayload.pod`). The server only compares it with the pod the action would act on. It never picks or looks up a pod by it, so every check of reach and ownership stands.
- **An action on a pod registers with `TerminalActions.registerOnPod`.** `Terminals` finds its pod, refuses a press that named another (`TerminalRefusal.POD_CHANGED`) and hands the pod to the handler (`TerminalAction.Context.pod()`). A plain action cannot reach a served pod: `Context.pod()` and `PodPick.served` throw while it runs.
- **A button that shows another pod than the served one says which** (RESTORE names the wreck whose price it shows).
- **A page's button is held until its answer** (`TerminalViewScreen.press`), and the second click of a double click on it does nothing, however soon the answer came. Goods sold by the piece and the pod switch use `pressForEach`. Holding is the default: a new button has to choose to be pressed twice.
- **A press is always answered**, one that threw included, so no button stays held.

## Consequences

- A new action on a pod that registers with `register` fails at its first press in any test.
- Two presses of a held button within vanilla's 250 ms count as one, on purpose.
- Scrap and write-off keep their own check: their presses name the pod in their args, and the server holds the first press.
