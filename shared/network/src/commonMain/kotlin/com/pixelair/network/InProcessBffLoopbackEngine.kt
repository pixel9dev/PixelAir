package com.pixelair.network

import com.pixelair.contract.*
import kotlinx.datetime.Clock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.math.round
import kotlin.random.Random

/**
 * Pure Kotlin KMP in-process simulator mirroring `:bff-server` behavior when the standalone
 * Ktor Netty BFF process is not running locally (e.g., standalone demo APK inspection).
 */
class InProcessBffLoopbackEngine {

    private val airports = listOf(
        AirportDto("MCT", "Muscat", "مسقط", "Muscat International Airport", "مطار مسقط الدولي", "Oman", "عُمان", "T1"),
        AirportDto("LHR", "London", "لندن", "London Heathrow Airport", "مطار لندن هيثرو", "United Kingdom", "المملكة المتحدة", "T4"),
        AirportDto("DXB", "Dubai", "دبي", "Dubai International Airport", "مطار دبي الدولي", "UAE", "الإمارات", "T1"),
        AirportDto("DOH", "Doha", "الدوحة", "Hamad International Airport", "مطار حمد الدولي", "Qatar", "قطر", "T1"),
        AirportDto("RUH", "Riyadh", "الرياض", "King Khalid International Airport", "مطار الملك خالد الدولي", "Saudi Arabia", "السعودية", "T3"),
        AirportDto("IST", "Istanbul", "إسطنبول", "Istanbul Airport", "مطار إسطنبول الدولي", "Turkey", "تركيا", "T1"),
        AirportDto("SLL", "Salalah", "صلالة", "Salalah International Airport", "مطار صلالة الدولي", "Oman", "عُمان", "T1")
    ).associateBy { it.code }

    private val offerMap = mutableMapOf<String, FlightOfferDto>()
    private val pricedMap = mutableMapOf<String, OfferPriceResponse>()
    private val pricedToFare = mutableMapOf<String, FareOptionDto>()
    private val orders = mutableMapOf<String, BookingOrderDto>()
    private val pnrToOrder = mutableMapOf<String, String>()
    private val idempotency = mutableMapOf<String, BookingOrderDto>()
    private val boardingPasses = mutableMapOf<String, BoardingPassDto>()
    private val occupiedSeats = mutableMapOf<String, MutableSet<String>>()
    private val traces = mutableListOf<BffTraceEventDto>()
    private var seq = 50

    private var loyalty = LoyaltyProfileDto(
        membershipNumber = "PX-8840129",
        memberNameEn = "Omar Al Harthy",
        memberNameAr = "عمر الحارثي",
        tier = LoyaltyTier.GOLD,
        redeemableMiles = 64850,
        tierPoints = 1840,
        tierPointsToNext = 660,
        nextTierName = "Platinum",
        expiringMiles = 4200,
        expiryDateIso = "2027-03-31",
        recentActivity = listOf(
            LoyaltyActivityDto("ACT-1", "2026-11-21", "PX102 London -> Muscat (Business)", "رحلة PX102 لندن -> مسقط (رجال الأعمال)", 6400, 320),
            LoyaltyActivityDto("ACT-2", "2026-11-04", "PX607 Muscat -> Dubai (Economy Flex)", "رحلة PX607 مسقط -> دبي (السياحية المرنة)", 950, 60),
            LoyaltyActivityDto("ACT-3", "2026-10-12", "Partner Hotel Bonus Accrual", "نقاط إضافية من الشركاء الفندقيين", 2500, 0)
        )
    )

    init {
        seedOrders()
    }

    fun getAirports(): List<AirportDto> = airports.values.toList()

