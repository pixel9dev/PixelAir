# PixelAir — KMP Airline Platform (SabreSonic PSS + Accelya FLX ONE BFF Architecture)

**PixelAir** is an enterprise-grade **Kotlin Multiplatform (KMP)** + **Jetpack Compose** + **Ktor BFF Middleware** reference architecture demonstrating end-to-end **SabreSonic PSS/DCS** and **Accelya FLX ONE / FLX Select (IATA NDC 21.3)** integration for modern airline mobile applications.

---

## Why This Architecture Exists

Neither **SabreSonic PSS** nor **Accelya FLX ONE / FLX Select** exposes a client-safe mobile SDK for direct production bookings:
1. **Zero Secrets in Mobile Binaries**: Sabre PCC/EPR/OAuth2 credentials and Accelya NDC API keys/mTLS certificates stay strictly inside the **Backend-for-Frontend (`:bff-server`)**. Android enforces SPKI Certificate Pinning (`network_security_config.xml` + `OkHttp CertificatePinner`) to the BFF tier.
2. **Server-Side XML/SOAP Normalization**: Accelya's IATA NDC 21.3 XML (`IATA_AirShoppingRS`, `IATA_SeatAvailabilityRS`) and Sabre `GetReservationRS` XML payloads are parsed with XXE-hardened DOM parsers inside `:bff-server` and projected into compact, strongly typed DTOs (`:shared:contract`).
3. **Dual-System Synchronization & Saga Guardrails**: Creating an Accelya NDC Order triggers mirrored PNR creation and electronic ticketing (`910-XXXXXXXXXX`) in SabreSonic PSS. PixelAir explicitly models `OrderSyncState` (`SYNCED`, `PENDING_PSS_SYNC`, `REACCOMMODATION_REQUIRED`, `CHECKED_IN`, `CANCELLED`), idempotent `OrderCreate`, and 3-D Secure 2 (`3DS2`) payment authorization.
4. **KMP Reuse & HarmonyOS Readiness**: Core domain logic, BFF networking, and SQLDelight offline caching live in pure KMP modules (`:shared:*`) with zero Android framework coupling, enabling Android, iOS, Desktop JVM, and HarmonyOS ArkTS/NAPI reuse.

---

## System Architecture

```mermaid
flowchart LR
    subgraph Clients["Multiplatform Clients"]
        AND["Android App<br/>(Jetpack Compose, RTL, WCAG 2.2 AA,<br/>Google Pay & Google Wallet Hooks)"]
        DSK["Desktop JVM App<br/>(Compose Desktop)"]
        IOS["iOS / HarmonyOS<br/>(KMP Shared Core Boundary)"]
    end

    subgraph KMP["Shared KMP Core (:shared:*)"]
        PRES[":shared:presentation<br/>MVI Store + Compose UI + EN/AR RTL"]
        DOM[":shared:domain<br/>UseCases + BCBP 2D Matrix"]
        NET[":shared:network<br/>Ktor Client + Cert Pinning + Loopback"]
        DB[":shared:database<br/>SQLDelight Offline Cache"]
        CON[":shared:contract<br/>DTOs + IATA Res.792 BCBP"]
    end

    subgraph BFF["Middleware Tier (:bff-server — Ktor Netty)"]
        ORCH["DualSystemOrchestrator<br/>Idempotency + Saga + Trace Buffer"]
        AUTH["SabreOAuthTokenManager<br/>Single-flight Mutex + 60s Skew"]
        XML["AccelyaNdcXmlParser<br/>XXE-Hardened NDC 21.3 XML Parser"]
        SABRE_AD["SabrePssAdapter<br/>PNR Mirror + DCS + Reaccommodation"]
        PSP["PaymentGatewayService<br/>PSP Routing + 3DS2 Verification"]
        WAL["GoogleWalletJwtBuilder<br/>FlightObject savetowallet Payload"]
    end

    subgraph Upstream["Enterprise Airline Systems (Simulated Fixtures)"]
        ACC["Accelya FLX ONE / Select<br/>IATA NDC 21.3 XML"]
        SAB["SabreSonic PSS / DCS<br/>OAuth2 + GetReservationRS"]
    end

    AND --> PRES
    DSK --> PRES
    IOS --> DOM
    PRES --> DOM --> NET --> ORCH
    NET --> DB
    CON -.shared contract.-> ORCH
    ORCH --> AUTH --> SAB
    ORCH --> XML --> ACC
    ORCH --> SABRE_AD --> SAB
    ORCH --> PSP
    ORCH --> WAL
```

