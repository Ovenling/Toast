# Toast architecture

The [Android application](../app/src/main/java/ing/ovenl/toast/) uses
Kotlin and Jetpack Compose. `MainActivity` hosts the editor, History,
Favorites, Themes, theme customization, Settings and fullscreen display.
The [manifest](../app/src/main/AndroidManifest.xml) also declares a
launcher shortcut for opening a sign from History.

## From the editor to a sign

The editor keeps the original text, including case, leading zeroes and
intentional spacing. It expands tabs only for display. The
[text pipeline](../app/src/main/java/ing/ovenl/toast/text/) checks input
bounds, available fonts and line wrapping. `ComposeSignFitter` selects a
size for the available rectangle. `InkBoundsVerifier` checks that the
rendered text and its effects stay within those bounds. If the complete
message cannot fit, the editor retains it and explains the problem.

The [display layer](../app/src/main/java/ing/ovenl/toast/display/) accounts
for rotation, window insets and occluded regions. It recalculates the fit
when the usable area changes. Window brightness, immersive controls and
screen-awake behavior are scoped to the active sign.

## Storage

[Room](../app/src/main/java/ing/ovenl/toast/data/ToastDatabase.kt) stores
History, Favorites and personal themes. A saved sign includes a theme
snapshot so later edits to a theme do not alter that sign. DataStore holds
preferences and the optional editor draft. Disabling draft restoration
clears its saved copy. See [saved data](../README.md#saved-data) for the
formats accepted by this build.

## Rendering and testing

Theme rendering combines Compose drawing with the
[Layercake shaders](layercake-source/README.md). The [artwork register](assets.md)
describes the launcher and Material icons. The [host tests](../app/src/test/)
exercise the application in the JVM, including native graphics through
Robolectric. The [instrumentation tests](../app/src/androidTest/) exercise
Android behavior on a device or emulator. See [build and check](../README.md#build-and-check)
for commands and test profile guidance.
