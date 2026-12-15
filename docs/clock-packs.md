# LiquidBar clock packs (v1)

Create a ZIP with `clock.json` at its root and optionally `font.ttf` or `font.otf`. For an APK, put those same files under `assets/liquidbar-clock/`. LiquidBar reads assets only; it does not install the APK or execute any code. Ordinary third-party APKs are not compatible unless they contain this manifest.

```json
{"version":1,"name":"My stacked clock","layout":"stacked","showDate":true,"size":28,"position":15,"hue":195,"font":"font.ttf"}
```

Omit `font` to use the built-in thin font. Use a font you have permission to redistribute. Layout: `horizontal` or `stacked`; size 8–38 percent of width; position 8–65 percent of height; hue 0–360 (0=white). ZIP/APK ≤32 MB, font ≤2 MB, manifest ≤8 KB. Import in Home cover clock > Import clock ZIP / APK. Imported size/position/color can be edited afterwards. The clock uses current local time, not a screenshot. Only one imported pack is stored locally at a time. Unsupported files leave the previous pack intact.

## Ordinary font imports

Raw TTF/OTF files and ZIP/APK archives containing TTF/OTF fonts are also supported without a clock.json manifest. When multiple fonts are present, select one by filename. Only the chosen font is imported, and the clock uses LiquidBar's live renderer rather than third-party code. Arbitrary APK clock layouts are not recreated. Existing explicit manifests still take precedence. The same archive and font size limits apply.
