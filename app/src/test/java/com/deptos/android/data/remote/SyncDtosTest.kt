package com.deptos.android.data.remote

import com.deptos.android.data.remote.dto.SyncPullResponseDto
import com.deptos.android.testing.documentJson
import com.deptos.android.testing.syncPullJson
import com.deptos.android.testing.templateJson
import com.deptos.android.testing.testJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncDtosTest {
    @Test
    fun `sync pull decodifica templates documents y sus removed ids`() {
        val json = syncPullJson(
            templatesJson = templateJson(id = 3, realmId = 10, name = "Contrato base"),
            documentsJson = documentJson(
                id = 4,
                realmId = 10,
                tenantId = 21,
                name = "Recibo enero",
                kind = "file",
                mimeType = "application/pdf",
                fileSize = 2048,
                expiryDate = "2027-01-01",
            ),
            removedTemplateIds = listOf(7, 8),
            removedDocumentIds = listOf(9),
        )

        val dto = testJson.decodeFromString<SyncPullResponseDto>(json)

        val template = dto.templates.single()
        assertEquals(3, template.id)
        assertEquals(10, template.realmId)
        assertEquals("Contrato base", template.name)
        assertEquals("Plantilla de contrato", template.description)
        assertEquals("text", template.kind)
        assertEquals("Cuerpo del contrato", template.text)
        assertEquals("2026-12-01T10:00:00Z", template.createdAt)
        assertEquals("2026-12-01T10:00:00Z", template.updatedAt)

        val document = dto.documents.single()
        assertEquals(4, document.id)
        assertEquals(10, document.realmId)
        assertEquals(21, document.tenantId)
        assertEquals("Recibo enero", document.name)
        assertEquals("file", document.kind)
        assertNull(document.text)
        assertEquals("application/pdf", document.mimeType)
        assertEquals(2048, document.fileSize)
        assertEquals("2027-01-01", document.expiryDate)
        assertEquals("2026-12-01T10:00:00Z", document.createdAt)
        assertEquals("2026-12-01T10:00:00Z", document.updatedAt)

        assertEquals(listOf(7, 8), dto.removedTemplateIds)
        assertEquals(listOf(9), dto.removedDocumentIds)
    }

    @Test
    fun `sync pull sin templates ni documents completa los campos con default`() {
        val dto = testJson.decodeFromString<SyncPullResponseDto>("""{"server_time":"2026-12-02T10:00:00Z"}""")

        assertTrue(dto.templates.isEmpty())
        assertTrue(dto.documents.isEmpty())
        assertTrue(dto.removedTemplateIds.isEmpty())
        assertTrue(dto.removedDocumentIds.isEmpty())
        assertEquals("2026-12-02T10:00:00Z", dto.serverTime)
    }
}
