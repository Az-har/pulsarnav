package com.pulsarnav.app.safety

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EmergencySosMessengerTest {

    @Test
    fun normalizeAndValidateIceRecipient_rejectsShortcodesAndInvalidNumbers() {
        assertEquals("+919876543210", EmergencySosMessenger.normalizePhoneNumber(" +91 98765-43210 "))
        assertEquals("9876543210", EmergencySosMessenger.normalizePhoneNumber("(987) 654 3210+"))

        assertTrue(EmergencySosMessenger.isValidIceRecipient("+91 98765 43210", "112"))
        assertFalse(EmergencySosMessenger.isValidIceRecipient("112", "112"))
        assertFalse(EmergencySosMessenger.isValidIceRecipient("108", "112"))
        assertFalse(EmergencySosMessenger.isValidIceRecipient("911", "911"))
        assertFalse(EmergencySosMessenger.isValidIceRecipient("1234", "112"))
        assertFalse(EmergencySosMessenger.isValidIceRecipient("", "112"))
    }

    @Test
    fun buildSosMessage_attachesMapsLinkRiderBikeBloodAndClippedNotes() {
        val msg = EmergencySosMessenger.buildSosMessage(
            riderName = "Azhar",
            bikeName = "Pulsar NS400Z",
            bikeRegNumber = "KA01AB1234",
            bloodGroup = "O+",
            medicalNotes = "Allergic to penicillin",
            lat = 12.971599,
            lng = 77.594563,
            accuracyMeters = 12.4f,
            odometerKm = 4320.0
        )

        assertTrue(msg.contains("SOS ALERT! Azhar needs help."))
        assertTrue(msg.contains("Location (~12m): https://maps.google.com/?q=12.971599,77.594563"))
        assertTrue(msg.contains("Bike: Pulsar NS400Z (KA01AB1234)"))
        assertTrue(msg.contains("Blood: O+"))
        assertTrue(msg.contains("Med: Allergic to penicillin"))
        assertTrue(msg.contains("ODO: 4320 km"))
    }

    @Test
    fun buildSosMessage_handlesMissingGpsAndDefaultPlaceholdersCleanly() {
        val msg = EmergencySosMessenger.buildSosMessage(
            riderName = "",
            bikeName = "",
            bikeRegNumber = "",
            bloodGroup = "Not Specified",
            medicalNotes = "No known allergies",
            lat = 0.0,
            lng = 0.0
        )

        assertTrue(msg.contains("SOS ALERT! PulsarNav Rider needs help."))
        assertTrue(msg.contains("Location: GPS fix unavailable right now"))
        assertFalse(msg.contains("Blood:"))
        assertFalse(msg.contains("Med:"))
    }

    @Test
    fun coordinatesSummaryAndDebounceWorkAccurately() {
        assertEquals("12.97160, 77.59456", EmergencySosMessenger.formatCoordinatesSummary(12.971599, 77.594563))
        assertNull(EmergencySosMessenger.formatCoordinatesSummary(0.0, 0.0))
        assertNull(EmergencySosMessenger.formatCoordinatesSummary(95.0, 77.0))

        assertTrue(EmergencySosMessenger.isDebounced(previousSentMs = 10_000L, nowMs = 11_500L))
        assertFalse(EmergencySosMessenger.isDebounced(previousSentMs = 10_000L, nowMs = 13_500L))
        assertFalse(EmergencySosMessenger.isDebounced(previousSentMs = 0L, nowMs = 1_000L))
    }
}
