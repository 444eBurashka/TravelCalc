package com.example.travelcalc

import android.app.Application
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
        app.getSharedPreferences("travelcalc", Context.MODE_PRIVATE),
        app.getSharedPreferences("appearance", Context.MODE_PRIVATE),
    )
    private val service = TripsService(storage, app.contentResolver, Dispatchers.IO)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val controller = TripsController(scope, service::execute)
}

internal class TripsService(
    private val store: TripStore,
    private val resolver: ContentResolver,
    private val io: CoroutineDispatcher,
) {
    suspend fun execute(command: TripCommand): TripAction = withContext(io) {
        try {
            when (command) {
                is TripCommand.Read -> TripAction.Loaded(command.generation, store.load(), store.appearance())
                is TripCommand.Write -> {
                    store.save(command.trips, command.appearance)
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
