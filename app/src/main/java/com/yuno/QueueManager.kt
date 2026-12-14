package com.yuno

import androidx.compose.runtime.Immutable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicLong

@Immutable
data class QueueItem(
    val videoId: String,
    val title: String,
    val channelName: String,
    val thumbnailUrl: String?,
    val durationText: String?,
    val durationSec: Long = 0L,
    val channelUrl: String? = null,
    val live: Boolean = false,
    val albumId: String? = null,
    val albumName: String? = null,
    val artistId: String? = null,
    val uid: Long = QueueManager.nextUid(),
) {
    fun toVideoItem(): VideoItem = VideoItem(
        id = videoId,
        title = title,
        channel = channelName,
        channelUrl = channelUrl,
        thumbnail = thumbnailUrl,
        avatar = null,
        durationSec = durationSec,
        views = -1,
        uploaded = null,
        live = live,
    )
}

fun VideoItem.toQueueItem(): QueueItem = QueueItem(
    videoId = id,
    title = title,
    channelName = channel,
    thumbnailUrl = thumbnail,
    durationText = when {
        live -> "LIVE"
        durationSec > 0 -> formatDuration(durationSec * 1000L)
        else -> null
    },
    durationSec = durationSec,
    channelUrl = channelUrl,
    live = live,
)

/**
 * YouTube Premium-style Queue engine shared by [PlayerState] and [PlaybackService].
 * Maintains [queueItems] and [currentIndex] with Play Next, Add to Queue, Jump,
 * Reorder, Remove, Clear, and Next/Previous priority over Autoplay.
 */
object QueueManager {
    enum class InsertOutcome { StartNow, Inserted }
    enum class RepeatMode { OFF, ALL, ONE }

    private val uidCounter = AtomicLong(1L)
    internal fun nextUid(): Long = uidCounter.getAndIncrement()

    private val lock = Any()

    private val _queueItems = MutableStateFlow<List<QueueItem>>(emptyList())
    val queueItems: StateFlow<List<QueueItem>> = _queueItems.asStateFlow()

    private val _currentIndex = MutableStateFlow(-1)
    val currentIndex: StateFlow<Int> = _currentIndex.asStateFlow()

    private val _repeatMode = MutableStateFlow(RepeatMode.OFF)
    val repeatMode: StateFlow<RepeatMode> = _repeatMode.asStateFlow()

    private val _shuffleEnabled = MutableStateFlow(false)
    val shuffleEnabled: StateFlow<Boolean> = _shuffleEnabled.asStateFlow()

    @Volatile
    var onQueueChanged: (() -> Unit)? = null

    @Volatile
    var onRepeatModeChanged: ((RepeatMode) -> Unit)? = null

    fun setRepeatMode(mode: RepeatMode) {
        if (_repeatMode.value == mode) return
        _repeatMode.value = mode
        onRepeatModeChanged?.invoke(mode)
        onQueueChanged?.invoke()
    }

    fun cycleRepeatMode(): RepeatMode {
        val next = when (_repeatMode.value) {
            RepeatMode.OFF -> RepeatMode.ALL
            RepeatMode.ALL -> RepeatMode.ONE
            RepeatMode.ONE -> RepeatMode.OFF
        }
        setRepeatMode(next)
        return next
    }

    /** Toggles shuffle; when turned ON, shuffles upcoming items cleanly while keeping current track pinned. */
    fun toggleShuffle(): Boolean {
        val next = !_shuffleEnabled.value
        synchronized(lock) {
            _shuffleEnabled.value = next
            if (next) {
                val list = _queueItems.value
                val idx = _currentIndex.value
                if (idx in list.indices && idx + 1 < list.size) {
                    val head = list.subList(0, idx + 1)
                    val shuffledTail = list.subList(idx + 1, list.size).shuffled()
                    _queueItems.value = head + shuffledTail
                }
            }
        }
        onQueueChanged?.invoke()
        return next
    }

    fun hasQueue(): Boolean = synchronized(lock) {
        val list = _queueItems.value
        val idx = _currentIndex.value
        list.isNotEmpty() && idx in list.indices
    }

    fun hasNext(): Boolean = synchronized(lock) {
        val list = _queueItems.value
        val idx = _currentIndex.value
        (idx >= 0 && idx + 1 < list.size) || (_repeatMode.value == RepeatMode.ALL && list.size > 1 && idx in list.indices)
    }

