package com.deptos.android.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DatePickerFieldTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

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

    @Test
    fun `formatDisplayDate convierte ISO YYYY-MM-DD a DD-MM-YYYY y respeta otros valores`() {
        assertEquals("18/12/2026", formatDisplayDate("2026-12-18"))
        assertEquals("05/01/2026", formatDisplayDate(" 2026-01-05 "))
        assertEquals("", formatDisplayDate(""))
        assertEquals("fecha-invalida", formatDisplayDate("fecha-invalida"))
    }

    @Test
    fun `formatDisplayDateTime convierte ISO-8601 a DD-MM-YYYY HH-mm y respeta valores invalidos`() {
        val utc = ZoneId.of("UTC")
        assertEquals("19/12/2026 15:30", formatDisplayDateTime("2026-12-19T15:30:00Z", utc))
        assertEquals("19/12/2026 15:30", formatDisplayDateTime("2026-12-19T15:30:00.123456Z", utc))
        assertEquals("19/12/2026 15:30", formatDisplayDateTime("2026-12-19T12:30:00-03:00", utc))
        assertEquals("", formatDisplayDateTime("", utc))
        assertEquals("fecha-invalida", formatDisplayDateTime("fecha-invalida", utc))
    }

    @Test
    fun `DatePickerField muestra fecha en DD-MM-YYYY manteniendo valor ISO interno`() {
        composeRule.setContent {
            DatePickerField(
                value = "2026-12-18",
                label = "Vencimiento",
                onChange = {},
            )
        }

        composeRule.onNodeWithText("18/12/2026").assertIsDisplayed()
    }

    @Test
    fun `DatePickerField expone rol boton con etiqueta y fecha y abre el dialogo al pulsar`() {
        composeRule.setContent {
            DatePickerField(
                value = "2026-12-18",
                label = "Vencimiento",
                onChange = {},
            )
        }

        val node = composeRule.onNodeWithContentDescription("Vencimiento: 18/12/2026")
        node.assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
        node.performClick()

        composeRule.onNodeWithText("Aceptar").assertIsDisplayed()
    }

    @Test
    fun `DatePickerField sin fecha expone solo la etiqueta como contentDescription`() {
        composeRule.setContent {
            DatePickerField(
                value = "",
                label = "Vencimiento",
                onChange = {},
            )
        }

        composeRule.onNodeWithContentDescription("Vencimiento")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
    }
}
