# ADR 001: Backend-for-Frontend (BFF) Middleware for SabreSonic PSS & Accelya FLX ONE

## Status
Accepted

## Context
Integrating **Accelya FLX ONE / FLX Select (IATA NDC 21.3)** and **SabreSonic PSS / DCS** into a mobile airline client presents four structural challenges:
1. **Credential & Certificate Security**: Neither Sabre (PCC, EPR, Client ID/Secret) nor Accelya (mTLS client certificates, NDC API keys) provides a client-safe mobile SDK. Embedding credentials inside an Android APK exposes them to static reverse engineering.
2. **Payload & Schema Weight**: Raw `IATA_AirShoppingRS`, `IATA_SeatAvailabilityRS`, and Sabre `GetReservationRS` XML/SOAP documents are deeply nested and hundreds of kilobytes per call — wasteful over unstable airport cellular links and expensive to parse on low-end Android devices.
3. **OAuth 2.0 Token Pooling**: Sabre REST APIs require OAuth 2.0 Client Credentials tokens shared at the application/PCC tier rather than per-device.
4. **Dual-System State Orchestration**: Creating an Accelya NDC Order triggers mirrored PNR creation and electronic ticketing (`910-XXXXXXXXXX`) in SabreSonic PSS via PSS Sync.

## Decision
All mobile clients (`:androidApp`, `:desktopApp`, iOS) communicate exclusively with `:bff-server` over HTTPS/JSON using shared contracts in `:shared:contract`.
- `SabreOAuthTokenManager` caches and refreshes Sabre tokens via single-flight `Mutex` synchronization with a 60-second expiry skew.
- `AccelyaNdcXmlParser` parses IATA NDC 21.3 XML documents server-side with hardened XXE-disabled DOM parsing and maps them to compact mobile DTOs.
- `DualSystemOrchestrator` coordinates Offer/Order lifecycle, Sabre PNR mirroring, DCS check-in, and structured `BffErrorDto` normalization.
- Android enforces SPKI certificate pinning (`network_security_config.xml` + `OkHttp CertificatePinner`) to the BFF endpoint.

## Consequences
- Zero airline/PSS secrets or XML parsers live in the mobile binary.
- Mobile payloads shrink dramatically and adapt cleanly to multi-currency (`OMR`, `USD`, `AED`) and bilingual (`EN`/`AR`) display.
- Requires operating a stateless/horizontally scalable BFF tier with distributed idempotency & token cache (simulated in-memory in `:bff-server` for local verification).
