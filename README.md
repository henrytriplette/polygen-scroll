# polygen·scroll

A collage and seamless-carousel maker for Android, in the
[triplet·design / antigrav-style](https://github.com/henrytriplette/antigrav-style) voice: black
ground, hairlines, one red accent, Doto read-outs. Sibling of `polygen-watch` and `polygen-icons`.

Everything is free and on the device: no account, no uploads, no subscription, no watermark.

<p align="center">
  <img src="docs/screenshots/home.png" alt="Home" width="270" />
  <img src="docs/screenshots/templates.png" alt="Template gallery" width="270" />
  <img src="docs/screenshots/editor.png" alt="Editor" width="270" />
</p>

## What it does

- **One continuous canvas.** Up to 20 panels in 4:5, 3:4, 1:1 or 9:16. Seams are dashed red lines;
  anything can straddle them.
- **Three quick starts.** *Panorama* works out how many panels one wide photo fills. *Photo dump*
  flows up to 40 photos into justified rows across the seams. *Blank* starts empty.
- **312 templates** in six groups (Seamless, Grids, Editorial, Scrapbook, Film, Minimal), each
  redrawn for all four ratios. *Fill with photos* fills every empty frame in one go; tap any frame
  to fill or replace just that one.
- **Freeform editing.** Photos, frames, text and 56 vector stickers and overlays (grain, halftone,
  tape, film, labels), with crop, corners, mats, shadows, opacity, layers and locking.
- **Seam-aware snapping** to panel edges and centres, the canvas and other items, with guide lines.
- **Undo and redo** for every change, 200 steps.
- **Autosave.** Writes are atomic, and the open project comes back after the system kills the app.
- **Swipe preview** of the real panels, then **export** as JPG or PNG at 1080 or 1440 wide, to the
  gallery or the share sheet, with a direct Instagram button when Instagram is installed.

## Gestures

| | |
| --- | --- |
| Tap | Select. An empty frame opens the photo picker |
| Double tap | Recrop a photo, edit text |
| Drag | Move the selected item. Anywhere else pans, so swiping can't knock things out of place |
| Corner / edge / knob | Scale / resize one side / rotate, snapping to 45° |
| Two fingers on the selection | Move, scale and rotate it |
| Two fingers elsewhere | Zoom the canvas |

## How it works

- **One renderer.** `render/SceneRenderer.kt` draws for the editor, previews, thumbnails and export,
  so what you arrange is what comes out.
- **Panels are drawn, not sliced.** Export renders each panel separately from the shared coordinate
  space. A 20-panel post never needs a 20-panel bitmap, and a photo crossing a seam lands on the
  same pixel from both sides.
- **The document is immutable.** A history entry is the previous `Project`; a gesture updates it
  live and pushes one entry when the finger lifts.
- **Projects own their photos.** Each is a folder of `project.json`, `thumb.jpg` and `photos/`.
  Imports are copied in with EXIF rotation baked, so a project needs no gallery permission and never
  breaks when an original moves. The app asks for no permissions at all.

## Layout

| Path | What |
| --- | --- |
| `model/` | Pure Kotlin: document, JSON, geometry and snapping, auto layout, templates |
| `render/` | Canvas drawing: scene, stickers and overlays, fonts |
| `data/` | Project store, photo import and caches, settings |
| `export/` | Panel rendering, MediaStore saves, share intents |
| `ui/` | Compose screens; `ui/editor/` holds the canvas, its gestures and the sheets |

## Build

```sh
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest           # model, snapping, every template on every ratio
./gradlew :app:connectedDebugAndroidTest   # real multi-touch on the canvas; uninstalls the app after
```

Release builds read signing from `keystore.properties` or the `POLYGEN_*` environment variables,
like the sibling apps; without either the release APK is left unsigned.

## Not in this version

- **Video.** Frames take still images only.
- **Direct posting.** Instagram offers no public way for an app to publish straight to a personal
  account, so the button hands the panels to Instagram's own share screen, in order.

Fonts are under the SIL Open Font License; see `app/src/main/res/raw/licenses.txt`. Screenshots use
generated test patterns.