    fun searchFlights(req: AirShoppingRequest): AirShoppingResponse {
        val corr = nextCorr()
        val orig = airports[req.origin.uppercase()] ?: airports.getValue("MCT")
        val dest = airports[req.destination.uppercase()] ?: airports.getValue("LHR")
        val mult = routeMultiplier(orig.code, dest.code)
        val dur = durationFor(orig.code, dest.code)
        val depDate = req.departureDate

        val offers = listOf("08:15" to "101", "14:40" to "103").mapIndexed { idx, (clock, num) ->
            val seg = FlightSegmentDto(
                segmentId = "SEG-PX$num-${orig.code}-${dest.code}",
                marketingCarrier = "PX",
                flightNumber = "PX$num",
                aircraftType = if (dur > 240) "Boeing 787-9 Dreamliner" else "Boeing 737 MAX 8",
                origin = orig,
                destination = dest,
                departureTimeIso = "${depDate}T$clock:00",
                arrivalTimeIso = "${depDate}T${addClock(clock, dur)}:00",
                durationMinutes = dur - idx * 5,
                terminalOrigin = orig.defaultTerminal,
                terminalDestination = dest.defaultTerminal
            )
            val fares = buildFares(num, mult, req.currency, req.passengers).filter {
                req.cabinPreference == null || it.cabin == req.cabinPreference
            }
            FlightOfferDto(
                offerId = "OFFER-PX$num-${orig.code}-${dest.code}",
                shoppingResponseId = "FLX-LOOPBACK-$corr",
                expiresAtIso = "${depDate}T23:59:00Z",
                segments = listOf(seg),
                fareOptions = fares,
                co2Kg = (400 * mult).toInt().coerceAtLeast(70),
                seatsRemaining = 8 - idx * 2
            ).also { offerMap[it.offerId] = it }
        }

        val trace = addTrace(corr, "Accelya FLX ONE (Loopback)", "AirShopping", "NDC 21.3", 200, 42, "Normalized ${offers.size} offers ${orig.code}->${dest.code}", "<IATA_AirShoppingRS/>")
        return AirShoppingResponse(corr, orig, dest, req.currency, offers, ancillaries(req.currency), listOf(trace))
    }

    fun getSeatMap(offerId: String, currency: CurrencyCode): SeatMapResponse {
        val corr = nextCorr()
        val offer = offerMap[offerId]
        val flightNo = offer?.segments?.firstOrNull()?.flightNumber ?: "PX101"
        val taken = occupiedSeats[flightNo].orEmpty()
        val bizRows = listOf(1, 2).map { r ->
            SeatRowDto(
                rowNumber = r,
                isExitRow = false,
                isOverwing = false,
                seats = listOf("A", "D", "G", "K").map { c ->
                    val id = "$r$c"
                    val occupied = id in taken || id == "1A" || id == "2D"
                    SeatDto(
                        seatNumber = id,
                        row = r,
                        column = c,
                        cabin = CabinClass.BUSINESS,
                        status = if (occupied) SeatAvailabilityStatus.OCCUPIED else SeatAvailabilityStatus.AVAILABLE,
                        characteristics = buildList {
                            add(SeatCharacteristic.LIE_FLAT_SUITE)
                            add(if (c == "A" || c == "K") SeatCharacteristic.WINDOW else SeatCharacteristic.AISLE)
                            if (id == "1D") add(SeatCharacteristic.BASSINET)
                            if (id == "2K") add(SeatCharacteristic.ACCESSIBLE)
                        },
                        price = 0.0,
                        currency = currency
                    )
                }
            )
        }
        val ecoRows = listOf(11, 12, 14, 15).map { r ->
            SeatRowDto(
                rowNumber = r,
                isExitRow = r == 12,
                isOverwing = r in 12..15,
                seats = listOf("A", "B", "C", "D", "E", "F").map { c ->
                    val id = "$r$c"
                    val occupied = id in taken || id == "11A" || id == "12C" || id == "14D" || id == "15A"
                    val priceOmr = when (r) {
                        12 -> if (c == "B" || c == "E") 16.0 else 18.0
                        11 -> if (c == "B" || c == "E") 12.0 else 14.0
                        else -> if (c == "B" || c == "E") 4.0 else 6.0
                    }
                    SeatDto(
                        seatNumber = id,
                        row = r,
                        column = c,
                        cabin = CabinClass.ECONOMY,
                        status = if (occupied) SeatAvailabilityStatus.OCCUPIED else SeatAvailabilityStatus.AVAILABLE,
                        characteristics = buildList {
                            add(
                                when (c) {
                                    "A", "F" -> SeatCharacteristic.WINDOW
                                    "C", "D" -> SeatCharacteristic.AISLE
                                    else -> SeatCharacteristic.MIDDLE
                                }
                            )
                            if (r == 12) add(SeatCharacteristic.EXIT_ROW)
                            if (r <= 12) add(SeatCharacteristic.EXTRA_LEGROOM)
                            if (id == "11C") add(SeatCharacteristic.ACCESSIBLE)
                        },
                        price = convertOmr(priceOmr, currency),
                        currency = currency
                    )
                }
            )
        }
        val trace = addTrace(corr, "Accelya FLX ONE (Loopback)", "SeatAvailability", "NDC 21.3", 200, 31, "Loaded B789 seat map for $flightNo", "<IATA_SeatAvailabilityRS/>")
        return SeatMapResponse(
            correlationId = corr,
            offerId = offerId,
            flightNumber = flightNo,
            aircraftType = "Boeing 787-9 Dreamliner",
            cabins = listOf(
                CabinDeckDto(CabinClass.BUSINESS, listOf("A", "D", "G", "K"), listOf("A", "G"), bizRows),
                CabinDeckDto(CabinClass.ECONOMY, listOf("A", "B", "C", "D", "E", "F"), listOf("C"), ecoRows)
            ),
            traceEvents = listOf(trace)
        )
    }

