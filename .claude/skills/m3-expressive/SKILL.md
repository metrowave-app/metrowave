---
name: m3-expressive
description: >
  Material 3 Expressive rules for MetroWave's Compose UI. Use when building or
  restyling screens, buttons, cards, lists, shapes, motion or adaptive layouts.
user-invokable: true
---

# Material 3 Expressive in MetroWave

Read `AGENTS.md` first. Strings go in `composeResources/values/strings.xml`, and any shared code must still work on Android, desktop and iOS.

## 1. Use theme tokens, never raw values

- Colors: `MaterialTheme.colorScheme.*` roles (`primary`, `surfaceContainerHigh`, `onSurfaceVariant`). Accent colors for a provider are the only allowed fixed colors, and they live in one place (`ProviderDashboard.kt`).
- Shapes: `MaterialTheme.shapes`, `ButtonDefaults.shapes()`, `IconButtonDefaults.shapes()`, `MaterialShapes.*` with `toPolygonShape()` from `ui/utils/ShapeUtils.kt`. Use `segmentedGroupShape(...)` for grouped rows.
- Type: `MaterialTheme.typography.*`, including the emphasized variants such as `titleLargeEmphasized`. No `fontSize` literals.
- Spacing: multiples of 4 dp. Repeated values become a named constant.
- Exceptions: a pixel size that the platform needs, or artwork dimensions, may stay as literals.

## 2. Motion

- Use the M3 motion scheme (`MaterialTheme.motionScheme`) for springs. The codebase uses `motionScheme` in about 150 places, so follow nearby code for the spec you need rather than custom durations.
- Interruptions: animate to a new target with `animateXAsState` or `Animatable.animateTo` so that a new tap replaces the running animation. Do not queue animations.
- Reduced motion: call `rememberReducedMotion()` (`ui/theme`), as `LyricsTranslationShimmer.kt` does. When it is true, use a `snap()` spec or skip looping animations such as the wavy progress indicators.

## 3. Check before using experimental M3E APIs

- Read `gradle/libs.versions.toml` (`composeMaterial3`) and grep the installed Material3 artifact or an existing call site before you use a new API.
- Opt in at file level with `@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)`, as the existing files do. Never opt in by suppressing across a whole module.
- Prefer components the codebase already uses: `LargeFlexibleTopAppBar`, `ContainedLoadingIndicator`, `LinearWavyProgressIndicator`, `ButtonGroup` (33 uses), `FilledTonalButton`.

## 4. Adaptive layout and accessibility

- Choose a layout with `currentWindowAdaptiveInfo()` (used in 12 places) and its window size class (compact, medium, expanded). Do not check the device type.
- Foldables: the codebase does not use `FoldingFeature` yet. Check the adaptive library's docs and an existing call site before you add it, and keep controls off the hinge.
- Touch targets are at least 48 dp. The codebase does not use `minimumInteractiveComponentSize()`; check the Compose docs and existing components before you rely on it.
- Text contrast is at least 4.5:1 for body text and 3:1 for large text. Never place text on a provider accent without checking contrast; use `onPrimary`-style roles.
- Every icon button has a `contentDescription` from `stringResource`.

## Checklist before you finish

- [ ] No hex colors or `dp` shapes outside the allowed exceptions.
- [ ] Experimental APIs are checked against the version catalog and opted in per file.
- [ ] Motion has an interruption and a reduced-motion path.
- [ ] Layout works at compact, medium and expanded widths.
- [ ] Touch targets and contrast meet the minimums above.
