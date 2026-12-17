package com.banarasbuzz.app

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime

/** Tithi / nakshatra follow the clock: once one ends, the next shows on the same date. */
class LiveTithiTest {
    private val date = LocalDate.parse("2026-12-17")
    private fun at(time: String): Long =
        ZonedDateTime.of(date, LocalTime.parse(time), IST).toInstant().toEpochMilli()

    private val feed = JSONObject(
        """{"date":"2026-12-17","lunar_month":{"purnimanta_hi":"मार्गशीर्ष"},
        "tithi":[{"name":"Ashtami","name_hi":"अष्टमी","paksha":"Shukla","ends_at":"2026-12-17T23:26:00+05:30"},
                 {"name":"Navami","name_hi":"नवमी","paksha":"Shukla","ends_at":null}],
        "nakshatra":[{"name":"Purva Bhadrapada","name_hi":"पूर्वा भाद्रपद","ends_at":"2026-12-17T15:30:00+05:30"},
                     {"name":"Uttara Bhadrapada","name_hi":"उत्तरा भाद्रपद","ends_at":null}],
        "yoga":[{"name":"Siddhi","name_hi":"सिद्धि","ends_at":"2026-12-17T13:21:00+05:30"}],
        "karana":[{"name":"Vishti","name_hi":"विष्टि","ends_at":"2026-12-17T11:12:00+05:30"},
                  {"name":"Bava","name_hi":"बव","ends_at":"2026-12-17T23:26:00+05:30"}],
        "sunrise":"2026-12-17T06:37:00+05:30","sunset":"2026-12-17T17:11:00+05:30",
        "moonrise":"2026-12-17T11:52:00+05:30","festivals_and_vrats":[]}""",
    )

    @Test
    fun tithiSwitchesAtItsEndTime() {
        assertEquals("शुक्ल अष्टमी", PanchangWidgetLarge.day(feed, date, at("23:25")).tithi!!.name)
        assertEquals("शुक्ल नवमी", PanchangWidgetLarge.day(feed, date, at("23:27")).tithi!!.name)
    }

    @Test
    fun nakshatraSwitchesAndShowsWhatComesNext() {
        val morning = PanchangWidgetLarge.day(feed, date, at("10:00"))
        assertEquals("पूर्वा भाद्रपद", morning.nakshatra!!.name)
        assertEquals("उत्तरा भाद्रपद", morning.nakshatra!!.next)
        assertEquals("⏳ 3:30 PM तक, फिर उत्तरा भाद्रपद", PanchangWidgetLarge.until(morning.nakshatra, date))
        assertEquals("उत्तरा भाद्रपद", PanchangWidgetLarge.day(feed, date, at("16:00")).nakshatra!!.name)
    }

    @Test
    fun nextRedrawIsTheEarliestEnd() {
        assertEquals(at("11:12"), PanchangWidgetLarge.day(feed, date, at("10:00")).nextChange(at("10:00")))
        assertEquals(at("15:30"), PanchangWidgetLarge.day(feed, date, at("14:00")).nextChange(at("14:00")))
    }

    @Test
    fun staleFeedShowsNoAngas() {
        assertNull(PanchangWidgetLarge.day(feed, date.plusDays(1), at("10:00")).tithi)
    }
}
