package com.banarasbuzz.app

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZonedDateTime

/**
 * Large (4×4) home-screen widget: the full day's panchang — tithi, nakshatra, yoga and karana
 * (each the one running now, with its end time), sunrise, sunset and moonrise, plus Rahu Kaal,
 * Abhijit Muhurat and the live countdown shared with the small widget. Redrawn by
 * [StickyPanchang.update], which also wakes up whenever one of the angas changes.
 */
class PanchangWidgetLarge : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = StickyPanchang.update(context)
    override fun onEnabled(context: Context) = StickyPanchang.update(context)
    override fun onDisabled(context: Context) = StickyPanchang.update(context)

    /** One anga as shown: its Hindi name, when it ends (0 = runs past today) and what follows. */
    class Anga(val name: String, val until: Long, val next: String? = null)

    class Day(
        val month: String?,
        val tithi: Anga?,
        val nakshatra: Anga?,
        val yoga: Anga?,
        val karana: Anga?,
        val sunrise: Long,
        val sunset: Long,
        val moonrise: Long,
        val festivals: List<String>,
    ) {
        /** The next moment one of the shown angas changes, so the widget can redraw then. */
        fun nextChange(now: Long): Long? =
            listOfNotNull(tithi, nakshatra, yoga, karana).map { it.until }.filter { it > now }.minOrNull()
    }

    companion object {
        private fun ids(context: Context): IntArray =
            AppWidgetManager.getInstance(context).getAppWidgetIds(ComponentName(context, PanchangWidgetLarge::class.java))

        fun requestPin(context: Context): Boolean {
            val manager = AppWidgetManager.getInstance(context)
            if (!manager.isRequestPinAppWidgetSupported) return false
            return manager.requestPinAppWidget(ComponentName(context, PanchangWidgetLarge::class.java), null, null)
        }

        private fun millis(s: String?): Long = try {
            if (s.isNullOrBlank() || s == "null") 0L else ZonedDateTime.parse(s).toInstant().toEpochMilli()
        } catch (e: Exception) {
            0L
        }

        /** Index of the entry running at [now]: the first one that has not ended yet (a null end runs on). */
        private fun currentIndex(arr: JSONArray?, now: Long): Int {
            if (arr == null) return -1
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val end = millis(o.optString("ends_at"))
                if (end == 0L || end > now) return i
            }
            return -1
        }

        fun current(arr: JSONArray?, now: Long): JSONObject? =
            currentIndex(arr, now).takeIf { it >= 0 }?.let { arr?.optJSONObject(it) }

        private fun anga(arr: JSONArray?, now: Long, hindi: (String) -> String = { it }): Anga? {
            val i = currentIndex(arr, now)
            if (arr == null || i < 0) return null
            fun nameOf(o: JSONObject?) = o?.let { it.optString("name_hi").ifBlank { hindi(it.optString("name")) } }
                ?.takeIf { it.isNotBlank() }
            val o = arr.optJSONObject(i)
            val name = nameOf(o) ?: return null
            return Anga(name, millis(o.optString("ends_at")), nameOf(arr.optJSONObject(i + 1)))
        }

        /** Builds the day from a feed object; falls back to calculated sunrise/sunset when it is not today's. */
        fun day(o: JSONObject?, date: LocalDate, now: Long): Day {
            val fresh = o != null && o.optString("date") == date.toString()
            var sunrise = SolarDay.event(date, rising = true)
            var sunset = SolarDay.event(date, rising = false)
            if (!fresh || o == null) return Day(null, null, null, null, null, sunrise, sunset, 0L, emptyList())

            millis(o.optString("sunrise")).takeIf { it > 0 }?.let { sunrise = it }
            millis(o.optString("sunset")).takeIf { it > 0 }?.let { sunset = it }
            // Tithi carries its paksha ("शुक्ल अष्टमी").
            val tithi = anga(o.optJSONArray("tithi"), now, ::tithiInHindi)?.let { t ->
                val paksha = pakshaInHindi(current(o.optJSONArray("tithi"), now)?.optString("paksha"))
                    .removeSuffix(" पक्ष")
                Anga(listOf(paksha, t.name).filter { it.isNotBlank() }.joinToString(" "), t.until, t.next)
            }
            val month = o.optJSONObject("lunar_month")?.let { m ->
                m.optString("purnimanta_hi").ifBlank { m.optString("purnimanta") }.takeIf { it.isNotBlank() }
            }
            val festivals = buildList {
                val arr = o.optJSONArray("festivals_and_vrats")
                if (arr != null) for (i in 0 until arr.length()) {
                    val f = arr.opt(i)
                    val name = when (f) {
                        is JSONObject -> f.optString("name_hi").ifBlank { f.optString("name") }
                        is String -> f
                        else -> ""
                    }
                    if (name.isNotBlank()) add(name)
                }
            }
            return Day(
                month = month,
                tithi = tithi,
                nakshatra = anga(o.optJSONArray("nakshatra"), now, ::nakshatraInHindi),
                yoga = anga(o.optJSONArray("yoga"), now),
                karana = anga(o.optJSONArray("karana"), now),
                sunrise = sunrise,
                sunset = sunset,
                moonrise = millis(o.optString("moonrise")),
                festivals = festivals,
            )
        }

        /** Today's vrat/tyohar from the cached calendar file. */
        private fun calendarFestivals(context: Context, date: LocalDate): List<String> = try {
            val c = File(context.cacheDir, "varanasi-panchang-calendar.json")
            val arr = if (c.exists()) JSONObject(c.readText()).optJSONArray("observances") else null
            buildList {
                if (arr != null) for (i in 0 until arr.length()) {
                    val ob = arr.optJSONObject(i) ?: continue
                    if (ob.optString("date") == date.toString()) add(ob.optString("name_hi").ifBlank { ob.optString("name") })
                }
            }
        } catch (e: Exception) {
            emptyList()
        }

        /** "⏳ 11:26 PM तक, फिर नवमी", or "पूरे दिन" when it runs past today. */
        fun until(a: Anga?, date: LocalDate): String = when {
            a == null -> ""
            a.until == 0L -> "पूरे दिन"
            else -> "⏳ ${clockShort(a.until)} तक" + nextDayMark(a.until, date) +
                (a.next?.let { ", फिर $it" } ?: "")
        }

        private fun nextDayMark(millis: Long, date: LocalDate): String =
            if (Instant.ofEpochMilli(millis).atZone(IST).toLocalDate().isAfter(date)) " (कल)" else ""

        /**
         * Redraws every placed large widget. Returns the next time an anga changes (or midnight when
         * nothing changes earlier), or null when no large widget is placed.
         */
        fun update(context: Context, st: StickyPanchang.Status, now: Long = System.currentTimeMillis()): Long? {
            val ids = ids(context)
            if (ids.isEmpty()) return null
            val d = day(cachedPanchangJson(context), st.date, now)
            val festivals = (d.festivals + calendarFestivals(context, st.date)).distinct()
            val v = RemoteViews(context.packageName, R.layout.widget_panchang_large)

            v.setInt(
                R.id.wl_root, "setBackgroundResource",
                when {
                    st.inRahu -> R.drawable.widget_bg_rahu
                    st.inShubh -> R.drawable.widget_bg_shubh
                    else -> R.drawable.widget_bg
                },
            )
            v.setTextViewText(R.id.wl_date, hindiLongDate(st.date).substringBeforeLast(" "))
            v.setTextViewText(
                R.id.wl_month,
                listOfNotNull(d.month, d.tithi?.name).joinToString(" · ").ifBlank { "ताज़ा पंचांग के लिए ऐप खोलें" },
            )
            v.setTextViewText(R.id.wl_title, st.title)
            if (st.countdownTo != null) {
                val base = SystemClock.elapsedRealtime() + (st.countdownTo - System.currentTimeMillis())
                v.setChronometer(R.id.wl_countdown, base, null, true)
                v.setChronometerCountDown(R.id.wl_countdown, true)
                v.setTextViewText(R.id.wl_countdown_label, st.countdownLabel ?: "")
                v.setViewVisibility(R.id.wl_countdown_row, View.VISIBLE)
            } else {
                v.setChronometer(R.id.wl_countdown, SystemClock.elapsedRealtime(), null, false)
                v.setViewVisibility(R.id.wl_countdown_row, View.GONE)
            }

            v.setTextViewText(R.id.wl_tithi, d.tithi?.name ?: "—")
            v.setTextViewText(R.id.wl_tithi_until, until(d.tithi, st.date))
            v.setTextViewText(R.id.wl_nakshatra, d.nakshatra?.name ?: "—")
            v.setTextViewText(R.id.wl_nakshatra_until, until(d.nakshatra, st.date))
            v.setTextViewText(R.id.wl_yoga, d.yoga?.name ?: "—")
            v.setTextViewText(R.id.wl_yoga_until, until(d.yoga, st.date))
            v.setTextViewText(R.id.wl_karana, d.karana?.name ?: "—")
            v.setTextViewText(R.id.wl_karana_until, until(d.karana, st.date))

            v.setTextViewText(R.id.wl_sunrise, "☀️ सूर्योदय\n${clockShort(d.sunrise)}")
            v.setTextViewText(R.id.wl_sunset, "🌇 सूर्यास्त\n${clockShort(d.sunset)}")
            v.setTextViewText(
                R.id.wl_moonrise,
                "🌙 चंद्रोदय\n" + if (d.moonrise == 0L) "—" else clockShort(d.moonrise) + nextDayMark(d.moonrise, st.date),
            )
            v.setTextViewText(R.id.wl_rahu, "🌑 राहुकाल\n${st.rahuRange}")
            v.setTextViewText(R.id.wl_shubh, "✨ शुभ (अभिजित)\n${st.shubhRange ?: "बुधवार को नहीं"}")

            if (festivals.isNotEmpty()) {
                v.setTextViewText(R.id.wl_festival, "🪔 आज: ${festivals.joinToString(", ")}")
                v.setViewVisibility(R.id.wl_festival, View.VISIBLE)
            } else {
                v.setViewVisibility(R.id.wl_festival, View.GONE)
            }

            v.setOnClickPendingIntent(R.id.wl_root, StickyPanchang.openPanchang(context, 121))
            AppWidgetManager.getInstance(context).updateAppWidget(ids, v)
            val midnight = st.date.plusDays(1).atStartOfDay(IST).toInstant().toEpochMilli()
            return d.nextChange(now)?.coerceAtMost(midnight) ?: midnight
        }
    }
}
