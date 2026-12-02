package com.example

import com.example.control.DeviceCommand
import com.example.control.NivaAiCursorRouter
import com.example.control.NivaDeviceController
import com.example.data.preferences.CompanionPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NivaDeviceControllerTest {

    @Test
    fun detectsHinglishBrowserSearchCommand() {
        val cmd = NivaDeviceController.detectCommand("browser kholkar AI news search kro")
        assertTrue(cmd is DeviceCommand.OpenAppAndAct)
        val openCmd = cmd as DeviceCommand.OpenAppAndAct
        assertEquals("browser", openCmd.appQuery)
        assertEquals("AI news search kro", openCmd.followUpGoal)
    }

    @Test
    fun detectsHindiAlarmCommand() {
        val cmd = NivaDeviceController.detectCommand("सुबह 5:00 के लिए अलार्म लगाना है")
        assertTrue(cmd is DeviceCommand.SetAlarm)
        val alarm = cmd as DeviceCommand.SetAlarm
        assertEquals(5, alarm.hour24)
        assertEquals(0, alarm.minute)
    }

    @Test
    fun detectsHinglishAlarmCommand() {
        val cmd = NivaDeviceController.detectCommand("subah 6:30 baje ka alarm set karo")
        assertTrue(cmd is DeviceCommand.SetAlarm)
        val alarm = cmd as DeviceCommand.SetAlarm
        assertEquals(6, alarm.hour24)
        assertEquals(30, alarm.minute)
    }

    @Test
    fun detectsStandaloneSearchAndMapsToBrowser() {
        val cmd = NivaDeviceController.detectCommand("weather report search karo")
        assertTrue(cmd is DeviceCommand.OpenAppAndAct)
        val openCmd = cmd as DeviceCommand.OpenAppAndAct
        assertEquals("browser", openCmd.appQuery)
    }

    @Test
    fun ignoresPureInformationalQuestion() {
        val cmd = NivaDeviceController.detectCommand("AI एजेंट क्या होता है समझाओ")
        assertNull(cmd)
    }

    @Test
    fun extractsCursorGoalTagFromAiReply() {
        val (reply, goal) = NivaAiCursorRouter.extractCursorGoalTag(
            "ठीक है, मैं अभी खोल देती हूँ।\n[[CURSOR: Chrome खोलो और Jaipur weather सर्च करो]]"
        )
        assertEquals("ठीक है, मैं अभी खोल देती हूँ।", reply)
        assertEquals("Chrome खोलो और Jaipur weather सर्च करो", goal)
    }

    @Test
    fun detectsMobileDataToggleWithoutMisroutingAsAppLaunch() {
        val offCmd = NivaDeviceController.detectCommand("मोबाइल डेटा बंद करो")
        assertTrue(offCmd is DeviceCommand.OpenSettingsAndAct)

        val onCmd = NivaDeviceController.detectCommand("मोबाइल डेटा चालू करो")
        assertTrue(onCmd is DeviceCommand.OpenSettingsAndAct)

        val shortOff = NivaDeviceController.detectCommand("डेटा बंद करो")
        assertTrue(shortOff is DeviceCommand.OpenSettingsAndAct)

        val shortNetOn = NivaDeviceController.detectCommand("नेट चालू करो")
        assertTrue(shortNetOn is DeviceCommand.OpenSettingsAndAct)

        val wifiCmd = NivaDeviceController.detectCommand("Wi-Fi बंद करो")
        assertTrue(wifiCmd is DeviceCommand.OpenSettingsAndAct)
    }

    @Test
    fun detectsAppOpenAndAccountCreationFollowUp() {
        val cmd = NivaDeviceController.detectCommand("WhatsApp खोलकर एक नया अकाउंट बनाओ")
        assertTrue(cmd is DeviceCommand.OpenAppAndAct)
        val openCmd = cmd as DeviceCommand.OpenAppAndAct
        assertEquals("WhatsApp", openCmd.appQuery)
        assertEquals("एक नया अकाउंट बनाओ", openCmd.followUpGoal)
    }

    @Test
    fun validatesHttpAndHttpsUrlsProperly() {
        assertTrue(CompanionPreferences.isValidHttpUrl("https://example.com/webhook"))
        assertTrue(CompanionPreferences.isValidHttpUrl("http://192.168.1.10:8880"))
        assertFalse(CompanionPreferences.isValidHttpUrl(""))
        assertFalse(CompanionPreferences.isValidHttpUrl("ftp://example.com"))
        assertFalse(CompanionPreferences.isValidHttpUrl("not-a-url"))
    }
}
