package com.myuntis.app

import com.google.gson.JsonParser
import com.myuntis.app.data.repository.MensaImageIndex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MensaImageResolverTest {

    @Test
    fun normalizeDishKeyMatchesServiceSpecification() {
        assertEquals(
            "kaeseschnitzelmitofenkartoffeln",
            MensaImageIndex.normalizeDishKey("Käseschnitzel mit Ofenkartoffeln; Gemüse / Salat; Obst")
        )
        assertEquals(
            "griesnockenfritiert",
            MensaImageIndex.normalizeDishKey("Griesnocken fritiert; Gemüse / Salat")
        )
        assertEquals(
            "spinatundkaeseknoedelmitgorgonzolasauce",
            MensaImageIndex.normalizeDishKey("Spinat- und Käseknödel mit Gorgonzolasauce; Salat")
        )
        assertEquals(
            "kuerbisknoedelmitpilzesauce",
            MensaImageIndex.normalizeDishKey("Kürbisknödel mit Pilzesauce")
        )
        assertEquals(
            "suesskartoffelauflauf",
            MensaImageIndex.normalizeDishKey("Süßkartoffelauflauf")
        )
    }

    @Test
    fun resolvesByKeyAndFallsBackToBildStem() {
        val indexJson = """
            {
              "generated": "2026-12-15T10:00:00Z",
              "base": "https://bilder.zidiu1.com",
              "count": 2,
              "files": [
                {
                  "file": "Käseschnitzel_mit_Ofenkartoffeln.webp",
                  "name": "Käseschnitzel mit Ofenkartoffeln",
                  "mime": "image/webp",
                  "size": 12345,
                  "v": "a6e74cd4",
                  "url": "https://bilder.zidiu1.com/K%C3%A4seschnitzel_mit_Ofenkartoffeln.webp?v=a6e74cd4",
                  "keys": ["kaeseschnitzelmitofenkartoffeln"]
                },
                {
                  "file": "Farfalle_mit_Zucchini_und_Lachssauce.webp",
                  "name": "Farfalle mit Zucchini und Lachssauce",
                  "mime": "image/webp",
                  "size": 23456,
                  "v": "11223344",
                  "url": "https://bilder.zidiu1.com/Farfalle_mit_Zucchini_und_Lachssauce.webp?v=11223344",
                  "keys": ["farfallemitzucchiniundlachssauce"]
                }
              ],
              "byKey": {
                "kaeseschnitzelmitofenkartoffeln": "Käseschnitzel_mit_Ofenkartoffeln.webp",
                "farfallemitzucchiniundlachssauce": "Farfalle_mit_Zucchini_und_Lachssauce.webp"
              }
            }
        """.trimIndent()

        val index = MensaImageIndex.fromJson(JsonParser.parseString(indexJson).asJsonObject)!!

        // Direct dish title match with umlauts & semicolon side dishes
        assertEquals(
            "https://bilder.zidiu1.com/Farfalle_mit_Zucchini_und_Lachssauce.webp?v=11223344",
            index.resolve(
                dish = "Farfalle mit Zucchini und Lachssauce; Gemüse / Salat; Fruchtjogurt",
                bild = "Farfalle_mit_Zucchini_und_Lachssauce.jpeg"
            )
        )

        // Slight spelling difference in Gericht ("Ofenkartoffel" singular vs "Ofenkartoffeln" in Bild/index)
        assertEquals(
            "https://bilder.zidiu1.com/K%C3%A4seschnitzel_mit_Ofenkartoffeln.webp?v=a6e74cd4",
            index.resolve(
                dish = "Käseschnitzel mit Ofenkartoffel; Gemüse / Salat; Bananen",
                bild = "Käseschnitzel_mit_Ofenkartoffeln.jpeg"
            )
        )

        // Unknown dish and missing image returns null (graceful fallback)
        assertNull(index.resolve(dish = "Unbekanntes Gericht; Salat", bild = null))
    }
}
