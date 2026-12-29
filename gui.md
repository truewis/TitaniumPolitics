# Scene2D GUI notes

These notes describe the project's LibGDX Scene2D patterns, especially the map GUI. Sources are under
`core/src/main/java/com/truewisWorkshop/titaniumPolitics/ui/`.

## Actors, layout and draw order

- Scene2D draws sibling actors in their group order. `map/MapUI.kt` uses `restack()` to put the background behind
  connections, followed by corridor and place markers, with the open building marker last. Call it when changing
  those layers or their ordering.
- The map's `dataTable` holds absolutely positioned actors; ordinary table cells still determine its canvas size.
  Its coordinates are derived from place **x** and **z**, independently scaled to the canvas by
  `convertToScreenCoords()`. Map coordinates represent 100 m units.
- Scene2D rotations and scales use an actor's origin. Choose the pivot explicitly, for example
  `setOrigin(Align.center)` for a centered indicator. When scaling a group such as a `Table`, set
  `isTransform = true` so its children are transformed too. `map/PlaceMarker.kt` does this for quest markers and
  scales them inversely to map zoom.
- Custom `draw(batch, parentAlpha)` implementations must account for `parentAlpha` and the actor's color as
  appropriate. Non-interactive decorative actors should be `Touchable.disabled`.

## Skin and drawable discovery

- `EntryClass.create()` loads `assets/skin/titaniumSkin.skin` through the asset manager and assigns it to
  `Scene2DSkin.defaultSkin`. The skin defines styles, fonts, colors and named tinted drawables; its companion
  `assets/skin/titaniumSkin.atlas` lists texture regions and their image pages.
- Atlas region names are usable as skin drawables, for example `BasketGrunge` in `MeetingInformationVisuals.kt`
  and `Stroke5pxVertical` in `MeterOvalUI.kt`. An atlas region's `split` values describe nine-patch borders;
  `simpleBorder` and `simpleBorderWhite` have four-pixel splits.
- Tinting multiplies the existing drawable color. `BlackPx` is `white-pixel` already tinted black, so tinting it
  blue or red still looks black. Use the white `white-pixel` region for colored fills, either via an `Image` color
  or `defaultSkin.newDrawable("white-pixel", color)`. `SegmentedValueUI.kt` uses it for fills and outlines.
- In `AddInfoUI.kt`, a transparent button style uses a green checked drawable and a non-interactive,
  stretched `simpleBorderWhite` overlay. Fixed icon cells with `Scaling.fit` prevent icons overflowing the row.

The following PowerShell-compatible searches were used to inspect the atlas and skin:

```powershell
rg -n 'BasketGrunge|ChestGrunge' assets\skin\titaniumSkin.atlas
rg -n -C 9 'simpleBorder' assets\skin\titaniumSkin.atlas
rg -n '^.+\.png$' assets\skin\titaniumSkin.atlas
rg -n -C 5 'simpleBorder|Stroke[0-9]|white-pixel|docTitle' assets\skin\titaniumSkin.skin
```

Atlas pages appear as image filenames; a region belongs to the nearest preceding page header. Check its `xy`,
`size`, `rotate`, `orig`, `offset`, and `split` fields before inspecting the PNG. For example, the following
Pillow probe was used to inspect the border regions on `titaniumSkin7.png`:

```powershell
@'
from PIL import Image
im = Image.open('assets\\skin\\titaniumSkin7.png').convert('RGBA')
for name, x, y in [('simpleBorder', 1951, 1092), ('simpleBorderWhite', 1849, 837)]:
    area = im.crop((x, y, x + 64, y + 64))
    print(name, area.getbbox(), [area.getpixel((i, i)) for i in (0, 1, 2, 3, 4, 8, 32)])
'@ | python -
```

The probe requires Pillow; account for rotation and trimming when inspecting other regions.
`MeetingInformationVisualsTest` also parses `TextureAtlasData` to check icon names and uniqueness without loading
the atlas textures.

## Meeting bars and animation

