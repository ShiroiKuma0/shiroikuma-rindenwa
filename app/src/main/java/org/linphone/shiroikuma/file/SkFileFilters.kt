package org.linphone.shiroikuma.file

import android.content.Context
import org.linphone.R
import org.linphone.shiroikuma.filter.FilterLookPrefs
import org.linphone.shiroikuma.filter.FilterModel
import org.linphone.shiroikuma.filter.FilterStyle

/**
 * shiroikuma-rindenwa fork — the filters above what a search found, for [org.linphone.shiroikuma.filter.FilterHead]:
 * the kinds of file as the exclusive states, then one line each for codes, years and tags.
 *
 * The chips are what was found, the most used first, so their order is not one to set; each can be
 * pinned. A chip that is on or pinned is always there, also when nothing carries it now — else it could
 * not be switched off.
 */
object SkFileFilters {
    /** The key of this screen in [FilterLookPrefs]. Stored: never rename. */
    const val SCREEN = "file_search"

    private const val GROUP_CODES = "codes"
    private const val GROUP_YEARS = "years"
    private const val GROUP_TAGS = "tags"
    private const val CHIPS_MOST = 80

    fun model(context: Context, facets: SkSearchFacets, on: Set<String>): FilterModel {
        val model = FilterModel()
        val pins = FilterLookPrefs.pins(context, SCREEN).orEmpty()

        fun pinned(group: String): List<String> {
            val prefix = group + FilterLookPrefs.PIN_SEP
            return pins.filter { it.startsWith(prefix) }.map { it.removePrefix(prefix) }
        }

        model.found = facets.found
        model.total = facets.total
        model.stateIcon = R.drawable.sk_ic_layers
        model.stateLabel = context.getString(R.string.sk_fd_group_kind)
        model.allHelp = context.getString(R.string.sk_fd_all_kinds_help)
        model.stateHelp = context.getString(R.string.sk_fd_kind_help)
        model.barLabel = context.getString(R.string.sk_fd_kind_bar)
        model.chosenState = on.firstOrNull { it.startsWith(SkSearchChip.KIND) }
        val pinnedKinds = pinned(org.linphone.shiroikuma.filter.FilterHead.GROUP_STATE)
        for (kind in SkFindKind.entries) {
            val id = SkSearchChip.KIND + kind.name
            val count = facets.kinds[kind] ?: 0
            if (count > 0 || id == model.chosenState || id in pinnedKinds) {
                model.states.add(
                    FilterModel.State(id, context.getString(kind.label), kind.icon, FilterStyle.color(context, kind.role), count)
                )
            }
        }

        fun group(id: String, label: Int, icon: Int, role: String, counted: List<Pair<String, Int>>, belongs: (String) -> Boolean) {
            val ink = FilterStyle.color(context, role)
            val group = FilterModel.Group(id, context.getString(label), icon, ink)
            val pinnedHere = pinned(id)

            fun chip(key: String, name: String, count: Int, help: String) {
                val chip = FilterModel.Chip(key, name, icon, ink).on(key in on).count(count).help(help)
                chip.movable = false
                group.add(chip)
            }
            if (id == GROUP_TAGS && (facets.untagged > 0 || SkSearchChip.UNTAGGED in on || SkSearchChip.UNTAGGED in pinnedHere)) {
                chip(
                    SkSearchChip.UNTAGGED,
                    context.getString(R.string.sk_fd_untagged),
                    facets.untagged,
                    context.getString(R.string.sk_fd_untagged_help)
                )
            }
            val counts = counted.toMap()
            val keys = LinkedHashSet<String>()
            counted.take(CHIPS_MOST).mapTo(keys) { SkSearchChip.TAG + it.first }
            on.filterTo(keys) { it.startsWith(SkSearchChip.TAG) && belongs(it.removePrefix(SkSearchChip.TAG)) }
            pinnedHere.filterTo(keys) { it.startsWith(SkSearchChip.TAG) }
            for (key in keys) {
                val tag = key.removePrefix(SkSearchChip.TAG)
                chip(key, tag, counts[tag] ?: 0, context.getString(R.string.sk_fd_tag_help, tag))
            }
            if (group.chips.isNotEmpty()) model.groups.add(group)
        }
        group(GROUP_CODES, R.string.sk_fd_group_codes, R.drawable.sk_ic_bookmark, "file_codes", facets.codes) {
            SkTags.isCode(it)
        }
        group(GROUP_YEARS, R.string.sk_fd_group_years, R.drawable.sk_ic_search_year, "file_years", facets.years) {
            !SkTags.isCode(it) && SkTags.isYear(it)
        }
        group(GROUP_TAGS, R.string.sk_fd_way_tags, R.drawable.sk_ic_search_tag, "file_sign_tags", facets.tags) {
            !SkTags.isCode(it) && !SkTags.isYear(it)
        }
        return model
    }
}