    fun priceOffer(req: OfferPriceRequest): OfferPriceResponse {
        if (req.simulationMode == FailureSimulationMode.FARE_EXPIRED_409) {
            throw BffHttpException(
                BffErrorDto(
                    errorCode = "NDC_OFFER_EXPIRED",
                    httpStatus = 409,
                    title = "NDC Offer Expired During OfferPrice",
                    detail = "Accelya FLX ONE returned OfferTimeLimitExceeded for ${req.offerId}.",
                    retryable = true,
                    correlationId = nextCorr(),
                    suggestedAction = "Refresh AirShopping results to acquire a valid OfferID."
                )
            )
        }
        val corr = nextCorr()
        val offer = offerMap[req.offerId] ?: error("Offer missing")
        val fare = offer.fareOptions.firstOrNull { it.offerItemId == req.offerItemId } ?: offer.fareOptions.first()
        val breakdown = mutableListOf(
            PriceLineItemDto("BASE", "Base Airfare", "السعر الأساسي للتذكرة", fare.baseFare, req.currency),
            PriceLineItemDto("TAX", "Taxes & Airport Fees", "الضرائب ورسوم المطار", fare.taxes, req.currency)
        )
        var seatCost = 0.0
        if (!req.selectedSeatNumber.isNullOrBlank() && !fare.seatSelectionFree) {
            val seat = getSeatMap(req.offerId, req.currency).cabins.flatMap { it.rows }.flatMap { it.seats }
                .firstOrNull { it.seatNumber.equals(req.selectedSeatNumber, true) }
            seatCost = seat?.price ?: 0.0
            if (seatCost > 0) {
                breakdown.add(PriceLineItemDto("SEAT", "Seat ${req.selectedSeatNumber}", "المقعد ${req.selectedSeatNumber}", seatCost, req.currency))
            }
        }
        val ancMap = ancillaries(req.currency).associateBy { it.code }
        var ancSum = 0.0
        req.ancillaryCodes.distinct().forEach { code ->
            ancMap[code]?.let { anc ->
                ancSum += anc.price
                breakdown.add(PriceLineItemDto(anc.code, anc.titleEn, anc.titleAr, anc.price, req.currency))
            }
        }
        var milesApplied = 0
        var milesDiscount = 0.0
        if (req.applyMilesDiscount && loyalty.redeemableMiles >= 5000) {
            milesApplied = 5000
            milesDiscount = convertOmr(15.0, req.currency)
            breakdown.add(PriceLineItemDto("MILES", "SkyRewards Miles (-5,000)", "خصم الأميال (-5,000)", -milesDiscount, req.currency))
        }
        val total = roundAmount(fare.totalAmount + seatCost + ancSum - milesDiscount, req.currency).coerceAtLeast(1.0)
        val pricedId = "PO-${Random.nextInt(100000, 999999)}"
        val resp = OfferPriceResponse(
            correlationId = corr,
            pricedOfferId = pricedId,
            offerItemId = fare.offerItemId,
            expiresAtIso = Clock.System.now().toString(),
            totalAmount = total,
            currency = req.currency,
            breakdown = breakdown,
            milesApplied = milesApplied,
            fareGuaranteeToken = "FG-${pricedId.takeLast(4)}",
            traceEvents = listOf(addTrace(corr, "Accelya FLX ONE (Loopback)", "OfferPrice", "NDC 21.3", 200, 39, "Priced total $total ${req.currency}", "{}"))
        )
        pricedMap[pricedId] = resp
        pricedToFare[pricedId] = fare
        return resp
    }

    fun initiate3ds(req: ThreeDsInitRequest): ThreeDsInitResponse {
        val chId = "3DS-${Random.nextInt(1000, 9999)}"
        return ThreeDsInitResponse(
            challengeId = chId,
            pspProvider = if (req.paymentMethod == PaymentMethodType.GOOGLE_PAY) "Adyen-MENA-GPay" else "CheckoutCom-MENA-3DS2",
            acsUrlPreview = "https://acs.sandbox-psp.example/3ds2/$chId",
            status = if (req.paymentMethod == PaymentMethodType.GOOGLE_PAY) "FRICTIONLESS_READY" else "CHALLENGE_REQUIRED",
            otpHint = "123456"
        )
    }

