package com.tamircim.app.data.business

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Başvuru doğrulama belgelerinin istemci tarafı tür/boyut/ad kuralları. */
class BusinessApplicationDocumentRulesTest {

    @Test
    fun `pdf imzasi algilanir`() {
        val bytes = "%PDF-1.7".toByteArray()
        assertEquals(BusinessApplicationDocumentRules.MIME_PDF, BusinessApplicationDocumentRules.detectMimeType(bytes))
    }

    @Test
    fun `jpeg ve png imzalari algilanir`() {
        val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())
        val png = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A
        )
        assertEquals(BusinessApplicationDocumentRules.MIME_JPEG, BusinessApplicationDocumentRules.detectMimeType(jpeg))
        assertEquals(BusinessApplicationDocumentRules.MIME_PNG, BusinessApplicationDocumentRules.detectMimeType(png))
    }

    @Test
    fun `desteklenmeyen icerik algilanmaz`() {
        assertNull(BusinessApplicationDocumentRules.detectMimeType("merhaba".toByteArray()))
        assertNull(BusinessApplicationDocumentRules.detectMimeType(byteArrayOf()))
        assertNull(BusinessApplicationDocumentRules.detectMimeType(byteArrayOf('%'.code.toByte())))
    }

    @Test
    fun `gecerli belge dogrulamadan gecer`() {
        assertNull(
            BusinessApplicationDocumentRules.validateDocument(
                fileName = "belge.pdf",
                mimeType = BusinessApplicationDocumentRules.MIME_PDF,
                sizeBytes = 1024L
            )
        )
    }

    @Test
    fun `gecersiz tur bos dosya ve buyuk dosya reddedilir`() {
        assertNotNull(
            BusinessApplicationDocumentRules.validateDocument(
                fileName = "belge.exe",
                mimeType = "application/x-msdownload",
                sizeBytes = 100L
            )
        )
        assertNotNull(
            BusinessApplicationDocumentRules.validateDocument(
                fileName = "belge.pdf",
                mimeType = BusinessApplicationDocumentRules.MIME_PDF,
                sizeBytes = 0L
            )
        )
        assertNotNull(
            BusinessApplicationDocumentRules.validateDocument(
                fileName = "belge.pdf",
                mimeType = BusinessApplicationDocumentRules.MIME_PDF,
                sizeBytes = BusinessApplicationDocumentRules.MAX_FILE_SIZE_BYTES + 1L
            )
        )
        assertNotNull(
            BusinessApplicationDocumentRules.validateDocument(
                fileName = "   ",
                mimeType = BusinessApplicationDocumentRules.MIME_PDF,
                sizeBytes = 100L
            )
        )
    }

    @Test
    fun `dosya adi yoldan ve kontrol karakterlerinden arindirilir`() {
        assertEquals(
            "kimlik.pdf",
            BusinessApplicationDocumentRules.sanitizeFileName(
                "C:\\Users\\test\\kimlik.pdf",
                BusinessApplicationDocumentRules.MIME_PDF
            )
        )
        assertEquals(
            "foto.png",
            BusinessApplicationDocumentRules.sanitizeFileName(
                "telefon\u0000/foto.png",
                BusinessApplicationDocumentRules.MIME_PNG
            )
        )
    }

    @Test
    fun `bos dosya adi icin guvenli varsayilan uretilir`() {
        assertEquals(
            "belge.pdf",
            BusinessApplicationDocumentRules.sanitizeFileName(
                "   ",
                BusinessApplicationDocumentRules.MIME_PDF
            )
        )
        assertEquals(
            "belge.jpg",
            BusinessApplicationDocumentRules.sanitizeFileName(
                "///",
                BusinessApplicationDocumentRules.MIME_JPEG
            )
        )
    }

    @Test
    fun `dosya boyutu okunur bicimde gosterilir`() {
        assertEquals("0 B", BusinessApplicationDocumentRules.formatFileSize(0L))
        assertEquals("512 B", BusinessApplicationDocumentRules.formatFileSize(512L))
        assertTrue(BusinessApplicationDocumentRules.formatFileSize(1536L).contains("KB"))
        assertTrue(
            BusinessApplicationDocumentRules.formatFileSize(2L * 1024L * 1024L).contains("MB")
        )
    }
}