    fun hasPrevious(): Boolean = synchronized(lock) {
        val list = _queueItems.value
        val idx = _currentIndex.value
        (idx > 0 && idx < list.size) || (_repeatMode.value == RepeatMode.ALL && list.size > 1 && idx in list.indices)
    }

    fun peekNext(): QueueItem? = synchronized(lock) {
        val list = _queueItems.value
        val idx = _currentIndex.value
        when {
            idx < 0 || list.isEmpty() -> null
            idx + 1 < list.size -> list[idx + 1]
            _repeatMode.value == RepeatMode.ALL && list.size > 1 -> list.firstOrNull()
            else -> null
        }
    }

    /** Returns up to [count] upcoming items in play order (wrapping on RepeatMode.ALL). */
    fun peekUpcoming(count: Int): List<QueueItem> = synchronized(lock) {
        val list = _queueItems.value
        val idx = _currentIndex.value
        if (idx < 0 || list.isEmpty() || count <= 0) return emptyList()
        val out = ArrayList<QueueItem>(count)
        for (offset in 1..count) {
            val nextIdx = idx + offset
            if (nextIdx < list.size) {
                out += list[nextIdx]
            } else if (_repeatMode.value == RepeatMode.ALL && list.size > 1) {
                val wrapped = (nextIdx % list.size)
                if (wrapped != idx) out += list[wrapped]
            } else {
                break
            }
        }
        out
    }

    /** Advances [currentIndex] cleanly when ExoPlayer natively moves to the next gapless track. */
    fun syncToNextIfMatches(videoId: String): Boolean {
        val matched = synchronized(lock) {
            val list = _queueItems.value
            val idx = _currentIndex.value
            when {
                idx < 0 || list.isEmpty() -> false
                idx + 1 < list.size && list[idx + 1].videoId == videoId -> {
                    _currentIndex.value = idx + 1
                    true
                }
                _repeatMode.value == RepeatMode.ALL && list.size > 1 && list.firstOrNull()?.videoId == videoId -> {
                    _currentIndex.value = 0
                    true
                }
                else -> false
            }
        }
        if (matched) onQueueChanged?.invoke()
        return matched
    }

    fun peekPrevious(): QueueItem? = synchronized(lock) {
        val list = _queueItems.value
        val idx = _currentIndex.value
        when {
            idx < 0 || list.isEmpty() -> null
            idx > 0 && idx < list.size -> list[idx - 1]
            _repeatMode.value == RepeatMode.ALL && list.size > 1 -> list.lastOrNull()
            else -> null
        }
    }

    fun upcomingItems(): List<QueueItem> = synchronized(lock) {
        val list = _queueItems.value
        val idx = _currentIndex.value
        if (idx < 0 || idx + 1 >= list.size) emptyList() else list.subList(idx + 1, list.size)
    }

    fun upcomingCount(): Int = synchronized(lock) {
        val list = _queueItems.value
        val idx = _currentIndex.value
        if (idx < 0) 0 else (list.size - (idx + 1)).coerceAtLeast(0)
    }

    /**
     * Inserts [item] immediately after the currently playing item (`currentIndex + 1`),
     * moving any existing upcoming occurrence instead of duplicating, or starting playback
     * immediately if nothing is playing.
     */
    fun playNext(item: QueueItem, currentVideo: QueueItem?): InsertOutcome {
        val outcome: InsertOutcome
        synchronized(lock) {
            val curList = _queueItems.value.toMutableList()
            val curIdx = _currentIndex.value
            if (currentVideo == null || currentVideo.videoId.isBlank()) {
                _queueItems.value = listOf(item)
                _currentIndex.value = 0
                outcome = InsertOutcome.StartNow
            } else if (curList.isEmpty() || curIdx !in curList.indices) {
                _queueItems.value = listOf(currentVideo, item)
                _currentIndex.value = 0
                outcome = InsertOutcome.Inserted
            } else {
                val existingUpcomingIdx = (curIdx + 1 until curList.size)
                    .firstOrNull { curList[it].videoId == item.videoId }
                val insertPos = (curIdx + 1).coerceAtMost(curList.size)
                if (existingUpcomingIdx != null) {
                    val moved = curList.removeAt(existingUpcomingIdx)
                    val targetPos = (curIdx + 1).coerceAtMost(curList.size)
                    curList.add(targetPos, moved)
                } else {
                    curList.add(insertPos, item)
                }
                _queueItems.value = curList
                outcome = InsertOutcome.Inserted
            }
        }
        onQueueChanged?.invoke()
        return outcome
    }

