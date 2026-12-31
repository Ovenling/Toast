# Toast artwork and fonts

## Launcher

The [512 × 512 PNG](design/icon/toast-icon-source.png) is the master image for
the Android launcher. Its SHA-256 is
`0a394e9778870e2246b75e63736e36469a5edeeffa80e6c6f49577346c9b7276`.

Run `python3 scripts/generate-launcher-icons.py` from the repository root
with Pillow and NumPy installed to regenerate all five Android densities.
The script separates the flat background and centers a 72 dp canvas within
the adaptive icon's 108 dp bounds. Round and monochrome versions use the
same artwork. The generated manifest goes to
`app/build/verification/launcher-icon/`.

The [standalone icon](../assets/icons/) includes its own SVG and PNG export.

## Themes and fonts

Toast draws its own theme patterns and illustrations. The
[Layercake source register](layercake-source/README.md) explains how to
regenerate the bundled GLSL shaders and validate the originals. The
[Synthwave test fixture](../scripts/tests/fixtures/synthwave-v1.frag) is
the earlier shader used to measure changes in animation flicker.

Android supplies the installed fonts. Toast bundles no font files.

## Material Design icons

The [packaged Apache 2.0 license](../app/src/main/assets/licenses/MaterialIcons-Apache-2.0.txt)
covers the Google Material Design Icons used in the app.

The first four Android vectors use paths from Google’s 24 px outlined Material icons, retrieved on 6 October 2026. Open in Full converts an SVG polygon into a closed path with the same vertices.

| Icon | Source SVG SHA-256 | Source |
| --- | --- | --- |
| `history` | `f31421e8e3ba19ff3fcd9affe72875171570ea405a4cbd114acecf0024f347e7` | [Official SVG](https://raw.githubusercontent.com/google/material-design-icons/master/src/action/history/materialiconsoutlined/24px.svg) |
| `settings` | `814b7a6eea050c073d4a8d7b1f72512b0bd4f71b33beb584c8063fb0bfa78d41` | [Official SVG](https://raw.githubusercontent.com/google/material-design-icons/master/src/action/settings/materialiconsoutlined/24px.svg) |
| `open_in_full` | `dbd1984fee4d381eec3f10d2a3258033ae0898e5392f500363f99a6c60c44321` | [Official SVG](https://raw.githubusercontent.com/google/material-design-icons/master/src/action/open_in_full/materialiconsoutlined/24px.svg) |
| `chevron_right` | `dd80108de070d899de9b4ce1ae7c80a459e5d9ef21d9c4aae4528afcddcf9895` | [Official SVG](https://raw.githubusercontent.com/google/material-design-icons/master/src/navigation/chevron_right/materialiconsoutlined/24px.svg) |

The upstream license has SHA-256 `58d1e17ffe5109a7ae296caafcadfdbe6a7d176f0bc4ab01e12a689b0499d8bd`. The links follow the upstream branch. Use the recorded hashes to identify the original bytes.

## Companion icons

Toast uses the original paths from [six outlined Material SVGs](design/material-icons/) in its Android vectors. The source files were retrieved on 6 October 2026.

| Icon | SVG SHA-256 | Official source |
| --- | --- | --- |
| `arrow_back` | `5eab5a4557e97143f2166479366672a76bbc31d805be62efa75c7d1a10e13cf2` | [SVG](https://raw.githubusercontent.com/google/material-design-icons/master/src/navigation/arrow_back/materialiconsoutlined/24px.svg) |
| `search` | `4679a3ccd253f707eeacf7edbb2fb3e395174b690a9ca55ab5fe8a3826002625` | [SVG](https://raw.githubusercontent.com/google/material-design-icons/master/src/action/search/materialiconsoutlined/24px.svg) |
| `delete_outline` | `7b5a961d9057b001389f9e27d8c61f6d30e6b01606e0cffd8f20e3831d5e845b` | [SVG](https://raw.githubusercontent.com/google/material-design-icons/master/src/action/delete_outline/materialiconsoutlined/24px.svg) |
| `check` | `e7bd57a6f37125b7363cfc9fb11f8c1dc9aec12003c94e96329d1cca5c11d8f8` | [SVG](https://raw.githubusercontent.com/google/material-design-icons/master/src/navigation/check/materialiconsoutlined/24px.svg) |
| `tune` | `f8e07b768e504bf5fe300e1b588532d5abd6e38dc7f06de8cef660946a75747d` | [SVG](https://raw.githubusercontent.com/google/material-design-icons/master/src/image/tune/materialiconsoutlined/24px.svg) |
| `expand_more` | `5295578525e1a0b07f046e994fe32f108913debeac3053ed37124200bb44924f` | [SVG](https://raw.githubusercontent.com/google/material-design-icons/master/src/navigation/expand_more/materialiconsoutlined/24px.svg) |

## Favorites action icons

The Favorites star and star-outline paths are normalized from Google Material Design Icons (Apache 2.0, existing packaged license). The Android paths preserve the official coordinates.

| Resource | Official SVG SHA-256 | Official source |
| --- | --- | --- |
| `ic_star_filled.xml` | `b476baf36b66c81802396e090b842d7a84269f1f8aff197af6862ec890441c75` | [star](https://raw.githubusercontent.com/google/material-design-icons/master/src/toggle/star/materialicons/24px.svg) |
| `ic_star_outline.xml` | `6ae5eb8927c63230fc9cc97d1508f1edc6f224b7bdd726e2f1bec96416d010c5` | [star_outline](https://raw.githubusercontent.com/google/material-design-icons/master/src/toggle/star_outline/materialicons/24px.svg) |

The filled Android vector has SHA-256 `e635a1fa60baafbea4cbc9fe8c6ce7a212fe2f1555e35d7528bc76522b8086b1`. The outline has SHA-256 `5d792c711519853ae0533b7b95abcc9e5eae922f7ca5226ed5992f62c1467155`.

## Theme picker overflow icon

`ic_more_vert.xml` uses the unchanged Google Material Icons more_vert path, retrieved 11 October 2026 from [the official SVG](https://raw.githubusercontent.com/google/material-design-icons/master/src/navigation/more_vert/materialicons/24px.svg). It uses the existing packaged Apache 2.0 license and notice. No runtime dependency or network access is added. The Android vector has SHA-256 `b0ddf50831e31ed589ccb1a43c731be8c5525cb6b7501984c1e40a4ce4f45e0f`.