    fun verify3ds(req: ThreeDsVerifyRequest): ThreeDsVerifyResponse {
        if (req.simulateFailure || (req.otpCode != "123456" && req.otpCode != "GPAY_BIOMETRIC_OK")) {
            throw BffHttpException(
                BffErrorDto(
                    errorCode = "THREE_DS_DECLINED",
                    httpStatus = 402,
                    title = "3-D Secure Verification Failed",
                    detail = "Invalid OTP or simulated issuer decline.",
                    retryable = true,
                    correlationId = nextCorr(),
                    suggestedAction = "Enter OTP 123456 or select Google Pay."
                )
            )
        }
        return ThreeDsVerifyResponse(req.challengeId, true, "CAVV-OK", "PSP-LB-${Random.nextInt(10000, 99999)}", null)
    }

    fun createOrder(req: OrderCreateRequest): BookingOrderDto {
        idempotency[req.idempotencyKey]?.let { return it }
        if (req.simulationMode == FailureSimulationMode.FARE_EXPIRED_409) {
            throw BffHttpException(BffErrorDto("FARE_EXPIRED_409", 409, "Fare Expired", "Payment NOT captured. Re-price offer.", true, nextCorr(), "Refresh price."))
        }
        if (req.simulationMode == FailureSimulationMode.THREE_DS_DECLINED) {
            throw BffHttpException(BffErrorDto("THREE_DS_DECLINED", 402, "3DS Declined", "Payment authorization declined.", true, nextCorr(), "Re-verify 3DS."))
        }
        val priced = pricedMap[req.pricedOfferId] ?: error("Missing priced offer")
        val fare = pricedToFare[req.pricedOfferId] ?: error("Missing fare")
        val offer = offerMap[req.offerId] ?: error("Missing offer")
        val pnr = randomPnr()
        val orderId = "PX-FLX-2026-${Random.nextInt(1000, 9999)}"
        val syncState = when (req.simulationMode) {
            FailureSimulationMode.PSS_SYNC_DELAY -> OrderSyncState.PENDING_PSS_SYNC
            FailureSimulationMode.SCHEDULE_CHANGE -> OrderSyncState.REACCOMMODATION_REQUIRED
            else -> OrderSyncState.SYNCED
        }
        val seat = req.selectedSeatNumber ?: if (fare.cabin == CabinClass.BUSINESS) "1K" else "14C"
        occupiedSeats.getOrPut(offer.segments.first().flightNumber) { mutableSetOf() }.add(seat)
        val ancList = ancillaries(req.currency).filter { it.code in req.ancillaryCodes }
        val reaccomm = if (syncState == OrderSyncState.REACCOMMODATION_REQUIRED) {
            ReaccommodationNoticeDto(
                noticeId = "REACC-$pnr",
                oldDepartureIso = offer.segments.first().departureTimeIso,
                newDepartureIso = offer.segments.first().departureTimeIso.replace("08:15", "09:00").replace("14:40", "15:25"),
                oldGate = "A04",
                newGate = "B11",
                reasonEn = "Operational aircraft swap pushed via SabreSonic PSS Sync",
                reasonAr = "تعديل تشغيلي في الطائرة عبر نظام SabreSonic PSS",
                accepted = false
            )
        } else null

        val trace = addTrace(nextCorr(), "Accelya + Sabre (Loopback)", "OrderCreate + PSS Sync", "NDC 21.3 + PSS", 201, 88, "Order $orderId synced to Sabre PNR $pnr [$syncState]", """{"orderId":"$orderId","pnr":"$pnr"}""")
        val order = BookingOrderDto(
            orderId = orderId,
            sabrePnr = SabrePnrMirrorDto(pnr, "SabreSonic PSS (MCT1A)", syncState, "910-${Random.nextLong(1000000000L, 9999999999L)}", if (syncState == OrderSyncState.PENDING_PSS_SYNC) "PENDING_TK" else "OPEN_FOR_USE", syncState == OrderSyncState.SYNCED, Clock.System.now().toString()),
            createdAtIso = Clock.System.now().toString(),
            syncState = syncState,
            passenger = req.passenger,
            segments = offer.segments,
            fareFamily = fare.familyCode,
            selectedSeat = seat,
            ancillaries = ancList,
            totalPaid = priced.totalAmount,
            currency = req.currency,
            pspTransactionId = req.pspTransactionId,
            boardingPassAvailable = false,
            reaccommodation = reaccomm,
            traceEvents = listOf(trace)
        )
        orders[orderId] = order
        pnrToOrder[pnr] = orderId
        idempotency[req.idempotencyKey] = order
        return order
    }

