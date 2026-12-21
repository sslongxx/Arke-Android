package com.arke.android.ui.trash

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.arke.android.core.storage.StorageRepository
import com.arke.android.core.storage.TrashItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class TrashUiState(
    val items: List<TrashItem> = emptyList(),
    val loading: Boolean = true,
    val busy: String? = null,
    val message: String? = null,
)

class TrashViewModel(application: Application) : AndroidViewModel(application) {

    private val repo = StorageRepository(application.applicationContext)
    private val _state = MutableStateFlow(TrashUiState())
    val state: StateFlow<TrashUiState> = _state.asStateFlow()

    init {
        load()
    }

    fun load() {
        _state.update { it.copy(loading = true) }
        viewModelScope.launch {
            runCatching { withContext(Dispatchers.IO) { repo.listTrash() } }
                .onSuccess { items ->
                    _state.update { it.copy(items = items, loading = false) }
                }
                .onFailure { err ->
                    _state.update {
                        it.copy(items = emptyList(), loading = false, message = "读取回收站失败：${err.message ?: "未知错误"}")
                    }
                }
        }
    }

    fun restore(item: TrashItem) {
        runBusy("正在还原「${item.name}」") {
            val ok = repo.restoreTrash(item)
            if (!ok) throw IllegalStateException("原位置已不存在或无法写入，未能还原")
            "已还原「${item.name}」"
        }
    }

    fun deleteForever(item: TrashItem) {
        runBusy("正在永久删除「${item.name}」") {
            repo.deleteTrashForever(item.id)
            "已永久删除「${item.name}」"
        }
    }

    fun clearAll() {
        runBusy("正在清空回收站") {
            repo.clearTrash()
            "回收站已清空"
        }
    }

    fun consumeMessage() {
        _state.update { it.copy(message = null) }
    }

    private fun runBusy(title: String, block: suspend () -> String) {
        viewModelScope.launch {
            _state.update { it.copy(busy = title, message = null) }
            try {
                val done = block()
                _state.update { it.copy(busy = null, message = done) }
            } catch (c: CancellationException) {
                _state.update { it.copy(busy = null) }
                throw c
            } catch (t: Throwable) {
                _state.update { it.copy(busy = null, message = t.message ?: "操作失败") }
            } finally {
                load()
            }
        }
    }
}
