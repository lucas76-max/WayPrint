package dev.wayprint.client.print

import kotlin.math.roundToInt

/** Printer answers, decoded into values that the UI can show in plain words. */
data class PrinterStatus(
    val serial: String? = null,
    val dpi: Int? = null,
    val voltage: Double? = null,
    val paperOk: Boolean? = null,
    val errors: List<String> = emptyList(),
    val raw: String? = null,
) {
    val batteryPercent: Int?
        get() = voltage?.let { v ->
            (((v - 3.2) / 1.0) * 100).roundToInt().coerceIn(0, 100)
        }

    companion object {
        private val ERROR_NAMES = mapOf(
            "02" to "Cover open",
            "04" to "Too hot",
            "10" to "No paper",
        )

        fun parse(text: String?): PrinterStatus {
            if (text.isNullOrBlank()) return PrinterStatus()

            val dpi = Regex("(?i)DPI\\s*[=: ]\\s*(\\d+)").find(text)?.groupValues?.get(1)?.toIntOrNull()
            val volt = Regex("(?i)VOLT\\s*[=: ]\\s*([\\d.]+)")
                .find(text)?.groupValues?.get(1)?.toDoubleOrNull()
            val serial = Regex("(?i)(?:SN|S/N)\\s*[=: ]\\s*([A-Za-z0-9-]+)")
                .find(text)?.groupValues?.get(1)
                ?: Regex("\\b([A-Z]{2,6}\\d{6,})\\b").find(text)?.groupValues?.get(1)

            val errors = mutableSetOf<String>()
            Regex("(?i)(?:err|error)\\s*[=: ]\\s*([0-9a-f]{2})").findAll(text).forEach {
                ERROR_NAMES[it.groupValues[1].lowercase()]?.let(errors::add)
            }
            val lower = text.lowercase()
            if ("no paper" in lower || "paper out" in lower || "paper end" in lower) errors.add("No paper")
            if ("cover" in lower && ("open" in lower || "err" in lower)) errors.add("Cover open")
            if ("hot" in lower || "temp" in lower) errors.add("Too hot")

            val paperOk = when {
                errors.any { it == "No paper" } -> false
                "paper" in lower && ("ok" in lower || "1" in lower) -> true
                else -> null
            }

            return PrinterStatus(
                serial = serial,
                dpi = dpi,
                voltage = volt,
                paperOk = paperOk,
                errors = errors.toList(),
                raw = text.trim().take(120),
            )
        }
    }
}
