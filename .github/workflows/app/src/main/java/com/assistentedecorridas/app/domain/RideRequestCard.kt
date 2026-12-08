package com.assistentedecorridas.app.domain

enum class DetectionSource {
    ACCESSIBILITY_TREE,
    MEDIA_PROJECTION_OCR,
    COMBINED
}

data class FieldConfidence(
    val totalFare: Float = 0f,
    val category: Float = 0f,
    val perKmRate: Float = 0f,
    val additionalIncluded: Float = 0f,
    val passengerRating: Float = 0f,
    val ratingCount: Float = 0f,
    val pickupTiming: Float = 0f,
    val pickupAddress: Float = 0f,
    val tripTiming: Float = 0f,
    val destinationAddress: Float = 0f
)

data class RideRequestCard(
    val category: String? = null,
    val totalFare: Double? = null,
    val perKmRate: Double? = null,
    val additionalIncluded: Double? = null,
    val passengerRating: Double? = null,
    val ratingCount: Int? = null,
    val pickupMinutes: Int? = null,
    val pickupDistanceKm: Double? = null,
    val pickupIsMeters: Boolean = false,
    val pickupAddress: String? = null,
    val tripMinutes: Int? = null,
    val tripDistanceKm: Double? = null,
    val tripIsMeters: Boolean = false,
    val destinationAddress: String? = null,
    val hasInterestButton: Boolean = false,
    val hasCloseButton: Boolean = false,
    val structuralScore: Int = 0,
    val overallConfidence: Float = 0f,
    val fieldConfidence: FieldConfidence = FieldConfidence(),
    val detectionSource: DetectionSource = DetectionSource.MEDIA_PROJECTION_OCR,
    val rawText: String = "",
    val detectedAtMs: Long = System.currentTimeMillis()
) {
    val isValidForAnnouncement: Boolean
        get() = totalFare != null &&
            totalFare > 0.0 &&
            fieldConfidence.totalFare >= 0.70f &&
            overallConfidence >= 0.60f &&
            structuralScore >= 3
}

sealed class ParseResult {
    data class ValidCard(val card: RideRequestCard) : ParseResult()
    data class Rejected(val reason: String, val rawTextPreview: String) : ParseResult()
}
