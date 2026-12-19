package com.deptos.android.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.deptos.android.core.i18n.AppLanguage
import com.deptos.android.core.i18n.LocalizedContent
import com.deptos.android.domain.model.DuplicateMatch
import com.deptos.android.domain.model.DuplicateWarning
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SafetyUiTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `DuplicateWarningBanner localiza propiedad en espanol y portugues`() {
        var language by mutableStateOf(AppLanguage.SPANISH)
        val warning = DuplicateWarning(
            fields = listOf("name"),
            matches = listOf(DuplicateMatch(id = 1, name = "Depto 2A")),
        )

        composeRule.setContent {
            LocalizedContent(language) {
                DuplicateWarningBanner(
                    warning = warning,
                    resourceKind = DuplicateResourceKind.PROPERTY,
                )
            }
        }

        composeRule.onNodeWithText("Ya existe una propiedad con el mismo nombre: Depto 2A.").assertIsDisplayed()

        language = AppLanguage.PORTUGUESE
        composeRule.onNodeWithText("Já existe um imóvel com o mesmo nome: Depto 2A.").assertIsDisplayed()
    }

    @Test
    fun `DuplicateWarningBanner localiza inquilino por documento en espanol y portugues`() {
        var language by mutableStateOf(AppLanguage.SPANISH)
        val warning = DuplicateWarning(
            fields = listOf("tax_id"),
            matches = listOf(DuplicateMatch(id = 2, name = "Ana Pérez", taxId = "800123")),
        )

        composeRule.setContent {
            LocalizedContent(language) {
                DuplicateWarningBanner(
                    warning = warning,
                    resourceKind = DuplicateResourceKind.TENANT,
                )
            }
        }

        composeRule.onNodeWithText("Ya existe un inquilino activo con el mismo documento: Ana Pérez.").assertIsDisplayed()

        language = AppLanguage.PORTUGUESE
        composeRule.onNodeWithText("Já existe um inquilino ativo com o mesmo documento: Ana Pérez.").assertIsDisplayed()
    }

    @Test
    fun `DuplicateWarningBanner localiza plan de contrato en espanol y portugues`() {
        var language by mutableStateOf(AppLanguage.SPANISH)
        val warning = DuplicateWarning(
            fields = listOf("name"),
            matches = listOf(DuplicateMatch(id = 3, name = "Mensual 12")),
        )

        composeRule.setContent {
            LocalizedContent(language) {
                DuplicateWarningBanner(
                    warning = warning,
                    resourceKind = DuplicateResourceKind.LEASE,
                )
            }
        }

        composeRule.onNodeWithText("Ya existe un plan de contrato con el mismo nombre: Mensual 12.").assertIsDisplayed()

        language = AppLanguage.PORTUGUESE
        composeRule.onNodeWithText("Já existe um plano de contrato com o mesmo nome: Mensual 12.").assertIsDisplayed()
    }
}
