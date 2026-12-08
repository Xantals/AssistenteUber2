package com.assistentedecorridas.app

import com.assistentedecorridas.app.domain.DetectionSource
import com.assistentedecorridas.app.domain.ParseResult
import com.assistentedecorridas.app.domain.RideFieldType
import com.assistentedecorridas.app.domain.SpeechSettings
import com.assistentedecorridas.app.parser.DuplicateGuard
import com.assistentedecorridas.app.parser.RideCardParser
import com.assistentedecorridas.app.tts.PtBrSpeechFormatter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Bateria de testes unitários cobrindo os cenários obrigatórios do documento mestre.
 */
class RideCardParserTest {

    private val parser = RideCardParser()
    private val formatter = PtBrSpeechFormatter()

    private val referenceCardAText = """
        UberX
        R$ 27,78
        R$ 1,34/km
        ★ 4,91 (823)
        5 min (3,1 km)
        Estr. do Campinho, Campo Grande, Rio de Janeiro
        25 min (17,6 km)
        Rua Helianto, 234, Guadalupe, Rio de Janeiro
        Tenho interesse
    """.trimIndent()

    private val referenceCardBText = """
        UberX
        R$ 11,40
        R$ 1,48/km
        +R$ 1,75 incluído
        ★ 4,91 (753)
        6 min (3,3 km)
        Av. Albardão, Campo Grande, Rio de Janeiro
        8 min (4,4 km)
        R. Mirim, Campo Grande, Rio de Janeiro
        Tenho interesse
    """.trimIndent()

    @Test
    fun teste01_telaInicialSemCartaoDeveSerRejeitada() {
        val homeScreenText = """
            Você está online
            Procurando viagens
            Oportunidades
            Missões disponíveis
            Ganhos de hoje: R$ 142,30
        """.trimIndent()

        val result = parser.parse(homeScreenText, DetectionSource.MEDIA_PROJECTION_OCR, hasVisualWhiteCard = false)
        assertTrue(result is ParseResult.Rejected)
    }

    @Test
    fun teste02_cartaoReferenciaADeveExtrairTodosOsCampos() {
        val result = parser.parse(referenceCardAText, DetectionSource.MEDIA_PROJECTION_OCR, hasVisualWhiteCard = true)
        assertTrue(result is ParseResult.ValidCard)
        val card = (result as ParseResult.ValidCard).card

        assertEquals("UberX", card.category)
        assertEquals(27.78, card.totalFare!!, 0.001)
        assertEquals(1.34, card.perKmRate!!, 0.001)
        assertNull(card.additionalIncluded)
        assertEquals(4.91, card.passengerRating!!, 0.001)
        assertEquals(823, card.ratingCount)
        assertEquals(5, card.pickupMinutes)
        assertEquals(3.1, card.pickupDistanceKm!!, 0.001)
        assertEquals("Estr. do Campinho, Campo Grande, Rio de Janeiro", card.pickupAddress)
        assertEquals(25, card.tripMinutes)
        assertEquals(17.6, card.tripDistanceKm!!, 0.001)
        assertEquals("Rua Helianto, 234, Guadalupe, Rio de Janeiro", card.destinationAddress)
        assertTrue(card.isValidForAnnouncement)
    }

    @Test
    fun teste03_cartaoReferenciaBDeveExtrairAdicionalDeUmRealESetentaECinco() {
        val result = parser.parse(referenceCardBText, DetectionSource.MEDIA_PROJECTION_OCR, hasVisualWhiteCard = true)
        assertTrue(result is ParseResult.ValidCard)
        val card = (result as ParseResult.ValidCard).card

        assertEquals("UberX", card.category)
        assertEquals(11.40, card.totalFare!!, 0.001)
        assertEquals(1.48, card.perKmRate!!, 0.001)
        assertEquals(1.75, card.additionalIncluded!!, 0.001)
        assertEquals(4.91, card.passengerRating!!, 0.001)
        assertEquals(753, card.ratingCount)
        assertEquals(6, card.pickupMinutes)
        assertEquals(3.3, card.pickupDistanceKm!!, 0.001)
        assertEquals("Av. Albardão, Campo Grande, Rio de Janeiro", card.pickupAddress)
        assertEquals(8, card.tripMinutes)
        assertEquals(4.4, card.tripDistanceKm!!, 0.001)
        assertEquals("R. Mirim, Campo Grande, Rio de Janeiro", card.destinationAddress)
    }