- `SegmentedValueUI` lays out colored segments with a fixed total width; above six segments it shows a number in
  one colored bar. A `Label`'s font scale and available width control number size independently of its cell.
- `AgendaStrengthUI` places negative and positive bars against a shared `Stroke5pxVertical` separator. Negative
  cell padding overlaps the separator without adding a gap; `setRound(false)` preserves fractional positions.
- Filled segments use a transformed `Stack` with its origin centered at draw time, after layout has assigned its
  dimensions. The dark outlined background remains in place while the colored foreground scales. The decorative
  stack is non-interactive.
- `MeetingBarAnimations` tracks visual progress and bounce ages separately from game state. `MeetingUI` applies
  those scales each frame and carries animation state across bubble rebuilds, including briefly retaining resolved
  agendas until their animation finishes. Post simulation callbacks to the application thread before changing actors.
- Agenda resolution notices wait for their bar animation, then pause meeting animations and the engine thread until
  the player dismisses the queued `BlockingWarningUI` notice. The notice describes the applied or rejected effect.
- Quest and meeting-objective outcomes also use queued blocking notices, pausing meeting animations while visible.
- Quest detail markers track additions while the window is closed. Task rows animate their preferred height so the
  `VerticalGroup` slides adjacent rows, and outcome animations wait while blocking screens cover the task list.
- Mutuality effects resolve portrait images by character at draw time and convert their current coordinates into
  meeting coordinates. Their `ShapeDrawer` paths animate before the destination reaction; negative reactions hide and
  redraw the portrait temporarily, restoring it on completion or cancellation.
- Mutuality and player health/will reactions independently have a 25% chance of speaking one of two localized
  variants. Reaction keys use the character's speech-style bundle with `DefaultCharacter` fallback; player status
  effects follow changes in the integer values shown by its meters and queue while another reaction is playing.
- Meeting departure speech is shown before a leave or end action changes the meeting, so the departing character's
  portrait remains available. `LeaveMeeting` lines come from character speech styles with the usual default fallback.

## Scrolling, zoom and culling

- `MapUI` wraps the map table in `ZoomLayer`, a `WidgetGroup`. It scales the transformed content at origin `(0, 0)`,
  reports scaled preferred dimensions to the `ScrollPane`, and converts the pane's culling rectangle back to
  unscaled content coordinates by dividing by zoom.
- ScrollPane's `scrollY` is measured downward from the content's top, unlike the map's upward y-axis.
  `centerOnPoint()` validates the pane, converts an unscaled map point to zoomed coordinates, sets the scroll
  position and updates visual scroll. Initial focus is deferred until the pane has nonzero dimensions in `act()`.
- Group culling uses actor bounds, not the geometry of a rotated drawing. `map/Connection.kt` uses a padded
  axis-aligned bounding box enclosing the entire line so visible connections are not culled prematurely.
- `TiledDrawable` cannot draw a rotated tile. `Connection` instead draws a repeating `TextureRegion` quad with
  `Batch.draw`, setting the quad's origin at the start of the line's center to keep its thickness centered.

## UI integration

- UI changes originating from simulation or background threads should be posted to the LibGDX application thread
  with `Gdx.app.postRunnable { ... }`; see `AlertUI.kt` and `ClockUI.kt`.
- Reuse `Scene2DSkin.defaultSkin` for existing styles and drawables. `CapsuleStage.kt` loads map textures from
  `MapArt.allPaths`, and `MapArt.kt` resolves them through its asset manager.
- Player-facing strings belong in the `ReadOnly` localization bundles rather than hardcoded UI text.
- The map background brushes have SVG sources and generated PNGs in `assets/map/brushes/`. Regenerate the PNGs
  with `python tools/rasterize_brushes.py` after changing those SVGs.
- Meeting agenda support/attack effects use SVG sources and runtime PNGs in `assets/meeting/effects/`; regenerate
  them with `python tools/rasterize_meeting_effects.py` after changing the SVGs.
