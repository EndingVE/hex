package ly.anoma.hex.typing

import android.content.Context
import java.io.File
import java.util.concurrent.Executor
import kotlin.math.ln

/**
 * 100% on-device learned language model (unigrams, bigrams, and email addresses/domains).
 * Stored atomically in [file]; never uploads data, never records passwords,
 * NO_PERSONALIZED_LEARNING fields, or long numeric sequences.
 */
internal class LearnedModel(
    private val file: File,
    private val background: Executor = Executor { it.run() },
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    private data class Unigram(var display: String, var count: Int, var lastUsed: Long)
    private data class Bigram(var count: Int, var lastUsed: Long)
    private data class EmailEntry(val email: String, var count: Int, var lastUsed: Long)

    private val lock = Any()
    private val unigrams = HashMap<String, HashMap<String, Unigram>>()
    private val bigrams = HashMap<String, HashMap<String, HashMap<String, Bigram>>>()
    private val emails = HashMap<String, EmailEntry>()
    private val domains = HashMap<String, Int>()
    @Volatile private var dirty = false
    @Volatile private var loaded = false

    fun loadAsync() {
        background.execute { loadSync() }
    }

    fun loadSync() {
        synchronized(lock) {
            loaded = true
            if (!file.isFile) return
            try {
                file.bufferedReader(Charsets.UTF_8).use { reader ->
                    val header = reader.readLine() ?: return
                    if (!header.startsWith("HXLM\t")) return
                    reader.forEachLine { line ->
                        val parts = line.split('\t')
                        when (parts.firstOrNull()) {
                            "U" -> if (parts.size >= 6) {
                                val lang = parts[1]; val lower = parts[2]; val display = parts[3]
                                val count = parts[4].toIntOrNull() ?: return@forEachLine
                                val ts = parts[5].toLongOrNull() ?: 0L
                                unigrams.getOrPut(lang) { HashMap() }[lower] = Unigram(display, count, ts)
                            }
                            "B" -> if (parts.size >= 6) {
                                val lang = parts[1]; val prev = parts[2]; val next = parts[3]
                                val count = parts[4].toIntOrNull() ?: return@forEachLine
                                val ts = parts[5].toLongOrNull() ?: 0L
                                bigrams.getOrPut(lang) { HashMap() }
                                    .getOrPut(prev) { HashMap() }[next] = Bigram(count, ts)
                            }
                            "E" -> if (parts.size >= 5) {
                                val lower = parts[1]; val email = parts[2]
                                val count = parts[3].toIntOrNull() ?: return@forEachLine
                                val ts = parts[4].toLongOrNull() ?: 0L
                                emails[lower] = EmailEntry(email, count, ts)
                                val domain = lower.substringAfter('@', "")
                                if (domain.isNotEmpty()) domains[domain] = (domains[domain] ?: 0) + count
                            }
                        }
                    }
                }
            } catch (_: Exception) {
                // Corrupt file is ignored safely.
            }
        }
    }

    fun recordWord(language: String, word: String, previousWord: String? = null, weight: Int = 1) {
        val clean = word.trim()
        if (isBlockedToken(clean)) return
        val lower = clean.lowercase()
        val prevLower = previousWord?.trim()?.takeUnless(::isBlockedToken)?.lowercase()
        val now = clock()
        synchronized(lock) {
            val langMap = unigrams.getOrPut(language) { HashMap() }
            val existing = langMap[lower]
            if (existing != null) {
                existing.count = (existing.count + weight).coerceAtMost(100_000)
                existing.lastUsed = now
                if (clean != lower && (clean.any { it.isUpperCase() })) {
                    existing.display = clean
                }
            } else {
                langMap[lower] = Unigram(clean, weight, now)
                trimUnigramsLocked()
            }
            if (prevLower != null && prevLower != lower) {
                val langBi = bigrams.getOrPut(language) { HashMap() }
                val nextMap = langBi.getOrPut(prevLower) { HashMap() }
                val bi = nextMap[lower]
                if (bi != null) {
                    bi.count = (bi.count + weight).coerceAtMost(100_000)
                    bi.lastUsed = now
                } else {
                    nextMap[lower] = Bigram(weight, now)
                    trimBigramsLocked()
                }
            }
            dirty = true
        }
    }

    fun recordLiteralAcceptance(language: String, word: String, previousWord: String? = null) {
        recordWord(language, word, previousWord, weight = 3)
    }

    fun recordEmail(raw: String) {
        val clean = raw.trim()
        if (!EMAIL_REGEX.matches(clean)) return
        val lower = clean.lowercase()
        val domain = lower.substringAfter('@')
        val now = clock()
        synchronized(lock) {
            val existing = emails[lower]
            if (existing != null) {
                existing.count = (existing.count + 1).coerceAtMost(100_000)
                existing.lastUsed = now
            } else {
                if (emails.size >= MAX_EMAILS) {
                    val victim = emails.entries.minByOrNull { it.value.count * 1_000_000_000L + it.value.lastUsed }?.key
                    if (victim != null) emails.remove(victim)
                }
                emails[lower] = EmailEntry(clean, 1, now)
            }
            domains[domain] = (domains[domain] ?: 0) + 1
            dirty = true
        }
    }

    fun isLearned(language: String, word: String): Boolean {
        val lower = word.lowercase()
        synchronized(lock) {
            val entry = unigrams[language]?.get(lower) ?: return false
            return entry.count >= 2
        }
    }

    fun unigramBonus(language: String, word: String): Double {
        val lower = word.lowercase()
        synchronized(lock) {
            val entry = unigrams[language]?.get(lower) ?: return 0.0
            return minOf(4.5, 0.7 * ln(1.0 + entry.count))
        }
    }

    fun bigramBonus(language: String, previous: String?, word: String): Double {
        val prev = previous?.lowercase() ?: return 0.0
        val lower = word.lowercase()
        synchronized(lock) {
            val entry = bigrams[language]?.get(prev)?.get(lower) ?: return 0.0
            return minOf(4.0, 0.85 * ln(1.0 + entry.count))
        }
    }

    fun display(language: String, lower: String): String? = synchronized(lock) {
        unigrams[language]?.get(lower)?.display
    }

    fun allWords(language: String): List<Pair<String, Int>> = synchronized(lock) {
        unigrams[language]?.values?.map { it.display to it.count }.orEmpty()
    }

    fun nextWords(language: String, previous: String?, limit: Int = 3): List<String> {
        val prev = previous?.lowercase()
        synchronized(lock) {
            val langUni = unigrams[language].orEmpty()
            if (!prev.isNullOrEmpty()) {
                val row = bigrams[language]?.get(prev)
                if (!row.isNullOrEmpty()) {
                    return row.entries
                        .sortedWith(compareByDescending<Map.Entry<String, Bigram>> { it.value.count }
                            .thenByDescending { it.value.lastUsed })
                        .take(limit)
                        .map { (nextLower, _) -> langUni[nextLower]?.display ?: nextLower }
                }
            }
            return emptyList()
        }
    }

    fun completions(language: String, prefix: String, limit: Int = 3): List<String> {
        if (prefix.isEmpty()) return emptyList()
        val lower = prefix.lowercase()
        synchronized(lock) {
            val langUni = unigrams[language] ?: return emptyList()
            return langUni.entries.asSequence()
                .filter { it.key.startsWith(lower) && it.key.length > lower.length }
                .sortedWith(compareByDescending<Map.Entry<String, Unigram>> { it.value.count }
                    .thenByDescending { it.value.lastUsed })
                .take(limit)
                .map { it.value.display }
                .toList()
        }
    }

    fun emailSuggestions(prefix: String, limit: Int = 3): List<String> {
        val trimmed = prefix.trim()
        val atIdx = trimmed.indexOf('@')
        synchronized(lock) {
            if (atIdx >= 0) {
                val domainPrefix = trimmed.substring(atIdx + 1).lowercase()
                val userDomains = domains.entries
                    .sortedByDescending { it.value }
                    .map { it.key }
                val combined = (userDomains + DEFAULT_DOMAINS).distinct()
                    .filter { it.startsWith(domainPrefix) && it != domainPrefix }
                return combined.take(limit)
            }
            val lower = trimmed.lowercase()
            return emails.values.asSequence()
                .filter { lower.isEmpty() || it.email.lowercase().startsWith(lower) }
                .sortedWith(compareByDescending<EmailEntry> { it.count }.thenByDescending { it.lastUsed })
                .take(limit)
                .map { it.email }
                .toList()
        }
    }

    fun scheduleFlush() {
        if (!dirty) return
        background.execute { flush() }
    }

    fun flush() {
        val snapshot: String
        synchronized(lock) {
            if (!dirty) return
            snapshot = buildString {
                append("HXLM\t1\n")
                for ((lang, map) in unigrams) {
                    for ((lower, u) in map) {
                        append("U\t").append(sanitize(lang)).append('\t').append(sanitize(lower))
                            .append('\t').append(sanitize(u.display)).append('\t')
                            .append(u.count).append('\t').append(u.lastUsed).append('\n')
                    }
                }
                for ((lang, prevMap) in bigrams) {
                    for ((prev, nextMap) in prevMap) {
                        for ((next, b) in nextMap) {
                            append("B\t").append(sanitize(lang)).append('\t').append(sanitize(prev))
                                .append('\t').append(sanitize(next)).append('\t')
                                .append(b.count).append('\t').append(b.lastUsed).append('\n')
                        }
                    }
                }
                for ((lower, e) in emails) {
                    append("E\t").append(sanitize(lower)).append('\t').append(sanitize(e.email))
                        .append('\t').append(e.count).append('\t').append(e.lastUsed).append('\n')
                }
            }
            dirty = false
        }
        try {
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(snapshot, Charsets.UTF_8)
            if (!tmp.renameTo(file)) {
                file.writeText(snapshot, Charsets.UTF_8)
                tmp.delete()
            }
        } catch (_: Exception) {
            // Ignore disk write failure.
        }
    }

    fun clear() {
        synchronized(lock) {
            unigrams.clear()
            bigrams.clear()
            emails.clear()
            domains.clear()
            dirty = false
        }
        try {
            file.delete()
            File(file.parentFile, file.name + ".tmp").delete()
        } catch (_: Exception) {
        }
    }

    private fun trimUnigramsLocked() {
        var total = unigrams.values.sumOf { it.size }
        if (total <= MAX_UNIGRAMS) return
        val all = ArrayList<Triple<String, String, Unigram>>(total)
        for ((lang, map) in unigrams) for ((k, v) in map) all.add(Triple(lang, k, v))
        all.sortWith(compareBy<Triple<String, String, Unigram>> { it.third.count }.thenBy { it.third.lastUsed })
        var i = 0
        while (total > MAX_UNIGRAMS && i < all.size) {
            val (lang, k, _) = all[i++]
            unigrams[lang]?.remove(k)
            total--
        }
    }

    private fun trimBigramsLocked() {
        var total = bigrams.values.sumOf { m -> m.values.sumOf { it.size } }
        if (total <= MAX_BIGRAMS) return
        val all = ArrayList<Pair<Triple<String, String, String>, Bigram>>(total)
        for ((lang, m) in bigrams) for ((p, nm) in m) for ((n, b) in nm) all.add(Triple(lang, p, n) to b)
        all.sortWith(compareBy<Pair<Triple<String, String, String>, Bigram>> { it.second.count }.thenBy { it.second.lastUsed })
        var i = 0
        while (total > MAX_BIGRAMS && i < all.size) {
            val (key, _) = all[i++]
            bigrams[key.first]?.get(key.second)?.remove(key.third)
            total--
        }
    }

    private fun sanitize(s: String) = s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ')

    companion object {
        const val MAX_UNIGRAMS = 5_000
        const val MAX_BIGRAMS = 10_000
        const val MAX_EMAILS = 500
        val EMAIL_REGEX = Regex("^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")
        val DEFAULT_DOMAINS = listOf("gmail.com", "outlook.com", "hotmail.com", "icloud.com", "yahoo.com")

        fun file(context: Context) = File(context.filesDir, "hex_learned_v1.dat")

        fun isBlockedToken(word: String): Boolean {
            if (word.isBlank() || word.length > 32) return true
            if ('@' in word) return true
            val digits = word.count { it.isDigit() }
            if (digits >= 4 || word.all { it.isDigit() }) return true
            return word.none { it.isLetter() }
        }
    }
}
