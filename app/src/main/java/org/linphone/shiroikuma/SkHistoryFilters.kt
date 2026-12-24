package org.linphone.shiroikuma

import android.content.Context
import org.linphone.R
import org.linphone.shiroikuma.filter.FilterHead
import org.linphone.shiroikuma.filter.FilterLookPrefs
import org.linphone.shiroikuma.filter.FilterModel
import org.linphone.shiroikuma.filter.FilterStyle
import org.linphone.ui.main.history.model.CallLogModel
import java.util.Calendar

/**
 * shiroikuma-rindenwa fork — what the call history can be narrowed to (白い熊, 2026-12-24, over the
 * before / after picture), in the filter look every sister app shares ([FilterHead]).
 *
 * One value of this class is one choice; it never changes, so the list can be made from it on the
 * core thread while another is being chosen. The state is exclusive (every call is exactly one of
 * them); of the pairs only one side can be on, and so can one span of days.
 *
 * **The ids are stored** in the order and the pins of the row ([FilterLookPrefs]): never rename one.
 * The choice itself is not stored — the history opens whole.
 */
data class SkHistoryFilters(
    val state: String? = null,
    val outcome: String? = null,
    val recorded: Boolean = false,
    val caller: String? = null,
    val blocked: Boolean = false,
    val since: String? = null,
) {
    val any: Boolean
        get() = this != NONE

    /** How many calls of each state the other filters let through, and how many there are at all. */
    class Counts(val total: Int, val found: Int, val byState: Map<String, Int>)

    /** Everything but the state — the counts on the states are taken behind this. */
    fun matchesRest(model: CallLogModel, sinceSeconds: Long): Boolean {
        if (sinceSeconds > 0 && model.timestamp < sinceSeconds) return false
        if (outcome != null && model.skConnected != (outcome == CONNECTED)) return false
        if (recorded && !model.skRecorded) return false
        // A meeting has no caller, so it is on neither side of the pair.
        if (caller != null && (model.wasConference || model.friendExists != (caller == IN_CONTACTS))) return false
        return !blocked || model.skBlocked
    }

    /** The first second that still counts, or 0 for all time. Whole days, today being the first. */
    fun sinceSeconds(): Long {
        val days = when (since) {
            TODAY -> 0
            WEEK -> 6
            MONTH -> 29
            else -> return 0
        }
        return Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            add(Calendar.DAY_OF_YEAR, -days)
        }.timeInMillis / 1000
    }

    /** A tap on a chip. The lit side of a pair hands over to the other; a lit single goes off. */
    fun tapped(id: String): SkHistoryFilters = when (id) {
        CONNECTED, NOT_CONNECTED ->
            copy(outcome = if (outcome == id) partner(id) else id)
        IN_CONTACTS, NOT_IN_CONTACTS ->
            copy(caller = if (caller == id) partner(id) else id)
        RECORDED -> copy(recorded = !recorded)
        BLOCKED -> copy(blocked = !blocked)
        TODAY, WEEK, MONTH -> copy(since = if (since == id) null else id)
        else -> this
    }

    /** The ✕ of a token: that one off, whatever it is. */
    fun without(id: String): SkHistoryFilters = when (id) {
        CONNECTED, NOT_CONNECTED -> copy(outcome = null)
        IN_CONTACTS, NOT_IN_CONTACTS -> copy(caller = null)
        RECORDED -> copy(recorded = false)
        BLOCKED -> copy(blocked = false)
        TODAY, WEEK, MONTH -> copy(since = null)
        else -> this
    }

    private fun isOn(id: String): Boolean = when (id) {
        RECORDED -> recorded
        BLOCKED -> blocked
        else -> id == outcome || id == caller || id == since
    }

    /** What [FilterHead] draws. */
    fun model(context: Context, counts: Counts?): FilterModel {
        fun ink(key: String) = FilterStyle.color(context, key)

        fun text(res: Int) = context.getString(res)
        val model = FilterModel()

        fun state(id: String, label: Int, icon: Int, color: String) {
            model.states.add(FilterModel.State(id, text(label), icon, ink(color), counts?.byState?.get(id) ?: 0))
        }
        state(OUTGOING, R.string.sk_filter_outgoing, R.drawable.sk_call_made, FilterStyle.BLUE)
        state(RECEIVED, R.string.sk_filter_received, R.drawable.sk_call_received, FilterStyle.GREEN)
        state(MISSED, R.string.sk_filter_missed, R.drawable.sk_call_missed, FilterStyle.RED)
        model.chosenState = state

        fun group(id: String, label: Int, icon: Int, color: String, vararg chips: FilterModel.Chip) {
            val group = FilterModel.Group(id, text(label), icon, ink(color))
            chips.forEach { group.add(it) }
            model.groups.add(group)
        }

        fun chip(id: String, label: Int, icon: Int, color: String, help: Int) =
            FilterModel.Chip(id, text(label), icon, ink(color)).on(isOn(id)).help(text(help))
        group(
            G_OUTCOME,
            R.string.sk_filter_outcome,
            R.drawable.phone,
            FilterStyle.LIGHT_BLUE,
            chip(CONNECTED, R.string.sk_filter_connected, R.drawable.phone_call, FilterStyle.GREEN, R.string.sk_filter_connected_help),
            chip(
                NOT_CONNECTED,
                R.string.sk_filter_not_connected,
                R.drawable.phone_x,
                FilterStyle.ORANGE,
                R.string.sk_filter_not_connected_help,
            ),
            chip(RECORDED, R.string.sk_filter_recorded, R.drawable.record_fill, FilterStyle.RED, R.string.sk_filter_recorded_help),
        )
        group(
            G_CALLER,
            R.string.sk_filter_caller,
            R.drawable.user_circle,
            FilterStyle.ORANGE,
            chip(
                IN_CONTACTS,
                R.string.sk_filter_in_contacts,
                R.drawable.address_book,
                FilterStyle.GREEN,
                R.string.sk_filter_in_contacts_help,
            ),
            chip(
                NOT_IN_CONTACTS,
                R.string.sk_filter_not_in_contacts,
                R.drawable.user_circle_dashed,
                FilterStyle.ORANGE,
                R.string.sk_filter_not_in_contacts_help,
            ),
            chip(BLOCKED, R.string.sk_filter_blocked, R.drawable.phone_disconnect, FilterStyle.RED, R.string.sk_filter_blocked_help),
        )
        group(
            G_WHEN,
            R.string.sk_filter_when,
            R.drawable.calendar_blank,
            FilterStyle.GREEN,
            chip(TODAY, R.string.sk_filter_today, R.drawable.clock, FilterStyle.LIGHT_BLUE, R.string.sk_filter_today_help),
            chip(WEEK, R.string.sk_filter_week, R.drawable.calendar_blank, FilterStyle.LIGHT_BLUE, R.string.sk_filter_week_help),
            chip(MONTH, R.string.sk_filter_month, R.drawable.calendar, FilterStyle.LIGHT_BLUE, R.string.sk_filter_month_help),
        )
        model.defaultPins.add(FilterLookPrefs.pin(FilterHead.GROUP_STATE, MISSED))
        model.defaultPins.add(FilterLookPrefs.pin(G_CALLER, NOT_IN_CONTACTS))
        model.defaultPins.add(FilterLookPrefs.pin(G_WHEN, TODAY))
        return model
    }

    companion object {
        val NONE = SkHistoryFilters()

        /** The key of this screen in [FilterLookPrefs]. */
        const val SCREEN = "history"

        const val OUTGOING = "outgoing"
        const val RECEIVED = "received"
        const val MISSED = "missed"

        private const val G_OUTCOME = "outcome"
        private const val G_CALLER = "caller"
        private const val G_WHEN = "when"

        private const val CONNECTED = "connected"
        private const val NOT_CONNECTED = "not_connected"
        private const val RECORDED = "recorded"
        private const val IN_CONTACTS = "in_contacts"
        private const val NOT_IN_CONTACTS = "not_in_contacts"
        private const val BLOCKED = "blocked"
        private const val TODAY = "today"
        private const val WEEK = "week"
        private const val MONTH = "month"

        fun stateOf(model: CallLogModel): String = when (model.direction) {
            SkCallLog.Direction.OUTGOING -> OUTGOING
            SkCallLog.Direction.INCOMING -> RECEIVED
            SkCallLog.Direction.MISSED -> MISSED
        }

        /** The other side of a pair, or null for a chip that stands alone. */
        fun partner(id: String): String? = when (id) {
            CONNECTED -> NOT_CONNECTED
            NOT_CONNECTED -> CONNECTED
            IN_CONTACTS -> NOT_IN_CONTACTS
            NOT_IN_CONTACTS -> IN_CONTACTS
            else -> null
        }
    }
}