    fun listOrders(): List<BookingOrderDto> = orders.values.sortedByDescending { it.createdAtIso }

    fun retrieveOrder(reference: String): BookingOrderDto {
        val clean = reference.trim().uppercase()
        val id = pnrToOrder[clean] ?: orders.keys.firstOrNull { it.equals(clean, true) }
            ?: throw BffHttpException(BffErrorDto("ORDER_NOT_FOUND", 404, "Not Found", "No order or Sabre PNR for '$reference'.", false, nextCorr(), "Try OMX92K or SLL47B."))
        val current = orders.getValue(id)
        if (current.syncState == OrderSyncState.PENDING_PSS_SYNC) {
            val settled = current.copy(
                syncState = OrderSyncState.SYNCED,
                sabrePnr = current.sabrePnr.copy(syncState = OrderSyncState.SYNCED, ticketStatus = "OPEN_FOR_USE", dcsReady = true)
            )
            orders[id] = settled
            return settled
        }
        return current
    }

    fun changeSeat(orderId: String, newSeat: String): BookingOrderDto {
        val order = retrieveOrder(orderId)
        val updated = order.copy(selectedSeat = newSeat.uppercase())
        orders[order.orderId] = updated
        return updated
    }

    fun acceptReaccommodation(orderId: String): BookingOrderDto {
        val order = retrieveOrder(orderId)
        val notice = order.reaccommodation ?: return order
        val updated = order.copy(
            syncState = OrderSyncState.SYNCED,
            sabrePnr = order.sabrePnr.copy(syncState = OrderSyncState.SYNCED, dcsReady = true),
            segments = listOf(order.segments.first().copy(departureTimeIso = notice.newDepartureIso)),
            reaccommodation = notice.copy(accepted = true)
        )
        orders[order.orderId] = updated
        return updated
    }

    fun cancelOrder(orderId: String): OrderCancelResponse {
        val order = retrieveOrder(orderId)
        val updated = order.copy(
            syncState = OrderSyncState.CANCELLED,
            sabrePnr = order.sabrePnr.copy(syncState = OrderSyncState.CANCELLED, ticketStatus = "VOID/REFUNDED", dcsReady = false)
        )
        orders[order.orderId] = updated
        val penalty = if (order.fareFamily == FareFamilyCode.ECONOMY_SAVER) convertOmr(25.0, order.currency) else 0.0
        return OrderCancelResponse(
            orderId = order.orderId,
            pnrLocator = order.sabrePnr.pnrLocator,
            status = OrderSyncState.CANCELLED,
            refundableAmount = (order.totalPaid - penalty).coerceAtLeast(0.0),
            penaltyAmount = penalty,
            currency = order.currency,
            refundReference = "RFND-${order.sabrePnr.pnrLocator}"
        )
    }

