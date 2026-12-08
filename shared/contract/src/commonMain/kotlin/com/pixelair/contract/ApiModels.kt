package com.pixelair.contract

import kotlinx.serialization.Serializable

@Serializable
enum class CurrencyCode(val symbol: String, val decimals: Int) {
    OMR("OMR", 3),
    USD("$", 2),
    AED("AED", 2)
}

@Serializable
enum class CabinClass {
    ECONOMY,
    BUSINESS
}

@Serializable
enum class FareFamilyCode {
    ECONOMY_SAVER,
    ECONOMY_FLEX,
    BUSINESS_LITE,
    BUSINESS_SUITE
}

@Serializable
enum class OrderSyncState {
    SYNCED,
    PENDING_PSS_SYNC,
    REACCOMMODATION_REQUIRED,
    PAYMENT_RECONCILING,
    CHECKED_IN,
    CANCELLED
}

@Serializable
enum class FailureSimulationMode {
    NONE,
    PSS_SYNC_DELAY,
    FARE_EXPIRED_409,
    THREE_DS_DECLINED,
    SCHEDULE_CHANGE
}

@Serializable
enum class PaymentMethodType {
    GOOGLE_PAY,
    CARD_3DS,
    MILES_PLUS_CARD
}

@Serializable
enum class SeatAvailabilityStatus {
    AVAILABLE,
    OCCUPIED,
    BLOCKED,
    SELECTED
}

@Serializable
enum class SeatCharacteristic {
    WINDOW,
    AISLE,
    MIDDLE,
    EXIT_ROW,
    EXTRA_LEGROOM,
    BASSINET,
    ACCESSIBLE,
    LIE_FLAT_SUITE
}

@Serializable
enum class LoyaltyTier {
    BLUE,
    SILVER,
    GOLD,
    PLATINUM
}

@Serializable
data class AirportDto(
    val code: String,
    val cityEn: String,
    val cityAr: String,
    val nameEn: String,
    val nameAr: String,
    val countryEn: String,
    val countryAr: String,
    val defaultTerminal: String = "T1"
)

@Serializable
data class BffTraceEventDto(
    val timestampIso: String,
    val correlationId: String,
    val upstreamSystem: String,
    val operation: String,
    val protocol: String,
    val statusCode: Int,
    val latencyMs: Long,
    val summary: String,
    val payloadPreview: String
)

@Serializable
data class BffErrorDto(
    val errorCode: String,
    val httpStatus: Int,
    val title: String,
    val detail: String,
    val retryable: Boolean,
    val correlationId: String,
    val suggestedAction: String
)

@Serializable
data class AirShoppingRequest(
    val origin: String,
    val destination: String,
    val departureDate: String,
    val passengers: Int = 1,
    val cabinPreference: CabinClass? = null,
    val currency: CurrencyCode = CurrencyCode.OMR,
    val includeMilesPricing: Boolean = false,
    val loyaltyTier: LoyaltyTier? = null
)

@Serializable
data class FlightSegmentDto(
    val segmentId: String,
    val marketingCarrier: String,
    val flightNumber: String,
    val aircraftType: String,
    val origin: AirportDto,
    val destination: AirportDto,
    val departureTimeIso: String,
    val arrivalTimeIso: String,
    val durationMinutes: Int,
    val terminalOrigin: String,
    val terminalDestination: String
)

@Serializable
data class FareOptionDto(
    val offerItemId: String,
    val familyCode: FareFamilyCode,
    val familyNameEn: String,
    val familyNameAr: String,
    val cabin: CabinClass,
    val baseFare: Double,
    val taxes: Double,
    val totalAmount: Double,
    val currency: CurrencyCode,
    val milesRequired: Int,
    val milesEarned: Int,
    val checkedBaggageKg: Int,
    val cabinBaggageKg: Int,
    val refundable: Boolean,
    val changeFee: Double,
    val loungeIncluded: Boolean,
    val seatSelectionFree: Boolean
)

@Serializable
data class FlightOfferDto(
    val offerId: String,
    val shoppingResponseId: String,
    val ndcVersion: String = "21.3",
    val expiresAtIso: String,
    val segments: List<FlightSegmentDto>,
    val fareOptions: List<FareOptionDto>,
    val co2Kg: Int,
    val seatsRemaining: Int
)