    @Test
    fun teste04_cartaoAbertoPorVariosSegundosAnunciaApenasUmaVez() {
        val guard = DuplicateGuard()
        val cardA = (parser.parse(referenceCardAText) as ParseResult.ValidCard).card

        assertTrue(guard.shouldAnnounce(cardA, nowMs = 1_000L))
        assertFalse(guard.shouldAnnounce(cardA, nowMs = 2_000L))
        assertFalse(guard.shouldAnnounce(cardA, nowMs = 3_500L))
        assertFalse(guard.shouldAnnounce(cardA, nowMs = 5_000L))
    }

    @Test
    fun teste05_cartaoDesapareceEApareceOutroMesmoComValorSemelhante() {
        val guard = DuplicateGuard(absentFramesThreshold = 2)
        val cardB1 = (parser.parse(referenceCardBText) as ParseResult.ValidCard).card

        val cardB2Text = """
            UberX
            R$ 11,40
            R$ 1,52/km
            ★ 4,85 (210)
            4 min (1,8 km)
            Rua Viúva Dantas, Campo Grande, Rio de Janeiro
            9 min (4,1 km)
            Av. Cesário de Melo, Campo Grande, Rio de Janeiro
            Tenho interesse
        """.trimIndent()
        val cardB2 = (parser.parse(cardB2Text) as ParseResult.ValidCard).card

        assertTrue(guard.shouldAnnounce(cardB1, nowMs = 1_000L))
        guard.onNoCardDetected()
        guard.onNoCardDetected()
        assertTrue(guard.shouldAnnounce(cardB2, nowMs = 4_000L))
    }

    @Test
    fun teste06_campoOpcionalDesativadoNaoDeveSerFalado() {
        val cardA = (parser.parse(referenceCardAText) as ParseResult.ValidCard).card
        val settings = SpeechSettings(
            enabledFields = setOf(
                RideFieldType.CATEGORY,
                RideFieldType.TOTAL_FARE
            ),
            speakIntroPrefix = true
        )

        val spoken = formatter.formatAnnouncement(cardA, settings)
        assertTrue(spoken.contains("Nova solicitação"))
        assertTrue(spoken.contains("UberX"))
        assertTrue(spoken.contains("Vinte e sete reais e setenta e oito centavos"))
        assertFalse(spoken.contains("Guadalupe"))
        assertFalse(spoken.contains("Campinho"))
        assertFalse(spoken.contains("Avaliação"))
    }

    @Test
    fun teste10_mapaComValoresDePrecoDinamicoSemCartaoNaoDeveAnunciar() {
        val surgeMapText = """
            +R$ 4,50
            +R$ 7,00
            +R$ 3,25
            1,6x
            Você está online
            Procurando viagens
        """.trimIndent()

        val result = parser.parse(surgeMapText, DetectionSource.MEDIA_PROJECTION_OCR, hasVisualWhiteCard = false)
        assertTrue(result is ParseResult.Rejected)
    }

    @Test
    fun testeConversaoNaturalPortuguesBrasileiroCartaoA() {
        val cardA = (parser.parse(referenceCardAText) as ParseResult.ValidCard).card
        val fullSpeech = formatter.formatAnnouncement(cardA, SpeechSettings())

        assertNotNull(fullSpeech)
        assertTrue(fullSpeech.contains("Vinte e sete reais e setenta e oito centavos"))
        assertTrue(fullSpeech.contains("Um real e trinta e quatro por quilômetro"))
        assertTrue(fullSpeech.contains("cinco minutos"))
        assertTrue(fullSpeech.contains("três vírgula um quilômetros"))
        assertTrue(fullSpeech.contains("Estrada do Campinho"))
        assertTrue(fullSpeech.contains("vinte e cinco minutos"))
        assertTrue(fullSpeech.contains("dezessete vírgula seis quilômetros"))
        assertTrue(fullSpeech.contains("quatro vírgula noventa e um"))
    }
}
