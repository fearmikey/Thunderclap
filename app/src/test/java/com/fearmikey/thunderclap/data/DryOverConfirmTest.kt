package com.fearmikey.thunderclap.data

import org.junit.Assert.assertEquals
import org.junit.Test

class DryOverConfirmTest {
    @Test fun storedNameWins() {
        assertEquals(DryOverConfirm.TAP, DryOverConfirm.fromStored("TAP", false))
        assertEquals(DryOverConfirm.OFF, DryOverConfirm.fromStored("OFF", true))
        assertEquals(DryOverConfirm.SAY, DryOverConfirm.fromStored("SAY", null))
    }

    @Test fun migratesTheOldReminderSwitch() {
        assertEquals(DryOverConfirm.OFF, DryOverConfirm.fromStored(null, false))
        assertEquals(DryOverConfirm.SAY, DryOverConfirm.fromStored(null, true))
        assertEquals(DryOverConfirm.SAY, DryOverConfirm.fromStored(null, null))
        assertEquals(DryOverConfirm.SAY, DryOverConfirm.fromStored("bogus", null))
    }

    @Test fun defaultIsSayItOutLoud() {
        assertEquals(DryOverConfirm.SAY, AppSettings().dryOver)
    }
}
