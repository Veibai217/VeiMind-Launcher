package io.github.veibai.vml.ui.notify

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicLong

enum class NoticeLevel { INFO, SUCCESS, WARNING, ERROR }

data class AppNotice(
    val id: Long,
    val title: String,
    val message: String,
    val level: NoticeLevel,
    /** Countdown duration in ms before card retracts (default 2s as designed). */
    val durationMs: Long = 2000L
)

/**
 * In-app notification center for NON-download events.
 * Never uses Android Toast: notifications slide out from the top-right corner as custom cards.
 */
object UiNotifier {
    private const val MAX_VISIBLE = 3
    private val nextId = AtomicLong(System.currentTimeMillis())

    private val _notices = MutableStateFlow<List<AppNotice>>(emptyList())
    val notices: StateFlow<List<AppNotice>> = _notices.asStateFlow()

    fun show(
        title: String,
        message: String = "",
        level: NoticeLevel = NoticeLevel.INFO,
        durationMs: Long = 2000L
    ): Long {
        val id = nextId.getAndIncrement()
        val item = AppNotice(id, title.trim(), message.trim(), level, durationMs.coerceAtLeast(800L))
        _notices.value = (_notices.value + item).takeLast(MAX_VISIBLE)
        return id
    }

    fun info(title: String, message: String = "", durationMs: Long = 2000L) =
        show(title, message, NoticeLevel.INFO, durationMs)

    fun success(title: String, message: String = "", durationMs: Long = 2000L) =
        show(title, message, NoticeLevel.SUCCESS, durationMs)

    fun warning(title: String, message: String = "", durationMs: Long = 2000L) =
        show(title, message, NoticeLevel.WARNING, durationMs)

    fun error(title: String, message: String = "", durationMs: Long = 2000L) =
        show(title, message, NoticeLevel.ERROR, durationMs)

    fun dismiss(id: Long) {
        _notices.value = _notices.value.filterNot { it.id == id }
    }

    fun clearAll() {
        _notices.value = emptyList()
    }
}
