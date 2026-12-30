package org.linphone.shiroikuma

import android.content.Context
import android.content.SharedPreferences
import androidx.annotation.AnyThread
import androidx.annotation.WorkerThread
import androidx.core.text.HtmlCompat
import java.net.HttpURLConnection
import java.net.URL
import java.util.Collections
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.Executors
import org.json.JSONObject
import org.linphone.LinphoneApplication.Companion.coreContext
import org.linphone.R
import org.linphone.core.Call
import org.linphone.core.tools.Log

/**
 * shiroikuma-rindenwa fork — who an unknown caller is, looked up online while the call rings.
 * Asked for by 白い熊 on 2026-11-20; foreign numbers, the spam reports and PhoneBlock since
 * 2026-12-30.
 *
 * A caller who is in no address book is only a number. Two public sources are asked about it, side
 * by side, each filling in its own part:
 *
 * - **tellows** (`https://www.tellows.cz/num/<number>`, a Czech number without its code, any other
 *   as `00…`): the caller's name, shown where the number would stand with an **ID** mark beside
 *   it, so that it is never taken for a name out of the address book; the score from 1 (serious)
 *   to 9 (dangerous) with the number of ratings behind it; and the network or town the number's
 *   range belongs to. The other tellows sites turn a program away, the Czech one answers for all
 *   countries.
 * - **PhoneBlock** (`/api/num/<number>`, free, no key needed): the votes against the number, and
 *   against the block of numbers around it.
 *
 * A caller reported by either gets a red **Spam** mark with the number of reports ([spamOf]).
 * **No reports is not a good report**: PhoneBlock answers `A_LEGITIMATE` for any number it never
 * heard of, so its `rating` is not read, and nothing on the screen ever says that a caller is safe.
 *
 * ## When
 *
 * Only when a call **rings in**, only for a number 連絡先 does not hold, and only with the switch
 * on the 臨電話 UI page on ([enabled]). The history never asks by itself: a row carries a name or a
 * mark because that number rang here once and was looked up then.
 *
 * The call is not held up for it. It rings at once under its number; what is found takes its place
 * when the answer comes ([addListener]), and an answer slower than [TIMEOUT_MS] is given up.
 *
 * ## The store
 *
 * The preferences file `sk_online_ids`, one JSON string per number, keyed `tel:<international
 * digits>` as the blocked numbers are. The value holds, each absent when not known: `name`, `src`
 * (which source gave the name), `score` and `ratings` (tellows), `votes` (PhoneBlock), `net` (the
 * network or town) and `at` (when, in milliseconds). **Renaming or re-meaning a key breaks old
 * exports** — the file travels with the call history as `online_ids.json` (`SkEximport`).
 *
 * **Every ring asks again** (白い熊, 2026-11-20): a number nobody had reported yesterday may well
 * be reported today, and a name can change. The store is what the history draws from, and what
 * the call screen shows for the second or two the fresh answer takes. A fresh “nothing known”
 * takes a source's part away; a failed request changes nothing.
 *
 * ## The page
 *
 * tellows is a page meant for people, read by a program: the name is the text of
 * `<span class="callerId">`, the score the number in the score picture's name, the ratings the
 * page's own `ratingCount`, the network the text after “Předvolba:”. When its markup changes,
 * these simply stop arriving, and the diagnostic log (kind “calls”) says so for every number.
 */
object SkOnlineId {
    private const val TAG = "[Sk Online Id]"

    private const val PREFS_FILE = "sk_online_ids"
    private const val KEY_ENABLED = "sk_online_id_enabled"

    private const val TEL = "tel:"
    private const val NAME = "name"
    private const val SOURCE = "src"
    private const val AT = "at"
    private const val SCORE = "score"
    private const val RATINGS = "ratings"
    private const val VOTES = "votes"
    private const val NETWORK = "net"

    private const val SOURCE_TELLOWS = "tellows"
    private const val URL_TELLOWS = "https://www.tellows.cz/num/"
    private const val URL_PHONEBLOCK = "https://phoneblock.net/phoneblock/api/num/"

    /** From this tellows score on (5 is unknown, 9 dangerous) the ratings are reports of spam. */
    private const val SPAM_SCORE = 7

