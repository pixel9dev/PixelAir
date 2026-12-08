# ADR 003: Dual-System Sync, 3DS2 Payment Guardrails & Idempotency

## Status
Accepted

## Context
During airline checkout, a traveler can authorize a 3-D Secure 2 (3DS2) card payment or Google Pay token while Accelya FLX ONE `OrderTimeLimit` expires or SabreSonic PSS Sync lags asynchronously. Without strict state separation, retries can double-charge travelers or create orphan PNRs.

## Decision
1. **Two-Phase Payment & Order Creation**:
   - Step 1: `POST /api/v1/payments/3ds/initiate` & `/verify` obtain a PSP authorization token (`cavvToken`, `pspTransactionId`).
   - Step 2: `POST /api/v1/orders` requires both `fareGuaranteeToken` and a client-generated `Idempotency-Key` header/field. Replaying the same `Idempotency-Key` returns the previously created `BookingOrderDto` and Sabre PNR (`201 Created`) without issuing duplicate bookings.
2. **Explicit Dual-System Sync States (`OrderSyncState`)**:
   - `SYNCED`: Accelya Order and Sabre PNR + e-Ticket (`910-XXXXXXXXXX`) are aligned and DCS-ready.
   - `PENDING_PSS_SYNC`: Accelya Order succeeded while Sabre PNR mirroring settles asynchronously; polling/refreshing via `OrderRetrieve` reconciles to `SYNCED`.
   - `REACCOMMODATION_REQUIRED`: Sabre PSS Sync pushed a schedule or gate change; DCS Check-In (`POST /api/v1/checkin`) returns `409 REACCOMMODATION_PENDING` until the passenger explicitly confirms the new schedule.
   - `CANCELLED`: Synchronized `OrderCancel` + Sabre PNR void/refund calculation.
3. **Interactive Edge-Case Simulator**:
   The app's Architecture tab allows engineering reviewers to toggle `PSS_SYNC_DELAY`, `FARE_EXPIRED_409`, `THREE_DS_DECLINED`, and `SCHEDULE_CHANGE` to verify error recovery live.