    fun checkIn(req: CheckInRequest): BoardingPassDto {
        if (!req.dangerousGoodsAcknowledged) {
            throw BffHttpException(BffErrorDto("DG_ACK_REQUIRED", 400, "Declaration Required", "Acknowledge IATA dangerous goods notice.", false, nextCorr(), "Check confirmation box."))
        }
        val order = retrieveOrder(req.pnrLocator.ifBlank { req.orderId })
        if (!order.passenger.lastName.equals(req.passengerLastName.trim(), true)) {
            throw BffHttpException(BffErrorDto("PASSENGER_NAME_MISMATCH", 403, "Name Mismatch", "Last name does not match Sabre PNR.", false, nextCorr(), "Verify that the surname matches your e-ticket / PNR."))
        }
        if (order.syncState == OrderSyncState.REACCOMMODATION_REQUIRED && order.reaccommodation?.accepted == false) {
            throw BffHttpException(BffErrorDto("REACCOMMODATION_PENDING", 409, "Confirm Schedule Change", "Accept the Sabre schedule change notice before DCS check-in.", true, nextCorr(), "Accept schedule change."))
        }
        val seg = order.segments.first()
        val seat = order.selectedSeat ?: "14A"
        val cabin = if (order.fareFamily.name.startsWith("BUSINESS")) CabinClass.BUSINESS else CabinClass.ECONOMY
        val seqStr = (++seq).toString().padStart(4, '0')
        val bcbp = IataBcbpFormatter.formatM1(
            order.passenger.lastName, order.passenger.firstName, order.sabrePnr.pnrLocator,
            seg.origin.code, seg.destination.code, seg.marketingCarrier, seg.flightNumber.filter { it.isDigit() },
            342, if (cabin == CabinClass.BUSINESS) "J" else "Y", seat, seqStr
        )
        val pass = BoardingPassDto(
            passId = "BP-${order.sabrePnr.pnrLocator}-$seqStr",
            orderId = order.orderId,
            pnrLocator = order.sabrePnr.pnrLocator,
            eTicketNumber = order.sabrePnr.eTicketNumber,
            passengerName = "${order.passenger.lastName.uppercase()}/${order.passenger.firstName.uppercase()}",
            flightNumber = seg.flightNumber,
            origin = seg.origin.code,
            destination = seg.destination.code,
            departureTimeIso = seg.departureTimeIso,
            boardingTimeIso = seg.departureTimeIso,
            gate = order.reaccommodation?.newGate ?: "A09",
            terminal = seg.terminalOrigin,
            seatNumber = seat,
            cabin = cabin,
            boardingGroup = if (cabin == CabinClass.BUSINESS) "Group 1 (Priority)" else "Group 3",
            sequenceNumber = seqStr,
            bcbpPayload = bcbp,
            bagTagNumber = if (req.bagCount > 0) "0910${100000 + seq * 19}" else null,
            issuedAtIso = Clock.System.now().toString()
        )
        boardingPasses[order.orderId] = pass
        orders[order.orderId] = order.copy(
            syncState = OrderSyncState.CHECKED_IN,
            sabrePnr = order.sabrePnr.copy(syncState = OrderSyncState.CHECKED_IN),
            boardingPassAvailable = true
        )
        return pass
    }

    private val walletPrettyJson = Json { prettyPrint = true }

    fun getGoogleWalletPass(orderId: String): GoogleWalletPassResponse {
        val pass = boardingPasses[orderId] ?: throw BffHttpException(BffErrorDto("NO_PASS", 404, "No Boarding Pass", "Check in first.", false, nextCorr(), "Complete DCS check-in."))
        val objectId = "3388000000022901488.${pass.orderId.lowercase()}"
        val claims = buildJsonObject {
            put("iss", "pixelair-wallet-signer@pixelair.iam.gserviceaccount.com")
            put("aud", "google")
            put("typ", "savetowallet")
            put("payload", buildJsonObject {
                put("flightObjects", buildJsonArray {
                    add(buildJsonObject {
                        put("id", objectId)
                        put("passengerName", pass.passengerName)
                        put("reservationInfo", buildJsonObject {
                            put("confirmationCode", pass.pnrLocator)
                            put("eticketNumber", pass.eTicketNumber)
                        })
                        put("boardingAndSeatingInfo", buildJsonObject {
                            put("boardingGroup", pass.boardingGroup)
                            put("seatNumber", pass.seatNumber)
                        })
                        put("barcode", buildJsonObject {
                            put("type", "AZTEC")
                            put("value", pass.bcbpPayload)
                        })
                    })
                })
            })
        }
        return GoogleWalletPassResponse(
            orderId = orderId,
            passObjectId = objectId,
            issuerId = "3388000000022901488",
            saveJwtPayloadPreview = "eyJhbGciOiJSUzI1NiJ9.${pass.pnrLocator}.DEMO_SIGNATURE",
            jsonPayloadPretty = walletPrettyJson.encodeToString(claims),
            saveUrl = "https://pay.google.com/gp/v/save/DEMO_${pass.pnrLocator}"
        )
    }

    fun loginLoyalty(req: LoyaltyLoginRequest): LoyaltyProfileDto {
        if (req.membershipNumber.isBlank() || req.passcode.length < 4) {
            throw BffHttpException(BffErrorDto("INVALID_LOYALTY", 401, "Invalid Credentials", "Enter membership ID and 4+ digit PIN.", true, nextCorr(), "Use PX-8840129 / 2026."))
        }
        return loyalty.copy(membershipNumber = req.membershipNumber.uppercase())
    }

    fun getLoyaltyProfile(): LoyaltyProfileDto = loyalty

    fun getRecentTraces(): List<BffTraceEventDto> = traces.toList()

