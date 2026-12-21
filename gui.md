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
