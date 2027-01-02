package dev.lily.companion.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * The phone's memory across restarts (D12 in SECURITY-DECISIONS.md).
 *
 * Chat lines and menu settings live in the app's PRIVATE preferences file:
 * no other app can read it, it is excluded from cloud backups (allowBackup=false),
 * and the conversation is capped so it can never grow without bound.
 * "Clear conversation" in the menu wipes it on demand. Nothing here ever
 * leaves the phone beyond the messages she already answers.
 */
object LilyStore {
    private const val PREFS = "lily-pocket-state"
    private const val MAX_LINES = 200

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun linesKey(character: String) = "lines:" + character

    /** The friend the phone is talking to (null = follow whoever is active on the PC). */
    fun loadCharacter(context: Context): String? = runCatching { prefs(context).getString("character", null) }.getOrNull()
    fun saveCharacter(context: Context, id: String) = runCatching {
        prefs(context).edit().putString("character", id).apply()
    }

    /** Last roster of friends seen from the PC (JSON), so the picker still lists them while reconnecting. */
    fun loadCast(context: Context): String? = runCatching { prefs(context).getString("cast", null) }.getOrNull()
    fun saveCast(context: Context, json: String) = runCatching {
        prefs(context).edit().putString("cast", json).apply()
    }

    /** Saved lines for [character] as (fromUser, text) pairs, oldest first. */
    fun loadLines(context: Context, character: String = "lily"): List<Pair<Boolean, String>> = runCatching {
        val raw = prefs(context).getString(linesKey(character), null)
            ?: if (character == "lily") prefs(context).getString("lines", null) else null
        if (raw == null) {
            emptyList()
        } else {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                o.optBoolean("u") to o.optString("t")
            }
        }
    }.getOrDefault(emptyList())

    fun saveLines(context: Context, lines: List<Pair<Boolean, String>>, character: String = "lily") = runCatching {
        val arr = JSONArray()
        lines.takeLast(MAX_LINES).forEach { (fromUser, text) ->
            arr.put(JSONObject().put("u", fromUser).put("t", text))
        }
        prefs(context).edit().putString(linesKey(character), arr.toString()).apply()
    }

    fun clearLines(context: Context, character: String = "lily") = runCatching {
        prefs(context).edit().remove(linesKey(character)).apply()
    }

    /** Timestamp of the last chat exchange (greeting reunion gap; desktop parity). */
    fun loadLastChatAt(context: Context): Long = prefs(context).getLong("lastChatAt", 0L)

    fun saveLastChatAt(context: Context, value: Long) = runCatching {
        prefs(context).edit().putLong("lastChatAt", value).apply()
    }

    fun loadModel(context: Context, default: String): String =
        prefs(context).getString("model", default) ?: default

    /** null = never chosen; the app falls back to the configured default voice. */
    fun loadVoice(context: Context): String? =
        if (prefs(context).contains("voice")) prefs(context).getString("voice", null) else null

    fun loadSpeak(context: Context): Boolean = prefs(context).getBoolean("speak", true)

    fun loadMoodAuto(context: Context): Boolean = prefs(context).getBoolean("moodAuto", true)

    /** Her posture: 'stand' | 'sit' | 'think'. */
    fun loadPose(context: Context): String =
        prefs(context).getString("pose", "stand") ?: "stand"

    fun savePose(context: Context, pose: String) {
        prefs(context).edit().putString("pose", pose).apply()
    }

    /** Orbiting mode: on = drag turns her (her head area turns her head). */
    fun loadOrbiting(context: Context): Boolean = prefs(context).getBoolean("orbiting", false)

    fun saveOrbiting(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean("orbiting", value).apply()
    }

    /** Soul mode ("Her own thoughts"): spontaneous follow-ups / musings. */
    fun loadSoul(context: Context): Boolean = prefs(context).getBoolean("soul", false)

    fun saveSoul(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean("soul", value).apply()
    }

    /** Free Will pose mode: she drifts between poses on a lazy random schedule. */
    fun loadFreeWill(context: Context): Boolean = prefs(context).getBoolean("freeWill", false)

    fun saveFreeWill(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean("freeWill", value).apply()
    }

    /** Performance: rendering fps cap (0 = the display's own rate; e.g. 30/60). */
    fun loadFpsCap(context: Context): Int = prefs(context).getInt("fpsCap", 0)

    fun saveFpsCap(context: Context, value: Int) {
        prefs(context).edit().putInt("fpsCap", value).apply()
    }

    /** Attachments: the "+" button beside the message box (default on). */
    fun loadAttach(context: Context): Boolean = prefs(context).getBoolean("attach", true)

    fun saveAttach(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean("attach", value).apply()
    }

    /**
     * Persona cache: the last-known prompt / imagination value / memory span /
     * lit style chip from the PC. App-private (same file as everything else),
     * painted at launch so the Prompt box and style chips never sit blank while
     * the link is still coming up. The PC's data/persona.json stays the single
     * source of truth; a successful load refreshes this cache.
     */
    // Persona / add-on cache is PER FRIEND (same as the PC's per-character persona file):
    // each character gets their own blank-backed sheet + style, so switching friends on the
    // phone never carries the previous friend's custom prompt over. Legacy un-suffixed keys
    // are read as Lily's cache so existing installs keep her add-on.
    private fun pKey(base: String, character: String) = base + ":" + character

    private fun hasPersonaKey(context: Context, base: String, character: String): Boolean {
        val p = prefs(context)
        return p.contains(pKey(base, character)) || (character == "lily" && p.contains(base))
    }

    private fun personaString(context: Context, base: String, fallback: String, character: String): String {
        val p = prefs(context)
        if (p.contains(pKey(base, character))) return p.getString(pKey(base, character), fallback) ?: fallback
        if (character == "lily") return p.getString(base, fallback) ?: fallback
        return fallback
    }

    fun loadPersonaPrompt(context: Context, character: String = "lily"): String =
        personaString(context, "personaPrompt", "", character)

    fun savePersonaPrompt(context: Context, value: String, character: String = "lily") {
        prefs(context).edit().putString(pKey("personaPrompt", character), value).apply()
    }

    fun loadPersonaTemp(context: Context, character: String = "lily"): Float {
        val p = prefs(context)
        if (p.contains(pKey("personaTemp", character))) return p.getFloat(pKey("personaTemp", character), 0.78f)
        if (character == "lily") return p.getFloat("personaTemp", 0.78f)
        return 0.78f
    }

    fun savePersonaTemp(context: Context, value: Float, character: String = "lily") {
        prefs(context).edit().putFloat(pKey("personaTemp", character), value).apply()
    }

    fun loadPersonaCtx(context: Context, character: String = "lily"): Int {
        val p = prefs(context)
        if (p.contains(pKey("personaCtx", character))) return p.getInt(pKey("personaCtx", character), 4096)
        if (character == "lily") return p.getInt("personaCtx", 4096)
        return 4096
    }

    fun savePersonaCtx(context: Context, value: Int, character: String = "lily") {
        prefs(context).edit().putInt(pKey("personaCtx", character), value).apply()
    }

    /** Lit style chip: preset name | "v0" | "v1" | "" (custom mix). null = never chosen. */
    fun loadActiveChip(context: Context, character: String = "lily"): String? {
        val p = prefs(context)
        if (p.contains(pKey("personaChip", character))) return p.getString(pKey("personaChip", character), "")
        if (character == "lily" && p.contains("personaChip")) return p.getString("personaChip", "")
        return null
    }

    fun saveActiveChip(context: Context, value: String, character: String = "lily") {
        prefs(context).edit().putString(pKey("personaChip", character), value).apply()
    }

    /** Desktop parity: per-character "let character use *actions* on their own" toggle. */
    fun loadFreeActions(context: Context, character: String = "lily"): Boolean {
        val p = prefs(context)
        return p.getBoolean(pKey("freeActions", character), false)
    }

    fun saveFreeActions(context: Context, value: Boolean, character: String = "lily") {
        prefs(context).edit().putBoolean(pKey("freeActions", character), value).apply()
    }

    /** The prompt last known to be on the PC (last loaded or saved) for [character]. */
    fun loadSyncedPrompt(context: Context, character: String = "lily"): String =
        personaString(context, "personaSyncedPrompt", "", character)

    fun saveSyncedPrompt(context: Context, value: String, character: String = "lily") {
        prefs(context).edit().putString(pKey("personaSyncedPrompt", character), value).apply()
    }

    /** True once the phone has loaded/saved the persona with the PC at least once for [character]. */
    fun loadPersonaSynced(context: Context, character: String = "lily"): Boolean {
        val p = prefs(context)
        if (p.contains(pKey("personaSynced", character))) return p.getBoolean(pKey("personaSynced", character), false)
        if (character == "lily") return p.getBoolean("personaSynced", false)
        return false
    }

    fun savePersonaSynced(context: Context, value: Boolean, character: String = "lily") {
        prefs(context).edit().putBoolean(pKey("personaSynced", character), value).apply()
    }

    /** True when a style change has not reached the PC yet for [character]. */
    fun loadStylePending(context: Context, character: String = "lily"): Boolean {
        val p = prefs(context)
        if (p.contains(pKey("personaStylePending", character))) return p.getBoolean(pKey("personaStylePending", character), false)
        if (character == "lily") return p.getBoolean("personaStylePending", false)
        return false
    }

    fun saveStylePending(context: Context, value: Boolean, character: String = "lily") {
        prefs(context).edit().putBoolean(pKey("personaStylePending", character), value).apply()
    }

    /** User vibe slots (0/1): the saved combo - imagination value (-1f = empty) + memory span. */
    fun loadUserVibe(context: Context, slot: Int): Float = prefs(context).getFloat("userVibe$slot", -1f)

    fun loadUserVibeCtx(context: Context, slot: Int): Int = prefs(context).getInt("userVibeCtx$slot", 4096)

    fun saveUserVibe(context: Context, slot: Int, value: Float) {
        prefs(context).edit().putFloat("userVibe$slot", value).apply()
    }

    fun saveUserVibeCtx(context: Context, slot: Int, value: Int) {
        prefs(context).edit().putInt("userVibeCtx$slot", value).apply()
    }

    /** Mic mode: "tap" or "hold" (desktop parity: chat.js MIC_MODES button/ptt). */
    fun loadMicMode(context: Context): String = prefs(context).getString("micMode", "hold") ?: "hold"

    fun saveMicMode(context: Context, value: String) {
        prefs(context).edit().putString("micMode", value).apply()
    }

    /** Send immediately: finished transcriptions go straight out, no draft pause. */
    fun loadSendNow(context: Context): Boolean = prefs(context).getBoolean("sendNow", false)

    fun saveSendNow(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean("sendNow", value).apply()
    }

    /** Selected avatar: "" = bundled Lily; otherwise a filename cached in filesDir/avatars. */
    fun loadAvatar(context: Context): String =
        prefs(context).getString("avatar", "") ?: ""

    fun saveAvatar(context: Context, name: String) {
        prefs(context).edit().putString("avatar", name).apply()
    }

    /** Selected background photo filename in filesDir/backgrounds; "" = default gradient. */
    fun loadBackground(context: Context): String =
        prefs(context).getString("background", "") ?: ""

    fun saveBackground(context: Context, name: String) {
        prefs(context).edit().putString("background", name).apply()
    }

    /** Her lighting scale (settings slider): 0.3..1.3, default 0.85 — dimmed by
     *  request so a moody background photo/GIF doesn't fight her face. */
    fun loadLightScale(context: Context): Float =
        prefs(context).getFloat("lightScale", 0.85f)

    fun saveLightScale(context: Context, value: Float) {
        prefs(context).edit().putFloat("lightScale", value).apply()
    }

    /** Docked mode (USB cable): find the PC over USB tethering and prefer that door. */
    fun loadDocked(context: Context): Boolean = prefs(context).getBoolean("docked", false)

    fun saveDocked(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean("docked", value).apply()
    }

    fun saveSettings(
        context: Context,
        voice: String?,
        model: String,
        speak: Boolean,
        moodAuto: Boolean,
    ) = runCatching {
        prefs(context).edit().apply {
            if (voice != null) putString("voice", voice)
            putString("model", model)
            putBoolean("speak", speak)
            putBoolean("moodAuto", moodAuto)
        }.apply()
    }
}
