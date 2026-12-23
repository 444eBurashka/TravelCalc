package com.example.travelcalc

import android.app.Application
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import com.example.travelcalc.importer.ExcelWorkbook
import com.example.travelcalc.importer.importTrip
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import timber.log.Timber

internal class AppGraph(app: Application) {
    private val storage = TripStore(
        TravelDatabase.open(app),
        app.getSharedPreferences("travelcalc", Context.MODE_PRIVATE),
        app.getSharedPreferences("appearance", Context.MODE_PRIVATE),
    )
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val sync = SyncManager(app, scope)
    private val repository = TripsRepository(storage, null, scope, sync).also(sync::start)
    private val service = TripsService(repository, app.contentResolver, Dispatchers.IO)
    private val controller = TripsController(scope, service::execute)
    val factory = viewModelFactory {
        initializer { TripsViewModel(controller, repository) }
    }
}

internal class TripsViewModel(
    private val controller: TripsController,
    repository: TripsRepository,
) : ViewModel() {
    val state: StateFlow<TripsState> = controller.state
    val events = repository.events

    init {
        viewModelScope.launch {
            repository.trips.collect { dispatch(TripAction.CacheChanged(it)) }
        }
    }

    fun dispatch(action: TripAction) = controller.dispatch(action)
}

internal class TripsService(
    private val repository: TripsRepository,
    private val resolver: ContentResolver,
    private val io: CoroutineDispatcher,
) {
    suspend fun execute(command: TripCommand): TripAction = withContext(io) {
        try {
            when (command) {
                is TripCommand.Read -> TripAction.Loaded(command.generation, repository.load(), repository.appearance())
                is TripCommand.Write -> {
                    repository.saveAll(command.trips, command.appearance)
                    TripAction.Saved(command.revision)
                }
                is TripCommand.Preview -> {
                    val book = resolver.openInputStream(Uri.parse(command.uri))?.use { ExcelWorkbook(it) }
                        ?: error("Файл недоступен.")
                    TripAction.BookReady(command.generation, importTrip(book, command.year))
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            Timber.tag("TravelCalc").e("Trip service failed: %s", failure.javaClass.simpleName)
            when (command) {
                is TripCommand.Read -> TripAction.LoadFailed(command.generation)
                is TripCommand.Write -> TripAction.SaveFailed(command.revision)
                is TripCommand.Preview -> TripAction.BookFailed(command.generation,
                    (failure as? IllegalStateException)?.message ?: "Проверьте файл .xlsx и формат таблицы «План-факт».")
            }
        }
    }
}

internal class TripsController(
    private val scope: CoroutineScope,
    private val execute: suspend (TripCommand) -> TripAction,
) {
    private val current = MutableStateFlow(TripsState())
    val state = current.asStateFlow()

    // Каждая запись содержит полный снимок. Сохраняем их последовательно, оставляя в очереди самый свежий.
    private val writes = Channel<TripCommand.Write>(Channel.CONFLATED)

    init {
        scope.launch {
            for (write in writes) dispatch(execute(write))
        }
        dispatch(TripAction.Load)
    }

    fun dispatch(action: TripAction) {
        val transition = reduceTrips(current.value, action)
        current.value = transition.state
        when (val command = transition.command) {
            null -> Unit
            is TripCommand.Write -> writes.trySend(command)
            is TripCommand.Read, is TripCommand.Preview -> scope.launch { dispatch(execute(command)) }
        }
    }
}
