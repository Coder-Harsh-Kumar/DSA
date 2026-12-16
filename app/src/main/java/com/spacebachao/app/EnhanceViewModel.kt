package com.spacebachao.app

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.spacebachao.app.engine.Enhancer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** AI Enhance screen: one photo at a time. */
data class EnhanceUi(
    val open: Boolean = false,
    val source: Uri? = null,
    val stage: Enhancer.Stage? = null,
    val progress: Float = 0f,
    val output: Enhancer.Output? = null,
    val error: String? = null,
    val saving: Boolean = false,
    val savedUri: Uri? = null,
)

class EnhanceViewModel(app: Application) : AndroidViewModel(app) {

    private val _state = MutableStateFlow(EnhanceUi())
    val state: StateFlow<EnhanceUi> = _state

    private var job: Job? = null

    /** The model is inside the app (it can be missing in builds made without it). */
    val aiAvailable: Boolean = Enhancer.aiAvailable(app)

    fun start(uri: Uri) {
        job?.cancel()
        _state.value = EnhanceUi(open = true, source = uri, stage = Enhancer.Stage.READING)
        job = viewModelScope.launch {
            try {
                val out = Enhancer.enhance(getApplication<Application>(), uri) { stage, fraction ->
                    _state.update { it.copy(stage = stage, progress = fraction) }
                }
                _state.update { it.copy(stage = null, output = out) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: OutOfMemoryError) {
                _state.update { it.copy(stage = null, error = "This photo is too big for this phone's memory.") }
            } catch (e: Throwable) {
                _state.update { it.copy(stage = null, error = "This photo couldn't be enhanced. Try another one.") }
            }
        }
    }

    fun save() {
        val out = _state.value.output ?: return
        if (_state.value.saving || _state.value.savedUri != null) return
        _state.update { it.copy(saving = true) }
        viewModelScope.launch {
            val uri = runCatching { Enhancer.saveToGallery(getApplication<Application>(), out) }.getOrNull()
            _state.update {
                it.copy(
                    saving = false,
                    savedUri = uri,
                    error = if (uri == null) "The photo couldn't be saved. Is the phone full?" else null,
                )
            }
        }
    }

    fun close() {
        job?.cancel()
        _state.value.output?.file?.delete()
        _state.value = EnhanceUi()
    }

    override fun onCleared() {
        job?.cancel()
    }
}
