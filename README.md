# Toast

> [!NOTE]
> This project is made with AI.

> [!WARNING]
> This project is still in early development. Bugs, incomplete features, and
> breaking changes are likely before 1.0.

[Signed APK releases](docs/releases.md)

Toast turns an Android phone or tablet into a fullscreen sign. Enter a name, order number, or message and tap **Show**. Toast fits the complete message on screen. Save signs to Favorites, reopen them from History or customize one of the 82 themes.

![Toast’s Sky Lanterns message preview beside the text customization controls](docs/images/screenshot.webp)

Open **Themes** and scroll the category row to **Postcards**. Alpine Glow, Red Mesa, Blue Hour and Lemon Grove are still illustrations. Harbor Lights, Sky Lanterns, Meteor Lake, Cloud Nine and Firefly Fen animate behind the message. Select a row for a live preview or open its menu to customize the sky, artwork and motion.

Long-press Toast in the Android launcher to see shortcuts for up to seven recently shown messages from History. The launcher may show fewer. Tap a message to display the complete saved sign fullscreen with its original theme. Your current draft stays in the editor.

## Display and privacy

While a sign is visible, Toast keeps the screen awake. **Increase screen
brightness** raises the brightness of that window only. Turn it off to use
your usual brightness. Leaving the sign restores the previous brightness.

Messages stay on the device. History and draft recovery are independent
settings. Clearing History leaves Favorites and personal themes intact.
Toast uses Android fonts and works without an account or Internet access.

## Saved data

This development build uses Room database version 4 and JSON schema 2. It rejects earlier storage versions without upgrading or deleting them. Use a separate, fresh profile for testing if you have an older installation with content you need. Installing a signed APK over an older build does not convert its data.

History, Favorites, personal themes and restored drafts store complete snapshots. The three generic fonts are `sans-serif`, `serif` and `monospace`. Device fonts have an explicit system ID.

## Build and check

- JDK **21**, Java/Kotlin bytecode **17**
- Gradle **8.13**, AGP **8.11.1**, Kotlin **2.2.21**
- Android **11 / API 30+**, compile/target SDK **36**, Build Tools **35.0.0**
- Compose BOM **2025.10.01**: UI/runtime/test **1.9.4**, Material 3 **1.4.0**
- Room **2.8.4**, KSP **2.2.21-2.0.5**, DataStore **1.1.7**, Robolectric **4.16.1**

Set `JAVA_HOME` and `ANDROID_HOME` to the JDK and Android SDK installations. Run the same host tests, release lint and unsigned APK build as GitHub Actions with the checked-in Gradle wrapper.

```sh
./gradlew --no-daemon --max-workers=2 :app:testDebugUnitTest :app:lintRelease :app:assembleRelease
```

To build the debug app and instrumentation suite locally, run

```sh
./gradlew --no-daemon --max-workers=2 :app:assembleDebug :app:assembleDebugAndroidTest
```

The application ID is `ing.ovenl.toast`. [The app build](app/build.gradle.kts)
defines the version name and version code. Find the APKs under
`app/build/outputs/apk/`. Run instrumentation tests on a fresh test profile.
They create and clear local data.

### Check the artwork and shaders

On Linux, use Python 3 with NumPy, Pillow and Mesa EGL. From the project root
run the following checks.

```sh
python3 scripts/generate-layercake-shaders.py --check
python3 -m unittest discover -s scripts/tests
```

These tests check the launcher artwork, shader sources, rendered animation
and release configuration. Test them on a physical device as well to assess
device-specific fonts, graphics and orientation changes.

See the [architecture](docs/architecture.md), [artwork sources](docs/assets.md)
and [dependency inventory](docs/source-inventory.md).

## License

Toast is available under the [MIT License](LICENSE). Third-party components
retain their own licenses. See the [bundled notices](app/src/main/assets/licenses/NOTICE.txt).
