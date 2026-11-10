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
  anything can straddle them. Panels can be inserted, duplicated, deleted or moved anywhere in the
  post, and their contents travel with them.
- **Three quick starts.** *Panorama* works out how many panels one wide photo fills. *Photo dump*
  flows up to 40 photos into justified rows across the seams. *Blank* starts empty.
- **312 templates** in six groups (Seamless, Grids, Editorial, Scrapbook, Film, Minimal), each
  redrawn for all four ratios. *Fill with photos* fills every empty frame in one go; tap any frame
  to fill or replace just that one.
- **Freeform editing.** Photos, frames, text in 17 typefaces, 56 vector stickers and overlays
  (grain, halftone, tape, film, labels) and over 300 emoji, with crop, corners, mats, shadows,
  opacity, layers and locking. Hold a photo to carry it onto another frame and swap the two.
- **Shaped frames.** Oval, arch, pill, hexagon, diamond, heart, star, flower, postage stamp and
  torn paper. Mats and shadows follow the shape.
- **Cut-outs.** Lift the subject out of any photo; it lands exactly over itself, ready to pull
  out of its frame, with an outline and a shadow that follow its edge.
- **One look for the whole post.** Twelve presets after the classic rangefinder renderings and
  film stocks (Classic, Vivid, Natural, Chrome, Faded, Expired, Teal, Mono, Mono HC, Selenium,
  Sepia, Blue), plus exposure, contrast, colour, warmth, fade, vignette, film grain and light
  leaks. Applied to every photo and clip.
- **Video in frames.** Any frame takes a clip. Trim it on a filmstrip, play it in the editor and
  preview, and panels with video export as MP4, so a post can mix stills and moving panels.
- **Motion for stills.** Zoom in or out, or slide left, right, up or down, over 3 to 15 seconds.
  A moving photo turns its panel into a video, so a post of photos alone can still move.
- **Sound.** Clips keep their own sound, or mute one from its toolbar. Add music from any audio
  file, choose where it starts by ear, and it carries on from one video panel to the next as
  people swipe, under every panel or only the video ones.
- **Seam-aware snapping** to panel edges and centres, the canvas and other items, with guide lines.
- **Undo and redo** for every change, 200 steps.
- **Autosave.** Writes are atomic, and the open project comes back after the system kills the app.
- **Backups.** *Back up* saves a project with its photos and clips as one zip, anywhere the file
  picker reaches (Drive included); *Restore a backup* brings it back as a new project, on this
  phone or another.
- **Swipe preview** of the real panels with clips playing, a strip view, and a **profile grid**
  view that shows the first panel as a 3:4 tile with the part the grid crops away shaded.
- **Export** as JPG or PNG at 1080 or 1440 wide, to the gallery or the share sheet, with a direct
  Instagram button when Instagram is installed.

## Gestures

| | |
| --- | --- |
| Tap | Select. An empty frame opens the photo picker |
| Double tap | Recrop a photo, edit text |
| Hold a photo, then drag | Carry it onto another frame to swap them; hold at the screen edge to scroll |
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
- **Photos are decoded for the size they occupy.** Off-screen items are skipped, and the editor
  decodes each photo for its size on screen in power-of-two steps, showing the nearest size it has
  until the right one lands. A GPU only keeps a screenful or two of textures, so anything larger
  gets re-uploaded on every frame. Export skips everything outside the panel it is drawing.
- **A clip is a still that can move.** A video frame keeps the frame at its trim start as an
  ordinary photo, so thumbnails and the strip draw it like any other. Playing, in the editor and
  preview, decodes the clips on screen with `MediaCodec` on one shared clock, a few hundred pixels
  across, into a ring of bitmaps the canvas draws from. Export decodes each clip at full size,
  converts only the frames it shows, and feeds the rendered panel to an H.264 encoder through
  EGL, which stamps every frame with its exact time. Portrait phone clips are turned upright from
  their rotation tag, and a trimmed clip seeks straight to its start.
- **A panel's plan decides what it becomes.** `model/Motion.kt` works out, before anything is
  drawn, which panels are videos, how long each runs (its longest clip, or the motion length) and
  where in the music each one picks up. A move is just the photo's own zoom and pan eased over
  time, so the renderer needs nothing new, and the player's clock drives the same move on screen.
