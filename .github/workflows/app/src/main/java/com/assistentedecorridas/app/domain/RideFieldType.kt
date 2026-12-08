package com.assistentedecorridas.app.domain

enum class RideFieldType(val key: String, val labelPtBr: String) {
    CATEGORY("category", "Categoria da corrida"),
    TOTAL_FARE("total_fare", "Valor total da corrida"),
    PER_KM_RATE("per_km_rate", "Valor por quilômetro"),
    ADDITIONAL_INCLUDED("additional_included", "Adicional incluído"),
    PICKUP_TIME_DISTANCE("pickup_time_distance", "Tempo e distância até o embarque"),
    PICKUP_TIME("pickup_time", "Tempo até o embarque"),
    PICKUP_DISTANCE("pickup_distance", "Distância até o passageiro"),
    PICKUP_ADDRESS("pickup_address", "Endereço de embarque"),
    TRIP_TIME_DISTANCE("trip_time_distance", "Tempo e distância da viagem"),
    TRIP_TIME("trip_time", "Tempo estimado da viagem"),
    TRIP_DISTANCE("trip_distance", "Distância total da viagem"),
    DESTINATION_ADDRESS("destination_address", "Endereço de destino"),
    PASSENGER_RATING("passenger_rating", "Nota do passageiro"),
    RATING_COUNT("rating_count", "Quantidade de avaliações");

    companion object {
        /**
         * Os 12 campos independentes configuráveis pelo motorista.
         */
        val CONFIGURABLE_TWELVE: List<RideFieldType> = listOf(
            CATEGORY,
            TOTAL_FARE,
            PER_KM_RATE,
            ADDITIONAL_INCLUDED,
            PASSENGER_RATING,
            RATING_COUNT,
            PICKUP_TIME,
            PICKUP_DISTANCE,
            PICKUP_ADDRESS,
            TRIP_TIME,
            TRIP_DISTANCE,
            DESTINATION_ADDRESS
        )

        val DEFAULT_ORDER: List<RideFieldType> = listOf(
            CATEGORY,
            TOTAL_FARE,
            PER_KM_RATE,
            ADDITIONAL_INCLUDED,
            PICKUP_TIME,
            PICKUP_DISTANCE,
            PICKUP_ADDRESS,
            TRIP_TIME,
            TRIP_DISTANCE,
            DESTINATION_ADDRESS,
            PASSENGER_RATING,
            RATING_COUNT
        )

        fun fromKey(key: String): RideFieldType? = entries.firstOrNull { it.key == key }
    }
}

data class SpeechSettings(
    val enabledFields: Set<RideFieldType> = RideFieldType.CONFIGURABLE_TWELVE.toSet(),
    val fieldOrder: List<RideFieldType> = RideFieldType.DEFAULT_ORDER,
    val priorityFields: Set<RideFieldType> = setOf(
        RideFieldType.TOTAL_FARE,
        RideFieldType.PER_KM_RATE,
        RideFieldType.DESTINATION_ADDRESS
    ),
    val speakIntroPrefix: Boolean = true,
    val speechRate: Float = 1.08f,
    val selectedVoiceName: String? = null,
    val interruptPreviousReading: Boolean = true
)
