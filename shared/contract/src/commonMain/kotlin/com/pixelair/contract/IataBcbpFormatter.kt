package com.pixelair.contract

import kotlin.math.roundToInt

/**
 * Formats and parses IATA Resolution 792 Bar Coded Boarding Pass (BCBP) Type M1 payloads.
 */
object IataBcbpFormatter {

    fun formatM1(
        passengerLastName: String,
        passengerFirstName: String,
        pnrLocator: String,
        origin: String,
        destination: String,
        carrierCode: String,
        flightNumberDigits: String,
        julianDayOfYear: Int,
        compartmentCode: String,
        seatNumber: String,
        sequenceNumber: String
    ): String {
        val nameField = "${passengerLastName.uppercase().trim()}/${passengerFirstName.uppercase().trim()}"
            .take(20)
            .padEnd(20, ' ')
        val pnrField = pnrLocator.uppercase().trim().take(7).padEnd(7, ' ')
        val from = origin.uppercase().take(3).padEnd(3, 'X')
        val to = destination.uppercase().take(3).padEnd(3, 'X')
        val carrier = carrierCode.uppercase().take(3).padEnd(3, ' ')
        val flight = flightNumberDigits.filter { it.isDigit() }.padStart(4, '0').take(4) + " "
        val julian = julianDayOfYear.coerceIn(1, 366).toString().padStart(3, '0')
        val cabin = compartmentCode.uppercase().take(1).ifEmpty { "Y" }
        val seat = seatNumber.uppercase().trim().padStart(4, '0').take(4)
        val seq = sequenceNumber.filter { it.isDigit() }.padStart(4, '0').take(4) + " "
        return "M1${nameField}E${pnrField}${from}${to}${carrier}${flight}${julian}${cabin}${seat}${seq}100"
    }

    fun formatCurrency(amount: Double, currency: CurrencyCode): String {
        return when (currency) {
            CurrencyCode.OMR -> {
                val thousandths = (amount * 1000.0).roundToInt()
                val whole = thousandths / 1000
                val frac = (thousandths % 1000).let { if (it < 0) -it else it }.toString().padStart(3, '0')
                "OMR $whole.$frac"
            }
            CurrencyCode.USD -> {
                val cents = (amount * 100.0).roundToInt()
                val whole = cents / 100
                val frac = (cents % 100).let { if (it < 0) -it else it }.toString().padStart(2, '0')
                "$$whole.$frac"
            }
            CurrencyCode.AED -> {
                val fils = (amount * 100.0).roundToInt()
                val whole = fils / 100
                val frac = (fils % 100).let { if (it < 0) -it else it }.toString().padStart(2, '0')
                "AED $whole.$frac"
            }
        }
    }
}