    private fun seedOrders() {
        val mct = airports.getValue("MCT")
        val lhr = airports.getValue("LHR")
        val dxb = airports.getValue("DXB")
        val o1 = BookingOrderDto(
            orderId = "PX-FLX-2026-8841",
            sabrePnr = SabrePnrMirrorDto("OMX92K", "SabreSonic PSS (MCT1A)", OrderSyncState.SYNCED, "910-2481903341", "OPEN_FOR_USE (TK)", true, "2026-12-08T09:15:00Z"),
            createdAtIso = "2026-12-08T09:15:00Z",
            syncState = OrderSyncState.SYNCED,
            passenger = PassengerInputDto("PAX-1", "Mr", "Omar", "Al Harthy", "ADT", "omar@pixelair.example", "+96891234567", "N09841234", "OM", "PX-8840129"),
            segments = listOf(FlightSegmentDto("SEG-1", "PX", "PX101", "Boeing 787-9 Dreamliner", mct, lhr, "2026-12-18T08:15:00", "2026-12-18T13:05:00", 470, "T1", "T4")),
            fareFamily = FareFamilyCode.BUSINESS_SUITE,
            selectedSeat = "2A",
            ancillaries = listOf(ancillaries(CurrencyCode.OMR)[1]),
            totalPaid = 698.000,
            currency = CurrencyCode.OMR,
            pspTransactionId = "PSP-ADY-901244",
            boardingPassAvailable = false
        )
        val o2 = BookingOrderDto(
            orderId = "PX-FLX-2026-7710",
            sabrePnr = SabrePnrMirrorDto("SLL47B", "SabreSonic PSS (MCT1A)", OrderSyncState.REACCOMMODATION_REQUIRED, "910-7710443219", "SCHEDULE_CHANGE", false, "2026-12-08T08:00:00Z"),
            createdAtIso = "2026-12-05T14:20:00Z",
            syncState = OrderSyncState.REACCOMMODATION_REQUIRED,
            passenger = PassengerInputDto("PAX-1", "Mr", "Omar", "Al Harthy", "ADT", "omar@pixelair.example", "+96891234567", "N09841234", "OM", "PX-8840129"),
            segments = listOf(FlightSegmentDto("SEG-2", "PX", "PX607", "Boeing 737 MAX 8", mct, dxb, "2026-12-20T11:30:00", "2026-12-20T12:40:00", 70, "T1", "T1")),
            fareFamily = FareFamilyCode.ECONOMY_FLEX,
            selectedSeat = "12A",
            ancillaries = emptyList(),
            totalPaid = 74.500,
            currency = CurrencyCode.OMR,
            pspTransactionId = "PSP-CHK-771022",
            boardingPassAvailable = false,
            reaccommodation = ReaccommodationNoticeDto("REACC-SLL47B", "2026-12-20T11:30:00", "2026-12-20T12:15:00", "A04", "B11", "Schedule update pushed from SabreSonic PSS Sync (+45 min)", "تحديث جدول الرحلة من نظام SabreSonic PSS (+45 دقيقة)", false)
        )
        listOf(o1, o2).forEach {
            orders[it.orderId] = it
            pnrToOrder[it.sabrePnr.pnrLocator] = it.orderId
            occupiedSeats.getOrPut(it.segments.first().flightNumber) { mutableSetOf() }.add(it.selectedSeat ?: "14A")
        }
    }

    private fun buildFares(num: String, mult: Double, currency: CurrencyCode, pax: Int): List<FareOptionDto> {
        val count = pax.coerceAtLeast(1)
        fun fare(code: FareFamilyCode, en: String, ar: String, cabin: CabinClass, baseOmr: Double, taxOmr: Double, bag: Int, refund: Boolean, fee: Double, lounge: Boolean, freeSeat: Boolean, miReq: Int, miEarn: Int): FareOptionDto {
            val b = convertOmr(baseOmr * mult * count, currency)
            val t = convertOmr(taxOmr * (0.6 + 0.4 * mult) * count, currency)
            return FareOptionDto(
                offerItemId = "OI-PX$num-${code.name}",
                familyCode = code,
                familyNameEn = en,
                familyNameAr = ar,
                cabin = cabin,
                baseFare = b,
                taxes = t,
                totalAmount = roundAmount(b + t, currency),
                currency = currency,
                milesRequired = (miReq * mult * count).toInt(),
                milesEarned = (miEarn * mult * count).toInt(),
                checkedBaggageKg = bag,
                cabinBaggageKg = if (cabin == CabinClass.BUSINESS) 14 else 7,
                refundable = refund,
                changeFee = convertOmr(fee, currency),
                loungeIncluded = lounge,
                seatSelectionFree = freeSeat
            )
        }
        return listOf(
            fare(FareFamilyCode.ECONOMY_SAVER, "Economy Super Saver", "الدرجة السياحية الاقتصادية", CabinClass.ECONOMY, 142.0, 42.5, 20, false, 25.0, false, false, 24500, 1850),
            fare(FareFamilyCode.ECONOMY_FLEX, "Economy Flex", "الدرجة السياحية المرنة", CabinClass.ECONOMY, 198.0, 42.5, 30, true, 0.0, false, true, 31000, 2900),
            fare(FareFamilyCode.BUSINESS_SUITE, "Business Apex Suite", "درجة رجال الأعمال الفاخرة", CabinClass.BUSINESS, 620.0, 78.0, 50, true, 0.0, true, true, 68000, 6400)
        )
    }

