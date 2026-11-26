package com.example.llm

import com.example.model.ActorAction
import com.example.model.ActorExpression
import com.example.model.ActorRole
import com.example.model.AnimationStyle
import com.example.model.CameraMotion
import com.example.model.CharacterOutfit
import com.example.model.CharacterPose
import com.example.model.EnvironmentTheme
import com.example.model.HandProp
import com.example.model.HudWidget
import com.example.model.SceneScript
import com.example.model.ShotFraming
import com.example.model.StatusPill
import com.example.model.WorldFx
import org.json.JSONArray
import org.json.JSONObject

enum class DirectInputFormat {
    EMPTY,
    JSON,
    PLAIN_TAGALOG
}

data class DirectScriptPreviewInfo(
    val format: DirectInputFormat,
    val estimatedSceneCount: Int,
    val wordCount: Int
)

object DirectStoryboardParser {

    const val TARGET_MIN_WORDS = 12
    const val TARGET_MAX_WORDS = 18

    val VARIED_CAMERA_MOTIONS = listOf(
        CameraMotion.ZOOM_IN,
        CameraMotion.PAN_RIGHT,
        CameraMotion.ZOOM_OUT,
        CameraMotion.PAN_LEFT
    )

    val VARIED_CHARACTER_POSES = listOf(
        CharacterPose.THREE_QUARTER_EXPLAIN,
        CharacterPose.POINT_AND_GESTURE,
        CharacterPose.WALK_ACROSS_LEFT_TO_RIGHT,
        CharacterPose.SHOCK_AIRBORNE_RECOIL
    )

    val ALTERNATING_SHOT_FRAMINGS = listOf(
        ShotFraming.WIDE_FULL_BODY,
        ShotFraming.MEDIUM_WAIST_UP,
        ShotFraming.CLOSE_UP_FACE,
        ShotFraming.RULE_OF_THIRDS_LEFT,
        ShotFraming.RULE_OF_THIRDS_RIGHT
    )

    private val STAGE_BRACKETS_REGEX = Regex("\\[[^\\]]{1,40}\\]|\\([^)]{1,30}\\)")
    private val SPEAKER_PREFIX_REGEX = Regex("^(?:narrator|speaker|voiceover|tagapagsalaysay|scene\\s*\\d+)\\s*:\\s*", RegexOption.IGNORE_CASE)
    private val JSON_OBJECT_KEY_REGEX = Regex("\"[^\"]+\"\\s*:")
    private val SENTENCE_SPLIT_REGEX = Regex("(?<=[.!?;])\\s+")
    private val CLAUSE_BREAK_WORDS = setOf(
        "pero", "dahil", "kaya", "habang", "kapag", "kung", "para", "bago", "tapos", "kasi", "ngunit", "subalit", "at"
    )

    val DEFAULT_JSON_TEMPLATE: String = """
        [
          {
            "scene_id": 1,
            "tagalog_narration": "Alam mo ba kung bakit laging ubos ang sahod mo bago pa dumating ang katapusan ng buwan?",
            "visual_description": "Vibrant 2.5D stylized Filipino home kitchen morning scene, warm sunlight through window, coffee mug and open notebook on wooden table, clean empty stage framing, soft bokeh.",
            "camera_motion": "ZOOM_IN",
            "character_pose": "SHOCK_AIRBORNE_RECOIL",
            "shot_framing": "MEDIUM_WAIST_UP",
            "actor_role": "HERO",
            "actor_action": "SURPRISED_JUMP",
            "character_outfit": "CASUAL_TSHIRT",
            "outfit_color_hex": "#2563EB",
            "hand_prop": "COFFEE_CUP",
            "world_fx": "NONE",
            "status_pill": "PROBLEM",
            "callout_banner": "SAHOD UBOS AGAD?"
          },
          {
            "scene_id": 2,
            "tagalog_narration": "Ang sikreto ng mga marunong mag-ipon ay hindi malaking kita, kundi ang pagtatabi agad pagpasok ng pera!",
            "visual_description": "Bright clean modern Pinoy workspace desk with piggy bank, glowing gold coins, and neat budget ledger in warm rim light, crisp vector depth.",
            "camera_motion": "PAN_RIGHT",
            "character_pose": "POINT_AND_GESTURE",
            "shot_framing": "WIDE_FULL_BODY",
            "actor_role": "HERO",
            "actor_action": "POINT_STICK",
            "character_outfit": "OFFICE_SUIT",
            "outfit_color_hex": "#0D9488",
            "hand_prop": "POINTER_STICK",
            "world_fx": "COIN_RAIN",
            "status_pill": "SECRET",
            "callout_banner": "UNAHIN ANG IPON"
          },
          {
            "scene_id": 3,
            "tagalog_narration": "Simulan mo sa bente porsyento bawat sahod at siguradong gagaan ang takbo ng buhay at pamilya mo.",
            "visual_description": "Warm sunny Pinoy neighborhood street at golden hour with cheerful glowing lanterns and thriving sari-sari shop backdrop, uplifting colorful depth.",
            "camera_motion": "ZOOM_OUT",
            "character_pose": "THREE_QUARTER_EXPLAIN",
            "shot_framing": "RULE_OF_THIRDS_LEFT",
            "actor_role": "HERO",
            "actor_action": "THUMBS_UP",
            "character_outfit": "CASUAL_TSHIRT",
            "outfit_color_hex": "#16A34A",
            "hand_prop": "MONEY_BAG",
            "world_fx": "COIN_RAIN",
            "status_pill": "GOAL",
            "callout_banner": "20% RULE IPON"
          }
        ]
    """.trimIndent()

