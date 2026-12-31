package io.github.veibai.vml.core.util

import io.github.veibai.vml.data.model.ModCategory
import io.github.veibai.vml.data.model.ModListing
import io.github.veibai.vml.data.model.ModQuery

/**
 * Pure Kotlin filtering, sorting and tag aggregation for the mod browser.
 * Kept free of Android dependencies so JVM unit tests cover it directly.
 */
object ModFilter {

    fun apply(mods: List<ModListing>, query: ModQuery, localInstalledNames: Set<String> = emptySet()): List<ModListing> {
        var list = mods

        // 1. Category filter
        list = when (query.category) {
            ModCategory.ALL -> list
            ModCategory.JAVA -> list.filter { it.hasJava }
            ModCategory.SCRIPT -> list.filter { !it.hasJava && it.hasScripts }
            ModCategory.CONTENT -> list.filter { !it.hasJava && !it.hasScripts }
            ModCategory.POPULAR -> list.sortedByDescending { it.stars }
            ModCategory.TAG -> {
                val tag = query.selectedTag
                if (tag.isNullOrBlank()) list else list.filter { m -> m.tags.any { it.equals(tag, ignoreCase = true) } }
            }
        }

        // 2. Compatibility with selected game build (minGameVersion <= targetBuild)
        if (query.compatibleOnly && query.targetBuild != null) {
            val target = query.targetBuild
            list = list.filter { m ->
                val minB = VersionUtil.extractBuildNumber(m.minGameVersion) ?: m.minGameVersion.toDoubleOrNull()
                minB == null || minB <= target + 0.0001
            }
        }

        // 3. Fuzzy search across multiple fields
        if (query.text.isNotBlank()) {
            list = Fuzzy.filterMultiField(query.text, list) { m ->
                listOf(m.name, m.internalName, m.author, m.repo, m.description, m.tags.joinToString(" "))
            }
        } else if (query.category != ModCategory.POPULAR || query.sortByStars) {
            list = if (query.sortByStars) list.sortedByDescending { it.stars }
            else list.sortedByDescending { it.stars }
        }

        return list
    }

    /** Computes top N most frequent tags in the mod index for tag-based filtering chips. */
    fun topTags(mods: List<ModListing>, limit: Int = 16): List<Pair<String, Int>> {
        val counts = HashMap<String, Int>()
        for (m in mods) {
            for (tag in m.tags) {
                val clean = tag.trim().lowercase()
                if (clean.isNotEmpty() && clean.length <= 24) {
                    counts[clean] = (counts[clean] ?: 0) + 1
                }
            }
        }
        return counts.entries.sortedByDescending { it.value }.take(limit).map { Pair(it.key, it.value) }
    }
}
