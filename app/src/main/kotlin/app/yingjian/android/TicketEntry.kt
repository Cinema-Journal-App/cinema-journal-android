package app.yingjian.android

import android.graphics.Bitmap
import kotlinx.coroutines.CompletableDeferred

class CloudUpload(val recipient: String) {
    val decision = CompletableDeferred<Boolean>()
}

enum class TicketAction { Pick, Capture }

data class TicketEntry(
    val action: TicketAction? = null, val image: Bitmap? = null, val archive: Boolean = true,
    val remove: Boolean = false, val progress: String = "", val notice: String = "",
    val upload: CloudUpload? = null, val engine: String = "", val review: TicketReview? = null, val pendingId: String? = null
)

fun Draft.fill(fields: Map<String, String>) = copy(
    title = fields["title"] ?: title, date = fields["date"] ?: date,
    cinema = fields["cinema"] ?: cinema, hall = fields["hall"] ?: hall,
    seat = fields["seat"] ?: seat, region = fields["region"] ?: region,
    format = fields["format"] ?: format, special = fields["special"] ?: special,
    priceText = fields["priceText"] ?: priceText, currency = fields["currency"] ?: currency,
    note = fields["note"] ?: note
)

val fieldNames = linkedMapOf("title" to "片名", "date" to "日期", "cinema" to "影院", "hall" to "影厅",
    "seat" to "座位", "region" to "地区", "special" to "特效厅", "format" to "制式",
    "priceText" to "票价", "note" to "备注")

fun fieldList(keys: Collection<String>) = fieldNames.filterKeys { it in keys }.values.joinToString("、")

fun Editing.marked(): Map<String, Boolean> {
    val scan = ticket.review ?: return emptyMap()
    val values = if (before != null) scan.completion?.fields.orEmpty() else scan.fields
    val current = with(draft) { mapOf(
        "title" to title, "date" to date, "cinema" to cinema, "hall" to hall, "seat" to seat,
        "region" to region, "special" to special, "format" to format, "priceText" to priceText, "note" to note
    ) }
    return current.filter { (name, value) -> values[name] == value.trim() &&
        (name != "priceText" || draft.currency == values["currency"]) }.mapValues { it.key in scan.doubtful }
}