@Serializable
data class AirShoppingResponse(
    val correlationId: String,
    val origin: AirportDto,
    val destination: AirportDto,
    val currency: CurrencyCode,
    val offers: List<FlightOfferDto>,
    val ancillaries: List<AncillaryOptionDto>,
    val traceEvents: List<BffTraceEventDto> = emptyList()
)

@Serializable
data class AncillaryOptionDto(
    val code: String,
    val titleEn: String,
    val titleAr: String,
    val descriptionEn: String,
    val descriptionAr: String,
    val category: String,
    val price: Double,
    val currency: CurrencyCode
)

@Serializable
data class OfferPriceRequest(
    val offerId: String,
    val offerItemId: String,
    val selectedSeatNumber: String? = null,
    val ancillaryCodes: List<String> = emptyList(),
    val applyMilesDiscount: Boolean = false,
    val loyaltyNumber: String? = null,
    val currency: CurrencyCode = CurrencyCode.OMR,
    val simulationMode: FailureSimulationMode = FailureSimulationMode.NONE
)

@Serializable
data class PriceLineItemDto(
    val code: String,
    val labelEn: String,
    val labelAr: String,
    val amount: Double,
    val currency: CurrencyCode
)

@Serializable
data class OfferPriceResponse(
    val correlationId: String,
    val pricedOfferId: String,
    val offerItemId: String,
    val expiresAtIso: String,
    val totalAmount: Double,
    val currency: CurrencyCode,
    val breakdown: List<PriceLineItemDto>,
    val milesApplied: Int = 0,
    val fareGuaranteeToken: String,
    val traceEvents: List<BffTraceEventDto> = emptyList()
)

@Serializable
data class SeatDto(
    val seatNumber: String,
    val row: Int,
    val column: String,
    val cabin: CabinClass,
    val status: SeatAvailabilityStatus,
    val characteristics: List<SeatCharacteristic>,
    val price: Double,
    val currency: CurrencyCode
)

@Serializable
data class SeatRowDto(
    val rowNumber: Int,
    val isExitRow: Boolean,
    val isOverwing: Boolean,
    val seats: List<SeatDto>
)

@Serializable
data class CabinDeckDto(
    val cabin: CabinClass,
    val columnHeaders: List<String>,
    val aisleAfterColumns: List<String>,
    val rows: List<SeatRowDto>
)

@Serializable
data class SeatMapResponse(
    val correlationId: String,
    val offerId: String,
    val flightNumber: String,
    val aircraftType: String,
    val cabins: List<CabinDeckDto>,
    val traceEvents: List<BffTraceEventDto> = emptyList()
)

@Serializable
data class ThreeDsInitRequest(
    val pricedOfferId: String,
    val amount: Double,
    val currency: CurrencyCode,
    val paymentMethod: PaymentMethodType,
    val cardLast4: String = "4242"
)

@Serializable
data class ThreeDsInitResponse(
    val challengeId: String,
    val pspProvider: String,
    val acsUrlPreview: String,
    val status: String,
    val otpHint: String
)

@Serializable
data class ThreeDsVerifyRequest(
    val challengeId: String,
    val otpCode: String,
    val simulateFailure: Boolean = false
)

@Serializable
data class ThreeDsVerifyResponse(
    val challengeId: String,
    val authorized: Boolean,
    val cavvToken: String?,
    val pspTransactionId: String?,
    val failureReason: String?
)

@Serializable
data class PassengerInputDto(
    val passengerId: String = "PAX-1",
    val title: String,
    val firstName: String,
    val lastName: String,
    val passengerType: String = "ADT",
    val email: String,
    val phone: String,
    val passportNumber: String,
    val nationality: String,
    val loyaltyNumber: String? = null
)

