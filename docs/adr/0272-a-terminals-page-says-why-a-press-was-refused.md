---
status: accepted
---

# A terminal's page says why a press was refused

[#2431](https://github.com/pkeppeler/deepcharter/issues/2431): the server told a refusal on the action bar, which the terminal's own page covers, so the button looked dead. The pads and the write-off had a second way to register an action that showed it. Every other action had to remember to use it.

## Decision

- **The view that answers a press carries the refusal** (`TerminalView.Answer.Refused`). `Terminals.act` fills it for every refusal that leaves the page something to show: the action's own handler, no power, a shut building, an unknown action. An action asks for nothing, however it is registered (`TerminalActions.register`, or `registerOnPod` for one on a pod, [ADR 0282](0282-a-press-names-the-pod-its-page-showed.md)). A check that belongs to every terminal returns its line from `Terminals.run` and needs no packet of its own.
- **`TerminalViewScreen` is the base class of every page and draws the line itself**: in the refusal colour, on up to two rows right under the header, in place of the greeting. No button moves. What the greeting says that a press needs (a price, or what the charter owes) keeps the second row while the refusal takes one (`keptOfGreeting`). The line goes with the next answer that refuses nothing, or when the page turns. The hangar's questions (`HangarAskScreen`: write-off and scrap) have terms and no greeting, so their text starts lower while a refusal stands.
- **A refusal that ends the page closes it** (`TerminalClosedPayload`): out of reach, no terminal, no charter, unreadable data. A question that is closed so sends no cancel, which would be refused and heard a second time. The line is on the action bar, which is then in view.
- **A press that was done may say what it did** (#2534, `TerminalView.Answer.Done`), where nothing else on the page shows it. The handler calls `Terminals.say`. The line stands where a refusal does, in the page's own colour. It carries three lengths: the page says the longest that fits its two rows, and the shortest is one line for the action bar. Unlike a refusal, the server does not put it on the action bar too: the client does, only when the page was closed before the answer came, and the server does for a client that takes no view. A line is drawn only on the page that was pressed: every press goes through `TerminalScreens.press`, which notes the page it was made on, and the server answers each once and in order, so each answer is known for its page. An answer for another page than the open one leaves a done line to the action bar; a refusal is still shown there, since that page covers the bar.
- **The action bar still gets every refusal.** It is what a player reads who closed the page before the answer came. No answer to a press opens a page, a refused one or a done one: only the answer to an opening does (`TerminalView.Answer.Opened`).
- **Rejected: a line among the view's notices.** Notices push the page down, and a page that is opened from another kept a refusal that was no longer true.
- **Rejected: a packet of its own for the line.** The page has to show the state that refused the press too, and two packets can arrive with a frame between them.

## Consequences

- `ScreenLayoutClientTest` answers every terminal page with a refusal and with a done line at three sizes, and fails if a button moves or anything else stands in the line's room. `ActionBarFitClientTest` holds every line of the action bar to the two rows, so a new refusal is measured without a list.
- A view says in one byte whether it answers an opening, a press that was done, silently or not, or a refused one. A press that works sends no more packets than before.
- The answer goes only to the player who pressed.
