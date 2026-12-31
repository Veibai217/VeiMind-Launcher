package io.github.veibai.vml.core.util

data class PageResult<T>(
    val items: List<T>,
    /** Zero-based page index (clamped into valid range). */
    val pageIndex: Int,
    val pageSize: Int,
    val totalItems: Int,
    val totalPages: Int
) {
    val hasPrevious: Boolean get() = pageIndex > 0
    val hasNext: Boolean get() = pageIndex < totalPages - 1
    val currentPageNumber: Int get() = if (totalPages == 0) 0 else pageIndex + 1
}

/**
 * Stateless generic paginator. Page indices are always 0-based internally and clamped
 * safely so filtering down to fewer pages never crashes or leaves a blank page.
 */
object Pagination {
    fun <T> paginate(list: List<T>, requestedPage: Int, pageSize: Int): PageResult<T> {
        val safeSize = pageSize.coerceAtLeast(1)
        val total = list.size
        val pages = if (total == 0) 0 else ((total + safeSize - 1) / safeSize)
        val page = if (pages == 0) 0 else requestedPage.coerceIn(0, pages - 1)
        val from = if (total == 0) 0 else (page * safeSize).coerceAtMost(total)
        val to = (from + safeSize).coerceAtMost(total)
        return PageResult(
            items = if (from < to) list.subList(from, to) else emptyList(),
            pageIndex = page,
            pageSize = safeSize,
            totalItems = total,
            totalPages = pages
        )
    }
}