    /** Fewer digits, the country code included, may be a line of the provider's own. */
    private const val FOREIGN_MIN_DIGITS = 10

    private const val CZECH_PREFIX = "420"
    private const val CZECH_NATIONAL_DIGITS = 9

    private const val TIMEOUT_MS = 4000

    /** A page is some 230 kB and the name stands in its first tenth; never read without end. */
    private const val MAX_PAGE_CHARS = 400_000

    /** A name is a few words. Anything longer is the page having changed under us. */
    private const val MAX_NAME_CHARS = 60

    private const val USER_AGENT = "Mozilla/5.0 (Android 14; Mobile; rv:130.0) Gecko/130.0 Firefox/130.0"

    private val CALLER_ID = Regex("<span[^>]*class=\"callerId\"[^>]*>(.*?)</span>", RegexOption.DOT_MATCHES_ALL)

    private val SCORE_PICTURE = Regex("class=\"scoreimage\"[^>]*/score/s([1-9])\\.")
    private val RATING_COUNT = Regex("\"ratingCount\"\\s*:\\s*\"?(\\d+)")
    private val RANGE_OWNER = Regex("Předvolba:\\s*</strong>([^<]*)<")

    private val executor = Executors.newCachedThreadPool { runnable ->
        Thread(runnable, "sk-online-id").apply { isDaemon = true }
    }

    /** What is known of a number, as it is shown. */
    private class Found(val name: String, val spam: Int, val network: String)

    private val NOTHING_FOUND = Found("", 0, "")

    /** The numbers being asked about right now. */
    private val asking: MutableSet<String> = Collections.synchronizedSet(HashSet())

    @Volatile
    private var known: Map<String, Found>? = null

