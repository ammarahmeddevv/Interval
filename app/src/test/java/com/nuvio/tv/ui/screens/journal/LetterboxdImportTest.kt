package com.nuvio.tv.ui.screens.journal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class LetterboxdImportTest {
    private fun zip(vararg files: Pair<String, String>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            files.forEach { (name, text) -> z.putNextEntry(ZipEntry(name)); z.write(text.toByteArray()); z.closeEntry() }
        }
        return out.toByteArray()
    }

    @Test
    fun `merges watched, diary and ratings per film`() {
        val films = parseLetterboxdExport(
            zip(
                "watched.csv" to "Date,Name,Year,Letterboxd URI\n2024-01-02,Heat,1995,x\n2024-01-03,\"Paris, Texas\",1984,y\n",
                "diary.csv" to "﻿Date,Name,Year,Letterboxd URI,Rating,Rewatch,Tags,Watched Date\r\n" +
                    "2024-05-01,Heat,1995,x,4,,,2024-04-30\r\n2024-06-01,Heat,1995,x,3.5,Yes,,2024-06-01\r\n",
                "ratings.csv" to "Date,Name,Year,Letterboxd URI,Rating\n2024-07-01,Heat,1995,x,4.5\n2024-07-02,Past Lives,2023,z,5\n",
                // Likes are not watches.
                "likes/films.csv" to "Date,Name,Year,Letterboxd URI\n2024-01-01,Cats,2019,c\n"
            )
        )!!.associateBy { it.name }

        assertEquals(setOf("Heat", "Paris, Texas", "Past Lives"), films.keys)
        assertEquals(LetterboxdFilm("Heat", 1995, LocalDate.of(2024, 6, 1), 4.5), films["Heat"])
        assertEquals(LetterboxdFilm("Paris, Texas", 1984, LocalDate.of(2024, 1, 3), null), films["Paris, Texas"])
        assertEquals(LetterboxdFilm("Past Lives", 2023, LocalDate.of(2024, 7, 2), 5.0), films["Past Lives"])
    }

    @Test
    fun `watchlist films are not watches`() {
        val films = parseLetterboxdExport(
            zip(
                "watched.csv" to "Date,Name,Year,Letterboxd URI\n2024-01-02,Heat,1995,x\n",
                "watchlist.csv" to "Date,Name,Year,Letterboxd URI\n2024-02-01,Heat,1995,x\n2024-02-02,Stalker,1979,s\n"
            )
        )!!.associateBy { it.name }

        assertEquals(LetterboxdFilm("Stalker", 1979, null, null, onWatchlist = true), films["Stalker"])
        assertEquals(false, films["Stalker"]!!.seen)
        // Watched and still listed: it stays a watch dated by watched.csv.
        assertEquals(LetterboxdFilm("Heat", 1995, LocalDate.of(2024, 1, 2), null, onWatchlist = true), films["Heat"])
        assertEquals(true, films["Heat"]!!.seen)
    }

    @Test
    fun `anything else is not an export`() {
        assertNull(parseLetterboxdExport(zip("readme.txt" to "hi")))
        assertNull(parseLetterboxdExport("not a zip".toByteArray()))
    }

    @Test
    fun `csv fields keep commas, quotes and line breaks`() {
        val rows = parseCsv("Name,Note\n\"A \"\"B\"\", C\",\"two\nlines\"\n")
        assertEquals(listOf(mapOf("Name" to "A \"B\", C", "Note" to "two\nlines")), rows)
    }
}
