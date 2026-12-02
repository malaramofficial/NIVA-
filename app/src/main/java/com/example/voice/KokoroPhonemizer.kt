package com.example.voice

import org.json.JSONObject
import java.io.File
import java.util.Locale

/**
 * Pure Kotlin bilingual Hindi (Devanagari) + English/Hinglish G2P & tokenizer for Kokoro-82M.
 * Reads `tokenizer.json` dynamically so every emitted phoneme matches the model's exact vocab IDs.
 */
class KokoroPhonemizer(
    private val vocab: Map<String, Int> = DEFAULT_FALLBACK_VOCAB
) {
    fun textToTokenChunks(text: String, maxTokensPerChunk: Int = 420): List<LongArray> {
        val phonemes = phonemizeToIpa(text)
        val ids = mutableListOf<Long>()
        for (ch in phonemes) {
            val id = vocab[ch.toString()]
            if (id != null) {
                ids.add(id.toLong())
            }
        }
        if (ids.isEmpty()) return emptyList()
        if (ids.size <= maxTokensPerChunk) {
            return listOf(longArrayOf(0L) + ids.toLongArray() + longArrayOf(0L))
        }

        // Split near space/punctuation boundaries so chunks stay <= maxTokensPerChunk
        val spaceId = vocab[" "]?.toLong()
        val chunks = mutableListOf<LongArray>()
        var start = 0
        while (start < ids.size) {
            val hardEnd = (start + maxTokensPerChunk).coerceAtMost(ids.size)
            var splitEnd = hardEnd
            if (hardEnd < ids.size && spaceId != null) {
                for (i in hardEnd - 1 downTo (start + maxTokensPerChunk / 2)) {
                    if (ids[i] == spaceId) {
                        splitEnd = i + 1
                        break
                    }
                }
            }
            val slice = ids.subList(start, splitEnd).toLongArray()
            chunks.add(longArrayOf(0L) + slice + longArrayOf(0L))
            start = splitEnd
        }
        return chunks
    }

    internal fun phonemizeToIpa(rawText: String): String {
        val text = normalizeNumbersAndTimes(rawText)
        val out = StringBuilder()
        var i = 0
        while (i < text.length) {
            val ch = text[i]
            when {
                isDevanagariChar(ch) -> {
                    val start = i
                    while (i < text.length && (isDevanagariChar(text[i]) || text[i] == '\u200D' || text[i] == '\u200C')) {
                        i++
                    }
                    val word = text.substring(start, i)
                    out.append(phonemizeDevanagariWord(word))
                }

                ch.isLetter() -> {
                    val start = i
                    while (i < text.length && (text[i].isLetter() || text[i] == '\'' || text[i] == '-')) {
                        i++
                    }
                    val word = text.substring(start, i)
                    out.append(phonemizeEnglishOrHinglishWord(word))
                }

                ch == '।' || ch == '.' -> {
                    out.append('.')
                    i++
                }

                ch == '?' || ch == '!' || ch == ',' || ch == ';' || ch == ':' || ch == '…' -> {
                    out.append(ch)
                    i++
                }

                ch.isWhitespace() -> {
                    if (out.isNotEmpty() && out.last() != ' ') out.append(' ')
                    i++
                }

                else -> i++
            }
        }
        return out.toString().replace(Regex("\\s+"), " ").trim()
    }

    private fun pickSymbol(vararg candidates: String): String {
        for (c in candidates) {
            if (c.all { vocab.containsKey(it.toString()) }) return c
        }
        return candidates.last()
    }

    private fun phonemizeDevanagariWord(rawWord: String): String {
        val word = rawWord.replace("\u200D", "").replace("\u200C", "")
        if (word.isEmpty()) return ""

        // Strip trailing danda if attached
        val clean = word.trimEnd('।', '॥')
        if (clean.isEmpty()) return ""

        val out = StringBuilder()
        val len = clean.length
        var i = 0

        val longMark = pickSymbol("ː", "")
        val aspMark = pickSymbol("ʰ", "h")
        val voicedAspMark = pickSymbol("ʱ", "ʰ", "h")
        val nasalMark = pickSymbol("\u0303", "n")
        val schwa = pickSymbol("ə", "a")
        val openA = pickSymbol("a$longMark", "ɑ$longMark", "ɑ", "a")
        val shortI = pickSymbol("ɪ", "i")
        val longI = pickSymbol("i$longMark", "i")
        val shortU = pickSymbol("ʊ", "u")
        val longU = pickSymbol("u$longMark", "u")
        val longE = pickSymbol("e$longMark", "e")
        val longAi = pickSymbol("ɛ$longMark", "ɛ", "e")
        val longO = pickSymbol("o$longMark", "o")
        val longAu = pickSymbol("ɔ$longMark", "ɔ", "o")

        while (i < len) {
            val c = clean[i]

            // Independent vowels
            val indepVowel = when (c) {
                'अ' -> schwa
                'आ' -> openA
                'इ' -> shortI
                'ई' -> longI
                'उ' -> shortU
                'ऊ' -> longU
                'ऋ' -> "${pickSymbol("ɾ", "r")}$shortI"
                'ए' -> longE
                'ऐ' -> longAi
                'ओ' -> longO
                'औ' -> longAu
                'ऑ' -> longAu
                else -> null
            }
            if (indepVowel != null) {
                out.append(indepVowel)
                i++
                // Handle following nasal/visarga
                if (i < len && (clean[i] == 'ं' || clean[i] == 'ँ')) {
                    out.append(resolveAnusvara(clean, i, nasalMark))
                    i++
                }
                continue
            }

            // Consonants (with optional nukta)
            if (isDevanagariConsonant(c)) {
                val hasNukta = (i + 1 < len && clean[i + 1] == '़')
                val consLen = if (hasNukta) 2 else 1

                val ipaConsonant = mapDevanagariConsonant(
                    c = c,
                    hasNukta = hasNukta,
                    aspMark = aspMark,
                    voicedAspMark = voicedAspMark
                )
                out.append(ipaConsonant)
                i += consLen

                if (i < len && clean[i] == '्') {
                    // Explicit halant suppresses inherent schwa
                    i++
                    continue
                }

                // Check matra (vowel sign)
                if (i < len) {
                    val matraIpa = when (clean[i]) {
                        'ा' -> openA
                        'ि' -> shortI
                        'ी' -> longI
                        'ु' -> shortU
                        'ू' -> longU
                        'ृ' -> "${pickSymbol("ɾ", "r")}$shortI"
                        'े' -> longE
                        'ै' -> longAi
                        'ो' -> longO
                        'ौ' -> longAu
                        'ॉ' -> longAu
                        else -> null
                    }
                    if (matraIpa != null) {
                        out.append(matraIpa)
                        i++
                        if (i < len && (clean[i] == 'ं' || clean[i] == 'ँ')) {
                            out.append(resolveAnusvara(clean, i, nasalMark))
                            i++
                        }
                        continue
                    }
                }

                // Inherent schwa rule for Hindi:
                // - Keep schwa at word start/single-syllable word or before a conjunct cluster
                // - Drop final inherent schwa on multi-consonant words unless preceded by conjunct
                val isAtWordEnd = i >= len || (i == len - 1 && (clean[i] == 'ं' || clean[i] == 'ँ'))
                val hadConjunctBefore = (i - consLen - 1 >= 0 && clean[i - consLen - 1] == '्')
                val isSingleConsonantWord = out.length <= ipaConsonant.length

                // Check medial schwa deletion (VC.CV pattern like करना -> kərnaː, बोलता -> boːlt̪aː)
                val nextIsConsWithVowel = i + 1 < len && isDevanagariConsonant(clean[i]) && isMatra(clean[i + 1])
                val prevWasVowel = out.length > ipaConsonant.length && isIpaVowel(out[out.length - ipaConsonant.length - 1])
                val dropMedialSchwa = !isAtWordEnd && !hadConjunctBefore && prevWasVowel && nextIsConsWithVowel &&
                    !(i + 1 < len && clean[i + 1] == '्')

                if ((!isAtWordEnd || isSingleConsonantWord || hadConjunctBefore) && !dropMedialSchwa) {
                    out.append(schwa)
                }

                if (i < len && (clean[i] == 'ं' || clean[i] == 'ँ')) {
                    out.append(resolveAnusvara(clean, i, nasalMark))
                    i++
                }
                continue
            }

            if (c == 'ं' || c == 'ँ') {
                out.append(resolveAnusvara(clean, i, nasalMark))
            } else if (c == 'ः') {
                out.append('h')
            }
            i++
        }

        return out.toString()
    }

    private fun resolveAnusvara(word: String, index: Int, nasalMark: String): String {
        if (word[index] == 'ँ') return nasalMark
        val next = word.getOrNull(index + 1) ?: return "n"
        return when (next) {
            'क', 'ख', 'ग', 'घ' -> pickSymbol("ŋ", "n")
            'च', 'छ', 'ज', 'झ' -> pickSymbol("ɲ", "n")
            'ट', 'ठ', 'ड', 'ढ', 'ण' -> pickSymbol("ɳ", "n")
            'प', 'फ', 'ब', 'भ', 'म' -> "m"
            else -> "n"
        }
    }

    private fun mapDevanagariConsonant(
        c: Char,
        hasNukta: Boolean,
        aspMark: String,
        voicedAspMark: String
    ): String {
        if (hasNukta) {
            return when (c) {
                'क' -> pickSymbol("q", "k")
                'ख' -> pickSymbol("x", "k$aspMark")
                'ग' -> pickSymbol("ɣ", "ɡ")
                'ज' -> "z"
                'फ' -> "f"
                'ड' -> pickSymbol("ɽ", "ɾ", "r")
                'ढ' -> "${pickSymbol("ɽ", "ɾ", "r")}$voicedAspMark"
                else -> "k"
            }
        }
        val g = pickSymbol("ɡ", "g")
        val ch = pickSymbol("c", "tʃ", "t")
        val j = pickSymbol("ɟ", "dʒ", "d")
        val retroT = pickSymbol("ʈ", "t")
        val retroD = pickSymbol("ɖ", "d")
        val dentalT = pickSymbol("t̪", "t")
        val dentalD = pickSymbol("d̪", "d")
        val sh = pickSymbol("ʃ", "s")
        val r = pickSymbol("ɾ", "r")
        val v = pickSymbol("ʋ", "v", "w")
        val h = pickSymbol("ɦ", "h")

        return when (c) {
            'क' -> "k"
            'ख' -> "k$aspMark"
            'ग' -> g
            'घ' -> "$g$voicedAspMark"
            'ङ' -> pickSymbol("ŋ", "n")
            'च' -> ch
            'छ' -> "$ch$aspMark"
            'ज' -> j
            'झ' -> "$j$voicedAspMark"
            'ञ' -> pickSymbol("ɲ", "n")
            'ट' -> retroT
            'ठ' -> "$retroT$aspMark"
            'ड' -> retroD
            'ढ' -> "$retroD$voicedAspMark"
            'ण' -> pickSymbol("ɳ", "n")
            'त' -> dentalT
            'थ' -> "$dentalT$aspMark"
            'द' -> dentalD
            'ध' -> "$dentalD$voicedAspMark"
            'न' -> "n"
            'प' -> "p"
            'फ' -> "p$aspMark"
            'ब' -> "b"
            'भ' -> "b$voicedAspMark"
            'म' -> "m"
            'य' -> "j"
            'र' -> r
            'ल' -> "l"
            'व' -> v
            'श' -> sh
            'ष' -> pickSymbol("ʂ", sh)
            'स' -> "s"
            'ह' -> h
            else -> ""
        }
    }

    private fun phonemizeEnglishOrHinglishWord(word: String): String {
        val lower = word.lowercase(Locale.ROOT).trim('\'', '-')
        if (lower.isEmpty()) return ""

        ENGLISH_LEXICON[lower]?.let { return it }

        // Handle plural 's' on known lexicon root
        if (lower.endsWith("s") && lower.length > 3) {
            ENGLISH_LEXICON[lower.dropLast(1)]?.let { return "${it}z" }
        }

        val sb = StringBuilder()
        var i = 0
        val n = lower.length
        while (i < n) {
            val rest = lower.substring(i)
            when {
                rest.startsWith("tion") -> { sb.append("ʃən"); i += 4 }
                rest.startsWith("sion") -> { sb.append("ʒən"); i += 4 }
                rest.startsWith("igh") -> { sb.append("aɪ"); i += 3 }
                rest.startsWith("sh") -> { sb.append("ʃ"); i += 2 }
                rest.startsWith("ch") -> { sb.append("tʃ"); i += 2 }
                rest.startsWith("th") -> { sb.append("θ"); i += 2 }
                rest.startsWith("ph") -> { sb.append("f"); i += 2 }
                rest.startsWith("ng") -> { sb.append("ŋ"); i += 2 }
                rest.startsWith("qu") -> { sb.append("kw"); i += 2 }
                rest.startsWith("oo") -> { sb.append("uː"); i += 2 }
                rest.startsWith("ee") -> { sb.append("iː"); i += 2 }
                rest.startsWith("ea") -> { sb.append("iː"); i += 2 }
                rest.startsWith("ai") || rest.startsWith("ay") -> { sb.append("eɪ"); i += 2 }
                rest.startsWith("ou") || rest.startsWith("ow") -> { sb.append("aʊ"); i += 2 }
                rest.startsWith("oi") || rest.startsWith("oy") -> { sb.append("ɔɪ"); i += 2 }
                rest.startsWith("ar") -> { sb.append("ɑːr"); i += 2 }
                rest.startsWith("er") || rest.startsWith("ir") || rest.startsWith("ur") -> { sb.append("ɜːr"); i += 2 }
                rest.startsWith("or") -> { sb.append("ɔːr"); i += 2 }
                else -> {
                    val ch = lower[i]
                    val next = lower.getOrNull(i + 1)
                    val mapped = when (ch) {
                        'a' -> if (i == n - 1) "ə" else "æ"
                        'b' -> "b"
                        'c' -> if (next in setOf('e', 'i', 'y')) "s" else "k"
                        'd' -> "d"
                        'e' -> when {
                            i == n - 1 && n > 2 -> "" // silent e
                            else -> "ɛ"
                        }
                        'f' -> "f"
                        'g' -> if (next in setOf('e', 'i', 'y')) "dʒ" else "ɡ"
                        'h' -> "h"
                        'i' -> if (i == n - 1) "iː" else "ɪ"
                        'j' -> "dʒ"
                        'k' -> "k"
                        'l' -> "l"
                        'm' -> "m"
                        'n' -> "n"
                        'o' -> if (i == n - 1) "oʊ" else "ɑː"
                        'p' -> "p"
                        'q' -> "k"
                        'r' -> "r"
                        's' -> "s"
                        't' -> "t"
                        'u' -> "ʌ"
                        'v' -> "v"
                        'w' -> "w"
                        'x' -> "ks"
                        'y' -> if (i == 0) "j" else "iː"
                        'z' -> "z"
                        else -> ""
                    }
                    sb.append(mapped)
                    i++
                }
            }
        }
        return sb.toString()
    }

    private fun normalizeNumbersAndTimes(input: String): String {
        val asciiDigits = input.map { ch ->
            if (ch in '०'..'९') ('0' + (ch - '०')) else ch
        }.joinToString("")

        // Convert HH:MM into spoken words
        val timeReplaced = Regex("\\b(\\d{1,2}):(\\d{2})\\b").replace(asciiDigits) { m ->
            val h = m.groupValues[1].toIntOrNull() ?: return@replace m.value
            val min = m.groupValues[2].toIntOrNull() ?: 0
            val hourWord = hindiNumberWord(h)
            if (min == 0) "$hourWord बजे" else "$hourWord बजकर ${hindiNumberWord(min)} मिनट"
        }

        return Regex("\\b\\d{1,4}\\b").replace(timeReplaced) { m ->
            val n = m.value.toIntOrNull() ?: return@replace m.value
            hindiNumberWord(n)
        }
    }

    private fun hindiNumberWord(n: Int): String {
        if (n < 0) return n.toString()
        HINDI_NUMBERS[n]?.let { return it }
        if (n in 100..999) {
            val h = n / 100
            val rem = n % 100
            val prefix = if (h == 1) "एक सौ" else "${HINDI_NUMBERS[h] ?: h} सौ"
            return if (rem == 0) prefix else "$prefix ${hindiNumberWord(rem)}"
        }
        return n.toString().map { HINDI_NUMBERS[it.digitToInt()] ?: it.toString() }.joinToString(" ")
    }

    private fun isDevanagariChar(ch: Char): Boolean = ch in '\u0900'..'\u097F'

    private fun isDevanagariConsonant(ch: Char): Boolean =
        (ch in 'क'..'ह') || (ch in '\u0958'..'\u095F')

    private fun isMatra(ch: Char): Boolean = ch in setOf('ा', 'ि', 'ी', 'ु', 'ू', 'ृ', 'े', 'ै', 'ो', 'ौ', 'ॉ')

    private fun isIpaVowel(ch: Char): Boolean =
        ch in setOf('ə', 'a', 'ɑ', 'ɪ', 'i', 'ʊ', 'u', 'e', 'ɛ', 'o', 'ɔ', 'ː', '\u0303')

    companion object {
        fun loadFromTokenizerJson(file: File): KokoroPhonemizer {
            val parsed = runCatching {
                val root = JSONObject(file.readText())
                val vocabObj = root.optJSONObject("model")?.optJSONObject("vocab")
                    ?: root.optJSONObject("vocab")
                if (vocabObj != null) {
                    buildMap {
                        val keys = vocabObj.keys()
                        while (keys.hasNext()) {
                            val k = keys.next()
                            put(k, vocabObj.getInt(k))
                        }
                    }
                } else {
                    emptyMap()
                }
            }.getOrDefault(emptyMap())

            return KokoroPhonemizer(parsed.ifEmpty { DEFAULT_FALLBACK_VOCAB })
        }

        private val ENGLISH_LEXICON = mapOf(
            "niva" to "nɪʋaː",
            "kokoro" to "koʊkoʊroʊ",
            "ai" to "eɪ aɪ",
            "cursor" to "kɜːrsər",
            "browser" to "braʊzər",
            "chrome" to "kroʊm",
            "youtube" to "juːtjuːb",
            "google" to "ɡuːɡəl",
            "whatsapp" to "wɑːtsæp",
            "alarm" to "əlɑːrm",
            "timer" to "taɪmər",
            "clock" to "klɑːk",
            "settings" to "sɛtɪŋz",
            "wifi" to "waɪfaɪ",
            "wi-fi" to "waɪfaɪ",
            "bluetooth" to "bluːtuːθ",
            "search" to "sɜːrtʃ",
            "open" to "oʊpən",
            "click" to "klɪk",
            "tap" to "tæp",
            "scroll" to "skroʊl",
            "hello" to "həloʊ",
            "hi" to "haɪ",
            "ok" to "oʊkeɪ",
            "okay" to "oʊkeɪ",
            "yes" to "jɛs",
            "no" to "noʊ",
            "please" to "pliːz",
            "sorry" to "sɑːri",
            "thank" to "θæŋk",
            "thanks" to "θæŋks",
            "you" to "juː",
            "the" to "ðə",
            "is" to "ɪz",
            "are" to "ɑːr",
            "and" to "ænd",
            "for" to "fɔːr",
            "with" to "wɪð",
            "app" to "æp",
            "phone" to "foʊn",
            "mobile" to "moʊbaɪl",
            "voice" to "vɔɪs",
            "task" to "tæsk",
            "tasks" to "tæsks",
            "memory" to "mɛməri",
            "note" to "noʊt",
            "notes" to "noʊts",
            "idea" to "aɪdiːə",
            "ideas" to "aɪdiːəz",
            "research" to "riːsɜːrtʃ",
            "creator" to "krieɪtər",
            "studio" to "stuːdioʊ",
            "weather" to "wɛðər",
            "news" to "nuːz",
            "today" to "tədeɪ",
            "morning" to "mɔːrnɪŋ",
            "night" to "naɪt",
            "am" to "eɪ ɛm",
            "pm" to "piː ɛm"
        )

        private val HINDI_NUMBERS = mapOf(
            0 to "शून्य", 1 to "एक", 2 to "दो", 3 to "तीन", 4 to "चार",
            5 to "पाँच", 6 to "छह", 7 to "सात", 8 to "आठ", 9 to "नौ",
            10 to "दस", 11 to "ग्यारह", 12 to "बारह", 13 to "तेरह", 14 to "चौदह",
            15 to "पंद्रह", 16 to "सोलह", 17 to "सत्रह", 18 to "अठारह", 19 to "उन्नीस",
            20 to "बीस", 21 to "इक्कीस", 22 to "बाईस", 23 to "तेईस", 24 to "चौबीस",
            25 to "पच्चीस", 26 to "छब्बीस", 27 to "सत्ताईस", 28 to "अट्ठाईस", 29 to "उनतीस",
            30 to "तीस", 31 to "इकतीस", 32 to "बत्तीस", 33 to "तैंतीस", 34 to "चौंतीस",
            35 to "पैंतीस", 36 to "छत्तीस", 37 to "सैंतीस", 38 to "अड़तीस", 39 to "उनतालीस",
            40 to "चालीस", 41 to "इकतालीस", 42 to "बयालीस", 43 to "तैंतालीस", 44 to "चौवालीस",
            45 to "पैंतालीस", 46 to "छियालीस", 47 to "सैंतालीस", 48 to "अड़तालीस", 49 to "उनचास",
            50 to "पचास", 51 to "इक्यावन", 52 to "बावन", 53 to "तिरेपन", 54 to "चौवन",
            55 to "पचपन", 56 to "छप्पन", 57 to "सत्तावन", 58 to "अट्ठावन", 59 to "उनसठ",
            60 to "साठ", 61 to "इकसठ", 62 to "बासठ", 63 to "तिरसठ", 64 to "चौंसठ",
            65 to "पैंसठ", 66 to "छियासठ", 67 to "सड़सठ", 68 to "अड़सठ", 69 to "उनहत्तर",
            70 to "सत्तर", 71 to "इकहत्तर", 72 to "बहत्तर", 73 to "तिहत्तर", 74 to "चौहत्तर",
            75 to "पचहत्तर", 76 to "छिहत्तर", 77 to "सतहत्तर", 78 to "अठहत्तर", 79 to "उनासी",
            80 to "अस्सी", 81 to "इक्यासी", 82 to "बयासी", 83 to "तिरासी", 84 to "चौरासी",
            85 to "पचासी", 86 to "छियासी", 87 to "सत्तासी", 88 to "अट्ठासी", 89 to "नवासी",
            90 to "नब्बे", 91 to "इक्यानवे", 92 to "बानवे", 93 to "तिरानवे", 94 to "चौरानवे",
            95 to "पचानवे", 96 to "छियानवे", 97 to "सत्तानवे", 98 to "अट्ठानवे", 99 to "निन्यानवे",
            100 to "सौ"
        )

        // Built-in Kokoro v1.0 IPA vocab fallback (overridden dynamically by tokenizer.json once downloaded)
        private val DEFAULT_FALLBACK_VOCAB: Map<String, Int> = mapOf(
            ";" to 1, ":" to 2, "," to 3, "." to 4, "!" to 5, "?" to 6, "—" to 9, "…" to 10,
            "\"" to 11, "(" to 12, ")" to 13, "“" to 14, "”" to 15, " " to 16, "\u0303" to 17,
            "a" to 43, "b" to 44, "c" to 45, "d" to 46, "e" to 47, "f" to 48, "h" to 50,
            "i" to 51, "j" to 52, "k" to 53, "l" to 54, "m" to 55, "n" to 56, "o" to 57,
            "p" to 58, "q" to 59, "r" to 60, "s" to 61, "t" to 62, "u" to 63, "v" to 64,
            "w" to 65, "x" to 66, "y" to 67, "z" to 68, "ɑ" to 69, "ɐ" to 70, "ɒ" to 71,
            "æ" to 72, "ɔ" to 76, "ɕ" to 77, "ɖ" to 80, "ð" to 81, "dʒ" to 82, "ə" to 83,
            "ɛ" to 86, "ɜ" to 87, "ɟ" to 90, "ɡ" to 92, "ɦ" to 99, "ɪ" to 102, "ɲ" to 111,
            "ɳ" to 112, "ŋ" to 114, "ɾ" to 125, "ɽ" to 126, "ʃ" to 131, "ʂ" to 132,
            "ʈ" to 134, "θ" to 139, "ʊ" to 140, "ʋ" to 141, "ʌ" to 143, "ɣ" to 147,
            "ʒ" to 152, "ˈ" to 156, "ˌ" to 157, "ː" to 158, "ʰ" to 162, "ʱ" to 163
        )
    }
}
