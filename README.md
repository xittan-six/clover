# Clover

A Hypixel Skyblock client mod for Minecraft 26.1.2 on Fabric. This first version is
the interface alone: the menu, themes, search, keybinds and HUD editor, taken from
Goopendium. It has no gameplay automation and nothing tied to dragsim.co.

## Requirements
Minecraft 26.1.2, Fabric Loader 0.19.1+, Fabric API 0.155.0+ and Java 25.

## Controls
- Right Shift opens the menu (rebindable in Controls)
- `/clover` opens it too

## Adding a feature
Return a `Module` from the feature, add it in `CloverClient.registry()` and place it in
`FeatureCatalog.publicLayout`. For something on the HUD, call `HudLayout.register`;
`ServerStats` is a complete example. The logo is `Chrome.mascot`.

## Build
Run `./gradlew build` with JDK 25. The jar is written to `build/libs/`.
`./gradlew runClient -PmenuPreview` starts the game with the menu open.

See `LICENSE` and `UPSTREAM-CREDITS.md` for licensing.