@Serializable
data class OrderCreateRequest(
    val offerId: String,
    val pricedOfferId: String,
    val offerItemId: String,
    val fareGuaranteeToken: String,
    val passenger: PassengerInputDto,
    val selectedSeatNumber: String? = null,
    val ancillaryCodes: List<String> = emptyList(),
    val paymentMethod: PaymentMethodType,
    val pspTransactionId: String,
    val threeDsChallengeId: String,
    val idempotencyKey: String,
    val currency: CurrencyCode = CurrencyCode.OMR,
    val simulationMode: FailureSimulationMode = FailureSimulationMode.NONE
)

@Serializable
data class SabrePnrMirrorDto(
    val pnrLocator: String,
    val pssSystem: String = "SabreSonic PSS",
    val syncState: OrderSyncState,
    val eTicketNumber: String,
    val ticketStatus: String,
    val dcsReady: Boolean,
    val lastSyncedAtIso: String
)

@Serializable
data class ReaccommodationNoticeDto(
    val noticeId: String,
    val oldDepartureIso: String,
    val newDepartureIso: String,
    val oldGate: String,
    val newGate: String,
    val reasonEn: String,
    val reasonAr: String,
    val accepted: Boolean
)

@Serializable
data class BookingOrderDto(
    val orderId: String,
    val sabrePnr: SabrePnrMirrorDto,
    val ownerCarrier: String = "PX",
    val createdAtIso: String,
    val syncState: OrderSyncState,
    val passenger: PassengerInputDto,
    val segments: List<FlightSegmentDto>,
    val fareFamily: FareFamilyCode,
    val selectedSeat: String?,
    val ancillaries: List<AncillaryOptionDto>,
    val totalPaid: Double,
    val currency: CurrencyCode,
    val pspTransactionId: String,
    val boardingPassAvailable: Boolean,
    val reaccommodation: ReaccommodationNoticeDto? = null,
    val traceEvents: List<BffTraceEventDto> = emptyList()
)

@Serializable
data class SeatChangeRequest(
    val newSeatNumber: String
)

@Serializable
data class OrderCancelResponse(
    val orderId: String,
    val pnrLocator: String,
    val status: OrderSyncState,
    val refundableAmount: Double,
    val penaltyAmount: Double,
    val currency: CurrencyCode,
    val refundReference: String,
    val traceEvents: List<BffTraceEventDto> = emptyList()
)

@Serializable
data class CheckInRequest(
    val orderId: String,
    val pnrLocator: String,
    val passengerLastName: String,
    val dangerousGoodsAcknowledged: Boolean,
    val bagCount: Int = 1
)

@Serializable
data class BoardingPassDto(
    val passId: String,
    val orderId: String,
    val pnrLocator: String,
    val eTicketNumber: String,
    val passengerName: String,
    val flightNumber: String,
    val origin: String,
    val destination: String,
    val departureTimeIso: String,
    val boardingTimeIso: String,
    val gate: String,
    val terminal: String,
    val seatNumber: String,
    val cabin: CabinClass,
    val boardingGroup: String,
    val sequenceNumber: String,
    val bcbpPayload: String,
    val bagTagNumber: String?,
    val issuedAtIso: String,
    val traceEvents: List<BffTraceEventDto> = emptyList()
)

@Serializable
data class GoogleWalletPassRequest(
    val passId: String,
    val orderId: String
)

@Serializable
data class GoogleWalletPassResponse(
    val orderId: String,
    val passObjectId: String,
    val issuerId: String,
    val saveJwtPayloadPreview: String,
    val jsonPayloadPretty: String,
    val saveUrl: String
)

@Serializable
data class LoyaltyLoginRequest(
    val membershipNumber: String,
    val passcode: String
)

@Serializable
data class LoyaltyActivityDto(
    val id: String,
    val dateIso: String,
    val descriptionEn: String,
    val descriptionAr: String,
    val milesDelta: Int,
    val tierPointsDelta: Int
)

@Serializable
data class LoyaltyProfileDto(
    val membershipNumber: String,
    val memberNameEn: String,
    val memberNameAr: String,
    val tier: LoyaltyTier,
    val redeemableMiles: Int,
    val tierPoints: Int,
    val tierPointsToNext: Int,
    val nextTierName: String,
    val expiringMiles: Int,
    val expiryDateIso: String,
    val recentActivity: List<LoyaltyActivityDto>
)