    fun containsJsonStructure(rawInput: String): Boolean {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return false
        val unFenced = trimmed
            .replace(Regex("```(?:json)?\\s*", RegexOption.IGNORE_CASE), "")
            .replace("```", "")
            .trim()
        if (unFenced.startsWith("[") || unFenced.startsWith("{")) return true
        val hasObjectBrace = unFenced.contains('{') && unFenced.contains('}')
        val hasArrayBracket = unFenced.contains('[') && unFenced.contains(']')
        return (hasObjectBrace || hasArrayBracket) && JSON_OBJECT_KEY_REGEX.containsMatchIn(unFenced)
    }

    fun inspectInput(rawInput: String): DirectScriptPreviewInfo {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) {
            return DirectScriptPreviewInfo(DirectInputFormat.EMPTY, 0, 0)
        }
        val wordCount = trimmed.split(Regex("\\s+")).count { it.isNotBlank() }
        if (containsJsonStructure(trimmed)) {
            val approxScenes = Regex("\"tagalog_narration\"\\s*:", RegexOption.IGNORE_CASE)
                .findAll(trimmed)
                .count()
                .coerceAtLeast(
                    Regex("\"narration\"\\s*:", RegexOption.IGNORE_CASE).findAll(trimmed).count()
                )
                .coerceAtLeast(1)
            return DirectScriptPreviewInfo(
                format = DirectInputFormat.JSON,
                estimatedSceneCount = approxScenes,
                wordCount = wordCount
            )
        }
        val chunks = splitPlainTagalogToBalancedChunks(trimmed)
        return DirectScriptPreviewInfo(
            format = DirectInputFormat.PLAIN_TAGALOG,
            estimatedSceneCount = chunks.size,
            wordCount = wordCount
        )
    }

    fun parse(
        rawInput: String,
        style: AnimationStyle,
        targetDurationSec: Int = 30
    ): LlmScriptResult {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) {
            throw IllegalArgumentException(
                "Direct script input is empty. Paste JSON scenes or plain Tagalog text first."
            )
        }

        if (containsJsonStructure(trimmed)) {
            val jsonScenes = parseJsonDirectScript(trimmed, style)
            return LlmScriptResult(
                scenes = jsonScenes,
                providerUsed = "Direct Script (JSON • ${jsonScenes.size} scenes)"
            )
        }

        val plainScenes = parsePlainTagalogToScenes(
            rawText = trimmed,
            style = style,
            targetDurationSec = targetDurationSec
        )
        return LlmScriptResult(
            scenes = plainScenes,
            providerUsed = "Direct Script (Tagalog • ${plainScenes.size} scenes)"
        )
    }

    private fun parseJsonDirectScript(rawJson: String, style: AnimationStyle): List<SceneScript> {
        // First try strict JsonSanitizer directly when complete JSON is provided
        val directParsed = runCatching { JsonSanitizer.parseAndValidateScenes(rawJson) }.getOrNull()
        if (directParsed != null && directParsed.isNotEmpty()) {
            return enrichParsedJsonScenes(directParsed, style)
        }

        // Normalize partial/simplified JSON objects (supporting aliases and sensible defaults)
        // before passing back through JsonSanitizer.parseAndValidateScenes
        val normalizedJson = normalizeJsonForSanitizer(rawJson, style)
        val sanitized = JsonSanitizer.parseAndValidateScenes(normalizedJson)
        return enrichParsedJsonScenes(sanitized, style)
    }

    private fun normalizeJsonForSanitizer(rawJson: String, style: AnimationStyle): String {
        val spaces = JsonSanitizer.stripThinkAndMarkdownFences(rawJson)
        val sourceArray = extractAnyJsonArray(spaces)
            ?: throw MalformedSceneJsonException(
                "Invalid JSON storyboard format. Tap 'Copy JSON Template' to see the valid scene structure."
            )

        val normalizedArray = JSONArray()
        for (i in 0 until sourceArray.length()) {
            val src = sourceArray.optJSONObject(i)
                ?: throw MalformedSceneJsonException("JSON scene element at index $i must be an object { ... }.")

            val copy = JSONObject(src.toString())
            val narration = copy.optString("tagalog_narration", "").trim()
                .ifBlank { copy.optString("narration", "").trim() }
                .ifBlank { copy.optString("text", "").trim() }
                .ifBlank { copy.optString("script", "").trim() }

            if (narration.isEmpty()) {
                throw MalformedSceneJsonException("Scene ${i + 1} is missing 'tagalog_narration'.")
            }
            copy.put("tagalog_narration", narration)

            if (!copy.has("scene_id") || copy.optInt("scene_id", 0) <= 0) {
                copy.put("scene_id", i + 1)
            }

            // Camera motion default (cycling varied motions if omitted)
            val camMotion = copy.optString("camera_motion", "").trim()
                .ifBlank { copy.optString("camera", "").trim() }
            if (camMotion.isBlank()) {
                copy.put("camera_motion", VARIED_CAMERA_MOTIONS[i % VARIED_CAMERA_MOTIONS.size].name)
            } else {
                copy.put("camera_motion", camMotion)
            }

            // Character pose & shot framing defaults & aliases
            val pose = copy.optString("character_pose", "").trim()
                .ifBlank { copy.optString("pose", "").trim() }
            if (pose.isBlank()) {
                copy.put("character_pose", VARIED_CHARACTER_POSES[i % VARIED_CHARACTER_POSES.size].name)
            } else {
                copy.put("character_pose", pose)
            }

            val framing = copy.optString("shot_framing", "").trim()
                .ifBlank { copy.optString("framing", "").trim() }
            if (framing.isBlank()) {
                copy.put("shot_framing", ALTERNATING_SHOT_FRAMINGS[i % ALTERNATING_SHOT_FRAMINGS.size].name)
            } else {
                copy.put("shot_framing", framing)
            }

            // Wardrobe, props, and callouts aliases
            val wardrobe = copy.optString("character_outfit", "").trim()
                .ifBlank { copy.optString("wardrobe", "").trim() }
                .ifBlank { copy.optString("outfit", "").trim() }
            if (wardrobe.isNotBlank()) {
                copy.put("character_outfit", wardrobe)
            }

            val prop = copy.optString("hand_prop", "").trim()
                .ifBlank { copy.optString("prop", "").trim() }
                .ifBlank { copy.optString("props", "").trim() }
            if (prop.isNotBlank()) {
                copy.put("hand_prop", prop)
            }

            val callout = copy.optString("callout_banner", "").trim()
                .ifBlank { copy.optString("callout", "").trim() }
            if (callout.isNotBlank()) {
                copy.put("callout_banner", callout)
            }

            if (!copy.has("pointer_callouts") && copy.has("callouts")) {
                copy.optJSONArray("callouts")?.let { copy.put("pointer_callouts", it) }
            }

            if (!copy.has("actor_role") || copy.optString("actor_role", "").isBlank()) {
                copy.put("actor_role", inferActorRole(narration, i).name)
            }
            if (!copy.has("actor_action") || copy.optString("actor_action", "").isBlank()) {
                copy.put("actor_action", inferActorAction(narration, i).name)
            }
            if (!copy.has("world_fx") || copy.optString("world_fx", "").isBlank()) {
                copy.put("world_fx", inferWorldFx(narration).name)
            }

            val rawVisual = copy.optString("visual_description", "").trim()
            val rawBg = copy.optString("background_prompt", "").trim()
            if (rawVisual.isBlank() && rawBg.isBlank()) {
                val builtPrompt = buildVisualDescription(narration = narration, style = style, sceneIndex = i)
                copy.put("visual_description", builtPrompt)
                copy.put("background_prompt", builtPrompt)
            } else if (rawVisual.isBlank()) {
                copy.put("visual_description", rawBg)
            } else if (rawBg.isBlank()) {
                copy.put("background_prompt", rawVisual)
            }

            normalizedArray.put(copy)
        }
        return normalizedArray.toString()
    }

    private fun extractAnyJsonArray(spaces: List<String>): JSONArray? {
        for (space in spaces) {
            val trimmed = space.trim()
            if (trimmed.isEmpty()) continue
            if (trimmed.startsWith("[")) {
                runCatching { return JSONArray(trimmed) }
            }
            if (trimmed.startsWith("{")) {
                runCatching {
                    val obj = JSONObject(trimmed)
                    val wrapperKeys = listOf("scenes", "storyboard", "script", "video_script", "items", "data")
                    for (k in wrapperKeys) {
                        obj.optJSONArray(k)?.let { return it }
                    }
                    if (obj.has("tagalog_narration") || obj.has("narration")) {
                        return JSONArray().put(obj)
                    }
                }
            }
            val firstBracket = trimmed.indexOf('[')
            val lastBracket = trimmed.lastIndexOf(']')
            if (firstBracket >= 0 && lastBracket > firstBracket) {
                runCatching { return JSONArray(trimmed.substring(firstBracket, lastBracket + 1)) }
            }
            val firstBrace = trimmed.indexOf('{')
            val lastBrace = trimmed.lastIndexOf('}')
            if (firstBrace >= 0 && lastBrace > firstBrace) {
                runCatching {
                    val obj = JSONObject(trimmed.substring(firstBrace, lastBrace + 1))
                    val wrapperKeys = listOf("scenes", "storyboard", "script", "video_script", "items", "data")
                    for (k in wrapperKeys) {
                        obj.optJSONArray(k)?.let { return it }
                    }
                    return JSONArray().put(obj)
                }
            }
        }
        return null
    }

    private fun enrichParsedJsonScenes(scenes: List<SceneScript>, style: AnimationStyle): List<SceneScript> {
        return scenes.mapIndexed { idx, scene ->
            val resolvedPose = if (scene.characterPose == CharacterPose.AUTO) {
                VARIED_CHARACTER_POSES[idx % VARIED_CHARACTER_POSES.size]
            } else {
                scene.characterPose
            }
            val resolvedFraming = if (scene.shotFraming == ShotFraming.AUTO) {
                ALTERNATING_SHOT_FRAMINGS[idx % ALTERNATING_SHOT_FRAMINGS.size]
            } else {
                scene.shotFraming
            }
            val resolvedVisual = scene.effectiveVisualDescription.ifBlank {
                buildVisualDescription(scene.tagalogNarration, style, idx)
            }
            scene.copy(
                sceneId = if (scene.sceneId > 0) scene.sceneId else idx + 1,
                characterPose = resolvedPose,
                shotFraming = resolvedFraming,
                visualDescription = resolvedVisual,
                backgroundPrompt = scene.backgroundPrompt.ifBlank { resolvedVisual }
            )
        }
    }

    fun parsePlainTagalogToScenes(
        rawText: String,
        style: AnimationStyle,
        targetDurationSec: Int = 30
    ): List<SceneScript> {
        val chunks = splitPlainTagalogToBalancedChunks(rawText)
        if (chunks.isEmpty()) {
            throw IllegalArgumentException(
                "No speakable Tagalog narration sentences found. Paste at least one Tagalog sentence."
            )
        }

        return chunks.mapIndexed { idx, chunk ->
            val cameraMotion = VARIED_CAMERA_MOTIONS[idx % VARIED_CAMERA_MOTIONS.size]
            val characterPose = VARIED_CHARACTER_POSES[idx % VARIED_CHARACTER_POSES.size]
            val shotFraming = ALTERNATING_SHOT_FRAMINGS[idx % ALTERNATING_SHOT_FRAMINGS.size]
            val envTheme = inferEnvironmentTheme(chunk, style)
            val actorRole = inferActorRole(chunk, idx)
            val actorAction = inferActorAction(chunk, idx)
            val outfit = inferCharacterOutfit(chunk, actorRole)
            val prop = inferHandProp(chunk, idx)
            val worldFx = inferWorldFx(chunk)
            val statusPill = inferStatusPill(chunk, idx, chunks.size)
            val calloutBanner = inferCalloutBanner(chunk, statusPill, style, idx)
            val expression = inferExpression(chunk, characterPose)
            val visualDesc = buildVisualDescription(chunk, style, idx)

            SceneScript(
                sceneId = idx + 1,
                tagalogNarration = chunk,
                backgroundPrompt = visualDesc,
                cameraMotion = cameraMotion,
                actorRole = actorRole,
                actorAction = actorAction,
                worldFx = worldFx,
                statusPill = statusPill,
                calloutBanner = calloutBanner,
                hudWidget = if (style == AnimationStyle.TECH_EXPLAINER && idx % 2 == 1) {
                    HudWidget.PROGRESS_GAUGE
                } else {
                    HudWidget.NONE
                },
                hudLabel = if (style == AnimationStyle.TECH_EXPLAINER) "FOCUS" else "",
                shotFraming = shotFraming,
                characterPose = characterPose,
                handProp = prop,
                expression = expression,
                environmentTheme = envTheme,
                characterOutfit = outfit,
                visualDescription = visualDesc
            )
        }
    }

    /**
     * Pure-Kotlin sentence & paragraph splitter targeting 12-18 words per scene cleanly
     * without external JSON dependencies so it is 100% testable on the JVM.
     */
    fun splitPlainTagalogToBalancedChunks(rawText: String): List<String> {
        val lines = rawText
            .replace("\r\n", "\n")
            .split('\n')
            .map { cleanPlainSentenceForTts(it) }
            .filter { it.isNotBlank() }

        val rawSentences = mutableListOf<String>()
        for (line in lines) {
            val parts = line.split(SENTENCE_SPLIT_REGEX)
                .map { it.trim() }
                .filter { it.isNotBlank() }
            for (part in parts) {
                val wordCount = countWords(part)
                if (wordCount > TARGET_MAX_WORDS) {
                    rawSentences.addAll(splitLongSentenceBalanced(part))
                } else {
                    rawSentences.add(part)
                }
            }
        }

        if (rawSentences.isEmpty()) return emptyList()

        // Merge overly short fragments (<12 words) with neighbors when total remains <= 18 words
        // (or <= 20 words to avoid leaving tiny trailing orphans)
        val merged = mutableListOf<String>()
        var buffer = ""
        for (sentence in rawSentences) {
            if (buffer.isEmpty()) {
                buffer = sentence
                continue
            }
            val bufWords = countWords(buffer)
            val nextWords = countWords(sentence)
            val combined = bufWords + nextWords
            val shouldMerge = (bufWords < TARGET_MIN_WORDS && combined <= TARGET_MAX_WORDS) ||
                (nextWords <= 5 && combined <= TARGET_MAX_WORDS + 2)
            if (shouldMerge) {
                buffer = "$buffer $sentence".trim()
            } else {
                merged.add(buffer)
                buffer = sentence
            }
        }
        if (buffer.isNotBlank()) {
            if (merged.isNotEmpty() && countWords(buffer) <= 5 && countWords(merged.last()) + countWords(buffer) <= TARGET_MAX_WORDS + 3) {
                merged[merged.lastIndex] = "${merged.last()} $buffer".trim()
            } else {
                merged.add(buffer)
            }
        }

        return merged
    }

    private fun splitLongSentenceBalanced(sentence: String): List<String> {
        val words = sentence.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (words.size <= TARGET_MAX_WORDS) return listOf(sentence)

        val targetChunks = ((words.size + TARGET_MAX_WORDS - 1) / TARGET_MAX_WORDS).coerceAtLeast(2)
        val idealWordsPerChunk = (words.size.toDouble() / targetChunks).let {
            kotlin.math.ceil(it).toInt().coerceIn(TARGET_MIN_WORDS, TARGET_MAX_WORDS)
        }

        val chunks = mutableListOf<String>()
        var cursor = 0
        while (cursor < words.size) {
            val remaining = words.size - cursor
            if (remaining <= TARGET_MAX_WORDS) {
                chunks.add(words.subList(cursor, words.size).joinToString(" "))
                break
            }

            val minSplit = (cursor + TARGET_MIN_WORDS - 2).coerceAtMost(words.size - 4)
            val maxSplit = (cursor + TARGET_MAX_WORDS).coerceAtMost(words.size - 4)
            val targetSplit = (cursor + idealWordsPerChunk).coerceIn(minSplit, maxSplit)

            var bestIdx = targetSplit
            var bestScore = Int.MIN_VALUE
            for (idx in minSplit..maxSplit) {
                val prevWord = words[idx - 1]
                val nextWord = words[idx].lowercase().trim(',', '.', ';', ':')
                var score = -kotlin.math.abs(idx - targetSplit) * 2
                if (prevWord.endsWith(",") || prevWord.endsWith(";")) score += 12
                if (nextWord in CLAUSE_BREAK_WORDS) score += 10
                if (score > bestScore) {
                    bestScore = score
                    bestIdx = idx
                }
            }

            chunks.add(words.subList(cursor, bestIdx).joinToString(" "))
            cursor = bestIdx
        }
        return chunks
    }

    fun cleanPlainSentenceForTts(raw: String): String {
        var s = raw.trim()
        s = SPEAKER_PREFIX_REGEX.replace(s, "")
        s = STAGE_BRACKETS_REGEX.replace(s, " ")
        return s.replace(Regex("\\s+"), " ").trim()
    }

    fun buildVisualDescription(
        narration: String,
        style: AnimationStyle,
        sceneIndex: Int
    ): String {
        val lower = narration.lowercase()
        val envTheme = inferEnvironmentTheme(narration, style)
        val settingClause = when (envTheme) {
            EnvironmentTheme.BRIGHT_MORNING_KITCHEN ->
                "bright morning Filipino home kitchen with warm sunbeams on wooden dining table, coffee cup and warm breakfast props"
            EnvironmentTheme.SUNNY_MARKET_STREET ->
                "lively sunny Philippine neighborhood palengke street with colorful sari-sari store awnings and warm afternoon light"
            EnvironmentTheme.MODERN_OFFICE_DESK ->
                "clean modern creative desk workspace with laptop, financial notebook, glowing desk lamp and neat bookshelf"
            EnvironmentTheme.COZY_BEDROOM_MIDNIGHT ->
                "moody late-night cozy bedroom lit by soft blue phone screen glow and warm bedside lamp shadows"
            EnvironmentTheme.CLASSROOM_CHALKBOARD ->
                "bright classroom studio with green chalkboard diagrams, wooden desk, and warm overhead spotlight"
            EnvironmentTheme.BANK_VAULT_FINANCE ->
                "stylized wealth & finance diorama vault with golden coin stacks, savings jar, and crisp emerald spotlight"
            EnvironmentTheme.SUNNY_PARK_NATURE ->
                "peaceful sunny Philippine park pathway with lush green trees, golden sunlight, and fresh breeze atmosphere"
            EnvironmentTheme.SCIENCE_LAB_INTERIOR ->
                "futuristic colorful science lab explainer stage with clean glass tubes, glowing holographic panels, and crisp lighting"
            EnvironmentTheme.HOSPITAL_CLINIC ->
                "clean bright medical clinic room with anatomical diagram chart, soft cyan highlights, and reassuring daylight"
            EnvironmentTheme.DRAMATIC_SUNSET_CITY ->
                "dramatic Philippine city skyline at dusk with moody crimson-violet sky and high-contrast rim shadows"
            EnvironmentTheme.ABSTRACT_STUDIO_GRADIENT ->
                "clean stylized animated explainer studio stage with radial spotlight gradient and geometric floating accents"
        }

        val actionMoodClause = when {
            containsAny(lower, "pera", "sahod", "sweldo", "ipon", "utang", "gastos", "negosyo", "piso") ->
                "symbolic coins, budget ledger, and wealth growth props arranged cleanly around the stage"
            containsAny(lower, "sakit", "katawan", "utak", "tulog", "pagod", "stress", "health", "tubig") ->
                "expressive wellness visual cues, clean glowing energy particles, and balanced foreground depth"
            containsAny(lower, "bakit", "paano", "sikreto", "alam mo", "grabe", "gulat", "warning", "ingat") ->
                "dramatic storytelling lighting contrast, focal spotlight beam, and clean framing space for puppet overlay"
            else ->
                "clean centered foreground composition leaving clear focal stage space and rich layered depth"
        }

        val framingHint = when (ALTERNATING_SHOT_FRAMINGS[sceneIndex % ALTERNATING_SHOT_FRAMINGS.size]) {
            ShotFraming.CLOSE_UP_FACE -> "intimate close-up framing depth"
            ShotFraming.WIDE_FULL_BODY -> "wide establishing stage depth"
            ShotFraming.MEDIUM_WAIST_UP -> "balanced medium stage composition"
            ShotFraming.RULE_OF_THIRDS_LEFT -> "clean rule-of-thirds left focal space"
            ShotFraming.RULE_OF_THIRDS_RIGHT -> "clean rule-of-thirds right focal space"
            ShotFraming.AUTO -> "balanced vertical 9:16 stage depth"
        }

        val styleDescriptor = style.backdropPromptSuffix.ifBlank {
            "${style.displayName} crisp clean animated illustration backdrop, no text, no people, empty stage"
        }

        return "$styleDescriptor; setting: $settingClause; details: $actionMoodClause; camera: $framingHint."
    }

    fun inferEnvironmentTheme(text: String, style: AnimationStyle): EnvironmentTheme {
        val lower = text.lowercase()
        return when {
            containsAny(lower, "kape", "kusina", "umaga", "almusal", "luto", "kanin", "ulam", "pagkain") ->
                EnvironmentTheme.BRIGHT_MORNING_KITCHEN
            containsAny(lower, "palengke", "tindahan", "sari-sari", "presyo", "benta", "bili", "sukli") ->
                EnvironmentTheme.SUNNY_MARKET_STREET
            containsAny(lower, "ipon", "bangko", "pera", "sahod", "sweldo", "utang", "investment", "piso", "yaman") ->
                EnvironmentTheme.BANK_VAULT_FINANCE
            containsAny(lower, "trabaho", "opisina", "office", "boss", "laptop", "kompyuter", "negosyo") ->
                EnvironmentTheme.MODERN_OFFICE_DESK
            containsAny(lower, "gabi", "tulog", "puyat", "kama", "cellphone", "hatinggabi", "panaginip") ->
                EnvironmentTheme.COZY_BEDROOM_MIDNIGHT
            containsAny(lower, "doktor", "ospital", "sakit", "gamot", "sugat", "kalusugan", "tiyan", "ngipin") ->
                EnvironmentTheme.HOSPITAL_CLINIC
            containsAny(lower, "utak", "neuron", "cell", "agham", "science", "battery", "kuryente", "tech") ->
                EnvironmentTheme.SCIENCE_LAB_INTERIOR
            containsAny(lower, "aral", "klase", "guro", "libro", "aralin", "iskwela", "step", "paraang") ->
                EnvironmentTheme.CLASSROOM_CHALKBOARD
            containsAny(lower, "parke", "kalikasan", "puno", "halaman", "hangin", "araw") ->
                EnvironmentTheme.SUNNY_PARK_NATURE
            style == AnimationStyle.DARK_SUSPENSE ->
                EnvironmentTheme.DRAMATIC_SUNSET_CITY
            else -> EnvironmentTheme.ABSTRACT_STUDIO_GRADIENT
        }
    }

    private fun inferActorRole(text: String, idx: Int): ActorRole {
        val lower = text.lowercase()
        return when {
            containsAny(lower, "mayaman", "boss", "milyon", "negosyante") -> ActorRole.RICH_MAN
            containsAny(lower, "ubos", "utang", "kulang", "hirap", "gastos") -> ActorRole.POOR_MAN
            containsAny(lower, "sikreto", "tip", "tandaan", "aral", "rule") -> ActorRole.CHICKEN_MENTOR
            idx % 3 == 1 -> ActorRole.HERO
            else -> ActorRole.NARRATOR
        }
    }

    private fun inferActorAction(text: String, idx: Int): ActorAction {
        val lower = text.lowercase()
        return when {
            containsAny(lower, "gulat", "grabe", "naku", "hala", "shock", "ubos") -> ActorAction.SURPRISED_JUMP
            containsAny(lower, "iyak", "lungkot", "hirap", "sayang", "sisi") -> ActorAction.CRY_SHAKE
            containsAny(lower, "tandaan", "heto", "ito", "sikreto", "una", "step") -> ActorAction.POINT_STICK
            containsAny(lower, "tagumpay", "galing", "panalo", "approve", "tama") -> ActorAction.THUMBS_UP
            idx % 4 == 0 -> ActorAction.WALK_IN
            else -> ActorAction.TALK_BOUNCE
        }
    }

    private fun inferCharacterOutfit(text: String, role: ActorRole): CharacterOutfit {
        val lower = text.lowercase()
        return when {
            containsAny(lower, "doktor", "ospital", "kalusugan", "clinic") -> CharacterOutfit.MEDICAL_SCRUBS
            containsAny(lower, "palengke", "tindera", "luto", "kusina") -> CharacterOutfit.MARKET_APRON
            containsAny(lower, "opisina", "negosyo", "bangko", "boss") || role == ActorRole.RICH_MAN ->
                CharacterOutfit.OFFICE_SUIT
            containsAny(lower, "aral", "klase", "estudyante") -> CharacterOutfit.STUDENT_UNIFORM
            containsAny(lower, "gabi", "puyat", "cellphone") -> CharacterOutfit.HOODIE
            else -> CharacterOutfit.CASUAL_TSHIRT
        }
    }

    private fun inferHandProp(text: String, idx: Int): HandProp {
        val lower = text.lowercase()
        return when {
            containsAny(lower, "kape", "umaga", "almusal") -> HandProp.COFFEE_CUP
            containsAny(lower, "pera", "sahod", "ipon", "piso", "yaman") -> HandProp.MONEY_BAG
            containsAny(lower, "cellphone", "phone", "app", "online", "scroll") -> HandProp.PHONE_SCREEN
            containsAny(lower, "ideya", "sikreto", "alam", "utak") -> HandProp.LIGHTBULB
            containsAny(lower, "aral", "libro", "lista", "badyet", "budget") -> HandProp.BOOK_NOTEBOOK
            containsAny(lower, "palengke", "groseri", "bilihin") -> HandProp.BASKET_GOODS
            containsAny(lower, "hanap", "suri", "bantay", "check") -> HandProp.MAGNIFYING_GLASS
            idx % 2 == 0 -> HandProp.POINTER_STICK
            else -> HandProp.NONE
        }
    }

    private fun inferWorldFx(text: String): WorldFx {
        val lower = text.lowercase()
        return when {
            containsAny(lower, "pera", "ipon", "sahod", "piso", "yaman", "kita") -> WorldFx.COIN_RAIN
            containsAny(lower, "galit", "delikado", "sunog", "emergency", "grabe", "sakit") -> WorldFx.FIRE_SPARKS
            containsAny(lower, "aral", "tip", "step", "lista", "formula", "rule") -> WorldFx.CHALKBOARD_DRAW
            else -> WorldFx.NONE
        }
    }

    private fun inferStatusPill(text: String, idx: Int, total: Int): StatusPill {
        val lower = text.lowercase()
        return when {
            containsAny(lower, "problema", "ubos", "utang", "mali", "hirap", "sayang") -> StatusPill.PROBLEM
            containsAny(lower, "sikreto", "alam mo", "dahil") -> StatusPill.SECRET
            containsAny(lower, "solusyon", "gawin", "simulan", "ayusin", "iwasan") -> StatusPill.FIX
            idx == total - 1 || containsAny(lower, "tagumpay", "goal", "pangarap", "ipon") -> StatusPill.GOAL
            else -> StatusPill.NONE
        }
    }

    private fun inferCalloutBanner(
        text: String,
        pill: StatusPill,
        style: AnimationStyle,
        idx: Int
    ): String {
        if (pill == StatusPill.NONE && style != AnimationStyle.TECH_EXPLAINER) return ""
        val cleanWords = text
            .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
            .trim()
            .split(Regex("\\s+"))
            .filter { it.length >= 3 }
        val phrase = cleanWords.take(3).joinToString(" ").uppercase()
        return phrase.take(22).ifBlank { "SCENE ${idx + 1}" }
    }

    private fun inferExpression(text: String, pose: CharacterPose): ActorExpression {
        val lower = text.lowercase()
        return when {
            pose == CharacterPose.SHOCK_AIRBORNE_RECOIL ||
                containsAny(lower, "grabe", "gulat", "naku", "hala", "bakit") -> ActorExpression.SHOCKED_WIDE_EYES
            containsAny(lower, "galit", "bawal", "huwag", "wag", "mali") -> ActorExpression.ANGRY_EVIL
            containsAny(lower, "ubos", "utang", "panic", "delikado") -> ActorExpression.PANIC_SWEAT_FIRE
            containsAny(lower, "tulog", "puyat", "antok") -> ActorExpression.SLEEPING_ZZZ
            else -> ActorExpression.HAPPY_TALK
        }
    }

    private fun containsAny(lower: String, vararg keywords: String): Boolean =
        keywords.any { lower.contains(it) }

    private fun countWords(text: String): Int =
        text.trim().split(Regex("\\s+")).count { it.isNotBlank() }
}
