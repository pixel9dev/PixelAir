# Sabre PSS & Accelya FLX ONE Certification Readiness Matrix

Airline production credentials require functional certification (typically 4–8 weeks) across happy-path retailing, dual-system edge cases, and DCS check-in. This matrix tracks PixelAir's coverage across the BFF, KMP shared core, and UI layers.

| # | Certification Scenario | Upstream Systems | BFF Endpoint / Mechanism | Verification Coverage |
|---|---|---|---|---|
| 1 | Multi-fare `AirShopping` & `OfferPrice` normalization | Accelya FLX ONE (NDC 21.3 XML) | `POST /api/v1/flights/search`, `POST /api/v1/offers/price` | `BffOrchestrationTest.fullEndToEndNdcShopPayOrderSyncCheckInAndWalletFlow` |
| 2 | Sabre OAuth 2.0 caching & secret redaction | SabreSonic REST Auth v2 | `SabreOAuthTokenManager` (single-flight Mutex, 60s skew) | `BffOrchestrationTest.sabreOAuthTokenManagerCachesAndProactivelyRefreshesWithin60sSkew` |
| 3 | Interactive `SeatAvailability` & paid exit-row ancillaries | Accelya NDC 21.3 | `GET /api/v1/offers/{offerId}/seatmap` | `AccelyaNdcXmlParser.parseSeatAvailabilityXml` + `InteractiveSeatMap` |
| 4 | Payment routing (`3DS2` / Google Pay) & Idempotent `OrderCreate` | PSP + Accelya + Sabre PSS Sync | `POST /api/v1/payments/3ds/*`, `POST /api/v1/orders` (`Idempotency-Key`) | `BffOrchestrationTest` idempotency replay assertions |
| 5 | Asynchronous PSS Sync lag recovery | Accelya Order -> Sabre PNR Mirror | `OrderSyncState.PENDING_PSS_SYNC` -> `OrderRetrieve` reconciliation | `DualSystemOrchestrator` + `FailureSimulationMode.PSS_SYNC_DELAY` |
| 6 | Expired NDC Offer (`409 Conflict`) guard | Accelya FLX ONE | `BffErrorDto(errorCode="NDC_OFFER_EXPIRED", httpStatus=409)` | `PixelAirNetworkTest.mockEngineParsesStructuredBffConflictErrorOnExpiredOffer` |
| 7 | Involuntary schedule change & reaccommodation gate | SabreSonic PSS Sync -> DCS | `POST /api/v1/orders/{orderId}/reaccommodation/accept` | `BffOrchestrationTest.pssSyncDelayAndReaccommodationGuardrailsBehaveDeterministically` |
| 8 | Voluntary seat change & cancellation refund quote | Accelya `OrderChange` / `OrderCancel` + Sabre | `PATCH /api/v1/orders/{orderId}/seats`, `POST /api/v1/orders/{orderId}/cancel` | `DualSystemOrchestrator.changeSeat`, `cancelOrder` |
| 9 | Sabre DCS Check-In, IATA Res. 792 BCBP & Google Wallet | Sabre DCS + Google Wallet Passes | `POST /api/v1/checkin`, `POST /api/v1/wallet/boarding-pass-jwt` | `ContractFormattingTest` + `BffOrchestrationTest` + `GoogleWalletJwtBuilder` |
| 10 | Airplane-mode itinerary & boarding pass availability | Mobile Client | SQLDelight `OfflineBookingCache` | `OfflineBookingCacheTest` + `PixelAirNetworkTest` offline fallback |