---

## Dual-System Booking & Check-In Sequence

```mermaid
sequenceDiagram
    autonumber
    participant App as Android / KMP Client
    participant BFF as PixelAir Ktor BFF
    participant Accelya as Accelya FLX ONE (NDC 21.3)
    participant Sabre as SabreSonic PSS / DCS
    participant PSP as PSP / 3DS2 Gateway

    App->>BFF: POST /api/v1/flights/search (MCT -> LHR, OMR)
    BFF->>Sabre: v2/auth/token (OAuth2 Mutex cache)
    BFF->>Accelya: AirShoppingRQ -> Parse IATA_AirShoppingRS XML
    BFF-->>App: Normalized FlightOfferDto + Branded Fares

    App->>BFF: GET /api/v1/offers/{offerId}/seatmap
    BFF->>Accelya: SeatAvailabilityRQ -> Parse CabinDeck XML
    BFF-->>App: Business 1-2-1 & Economy 3-3 SeatMapResponse

    App->>BFF: POST /api/v1/offers/price (Seat + Ancillaries + Miles)
    BFF-->>App: OfferPriceResponse + FareGuaranteeToken

    App->>BFF: POST /api/v1/payments/3ds/initiate & /verify
    BFF->>PSP: EMV 3DS2 Challenge / Google Pay Token
    PSP-->>BFF: CAVV + pspTransactionId

    App->>BFF: POST /api/v1/orders (Idempotency-Key + FareGuarantee)
    BFF->>Accelya: OrderCreate -> NDC Order ID
    BFF->>Sabre: PSS Sync -> Mirrored PNR + e-Ticket (910-XXXXXXXXXX)
    BFF-->>App: BookingOrderDto (SYNCED / PENDING_PSS_SYNC)

    App->>BFF: POST /api/v1/checkin (Sabre DCS)
    BFF->>Sabre: ACS Check-In + Baggage Tag + IATA BCBP M1
    BFF-->>App: BoardingPassDto + Google Wallet FlightObject JWT
```

---

## Capability & Module Matrix

| Capability | Implementation Details | Module / Key Files |
|---|---|---|
| **Ktor BFF Middleware** | Standalone Netty server parsing real IATA NDC 21.3 & Sabre XML fixtures with RFC-7807 `BffErrorDto` | [DualSystemOrchestrator.kt](bff-server/src/main/kotlin/com/pixelair/bff/DualSystemOrchestrator.kt), [AccelyaNdcXmlParser.kt](bff-server/src/main/kotlin/com/pixelair/bff/AccelyaNdcXmlParser.kt) |
| **Sabre OAuth2 & DCS** | Single-flight `Mutex` OAuth2 cache, PNR mirror state machine, e-Ticket `910-*`, DCS check-in, reaccommodation | [SabreOAuthTokenManager.kt](bff-server/src/main/kotlin/com/pixelair/bff/SabreOAuthTokenManager.kt), [SabrePssAdapter.kt](bff-server/src/main/kotlin/com/pixelair/bff/SabrePssAdapter.kt) |
| **Shared BFF Contract & BCBP** | Multiplatform DTOs + IATA Resolution 792 BCBP M1 payload formatter + multi-currency formatting (`OMR`, `USD`, `AED`) | [ApiModels.kt](shared/contract/src/commonMain/kotlin/com/pixelair/contract/ApiModels.kt), [IataBcbpFormatter.kt](shared/contract/src/commonMain/kotlin/com/pixelair/contract/IataBcbpFormatter.kt) |
| **Pinned Ktor Client & Loopback** | OkHttp `CertificatePinner`, `Darwin` iOS stub, `X-Correlation-Id`, plus seamless loopback fallback for zero-setup APK demos | [BffEngineFactory.android.kt](shared/network/src/androidMain/kotlin/com/pixelair/network/BffEngineFactory.android.kt), [AirlineBookingRepositoryImpl.kt](shared/network/src/commonMain/kotlin/com/pixelair/network/AirlineBookingRepositoryImpl.kt) |
| **Offline-First SQLDelight** | Persists Orders, mirrored Sabre PNRs, issued BCBP boarding passes, and recent routes for airplane-mode access | [PixelAirDatabase.sq](shared/database/src/commonMain/sqldelight/com/pixelair/database/PixelAirDatabase.sq), [OfflineBookingCache.kt](shared/database/src/commonMain/kotlin/com/pixelair/database/OfflineBookingCache.kt) |
| **Airline UI, Seat Map & Loyalty** | Compose Multiplatform MVI store, interactive 787-9 seat map, 3DS2 modal, Sindbad-pattern loyalty portal, protocol trace drawer | [PixelAirStore.kt](shared/presentation/src/commonMain/kotlin/com/pixelair/presentation/state/PixelAirStore.kt), [InteractiveSeatMap.kt](shared/presentation/src/commonMain/kotlin/com/pixelair/presentation/components/InteractiveSeatMap.kt) |
| **Arabic RTL & WCAG 2.2 AA** | Live `EN / العربية` RTL layout mirroring, `values-ar` strings, >= 4.5:1 contrast tokens, >= 48dp touch targets, TalkBack semantics | [AppStrings.kt](shared/presentation/src/commonMain/kotlin/com/pixelair/presentation/i18n/AppStrings.kt), [PixelAirTheme.kt](shared/presentation/src/commonMain/kotlin/com/pixelair/presentation/theme/PixelAirTheme.kt) |
| **Android Native Capabilities** | EdgeToEdge, `network_security_config.xml`, deep links (`pixelair://booking/{pnr}`), Google Wallet JWT hooks, notification channel, R8 rules | [MainActivity.kt](androidApp/src/main/kotlin/com/pixelair/android/MainActivity.kt), [AndroidManifest.xml](androidApp/src/main/AndroidManifest.xml) |
| **Architecture Docs & CI** | 4 ADRs (incl. HarmonyOS ArkTS reuse), Sabre/Accelya Certification Matrix, GitHub Actions CI | [001-bff-for-sabre-accelya.md](docs/adr/001-bff-for-sabre-accelya.md), [CERTIFICATION_MATRIX.md](docs/CERTIFICATION_MATRIX.md), [ci.yml](.github/workflows/ci.yml) |

