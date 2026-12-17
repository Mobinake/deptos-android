package com.deptos.android.ui

import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import com.deptos.android.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PasswordFieldTest {
    @Test
    fun `oculta el texto cuando no esta visible`() {
        assertTrue(passwordVisualTransformation(false) is PasswordVisualTransformation)
    }

    @Test
    fun `muestra el texto cuando esta visible`() {
        assertEquals(VisualTransformation.None, passwordVisualTransformation(true))
    }

    @Test
    fun `la descripcion del toggle depende de la visibilidad`() {
        assertEquals(R.string.password_show_description, passwordToggleDescriptionRes(false))
        assertEquals(R.string.password_hide_description, passwordToggleDescriptionRes(true))
    }
}
