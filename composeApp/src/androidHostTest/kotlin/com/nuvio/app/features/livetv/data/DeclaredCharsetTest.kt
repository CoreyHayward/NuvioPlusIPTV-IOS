package com.nuvio.app.features.livetv.data

import org.junit.Test
import java.io.BufferedInputStream
import kotlin.test.assertEquals

class DeclaredCharsetTest {
    private fun read(bytes: ByteArray): String {
        val input = BufferedInputStream(bytes.inputStream())
        return input.reader(declaredCharset(input)).readText()
    }

    private val title = "<tv><title>Télévision, año, Größe</title></tv>"

    @Test
    fun aGuideIsReadInTheCharacterSetItNames() {
        val xml = "<?xml version=\"1.0\" encoding=\"ISO-8859-1\"?>$title"
        assertEquals(xml, read(xml.toByteArray(Charsets.ISO_8859_1)))
    }

    @Test
    fun withoutANameItIsUtf8() {
        for (xml in listOf(title, "<?xml version=\"1.0\"?>$title", "<?xml version='1.0' encoding='nonsense-9'?>$title")) {
            assertEquals(xml, read(xml.toByteArray(Charsets.UTF_8)))
        }
    }

    @Test
    fun aByteOrderMarkMeansUtf16() {
        assertEquals(title, read(title.toByteArray(Charsets.UTF_16)))
    }
}