    private fun ancillaries(currency: CurrencyCode) = listOf(
        AncillaryOptionDto("BAG20", "+20 kg Extra Baggage", "أمتعة إضافية +20 كجم", "Pre-paid checked bag allowance synced to Sabre DCS", "وزن أمتعة مسجل مسبقاً ومرتبط بنظام المغادرة", "BAGGAGE", convertOmr(18.0, currency), currency),
        AncillaryOptionDto("LOUNGE", "Majan Lounge Access", "دخول صالة مجان", "3-hour Muscat International departure lounge pass", "دخول لصالة المغادرة في مطار مسقط لمدة 3 ساعات", "LOUNGE", convertOmr(22.0, currency), currency),
        AncillaryOptionDto("FASTTRACK", "Fast Track Security", "المسار السريع", "Priority immigration and security lane", "أولوية المرور عبر الجوازات والتفتيش الأمني", "PRIORITY", convertOmr(9.5, currency), currency),
        AncillaryOptionDto("WIFI", "In-Flight Wi-Fi Full Flight", "واي فاي طوال الرحلة", "Unlimited messaging & browsing on Boeing 787", "تصفح ومراسلة غير محدودة على بوينغ 787", "CONNECTIVITY", convertOmr(7.5, currency), currency)
    )

    private fun convertOmr(amountOmr: Double, target: CurrencyCode): Double {
        val rate = when (target) {
            CurrencyCode.OMR -> 1.0
            CurrencyCode.USD -> 2.60
            CurrencyCode.AED -> 9.54
        }
        return roundAmount(amountOmr * rate, target)
    }

    private fun roundAmount(amount: Double, currency: CurrencyCode): Double {
        val factor = if (currency == CurrencyCode.OMR) 1000.0 else 100.0
        return round(amount * factor) / factor
    }

    private fun routeMultiplier(o: String, d: String) = when (setOf(o, d)) {
        setOf("MCT", "LHR") -> 1.0
        setOf("MCT", "DXB") -> 0.28
        setOf("MCT", "DOH") -> 0.36
        setOf("MCT", "SLL") -> 0.24
        setOf("MCT", "RUH") -> 0.44
        setOf("MCT", "IST") -> 0.78
        else -> 0.65
    }

    private fun durationFor(o: String, d: String) = when (setOf(o, d)) {
        setOf("MCT", "LHR") -> 470
        setOf("MCT", "DXB") -> 70
        setOf("MCT", "DOH") -> 95
        setOf("MCT", "RUH") -> 140
        setOf("MCT", "IST") -> 325
        setOf("MCT", "SLL") -> 100
        else -> 210
    }

    private fun addClock(clock: String, mins: Int): String {
        val parts = clock.split(":")
        val h = parts.getOrNull(0)?.toIntOrNull() ?: 8
        val m = parts.getOrNull(1)?.toIntOrNull() ?: 0
        val tot = (h * 60 + m + mins) % (24 * 60)
        return "${(tot / 60).toString().padStart(2, '0')}:${(tot % 60).toString().padStart(2, '0')}"
    }

    private fun addTrace(corr: String, sys: String, op: String, proto: String, status: Int, ms: Long, sum: String, preview: String): BffTraceEventDto {
        val e = BffTraceEventDto(Clock.System.now().toString(), corr, sys, op, proto, status, ms, sum, preview)
        traces.add(0, e)
        if (traces.size > 30) traces.removeAt(traces.lastIndex)
        return e
    }

    private fun nextCorr(): String = "LB-${Random.nextInt(1000, 9999)}"
    private fun randomPnr(): String = (1..6).map { "ABCDEFGHJKLMNPQRSTUVWXYZ23456789".random() }.joinToString("")
}