    private fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS_FILE, Context.MODE_PRIVATE)

    /** For [SkEximport]: the whole file is the store. */
    fun backupPrefs(context: Context): SharedPreferences = prefs(context)

    fun isEntryKey(key: String): Boolean = key.startsWith(TEL)

    // ------------------------------------------------------------- the switch

    fun enabled(context: Context): Boolean = SkTheme.prefs(context).getBoolean(KEY_ENABLED, true)

    fun setEnabled(context: Context, value: Boolean) {
        SkTheme.prefs(context).edit().putBoolean(KEY_ENABLED, value).apply()
        changed()
    }

    // ------------------------------------------------------------- listeners

    /**
     * Told whenever a name arrives or the store changes — from any thread, so a listener that
     * draws posts to its own.
     */
    private val listeners = CopyOnWriteArraySet<() -> Unit>()

    fun addListener(listener: () -> Unit) {
        listeners.add(listener)
    }

    fun removeListener(listener: () -> Unit) {
        listeners.remove(listener)
    }

    private fun changed() {
        for (listener in listeners) listener()
    }

    /** After an import wrote the file behind our back. */
    @AnyThread
    fun reload() {
        known = null
        changed()
    }

    // ------------------------------------------------------------- reading

    private fun known(context: Context): Map<String, Found> =
        known ?: prefs(context).all.mapNotNull { (key, value) ->
            if (!isEntryKey(key) || value !is String) return@mapNotNull null
            val entry = runCatching { JSONObject(value) }.getOrNull() ?: return@mapNotNull null
            key to foundIn(entry)
        }.toMap().also { known = it }

    private fun foundIn(entry: JSONObject): Found {
        val ratings = if (entry.optInt(SCORE) >= SPAM_SCORE) entry.optInt(RATINGS) else 0
        return Found(entry.optString(NAME), ratings + entry.optInt(VOTES), entry.optString(NETWORK))
    }

    private fun found(context: Context, key: String?): Found =
        if (key.isNullOrEmpty() || !enabled(context)) NOTHING_FOUND else known(context)[key] ?: NOTHING_FOUND

    /** What a number is kept under, or null when [raw] is not a phone number. */
    @AnyThread
    fun keyOf(raw: String?): String? = SkNumbers.international(raw.orEmpty())?.let { TEL + it }

    /**
     * The name found online for [key], or empty: nothing was found, the number never rang here,
     * or the switch is off — which hides the names already found as well as stopping the asking.
     */
    @AnyThread
    fun nameOf(context: Context, key: String?): String = found(context, key).name

    /** How many reports of spam there are against [key]; 0 when there are none that we know of. */
    @AnyThread
    fun spamOf(context: Context, key: String?): Int = found(context, key).spam

    /** The text of the red mark for [key], or empty when nobody reported it. */
    @AnyThread
    fun spamMark(context: Context, key: String?): String =
        spamOf(context, key).let { if (it > 0) context.getString(R.string.sk_spam_mark, it) else "" }

    /** The network or the town [key]'s range belongs to, or empty. */
    @AnyThread
    fun networkOf(context: Context, key: String?): String = found(context, key).network

    // ------------------------------------------------------------- asking

    /**
     * Called for every call state, behind the blocked-number door and the callback's repointing.
     * A call that rings in from a number nobody here knows is looked up, off this thread.
     */
    @WorkerThread
    fun onCallStateChanged(call: Call, state: Call.State) {
        if (state != Call.State.IncomingReceived || call.dir != Call.Dir.Incoming) return
        val context = coreContext.context
        if (!enabled(context)) return
        // The first leg of a callback ordered here comes from the provider, not from a caller.
        if (SkOdorikCallback.isCallback(call)) return

        val address = call.remoteAddress
        val key = keyOf(address.username) ?: return
        if (!isCovered(key)) return

        val friend = coreContext.core.findFriend(address)
        if (friend != null && coreContext.contactsManager.isContactAvailable(friend)) return

        lookUp(context, key) {}
    }

    /** How a lookup ended. */
    enum class Outcome { FOUND, NOTHING, FAILED }

    /** Whether [key] can be asked about: a whole Czech number, or one of a country we know. */
    @AnyThread
    fun isCovered(key: String?): Boolean {
        val digits = key?.takeIf { it.startsWith(TEL) }?.removePrefix(TEL) ?: return false
        return if (digits.startsWith(CZECH_PREFIX)) {
            digits.length == CZECH_PREFIX.length + CZECH_NATIONAL_DIGITS
        } else {
            digits.length >= FOREIGN_MIN_DIGITS && SkCountry.regionOf("+$digits").isNotEmpty()
        }
    }

    /**
     * Asks about [key] now, whatever is stored — the history menu's “ID online”, and every ring.
     * [onDone] is told how it ended, on the lookup's own thread; the listeners have by then been
     * told of what came or went. A number already being asked about is not asked twice:
     * the second asker simply hears nothing, and sees the row change with the first one's answer.
     */
    @AnyThread
    fun lookUp(context: Context, key: String, onDone: (Outcome) -> Unit) {
        if (!isCovered(key) || !asking.add(key)) return
        val app = context.applicationContext
        val digits = key.removePrefix(TEL)
        executor.execute {
            val outcome = try {
                // Side by side: whichever answers first is shown first.
                val votes = executor.submit<Boolean> { askPhoneBlock(app, key, digits) }
                val page = askTellows(app, key, digits)
                val answered = runCatching { votes.get() }.getOrDefault(false) || page
                val found = known(app)[key] ?: NOTHING_FOUND
                when {
                    !answered -> Outcome.FAILED
                    found.name.isEmpty() && found.spam == 0 -> Outcome.NOTHING
                    else -> Outcome.FOUND
                }
            } finally {
                asking.remove(key)
            }
            onDone(outcome)
        }
    }

    /** One source's part of [key]'s entry is written, the other's left as it stands. */
    @Synchronized
    private fun store(context: Context, key: String, change: (JSONObject) -> Unit) {
        val entry = runCatching { JSONObject(prefs(context).getString(key, null).orEmpty()) }.getOrDefault(JSONObject())
        change(entry)
        entry.put(AT, System.currentTimeMillis())
        prefs(context).edit().putString(key, entry.toString()).apply()

        val before = known(context)[key] ?: NOTHING_FOUND
        val now = foundIn(entry)
        if (before.name != now.name || before.spam != now.spam || before.network != now.network) {
            known = known(context) + (key to now)
            changed()
        }
    }

    /** False when the request did not get through. */
    @WorkerThread
    private fun askTellows(context: Context, key: String, digits: String): Boolean {
        val asked = if (digits.startsWith(CZECH_PREFIX)) digits.removePrefix(CZECH_PREFIX) else "00$digits"
        val page = fetch(context, key, SOURCE_TELLOWS, URL_TELLOWS + asked) ?: return false
        val name = nameIn(page)
        val score = SCORE_PICTURE.find(page)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val ratings = RATING_COUNT.find(page)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val network = networkIn(page)
        store(context, key) { entry ->
            for (part in listOf(NAME, SOURCE, SCORE, RATINGS, NETWORK)) entry.remove(part)
            if (name.isNotEmpty()) entry.put(NAME, name).put(SOURCE, SOURCE_TELLOWS)
            if (ratings > 0) entry.put(SCORE, score).put(RATINGS, ratings)
            if (network.isNotEmpty()) entry.put(NETWORK, network)
        }
        SkDiag.log(
            context,
            SkDiagKind.CALLS,
            "online id $key tellows: " + (if (name.isEmpty()) "no name" else "name=\"$name\"") +
                " score=$score ratings=$ratings net=\"$network\"",
        )
        return true
    }

    /** False when the request did not get through. */
    @WorkerThread
    private fun askPhoneBlock(context: Context, key: String, digits: String): Boolean {
        val answer = fetch(context, key, "phoneblock", "${URL_PHONEBLOCK}00$digits?format=json") ?: return false
        val json = runCatching { JSONObject(answer) }.getOrNull() ?: return false
        // The votes of the range hold the number's own, so the larger is taken, never the sum.
        val votes = if (json.optBoolean("whiteListed")) {
            0
        } else {
            maxOf(json.optInt("votes"), json.optInt("votesWildcard"), 0)
        }
        store(context, key) { entry ->
            if (votes > 0) entry.put(VOTES, votes) else entry.remove(VOTES)
        }
        SkDiag.log(context, SkDiagKind.CALLS, "online id $key phoneblock: votes=$votes")
        return true
    }

    /** What [url] answers, or null — and a line in the diagnostics — when it does not. */
    @WorkerThread
    private fun fetch(context: Context, key: String, source: String, url: String): String? = try {
        fetch(url)
    } catch (e: Exception) {
        Log.w("$TAG Asking $source about [$key] failed: $e")
        SkDiag.log(context, SkDiagKind.CALLS, "online id $key $source failed ${e.javaClass.simpleName}")
        null
    }

    /** The page's text; throws on anything but a page. */
    @WorkerThread
    private fun fetch(url: String): String {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.setRequestProperty("User-Agent", USER_AGENT)
            connection.setRequestProperty("Accept-Language", "cs")
            val code = connection.responseCode
            if (code != HttpURLConnection.HTTP_OK) throw java.io.IOException("http $code")
            return connection.inputStream.bufferedReader().use { reader ->
                val buffer = CharArray(8192)
                val text = StringBuilder()
                while (text.length < MAX_PAGE_CHARS) {
                    val read = reader.read(buffer)
                    if (read < 0) break
                    text.append(buffer, 0, read)
                }
                text.toString()
            }
        } finally {
            connection.disconnect()
        }
    }

    /** The caller's name on a tellows page, or empty when the page gives none. */
    internal fun nameIn(page: String): String = plain(CALLER_ID.find(page)?.groupValues?.get(1))

    /**
     * The network or town on a tellows page: “Orange France - Francie” without its last part, the
     * country, which is told from the number itself and in the phone's own language.
     */
    internal fun networkIn(page: String): String {
        val owner = plain(RANGE_OWNER.find(page)?.groupValues?.get(1))
        return if (" - " in owner) owner.substringBeforeLast(" - ").trim() else ""
    }

    private fun plain(raw: String?): String {
        if (raw == null) return ""
        val text = HtmlCompat.fromHtml(raw, HtmlCompat.FROM_HTML_MODE_LEGACY).toString()
            .replace(Regex("\\s+"), " ").trim()
        return if (text.length > MAX_NAME_CHARS) "" else text
    }
}
