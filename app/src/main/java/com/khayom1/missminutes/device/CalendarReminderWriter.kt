package com.khayom1.missminutes.device

import android.provider.CalendarContract
import java.util.TimeZone

internal data class WritableCalendar(
    val id: Long,
    val accessLevel: Int,
    val isVisible: Boolean,
    val isPrimary: Boolean,
    val maxReminders: Int,
    val allowedReminderMethods: Set<Int>
)

internal object CalendarWritePolicy {
    private val supportedAlertMethods = listOf(
        CalendarContract.Reminders.METHOD_ALERT,
        CalendarContract.Reminders.METHOD_DEFAULT,
        CalendarContract.Reminders.METHOD_ALARM
    )

    fun preferredReminderMethod(calendar: WritableCalendar): Int? {
        if (calendar.accessLevel < CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR) return null
        if (!calendar.isVisible || calendar.maxReminders < 1) return null
        return supportedAlertMethods.firstOrNull { it in calendar.allowedReminderMethods }
    }

    fun selectWritableCalendar(calendars: Collection<WritableCalendar>): WritableCalendar? =
        calendars.asSequence()
            .filter { preferredReminderMethod(it) != null }
            .sortedWith(
                compareByDescending<WritableCalendar> { it.isPrimary }
                    .thenByDescending { it.accessLevel }
                    .thenBy { it.id }
            )
            .firstOrNull()
}

internal interface CalendarReminderGateway {
    fun writableCalendars(): List<WritableCalendar>
    fun insertEvent(
        calendarId: Long,
        title: String,
        description: String,
        startEpochMillis: Long,
        endEpochMillis: Long,
        timeZoneId: String
    ): Long?
    fun insertReminder(eventId: Long, minutesBefore: Int, method: Int): Boolean
    fun deleteEvent(eventId: Long): Boolean
}

internal class CalendarReminderWriter(
    private val gateway: CalendarReminderGateway,
    private val timeZoneId: () -> String = { TimeZone.getDefault().id }
) {
    fun create(command: DeviceToolCommand.CreateReminder): String = createOutcome(command).message

    fun createOutcome(command: DeviceToolCommand.CreateReminder): DeviceToolHostOutcome {
        val calendar = CalendarWritePolicy.selectWritableCalendar(gateway.writableCalendars())
            ?: return DeviceToolHostOutcome(false, "No visible writable calendar supports an alert reminder.")
        val method = requireNotNull(CalendarWritePolicy.preferredReminderMethod(calendar))
        val eventId = gateway.insertEvent(
            calendarId = calendar.id,
            title = command.title,
            description = command.description,
            startEpochMillis = command.startEpochMillis,
            endEpochMillis = command.startEpochMillis + EVENT_DURATION_MILLIS,
            timeZoneId = timeZoneId()
        ) ?: return DeviceToolHostOutcome(false, "The selected calendar could not create the event.")

        val reminderSaved = runCatching {
            gateway.insertReminder(eventId, REMINDER_MINUTES_BEFORE, method)
        }.getOrDefault(false)
        if (!reminderSaved) {
            val removed = runCatching { gateway.deleteEvent(eventId) }.getOrDefault(false)
            return if (removed) {
                DeviceToolHostOutcome(false, "Calendar reminder could not be scheduled. The incomplete event was removed.")
            } else {
                DeviceToolHostOutcome(false, "Calendar reminder could not be scheduled. Event " + eventId +
                    " could not be removed automatically.")
            }
        }
        return DeviceToolHostOutcome(true, "Reminder created: " + command.title)
    }

    private companion object {
        const val EVENT_DURATION_MILLIS = 30L * 60L * 1_000L
        const val REMINDER_MINUTES_BEFORE = 10
    }
}