- **Sound is mixed, then muxed.** `export/AudioMix.kt` decodes each clip's sound and the music with
  `MediaCodec`, resamples them to 48 kHz stereo, loops trimmed clips and wraps the music round,
  adds them up (turning the whole mix down if it would clip) and encodes AAC. The video encoder
  writes those packets alongside the frames they play under.
- **Looks cost nothing per pixel.** A look folds into one colour matrix the GPU applies as it
  draws each photo, then vignette, light leak and grain are laid over each frame in its own
  shape (`render/Film.kt`), so it works the same on stills, playing clips and the export. Grain
  is one fixed noise tile blended in overlay; on small previews each grain grows to a screen
  pixel so it doesn't average away.
- **Cut-outs run on the phone.** ML Kit's subject segmentation finds the subject; its model is
  fetched once by Google Play services, outside this app, and the app holds no internet permission
  (it's stripped from ML Kit's manifest), so photos never leave the device.
- **Emoji and the extra typefaces come from the phone.** Nothing extra ships in the APK; the extra
  faces are Android's standard font families, so a maker's own fonts may change them a little.
- **The document is immutable.** A history entry is the previous `Project`; a gesture updates it
  live and pushes one entry when the finger lifts.
- **Projects own their photos.** Each is a folder of `project.json`, `thumb.jpg` and `photos/`.
  Imports are copied in with EXIF rotation baked, so a project needs no gallery permission and never
  breaks when an original moves. The app asks for no runtime permissions. A backup is that folder
  zipped, keeping only the photos the project uses; restoring takes only those names, so a
  damaged or hand-made zip can't write anywhere else.

## Layout

| Path | What |
| --- | --- |
| `model/` | Pure Kotlin: document, JSON, geometry and snapping, auto layout, templates |
| `render/` | Canvas drawing: scene, stickers and overlays, fonts |
| `data/` | Project store, photo import and caches, settings |
| `export/` | Panel rendering, video and sound encoding, MediaStore saves, share intents |
| `ui/` | Compose screens; `ui/editor/` holds the canvas, its gestures and the sheets |

## Build

```sh
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest           # model, snapping, every template on every ratio
./gradlew :app:connectedDebugAndroidTest   # real multi-touch, photo pipeline, video round trips; uninstalls the app after
```

Release builds read signing from `keystore.properties` or the `POLYGEN_*` environment variables,
like the sibling apps; without either the release APK is left unsigned.

## Heavy projects

Measured on the release build through the real photo picker, on an emulator (Pixel 8 profile, API
36) with 2.5 GB of RAM, using true 50 MP JPEGs. The 6 GB row is a cold boot with more memory.

| Test | Before tuning | After |
| --- | --- | --- |
| Import 40 photos, peak memory | 736 MB | 314 MB (37 photos, about 0.8 s each) |
| Panning 40 photos, typical frame | 250 ms | 17 ms on small frames, the same as an empty canvas |
| Panning, 20 panels with 40 large frames (6 GB) | not measured | 17 ms, the same as an empty canvas |
| Export 17 panels at 1440 JPG | 121 s | 8.6 s, every pixel identical to the slow export |
| Export 20 panels with 40 large frames at 1440 PNG | not measured | 19.8 s, 403 MB peak |

Occasional long frames remain in these runs, but an empty canvas and Android's own Settings show
them at the same rate on that emulator, so they can't be told apart from the app here. Smoothness
on a real phone hasn't been measured.

## Not in this version

- **Sound while editing.** The editor and preview play clips silently; *Listen* in the Sound sheet
  plays the music alone. The mix is only heard in the export.
- **Sound levels per clip.** A clip's sound is on or off; only the music has a volume.
- **Per-clip timing.** A panel runs as long as its longest trimmed clip, up to a minute, and
  shorter clips loop; clips can't yet be offset against each other or slowed down.
- **Cut-outs without Google Play services.** Phones without it get a message instead.
- **Moving grain.** Grain holds still over a playing clip instead of changing every frame.
- **Direct posting.** Instagram offers no public way for an app to publish straight to a personal
  account, so the button hands the panels to Instagram's own share screen, in order.

Fonts are under the SIL Open Font License; see `app/src/main/res/raw/licenses.txt`. Screenshots use
generated test patterns.
