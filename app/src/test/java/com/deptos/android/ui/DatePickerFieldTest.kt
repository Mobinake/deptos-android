package com.deptos.android.ui

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DatePickerFieldTest {
    @Test
    fun `parseIsoDateValue acepta fechas ISO validas y rechaza invalidas`() {
        assertEquals(LocalDate.of(2026, 2, 28), parseIsoDateValue("2026-02-28"))
        assertEquals(LocalDate.of(2026, 1, 1), parseIsoDateValue(" 2026-01-01 "))

        assertNull(parseIsoDateValue(""))
        assertNull(parseIsoDateValue("2026-02-29"))
        assertNull(parseIsoDateValue("2026-13-01"))
        assertNull(parseIsoDateValue("2026-2-3"))
        assertNull(parseIsoDateValue("fecha-invalida"))
    }

    @Test
    fun `conversion a millis del DatePicker usa UTC y conserva el dia`() {
        val date = LocalDate.of(2026, 12, 31)

        assertEquals(0L, isoDateToPickerMillis(LocalDate.of(1970, 1, 1)))
        assertEquals(date, pickerMillisToDate(isoDateToPickerMillis(date)))
        assertEquals("2026-12-31", pickerMillisToDate(isoDateToPickerMillis(date)).toString())
    }
}