    /**
     * Appends [item] to the end of the queue (seeding `[currentVideo, item]` if no queue
     * exists yet), or starts playing immediately if nothing is playing.
     */
    fun addToQueue(item: QueueItem, currentVideo: QueueItem?): InsertOutcome {
        val outcome: InsertOutcome
        synchronized(lock) {
            val curList = _queueItems.value.toMutableList()
            val curIdx = _currentIndex.value
            if (currentVideo == null || currentVideo.videoId.isBlank()) {
                _queueItems.value = listOf(item)
                _currentIndex.value = 0
                outcome = InsertOutcome.StartNow
            } else if (curList.isEmpty() || curIdx !in curList.indices) {
                _queueItems.value = listOf(currentVideo, item)
                _currentIndex.value = 0
                outcome = InsertOutcome.Inserted
            } else {
                curList.add(item)
                _queueItems.value = curList
                outcome = InsertOutcome.Inserted
            }
        }
        onQueueChanged?.invoke()
        return outcome
    }

    fun appendUpcoming(items: List<QueueItem>, currentVideo: QueueItem? = null) {
        if (items.isEmpty()) return
        synchronized(lock) {
            val base = _queueItems.value.toMutableList()
            val curIdx = _currentIndex.value
            if (base.isEmpty() && currentVideo != null && currentVideo.videoId.isNotBlank()) {
                base += currentVideo
                _currentIndex.value = 0
            } else if (curIdx !in base.indices && base.isNotEmpty()) {
                _currentIndex.value = 0
            }
            val existingIds = base.mapTo(HashSet()) { it.videoId }
            items.filter { it.videoId.isNotBlank() && existingIds.add(it.videoId) }.forEach { base.add(it) }
            _queueItems.value = base
        }
        onQueueChanged?.invoke()
    }

    fun seedList(items: List<QueueItem>, startIndex: Int) {
        if (items.isEmpty()) {
            clearQueue()
            return
        }
        synchronized(lock) {
            _queueItems.value = items
            _currentIndex.value = startIndex.coerceIn(0, items.lastIndex)
        }
        onQueueChanged?.invoke()
    }

    fun playAt(index: Int): QueueItem? {
        val picked = synchronized(lock) {
            val list = _queueItems.value
            if (index !in list.indices) null
            else {
                _currentIndex.value = index
                list[index]
            }
        }
        if (picked != null) onQueueChanged?.invoke()
        return picked
    }

    fun advanceNext(): QueueItem? {
        val next = synchronized(lock) {
            val list = _queueItems.value
            val idx = _currentIndex.value
            when {
                idx < 0 || list.isEmpty() -> null
                idx + 1 < list.size -> {
                    _currentIndex.value = idx + 1
                    list[idx + 1]
                }
                _repeatMode.value == RepeatMode.ALL && list.size > 1 -> {
                    _currentIndex.value = 0
                    list[0]
                }
                else -> null
            }
        }
        if (next != null) onQueueChanged?.invoke()
        return next
    }

    fun stepPrevious(): QueueItem? {
        val prev = synchronized(lock) {
            val list = _queueItems.value
            val idx = _currentIndex.value
            when {
                idx < 0 || list.isEmpty() -> null
                idx - 1 >= 0 && idx - 1 < list.size -> {
                    _currentIndex.value = idx - 1
                    list[idx - 1]
                }
                _repeatMode.value == RepeatMode.ALL && list.size > 1 -> {
                    _currentIndex.value = list.lastIndex
                    list.last()
                }
                else -> null
            }
        }
        if (prev != null) onQueueChanged?.invoke()
        return prev
    }

