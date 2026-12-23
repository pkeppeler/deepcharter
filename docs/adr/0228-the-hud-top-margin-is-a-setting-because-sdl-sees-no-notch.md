---
status: accepted
---

# The HUD's top margin is a player's setting, because SDL reports no notch here

[#2251](https://github.com/pkeppeler/deepcharter/issues/2251): in fullscreen on a MacBook the camera notch covers the middle of the top of the HUD.

## Decision

- **`client/ui/HudTop` holds the one top margin**, and everything measured from the top of the GUI adds it. The margin is also a keep-clear rectangle, so a part that places itself (a step popup, the objective line) stays out of it. `tools/tests/test_hud_top_gate.py` fails a new HUD element that neither reads it nor says why.
- **The player sets it** with a slider in the first row of Accessibility Settings, off by default. Not in Video Settings, where one would look first: Sodium, which the friends' pack requires, answers that button with its own screen, so a slider added to vanilla's is never seen. `tools/tests/test_replaced_screens_gate.py` keeps client code off a screen a mod in the pack replaces. It is kept in screen pixels in `config/deepcharter-hud.json`, so the GUI scale does not change how much of the screen it clears.
- **It applies only in fullscreen.** A window sits below the notch.

## Considered Options

- **`SDL_GetWindowSafeArea`.** Rejected: it does not work for Minecraft's fullscreen on macOS. LWJGL 3.4.3 binds it, but SDL (read at 3.4.0 and on main) sets the macOS safe area in one place only, `Cocoa_SetWindowFullscreen`. Fullscreen without "exclusive fullscreen" goes into a macOS Space: `SDL_UpdateFullscreenMode` calls `Cocoa_SetWindowFullscreenSpace` and returns before that function, so the safe area stays the whole window.
- **Turn the Space off** (`SDL_HINT_VIDEO_MAC_FULLSCREEN_SPACES=0`) so SDL fills the safe area. Rejected: it changes how fullscreen and app switching behave for every Mac player to move a HUD.
- **Read `NSScreen.safeAreaInsets` ourselves** through the Objective-C bridge Minecraft ships. Not done: it would make the margin automatic, but no part of it can be run off a Mac. It can replace the slider's default later.

## Consequences

- A player with a notch sets the slider once. A 14 or 16 inch MacBook needs about 74.
- On an external display in fullscreen the margin still applies.
- Vanilla's boss bars and player list, both centred at the top, move down with ours. Vanilla's toasts and effect icons stay in the top right corner, beside the notch.
