package pl.poznan.pyrtransit.domain.sales

import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.poznan.pyrtransit.data.realtime.VehicleDictionaryRepository
import pl.poznan.pyrtransit.domain.model.AppLanguage
import pl.poznan.pyrtransit.domain.model.VehicleEquipmentMask
import pl.poznan.pyrtransit.ui.localization.onboardTicketMachineHint
import pl.poznan.pyrtransit.ui.localization.stringsFor
import java.nio.file.Files
import java.util.Locale

class VehicleDictionaryTest {

    @Test
    fun bitmaskPacking_matchesExactBitPositions() {
        val fullBus = VehicleEquipmentMask.pack(
            hfLfLe = 1,
            ramp = true,
            airConditioner = true,
            bicycleSpace = true,
            ticketMachine = true,
            driverTicketSales = true,
            usbCharger = true,
            voiceAnnouncement = true
        )
        assertTrue(VehicleEquipmentMask.isKnown(fullBus))
        assertTrue((fullBus.toInt() and (1 shl 0)) != 0) // hf_lf_le == 1
        assertEquals(0, fullBus.toInt() and (1 shl 1))   // hf_lf_le != 2
        assertTrue((fullBus.toInt() and (1 shl 2)) != 0) // ramp
        assertTrue((fullBus.toInt() and (1 shl 3)) != 0) // air_conditioner
        assertTrue((fullBus.toInt() and (1 shl 4)) != 0) // bicycle
        assertTrue((fullBus.toInt() and (1 shl 5)) != 0) // ticket_machine
        assertTrue((fullBus.toInt() and (1 shl 6)) != 0) // driver ticket sales
        assertTrue((fullBus.toInt() and (1 shl 7)) != 0) // usb_charger
        assertTrue((fullBus.toInt() and (1 shl 8)) != 0) // voice_announcement_sys
        assertFalse(VehicleEquipmentMask.isHighFloor(fullBus))

        val partialLowFloor = VehicleEquipmentMask.pack(
            hfLfLe = 2,
            ramp = false,
            airConditioner = true,
            bicycleSpace = false,
            ticketMachine = false,
            driverTicketSales = false,
            usbCharger = false,
            voiceAnnouncement = true
        )
        assertEquals(0, partialLowFloor.toInt() and (1 shl 0))
        assertTrue((partialLowFloor.toInt() and (1 shl 1)) != 0)
        assertTrue(VehicleEquipmentMask.isPartiallyLowFloor(partialLowFloor))
        assertFalse(VehicleEquipmentMask.isHighFloor(partialLowFloor))

        val highFloorTram = VehicleEquipmentMask.pack(
            hfLfLe = 0,
            ramp = false,
            airConditioner = false,
            bicycleSpace = false,
            ticketMachine = false,
            driverTicketSales = false,
            usbCharger = false,
            voiceAnnouncement = false
        )
        assertTrue(VehicleEquipmentMask.isKnown(highFloorTram))
        assertTrue(VehicleEquipmentMask.isHighFloor(highFloorTram))
        assertFalse(VehicleEquipmentMask.hasAccessibility(highFloorTram))

        // Unknown vehicle (0) must NOT report high floor or any amenity
        assertFalse(VehicleEquipmentMask.isKnown(VehicleEquipmentMask.UNKNOWN))
        assertFalse(VehicleEquipmentMask.isHighFloor(VehicleEquipmentMask.UNKNOWN))
        assertFalse(VehicleEquipmentMask.hasAirConditioner(VehicleEquipmentMask.UNKNOWN))
    }

