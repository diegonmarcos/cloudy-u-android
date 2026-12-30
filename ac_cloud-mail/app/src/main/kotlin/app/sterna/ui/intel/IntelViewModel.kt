package app.sterna.ui.intel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.sterna.container
import app.sterna.intel.Budgets
import app.sterna.intel.Cap
import app.sterna.intel.GraphStats
import app.sterna.intel.IntelFolder
import app.sterna.intel.IntelJson
import app.sterna.intel.IntelRepository
import app.sterna.intel.IntelRepository.Result
import app.sterna.intel.IntelStatus
import app.sterna.intel.KeyHeld
import app.sterna.intel.Usage
import com.diegonmarcos.superapp.decisions.link.DecisionsLink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One loaded value of a page: not asked yet, loading, the value, or why it failed. */
sealed class Load<out T> {
    object Idle : Load<Nothing>()
    object Loading : Load<Nothing>()
    data class Ok<T>(val value: T) : Load<T>()
    data class Failed(val type: String, val message: String) : Load<Nothing>()
}

data class IntelUi(
    val status: Load<IntelStatus> = Load.Idle,
    val taxonomy: Load<List<IntelFolder>> = Load.Idle,
    val graph: Load<GraphStats> = Load.Idle,
    val usageByService: Load<Usage> = Load.Idle,
    val usageByServiceModel: Load<Usage> = Load.Idle,
    val usageByModel: Load<Usage> = Load.Idle,
    val budgets: Load<Budgets> = Load.Idle,
    val engineKey: Load<KeyHeld?> = Load.Idle,
    val gatewayKey: Load<KeyHeld?> = Load.Idle,
    /** The last budget write's outcome, shown under the caps (null = none yet). */
    val budgetNote: String? = null,
)

/**
 * #2214 M9-M11 the Intelligence pages' state. Each page loads what it draws when it is opened ([open]); nothing is polled.
 * Switches are read-only here (build.json plus a deploy changes them); the only writes are a budget cap ([setCap]) and Refile
 * (RefileSheet), both on the public origin with the fleet bearer.
 */
class IntelViewModel(app: Application) : AndroidViewModel(app) {
    private val repo: IntelRepository = app.container.intel
    private val _state = MutableStateFlow(IntelUi())
    val state: StateFlow<IntelUi> = _state.asStateFlow()

    fun open(page: String) {
        when (page) {
            IntelPages.FOLDER_DESIGN -> { load({ it.status }, { s, v -> s.copy(status = v) }) { repo.status() }; load({ it.taxonomy }, { s, v -> s.copy(taxonomy = v) }) { repo.taxonomy() } }
            IntelPages.MODELS, IntelPages.SEMANTIC -> load({ it.status }, { s, v -> s.copy(status = v) }) { repo.status() }
            IntelPages.GRAPH -> { load({ it.status }, { s, v -> s.copy(status = v) }) { repo.status() }; load({ it.graph }, { s, v -> s.copy(graph = v) }) { repo.graphStats() } }
            IntelPages.FOLDER_COSTS, IntelPages.SEARCH_COSTS -> load({ it.usageByServiceModel }, { s, v -> s.copy(usageByServiceModel = v) }) { repo.usage("service_model") }
            IntelPages.OR_TOKEN -> { loadEngineKey(); load({ it.gatewayKey }, { s, v -> s.copy(gatewayKey = v) }) { repo.gatewayKey().mapOk { IntelJson.gatewayKey(it) } } }
            IntelPages.OR_BUDGETS -> load({ it.budgets }, { s, v -> s.copy(budgets = v) }) { repo.budgets() }
            IntelPages.OR_SPEND -> {
                load({ it.usageByService }, { s, v -> s.copy(usageByService = v) }) { repo.usage("service") }
                load({ it.usageByModel }, { s, v -> s.copy(usageByModel = v) }) { repo.usage("model") }
            }
        }
    }

    /** Re-read [page] even when it is already loaded. */
    fun refresh(page: String) {
        _state.update { IntelUi(budgetNote = it.budgetNote) }
        open(page)
    }

    fun setCap(kind: String, scope: String, cap: Cap) {
        viewModelScope.launch {
            when (val r = repo.setBudget(kind, scope, cap)) {
                is Result.Ok -> _state.update { it.copy(budgets = Load.Ok(r.value), budgetNote = "saved: $scope") }
                is Result.Failed -> _state.update { it.copy(budgetNote = "not saved: ${r.type} ${r.message}".trim()) }
            }
        }
    }

    private fun loadEngineKey() {
        if (_state.value.engineKey is Load.Ok || _state.value.engineKey is Load.Loading) return
        _state.update { it.copy(engineKey = Load.Loading) }
        viewModelScope.launch {
            val k = withContext(Dispatchers.IO) { runCatching { IntelJson.engineKey(IntelJson.parse(DecisionsLink.keys(getApplication()).toString())) }.getOrNull() }
            _state.update { it.copy(engineKey = Load.Ok(k)) }
        }
    }

    private fun <T> load(get: (IntelUi) -> Load<T>, set: (IntelUi, Load<T>) -> IntelUi, fetch: suspend () -> Result<T>) {
        val cur = get(_state.value)
        if (cur is Load.Ok || cur is Load.Loading) return
        _state.update { set(it, Load.Loading) }
        viewModelScope.launch {
            val v: Load<T> = when (val r = fetch()) {
                is Result.Ok -> Load.Ok(r.value)
                is Result.Failed -> Load.Failed(r.type, r.message)
            }
            _state.update { set(it, v) }
        }
    }

    private inline fun <A, B> Result<A>.mapOk(f: (A) -> B): Result<B> = when (this) {
        is Result.Ok -> Result.Ok(f(value), via)
        is Result.Failed -> this
    }
}
