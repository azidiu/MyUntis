package com.myuntis.app

import com.google.gson.JsonParser
import com.myuntis.app.data.repository.SchoolInfoConfig
import com.myuntis.app.data.repository.SchoolInfoRepository
import com.myuntis.app.domain.model.SchoolInfoBadge
import com.myuntis.app.domain.model.SchoolInfoTagParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SchoolInfoParserTest {

    private val sampleJson = """
        {
          "titel": "Digitales Register – BBZ \"Chr. J. Tschuggmall\" Brixen",
          "hinweis": "Test-Hinweis",
          "start": [
            {
              "titel": "Homepage",
              "link": "https://www.tschuggmall.berufsschule.it/de/home/",
              "tags": ["Webseite", "beide"]
            }
          ],
          "kategorien": [
            {
              "titel": "Formulare & Anträge",
              "links": [
                {
                  "titel": "Antrag auf Gleichstellung – Version Eltern/Schüler",
                  "link": "https://example.com/gleichstellung.pdf",
                  "tags": ["Formular", "PDF", "Eltern/Schüler"]
                },
                {
                  "titel": "Formulare (Übersichtsseite)",
                  "link": "https://www.tschuggmall.berufsschule.it/de/formulare",
                  "tags": ["Webseite", "beide"]
                }
              ]
            },
            {
              "titel": "Digitale Tools & Anleitungen",
              "links": [
                {
                  "titel": "Anleitung Anmeldung WebUntis",
                  "link": "https://example.com/webuntis.pdf",
                  "tags": ["PDF", "Arbeitgeber/Lehrlinge", "2026/27"]
                },
                {
                  "titel": "Entschuldigen der Abwesenheiten (Video)",
                  "link": "https://example.com/video",
                  "tags": ["Video", "beide"]
                }
              ]
            },
            {
              "titel": "Externe Portale",
              "links": [
                {
                  "titel": "Ausschreibungsportal",
                  "link": "https://example.com/ausschreibungen",
                  "tags": ["Webseite", "beide"]
                }
              ]
            }
          ]
        }
    """.trimIndent()

    @Test
    fun `supported school matches only Tschuggmall`() {
        assertTrue(SchoolInfoConfig.isSupportedSchool("lbs-brixen", ""))
        assertTrue(SchoolInfoConfig.isSupportedSchool("LBS-BRIXEN", "Brixen"))
        assertTrue(SchoolInfoConfig.isSupportedSchool("other", "BBZ Chr. J. Tschuggmall Brixen"))
        assertFalse(SchoolInfoConfig.isSupportedSchool("htl-imst", "HTL Imst"))
        assertFalse(SchoolInfoConfig.isSupportedSchool("lbs-hellenstainer", "LBS Hellenstainer"))
    }

    @Test
    fun `tag parser maps badge priority, target group, and year`() {
        assertEquals(SchoolInfoBadge.FRM, SchoolInfoTagParser.resolveBadge(listOf("Formular", "PDF", "Eltern/Schüler")))
        assertEquals(SchoolInfoBadge.VID, SchoolInfoTagParser.resolveBadge(listOf("Video", "beide")))
        assertEquals(SchoolInfoBadge.WEB, SchoolInfoTagParser.resolveBadge(listOf("Webseite", "beide")))
        assertEquals(SchoolInfoBadge.PDF, SchoolInfoTagParser.resolveBadge(listOf("PDF", "2026/27")))

        assertEquals("Alle", SchoolInfoTagParser.resolveTargetGroup(listOf("Webseite", "beide")))
        assertEquals("Eltern/Schüler", SchoolInfoTagParser.resolveTargetGroup(listOf("Formular", "PDF", "Eltern/Schüler")))
        assertEquals("Arbeitgeber/Lehrlinge", SchoolInfoTagParser.resolveTargetGroup(listOf("PDF", "Arbeitgeber/Lehrlinge", "2026/27")))

        assertEquals("2026/27", SchoolInfoTagParser.resolveYear(listOf("PDF", "Arbeitgeber/Lehrlinge", "2026/27")))
        assertEquals("2026", SchoolInfoTagParser.resolveYear(listOf("PDF", "Arbeitgeber/Lehrlinge", "2026")))
        assertNull(SchoolInfoTagParser.resolveYear(listOf("PDF", "beide")))
    }

    @Test
    fun `parses start link, category numbers, link counts, and metadata`() {
        val root = JsonParser.parseString(sampleJson).asJsonObject
        val parsed = SchoolInfoRepository.parse(root, fromCache = false)
        assertNotNull(parsed)
        val data = parsed!!

        assertEquals(1, data.startLinks.size)
        val homepage = data.startLinks.first()
        assertEquals("Homepage", homepage.title)
        assertEquals(SchoolInfoBadge.WEB, homepage.badge)
        assertEquals("Startseite · Alle", homepage.homepageMetaLine)

        assertEquals(3, data.categories.size)
        assertEquals("01", data.categories[0].formattedNumber)
        assertEquals("2 Links", data.categories[0].linkCountLabel)
        assertEquals("03", data.categories[2].formattedNumber)
        assertEquals("1 Link", data.categories[2].linkCountLabel)

        val formularLink = data.categories[0].links[0]
        assertEquals(SchoolInfoBadge.FRM, formularLink.badge)
        assertEquals("Eltern/Schüler", formularLink.metaLine)

        val webuntisLink = data.categories[1].links[0]
        assertEquals(SchoolInfoBadge.PDF, webuntisLink.badge)
        assertEquals("Arbeitgeber/Lehrlinge · 2026/27", webuntisLink.metaLine)

        val videoLink = data.categories[1].links[1]
        assertEquals(SchoolInfoBadge.VID, videoLink.badge)
        assertEquals("Alle", videoLink.metaLine)
    }

    @Test
    fun `search filters across all categories and attaches category subtitle`() {
        val root = JsonParser.parseString(sampleJson).asJsonObject
        val data = SchoolInfoRepository.parse(root)!!

        val hits = SchoolInfoRepository.searchCategoryLinks(data, "WebUntis")
        assertEquals(1, hits.size)
        assertEquals("Anleitung Anmeldung WebUntis", hits[0].link.title)
        assertEquals("Digitale Tools & Anleitungen", hits[0].categoryTitle)

        val emptyHits = SchoolInfoRepository.searchCategoryLinks(data, "xyznonexistent")
        assertTrue(emptyHits.isEmpty())

        assertTrue(SchoolInfoRepository.searchCategoryLinks(data, "   ").isEmpty())
    }
}
