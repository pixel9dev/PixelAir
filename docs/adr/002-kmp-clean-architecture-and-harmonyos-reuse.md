# ADR 002: KMP Clean Architecture & HarmonyOS Reuse Strategy

## Status
Accepted

## Context
Modern airline mobile platforms increasingly target Android, iOS, and alternative ecosystems such as **HarmonyOS (ArkTS)** while requiring strict testability, offline resilience, and fast team scalability.

## Decision
Business logic, BFF networking, offline caching, and state orchestration are isolated in Kotlin Multiplatform modules:
- `:shared:contract` — Versioned BFF API DTOs and IATA BCBP Resolution 792 formatter (`IataBcbpFormatter`).
- `:shared:domain` — Pure Kotlin repository interfaces, use cases (`SearchFlightsUseCase`, `CheckoutOrderUseCase`), and 2D barcode matrix generator (`BarcodeMatrixGenerator`).
- `:shared:network` — Ktor HTTP client with platform TLS engines (`OkHttp` pinned on Android/JVM, `Darwin` on iOS), loopback fallback engine, and offline cache coordination.
- `:shared:database` — SQLDelight (`PixelAirDatabase.sq`) offline persistence for Orders, Sabre PNRs, and IATA BCBP boarding passes.
- `:shared:presentation` — Compose Multiplatform MVI store (`PixelAirStore`) and WCAG 2.2 AA / Arabic RTL UI components.

## HarmonyOS / ArkTS Evaluation Path
Because `:shared:contract`, `:shared:domain`, `:shared:network`, and `:shared:database` contain **zero Android framework imports**:
1. **Shared Core Compilation**: Kotlin/Native targets (`linuxArm64` / OHOS NDK toolchain) can compile the pure Kotlin domain, contract, and Ktor/SQLDelight data core into a native C-ABI shared library (`.so`) bridged to ArkTS via HarmonyOS **Node-API (NAPI)** (`@ohos` native module), or expose an async state bridge mirroring `PixelAirStore`.
2. **Thin Native UI Shell**: HarmonyOS ArkUI/ArkTS views consume the same `PixelAirUiState` snapshots and dispatch the same actions as Jetpack Compose on Android and Compose Multiplatform on Desktop/iOS, maximizing domain reuse without duplicating Sabre/Accelya business rules or BCBP formatting.
