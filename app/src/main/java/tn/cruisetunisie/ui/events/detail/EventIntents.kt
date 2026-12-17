package tn.cruisetunisie.ui.events.detail

import android.content.Intent
import android.net.Uri
import android.provider.CalendarContract
import java.net.URLEncoder
import java.util.Locale

/**
 * Implicit intents of the event detail screen (SPEC §5.3): navigation (Google Maps, geo:, Waze),
 * call, SMS, share and calendar. The URI strings are built by pure functions (tested on the JVM);
 * the Intent builders only wrap them. Coordinates always use a dot as decimal separator
 * (Locale.ROOT), whatever the French display locale.
 */
object EventIntents {

    const val DEEP_LINK_PREFIX = "cruisetunisie://event/"

    private fun coord(value: Double): String = String.format(Locale.ROOT, "%.6f", value)

    private fun encode(text: String): String = URLEncoder.encode(text, "UTF-8").replace("+", "%20")

    /** Keeps the digits and a leading '+' (removes spaces, dots, dashes). */
    fun cleanPhone(phone: String): String {
        val trimmed = phone.trim()
        val digits = trimmed.filter { it.isDigit() }
        return if (trimmed.startsWith("+")) "+$digits" else digits
    }

    /** Turn-by-turn navigation in Google Maps. */
    fun navigationUri(lat: Double, lng: Double): String = "google.navigation:q=${coord(lat)},${coord(lng)}"

    /** Generic map URI understood by any map app (fallback when Google Maps is missing). */
    fun geoUri(lat: Double, lng: Double, label: String?): String {
        val base = "geo:${coord(lat)},${coord(lng)}?q=${coord(lat)},${coord(lng)}"
        return if (label.isNullOrBlank()) base else "$base(${encode(label.trim())})"
    }

    fun wazeUrl(lat: Double, lng: Double): String = "https://waze.com/ul?ll=${coord(lat)},${coord(lng)}&navigate=yes"

    fun telUri(phone: String): String = "tel:${cleanPhone(phone)}"

    fun smsUri(phone: String): String = "smsto:${cleanPhone(phone)}"

    fun deepLink(eventId: String): String = DEEP_LINK_PREFIX + eventId

    // --- Intent builders ------------------------------------------------------------------------

    fun navigation(lat: Double, lng: Double): Intent =
        Intent(Intent.ACTION_VIEW, Uri.parse(navigationUri(lat, lng)))

    fun geo(lat: Double, lng: Double, label: String?): Intent =
        Intent(Intent.ACTION_VIEW, Uri.parse(geoUri(lat, lng, label)))

    fun waze(lat: Double, lng: Double): Intent = Intent(Intent.ACTION_VIEW, Uri.parse(wazeUrl(lat, lng)))

    fun dial(phone: String): Intent = Intent(Intent.ACTION_DIAL, Uri.parse(telUri(phone)))

    fun sms(phone: String, body: String): Intent =
        Intent(Intent.ACTION_SENDTO, Uri.parse(smsUri(phone))).putExtra("sms_body", body)

    fun share(subject: String, text: String, chooserTitle: String): Intent {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, subject)
            putExtra(Intent.EXTRA_TEXT, text)
        }
        return Intent.createChooser(send, chooserTitle)
    }

    fun calendar(title: String, beginMs: Long, endMs: Long, location: String, description: String): Intent =
        Intent(Intent.ACTION_INSERT)
            .setData(CalendarContract.Events.CONTENT_URI)
            .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, beginMs)
            .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, endMs)
            .putExtra(CalendarContract.Events.TITLE, title)
            .putExtra(CalendarContract.Events.EVENT_LOCATION, location)
            .putExtra(CalendarContract.Events.DESCRIPTION, description)
}
