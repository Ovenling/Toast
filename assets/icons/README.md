# Toast icon

The SVG is the standalone Ovenling icon. The Android launcher uses the
[launcher master](../../docs/design/icon/toast-icon-source.png) and its
[Android resource generator](../../scripts/generate-launcher-icons.py).

Render the standalone export with ImageMagick and librsvg.

```sh
magick -background none assets/icons/toast.svg -depth 8 PNG32:assets/icons/toast.png
```

The PNG is a standalone export; Android packages the vector resources. No downloaded artwork or extra runtime dependency is used.
