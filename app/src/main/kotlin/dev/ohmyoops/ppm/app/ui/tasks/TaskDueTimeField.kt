package dev.ohmyoops.ppm.app.ui.tasks

import android.app.TimePickerDialog
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.app.ui.SelectField
import dev.ohmyoops.ppm.app.ui.SelectOption
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.ppmClickable
import dev.ohmyoops.ppm.protocol.TaskDueAt
import dev.ohmyoops.ppm.state.tasks.dueAtPatch
import dev.ohmyoops.ppm.state.tasks.dueTimeLabel
import dev.ohmyoops.ppm.state.tasks.dueZonePatch
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale
import kotlinx.serialization.json.JsonObject

/**
 * The due time (`task-due-time-field.tsx`): the wall clock on the chosen zone's clock, the zone, and × to clear it.
 * A new zone keeps the wall clock; without a due time it is only remembered for the next pick.
 */
@Composable
internal fun DueTimeField(dueAt: TaskDueAt?, onSave: (JsonObject) -> Unit) {
    val tokens = LocalPpmTokens.current
    val context = LocalContext.current
    val shape = RoundedCornerShape(6.dp)
    val device = ZoneId.systemDefault()
    var zone by remember(dueAt) { mutableStateOf(dueAt?.timezone ?: device.id) }
    val zones = remember(zone, device) {
        val all = ZoneId.getAvailableZoneIds().sorted()
        (if (zone in all) all else listOf(zone) + all).map { SelectOption(it, if (it == device.id) "$it (this device)" else it) }
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 28.dp).clip(shape).border(1.dp, tokens.borderSoft.color, shape)
                .ppmClickable(shape = shape, onClickLabel = "Due time") {
                    val start = dueAt?.at?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() } ?: LocalDateTime.now()
                    pickDay(context, start.toLocalDate().toString(), null) { day ->
                        TimePickerDialog(context, { _, hour, minute ->
                            onSave(dueAtPatch("%sT%02d:%02d".format(Locale.ROOT, day, hour, minute), zone))
                        }, start.hour, start.minute, true).show()
                    }
                }
                .testTag("task-due-time")
                .padding(start = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            dev.ohmyoops.ppm.design.PpmIcon(TaskIcons.Calendar, 13.dp, tokens.text3.color)
            T(dueAt?.at?.replace('T', ' ') ?: "—", 13f, if (dueAt == null) tokens.text3.color else tokens.text.color, modifier = Modifier.weight(1f))
            if (dueAt != null) IconBtn(ProductIcon.X, "Clear due time", size = 26.dp) { onSave(dueAtPatch(null, zone)) }
        }
        SelectField(
            zone,
            zones,
            { next ->
                zone = next
                dueZonePatch(dueAt, next)?.let(onSave)
            },
            Modifier.fillMaxWidth().testTag("task-due-time-zone"),
        )
        if (dueAt != null && dueAt.timezone != device.id) T(dueTimeLabel(dueAt, device), 12f, tokens.text3.color, maxLines = 3)
    }
}