---

## Pre-Seeded Demo Scenarios

Try these directly inside the **My Trips** or **Architecture** tabs:
- **PNR `OMX92K`** (`PX-FLX-2026-8841`): Active `MCT → LHR` Business Suite booking ready for `OrderChange` seat swap, Sabre DCS Check-In, IATA BCBP barcode, and Google Wallet JWT inspection.
- **PNR `SLL47B`** (`PX-FLX-2026-7710`): Active `MCT → DXB` booking flagged with `REACCOMMODATION_REQUIRED` from SabreSonic PSS Sync — DCS Check-In enforces schedule confirmation before issuing a boarding pass.
- **Edge-Case Simulator (`Architecture` tab)**: Toggle `PSS_SYNC_DELAY`, `FARE_EXPIRED_409`, `THREE_DS_DECLINED`, or `SCHEDULE_CHANGE` before running checkout, and inspect the live **Protocol Trace** (`>_` icon in the top bar).
- **Demo Loyalty ID**: `PX-8840129` (PIN `2026`) • **Demo 3DS2 OTP**: `123456`.

---

## Quick Start

### 1. Run All Tests (BFF + KMP Shared + Android Unit Tests)
```bash
./gradlew :bff-server:test :shared:contract:jvmTest :shared:domain:jvmTest :shared:database:jvmTest :shared:network:jvmTest :shared:presentation:jvmTest :androidApp:testDebugUnitTest
```

### 2. Run the Live Ktor Sabre + Accelya BFF Middleware
```bash
./gradlew :bff-server:run
# Listens on http://0.0.0.0:8080 (health check: GET /health)
```

### 3. Run the Desktop Compose Client or Build Android APK
```bash
# Launch Desktop KMP App (automatically uses live BFF on :8080 or embedded loopback)
./gradlew :desktopApp:run

# Build Android Debug APK & Instrumentation Test APK
./gradlew :androidApp:assembleDebug :androidApp:assembleDebugAndroidTest
```

---

## Architecture Decision Records & Certification

- [ADR 001: Backend-for-Frontend (BFF) Middleware for SabreSonic PSS & Accelya FLX ONE](docs/adr/001-bff-for-sabre-accelya.md)
- [ADR 002: KMP Clean Architecture & HarmonyOS Reuse Strategy](docs/adr/002-kmp-clean-architecture-and-harmonyos-reuse.md)
- [ADR 003: Dual-System Sync, 3DS2 Payment Guardrails & Idempotency](docs/adr/003-dual-system-sync-and-3ds-idempotency.md)
- [ADR 004: Arabic RTL Localization & WCAG 2.2 AA Accessibility](docs/adr/004-rtl-arabic-and-wcag-2-2-aa.md)
- [Sabre & Accelya Functional Certification Readiness Matrix](docs/CERTIFICATION_MATRIX.md)