    @Test
    fun parseCsvAndAtomicDiskCache_populatesShortArrayAndChecksStaleness() {
        val sampleCsv = """
            vehicle,ramp,hf_lf_le,air_conditioner,place_for_transp_bicycles,voice_announcement_sys,ticket_machine,ticket_sales_by_the_driver,usb_charger
            84,0,0,0,0,1,0,0,0
            512,1,2,1,1,1,0,0,1
            1423,1,1,1,1,1,1,0,1
            99999,1,1,1,1,1,1,1,1
        """.trimIndent()

        val tempDir = Files.createTempDirectory("vehicle_dict_test").toFile()
        try {
            val client = OkHttpClient()
            val repo = VehicleDictionaryRepository(tempDir, client)
            assertTrue(repo.isCacheStale(nowEpochMs = 1_000_000L))

            val savedAt = 1_700_000_000_000L
            repo.persistAtomically(sampleCsv, timestampMs = savedAt)

            val reloaded = VehicleDictionaryRepository(tempDir, client)
            assertEquals(3, reloaded.getLoadedCount())

            // Tram #84: high floor, voice announcements only
            val m84 = reloaded.lookupMask(84)
            assertTrue(VehicleEquipmentMask.isKnown(m84))
            assertTrue(VehicleEquipmentMask.isHighFloor(m84))
            assertTrue(VehicleEquipmentMask.hasVoiceAnnouncement(m84))
            assertFalse(VehicleEquipmentMask.hasAirConditioner(m84))

            // Tram #512: partially low floor + ramp + AC + bike + USB
            val m512 = reloaded.lookupMask(512)
            assertTrue(VehicleEquipmentMask.isPartiallyLowFloor(m512))
            assertTrue(VehicleEquipmentMask.hasRamp(m512))
            assertTrue(VehicleEquipmentMask.hasAirConditioner(m512))
            assertTrue(VehicleEquipmentMask.hasBicycleSpace(m512))
            assertTrue(VehicleEquipmentMask.hasUsbCharger(m512))
            assertFalse(VehicleEquipmentMask.hasTicketMachine(m512))

            // Bus #1423: low floor + ticket machine
            val m1423 = reloaded.lookupMask(1423)
            assertTrue(VehicleEquipmentMask.isLowFloor(m1423))
            assertTrue(VehicleEquipmentMask.hasTicketMachine(m1423))

            // Absent vehicle #7777 -> UNKNOWN (0)
            assertEquals(VehicleEquipmentMask.UNKNOWN, reloaded.lookupMask(7777))
            // Out of bounds -> UNKNOWN (0)
            assertEquals(VehicleEquipmentMask.UNKNOWN, reloaded.lookupMask(-1))
            assertEquals(VehicleEquipmentMask.UNKNOWN, reloaded.lookupMask(10_000))

            // 5-day staleness check
            assertFalse(reloaded.isCacheStale(nowEpochMs = savedAt + 4L * 24 * 60 * 60 * 1000))
            assertTrue(reloaded.isCacheStale(nowEpochMs = savedAt + VehicleDictionaryRepository.SYNC_INTERVAL_MS))
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun extractVehicleNumber_handlesRawPrefixedAndInvalidIds() {
        assertEquals(512, VehicleEquipmentMask.extractVehicleNumber("512"))
        assertEquals(1423, VehicleEquipmentMask.extractVehicleNumber("#1423"))
        assertEquals(9118, VehicleEquipmentMask.extractVehicleNumber("MPK_9118"))
        assertEquals(1423, VehicleEquipmentMask.extractVehicleNumber("1423/12"))
        assertEquals(83, VehicleEquipmentMask.extractVehicleNumber("", "83"))
        assertNull(VehicleEquipmentMask.extractVehicleNumber("no-digits", null))
        assertNull(VehicleEquipmentMask.extractVehicleNumber("123456", null))
    }

    @Test
    fun onboardTicketMachineHint_localizedProperly() {
        val pl = stringsFor(AppLanguage.PL, Locale.forLanguageTag("pl"))
        val ru = stringsFor(AppLanguage.RU, Locale.forLanguageTag("ru"))
        val en = stringsFor(AppLanguage.EN, Locale.forLanguageTag("en"))

        assertEquals("Biletomat w pojeździe (nr taborowy 1423)", pl.onboardTicketMachineHint(1423))
        assertEquals("Билетомат в салоне (борт №1423)", ru.onboardTicketMachineHint(1423))
        assertEquals("Ticket machine on board (fleet #1423)", en.onboardTicketMachineHint(1423))
    }
}
