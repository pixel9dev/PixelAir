# ADR 004: Arabic RTL Localization & WCAG 2.2 AA Accessibility

## Status
Accepted

## Context
Middle Eastern / international airline apps serve bilingual English (`LTR`) and Arabic (`RTL`) passengers and must comply with **WCAG 2.2 Level AA** for inclusive travel (including TalkBack screen-reader support across complex components like aircraft seat maps).

## Decision
1. **Bilingual RTL Architecture**:
   - Android manifest declares `android:supportsRtl="true"`, paired with `res/values/strings.xml` and `res/values-ar/strings.xml`.
   - `PixelAirApp` binds `LocalLayoutDirection` dynamically from `AppLanguage.isRtl`, enabling instant live switching between English (`LTR`) and Arabic (`RTL`) on every screen without process restart.
   - Localized bilingual fields (`cityEn`/`cityAr`, `familyNameEn`/`familyNameAr`, `reasonEn`/`reasonAr`) flow directly from BFF contracts.
2. **WCAG 2.2 AA Guardrails**:
   - **Color Contrast**: `PixelAirColors` pairs `#004D5A` / `#00323B` / `#8C4F0D` / `#455A64` against `#FFFFFF` and `#F6F8FA` (>= 4.5:1 contrast for body text) and `#F3C164` on `#00323B` dark headers.
   - **Target Size (SC 2.5.8 / Best Practice 48dp)**: Interactive chips, buttons, and aircraft seat map cells enforce `Modifier.defaultMinSize(minHeight = 48.dp)` / `Modifier.size(48.dp)`.
   - **Assistive Semantics**: `InteractiveSeatMap` exposes `contentDescription` (seat number, characteristics, price), `stateDescription` (Available/Selected/Occupied), and `Role.RadioButton`; section headers use `Modifier.semantics { heading() }`.
   - **Verification**: `PixelAirAccessibilityAndRtlTest` validates RTL layout switching and minimum `48.dp` touch target dimensions in Compose instrumentation tests.
