package com.jarvis.assistant.ui

import android.app.DatePickerDialog
import android.app.Dialog
import android.app.KeyguardManager
import android.app.TimePickerDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import android.provider.CalendarContract
import android.text.format.DateFormat
import androidx.appcompat.app.AlertDialog
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.DialogFragment
import androidx.lifecycle.ViewModelProvider
import com.jarvis.assistant.R
import com.jarvis.assistant.databinding.DialogMessagePlanBinding
import com.jarvis.assistant.share.MessagePlan
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

class PlanDialog : DialogFragment() {
    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val context = requireContext()
        val plan = ViewModelProvider(requireActivity())[ShareDraft::class.java].plan
        if (plan == null) {
            // A process restart clears the private draft.
            return AlertDialog.Builder(context).setMessage(R.string.plan_reopen).setPositiveButton(android.R.string.ok, null).create()
        }
        val ui = DialogMessagePlanBinding.inflate(layoutInflater)
        val locale = resources.configuration.locales[0]
        val dates = DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(locale)
        val times = DateTimeFormatter.ofPattern(if (DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm a", locale)
        fun render() {
            val date = plan.date
            ui.date.text = when {
                date == null -> getString(R.string.plan_choose_date)
                plan.dateConfirmed -> dates.format(date)
                else -> getString(R.string.plan_confirm_date, dates.format(date))
            }
            ui.time.text = plan.time?.format(times) ?: if (plan.timeHint.isBlank()) getString(R.string.plan_choose_time)
                else getString(R.string.plan_confirm_time, plan.timeHint)
            ui.openEvent.isEnabled = plan.title.isNotBlank() && plan.dateConfirmed && plan.time != null
            ui.openReminder.isVisible = plan.packing.isNotBlank()
            ui.openReminder.isEnabled = ui.openEvent.isEnabled
        }
        ui.eventTitle.setText(plan.title)
        ui.place.setText(plan.location)
        ui.packing.setText(plan.packing)
        ui.eventTitle.doAfterTextChanged { plan.title = it.toString(); render() }
        ui.place.doAfterTextChanged { plan.location = it.toString() }
        ui.packing.doAfterTextChanged { plan.packing = it.toString(); render() }
        ui.date.setOnClickListener {
            val value = plan.date ?: LocalDate.now()
            DatePickerDialog(context, { _, year, month, day ->
                plan.date = LocalDate.of(year, month + 1, day)
                plan.dateConfirmed = true
                render()
            }, value.year, value.monthValue - 1, value.dayOfMonth).show()
        }
        ui.time.setOnClickListener {
            val value = plan.time ?: LocalTime.NOON
            TimePickerDialog(context, { _, hour, minute ->
                plan.time = LocalTime.of(hour, minute)
                render()
            }, value.hour, value.minute, DateFormat.is24HourFormat(context)).show()
        }
        fun open(reminder: Boolean) {
            val local = (plan.date ?: return).atTime(plan.time ?: return)
            val zone = ZoneId.systemDefault()
            val offsets = zone.rules.getValidOffsets(local)
            fun launch(time: ZonedDateTime) {
                if (context.getSystemService(KeyguardManager::class.java).isKeyguardLocked) {
                    ui.status.setText(R.string.share_unlock)
                    return
                }
                try {
                    startActivity(calendarDraft(plan, time, reminder))
                    ui.status.setText(R.string.plan_calendar_review)
                } catch (_: ActivityNotFoundException) {
                    ui.status.setText(R.string.plan_no_calendar)
                } catch (_: SecurityException) {
                    ui.status.setText(R.string.plan_no_calendar)
                }
            }
            when (offsets.size) {
                0 -> ui.status.setText(R.string.plan_clock_gap)
                1 -> launch(ZonedDateTime.ofLocal(local, zone, offsets[0]))
                else -> AlertDialog.Builder(context).setTitle(R.string.plan_clock_overlap)
                    .setItems(offsets.map { "UTC$it" }.toTypedArray()) { _, i -> launch(ZonedDateTime.ofLocal(local, zone, offsets[i])) }.show()
            }
        }
        ui.openEvent.setOnClickListener { open(false) }
        ui.openReminder.setOnClickListener { open(true) }
        render()
        return AlertDialog.Builder(context).setTitle(R.string.plan_review).setView(ui.root)
            .setNegativeButton(android.R.string.cancel, null).create()
    }

    private fun calendarDraft(plan: MessagePlan, time: ZonedDateTime, reminder: Boolean): Intent {
        val start = if (reminder) time.minusMinutes(30) else time
        val packing = getString(R.string.plan_bring, plan.packing.trim())
        return Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI).apply {
            putExtra(CalendarContract.Events.TITLE, if (reminder) packing else plan.title.trim())
            putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, start.toInstant().toEpochMilli())
            putExtra(CalendarContract.EXTRA_EVENT_END_TIME, start.plusMinutes(if (reminder) 5 else 60).toInstant().toEpochMilli())
            putExtra(CalendarContract.Events.EVENT_TIMEZONE, start.zone.id)
            if (!reminder && plan.location.isNotBlank()) putExtra(CalendarContract.Events.EVENT_LOCATION, plan.location.trim())
            if (!reminder && plan.packing.isNotBlank()) putExtra(CalendarContract.Events.DESCRIPTION, packing)
        }
    }
}
