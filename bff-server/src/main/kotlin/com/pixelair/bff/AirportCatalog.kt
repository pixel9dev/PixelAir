package com.pixelair.bff

import com.pixelair.contract.AirportDto
import com.pixelair.contract.AncillaryOptionDto
import com.pixelair.contract.CurrencyCode
import kotlin.math.round

object AirportCatalog {

    val airports: Map<String, AirportDto> = listOf(
        AirportDto("MCT", "Muscat", "مسقط", "Muscat International Airport", "مطار مسقط الدولي", "Oman", "عُمان", "T1"),
        AirportDto("LHR", "London", "لندن", "London Heathrow Airport", "مطار لندن هيثرو", "United Kingdom", "المملكة المتحدة", "T4"),
        AirportDto("DXB", "Dubai", "دبي", "Dubai International Airport", "مطار دبي الدولي", "UAE", "الإمارات", "T1"),
        AirportDto("DOH", "Doha", "الدوحة", "Hamad International Airport", "مطار حمد الدولي", "Qatar", "قطر", "T1"),
        AirportDto("RUH", "Riyadh", "الرياض", "King Khalid International Airport", "مطار الملك خالد الدولي", "Saudi Arabia", "السعودية", "T3"),
        AirportDto("IST", "Istanbul", "إسطنبول", "Istanbul Airport", "مطار إسطنبول الدولي", "Turkey", "تركيا", "T1"),
        AirportDto("SLL", "Salalah", "صلالة", "Salalah International Airport", "مطار صلالة الدولي", "Oman", "عُمان", "T1")
    ).associateBy { it.code }

    fun find(code: String): AirportDto =
        airports[code.uppercase()] ?: AirportDto(
            code = code.uppercase(),
            cityEn = code.uppercase(),
            cityAr = code.uppercase(),
            nameEn = "${code.uppercase()} International",
            nameAr = "مطار ${code.uppercase()}",
            countryEn = "International",
            countryAr = "دولي"
        )

    fun convertFromOmr(amountOmr: Double, target: CurrencyCode): Double {
        val rate = when (target) {
            CurrencyCode.OMR -> 1.0
            CurrencyCode.USD -> 2.60
            CurrencyCode.AED -> 9.54
        }
        val factor = if (target == CurrencyCode.OMR) 1000.0 else 100.0
        return round(amountOmr * rate * factor) / factor
    }

    fun ancillaries(currency: CurrencyCode): List<AncillaryOptionDto> = listOf(
        AncillaryOptionDto(
            code = "BAG20",
            titleEn = "+20 kg Extra Baggage",
            titleAr = "أمتعة إضافية +20 كجم",
            descriptionEn = "Pre-paid checked bag allowance synced to Sabre DCS",
            descriptionAr = "وزن أمتعة مسجل مسبقاً ومرتبط بنظام المغادرة",
            category = "BAGGAGE",
            price = convertFromOmr(18.0, currency),
            currency = currency
        ),
        AncillaryOptionDto(
            code = "LOUNGE",
            titleEn = "Majan Lounge Access",
            titleAr = "دخول صالة مجان",
            descriptionEn = "3-hour Muscat International departure lounge pass",
            descriptionAr = "دخول لصالة المغادرة في مطار مسقط الدولي لمدة 3 ساعات",
            category = "LOUNGE",
            price = convertFromOmr(22.0, currency),
            currency = currency
        ),
        AncillaryOptionDto(
            code = "FASTTRACK",
            titleEn = "Fast Track Security",
            titleAr = "المسار السريع",
            descriptionEn = "Priority immigration and security lane",
            descriptionAr = "أولوية المرور عبر الجوازات والتفتيش الأمني",
            category = "PRIORITY",
            price = convertFromOmr(9.5, currency),
            currency = currency
        ),
        AncillaryOptionDto(
            code = "WIFI",
            titleEn = "In-Flight Wi-Fi Full Flight",
            titleAr = "واي فاي طوال الرحلة",
            descriptionEn = "Unlimited messaging & browsing on Boeing 787",
            descriptionAr = "تصفح ومراسلة غير محدودة على طائرة بوينغ 787",
            category = "CONNECTIVITY",
            price = convertFromOmr(7.5, currency),
            currency = currency
        )
    )
}