    /**
     * Removes the item at [index] cleanly without interrupting the currently playing video.
     */
    fun removeAt(index: Int) {
        synchronized(lock) {
            val list = _queueItems.value.toMutableList()
            if (index !in list.indices) return
            val curIdx = _currentIndex.value
            list.removeAt(index)
            if (list.isEmpty()) {
                _queueItems.value = emptyList()
                _currentIndex.value = -1
            } else {
                _queueItems.value = list
                _currentIndex.value = when {
                    index < curIdx -> (curIdx - 1).coerceAtLeast(0)
                    curIdx >= list.size -> list.lastIndex
                    else -> curIdx
                }
            }
        }
        onQueueChanged?.invoke()
    }

    fun insertAt(index: Int, item: QueueItem) {
        synchronized(lock) {
            val list = _queueItems.value.toMutableList()
            val curIdx = _currentIndex.value
            val targetIdx = index.coerceIn(0, list.size)
            list.add(targetIdx, item)
            _queueItems.value = list
            if (curIdx >= 0 && targetIdx <= curIdx) {
                _currentIndex.value = curIdx + 1
            }
        }
        onQueueChanged?.invoke()
    }

    fun moveToPlayNext(index: Int): Boolean {
        var moved = false
        synchronized(lock) {
            val list = _queueItems.value.toMutableList()
            val curIdx = _currentIndex.value
            if (index !in list.indices || curIdx < 0 || index == curIdx) return false
            val targetIdx = (curIdx + 1).coerceAtMost(list.lastIndex)
            if (index == targetIdx) return false
            val currentUid = list.getOrNull(curIdx)?.uid
            val item = list.removeAt(index)
            val insertIdx = if (index < targetIdx) targetIdx - 1 else targetIdx
            list.add(insertIdx.coerceIn(0, list.size), item)
            _queueItems.value = list
            if (currentUid != null) {
                val updatedCur = list.indexOfFirst { it.uid == currentUid }
                if (updatedCur >= 0) _currentIndex.value = updatedCur
            }
            moved = true
        }
        if (moved) onQueueChanged?.invoke()
        return moved
    }

    fun removeIndices(indices: Set<Int>): List<Pair<Int, QueueItem>> {
        val removedList: List<Pair<Int, QueueItem>>
        synchronized(lock) {
            val list = _queueItems.value
            val curIdx = _currentIndex.value
            val validIndices = indices.filter { it in list.indices && it != curIdx }.sorted()
            if (validIndices.isEmpty()) return emptyList()
            removedList = validIndices.map { it to list[it] }
            val removeSet = validIndices.toHashSet()
            val shiftBefore = validIndices.count { it < curIdx }
            val updated = list.filterIndexed { idx, _ -> idx !in removeSet }
            _queueItems.value = updated
            _currentIndex.value = if (updated.isEmpty()) -1 else (curIdx - shiftBefore).coerceIn(0, updated.lastIndex)
        }
        onQueueChanged?.invoke()
        return removedList
    }

    fun moveItem(fromIndex: Int, toIndex: Int) {
        synchronized(lock) {
            val list = _queueItems.value.toMutableList()
            if (fromIndex !in list.indices || toIndex !in list.indices || fromIndex == toIndex) return
            val curIdx = _currentIndex.value
            val currentUid = list.getOrNull(curIdx)?.uid
            val moved = list.removeAt(fromIndex)
            list.add(toIndex, moved)
            _queueItems.value = list
            if (currentUid != null) {
                val updatedCur = list.indexOfFirst { it.uid == currentUid }
                if (updatedCur >= 0) _currentIndex.value = updatedCur
            }
        }
        onQueueChanged?.invoke()
    }

    fun updateCurrentMetadata(video: VideoItem) {
        synchronized(lock) {
            val list = _queueItems.value.toMutableList()
            val idx = _currentIndex.value
            val cur = list.getOrNull(idx) ?: return
            if (cur.videoId != video.id) return
            val refreshed = video.toQueueItem().copy(uid = cur.uid)
            if (refreshed != cur) {
                list[idx] = refreshed
                _queueItems.value = list
            }
        }
    }

    fun clearQueue() {
        val hadAny = synchronized(lock) {
            val nonEmpty = _queueItems.value.isNotEmpty() || _currentIndex.value != -1 || _shuffleEnabled.value
            _queueItems.value = emptyList()
            _currentIndex.value = -1
            _shuffleEnabled.value = false
            nonEmpty
        }
        if (hadAny) onQueueChanged?.invoke()
    }
}
