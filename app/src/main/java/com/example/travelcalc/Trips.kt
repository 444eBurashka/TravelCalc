package com.example.travelcalc

import com.example.travelcalc.domain.Trip
import com.example.travelcalc.domain.TripId
import com.example.travelcalc.importer.ImportPreview
import com.example.travelcalc.ui.Appearance
import java.util.Currency

/*
 * Главный экран получает TripsState и отправляет TripAction через переданный callback.
 * reduceTrips получает состояние и действие, возвращает состояние и команду без ввода-вывода.
 * TripsController связывает редьюсер с TripsService и публикует состояние для Compose.
 * TripsService получает команду, обращается к хранилищу или файлу и возвращает действие.
 * AppGraph создаёт компоненты и передаёт зависимости через конструкторы.
 */
internal data class TripDraft(val name: String = "", val code: String = "RUB") {
    val currency: Currency? get() = runCatching { Currency.getInstance(code.trim()) }
        .getOrNull()?.takeIf { it.defaultFractionDigits >= 0 }
}

internal data class ImportState(
    val uri: String,
    val year: String,
    val title: String = "",
    val preview: ImportPreview? = null,
    val busy: Boolean = true,
)

internal data class TripsState(
    val trips: List<Trip> = emptyList(),
    val selected: TripId? = null,
    val archive: Boolean = false,
    val draft: TripDraft? = null,
    val appearance: Appearance = Appearance(),
    val choosingAppearance: Boolean = false,
    val importing: ImportState? = null,
    val generation: Long = 0,
    val importGeneration: Long = 0,
    val loading: Boolean = false,
    val ready: Boolean = false,
    val error: String? = null,
    val revision: Long = 0,
    val dirty: Boolean = false,
    val saveFailed: Boolean = false,
)

internal sealed interface TripAction {
    data class CacheChanged(val trips: List<Trip>) : TripAction
    data object Load : TripAction
    data class Loaded(val generation: Long, val trips: List<Trip>, val appearance: Appearance) : TripAction
    data class LoadFailed(val generation: Long) : TripAction
    data class ArchiveTab(val archived: Boolean) : TripAction
    data class Open(val id: TripId?) : TripAction
    data class ToggleArchive(val id: TripId) : TripAction
    data class EditDraft(val draft: TripDraft?) : TripAction
    data class Create(val id: TripId) : TripAction
    data class Update(val trip: Trip) : TripAction
    data class ShowAppearance(val visible: Boolean) : TripAction
    data class Customize(val appearance: Appearance) : TripAction
    data class ReadBook(val uri: String, val year: Int) : TripAction
    data class BookReady(val generation: Long, val preview: ImportPreview) : TripAction
    data class BookFailed(val generation: Long, val message: String) : TripAction
    data class ImportTitle(val title: String) : TripAction
    data class ImportYear(val year: String) : TripAction
    data object CancelImport : TripAction
    data object ConfirmImport : TripAction
    data object DismissError : TripAction
    data object RetrySave : TripAction
    data class Saved(val revision: Long) : TripAction
    data class SaveFailed(val revision: Long) : TripAction
}

internal sealed interface TripCommand {
    data class Read(val generation: Long) : TripCommand
    data class Write(val revision: Long, val trips: List<Trip>, val appearance: Appearance) : TripCommand
    data class Preview(val generation: Long, val uri: String, val year: Int) : TripCommand
}

internal data class Transition(val state: TripsState, val command: TripCommand? = null)

private fun TripsState.persist(): Transition {
    val next = copy(revision = revision + 1, generation = generation + 1,
        dirty = true, saveFailed = false, loading = false)
    return Transition(next, TripCommand.Write(next.revision, next.trips, next.appearance))
}

private fun TripsState.add(trip: Trip): Transition {
    if (trips.any { it.id == trip.id }) return Transition(this)
    return copy(trips = trips + trip, selected = trip.id, archive = false, draft = null, importing = null).persist()
}

internal fun reduceTrips(state: TripsState, action: TripAction): Transition {
    val unchanged = Transition(state)
    val book = state.importing
    return when (action) {
        is TripAction.CacheChanged -> {
            if (state.dirty || !state.ready || state.loading) return unchanged
            val selected = state.selected?.takeIf { id -> action.trips.any { it.id == id } }
            Transition(state.copy(trips = action.trips, selected = selected))
        }
        TripAction.Load -> {
            if (state.dirty || book != null) return unchanged
            val next = state.copy(generation = state.generation + 1, loading = true, error = null)
            Transition(next, TripCommand.Read(next.generation))
        }
        is TripAction.Loaded -> {
            if (!state.loading || action.generation != state.generation) return unchanged
            Transition(state.copy(trips = action.trips, appearance = action.appearance, ready = true,
                selected = state.selected?.takeIf { id -> action.trips.any { it.id == id } }, loading = false))
        }
        is TripAction.LoadFailed -> {
            if (!state.loading || action.generation != state.generation) return unchanged
            Transition(state.copy(loading = false, error = "Не удалось загрузить поездки."))
        }
        is TripAction.ArchiveTab -> Transition(state.copy(archive = action.archived))
        is TripAction.Open -> Transition(state.copy(selected = action.id))
        is TripAction.EditDraft -> Transition(state.copy(draft = action.draft))
        is TripAction.Create -> {
            val draft = state.draft ?: return unchanged
            val currency = draft.currency ?: return unchanged
            if (draft.name.isBlank() || !state.ready) return unchanged
            state.add(Trip(action.id, draft.name.trim(), emptyList(), currency))
        }
        is TripAction.ToggleArchive -> {
            if (state.trips.none { it.id == action.id }) return unchanged
            state.copy(trips = state.trips.map { if (it.id == action.id) it.copy(archived = !it.archived) else it }).persist()
        }
        is TripAction.Update -> {
            if (state.selected != action.trip.id) return unchanged
            state.copy(trips = state.trips.map { if (it.id == action.trip.id) action.trip else it }).persist()
        }
        is TripAction.ShowAppearance -> Transition(state.copy(choosingAppearance = action.visible))
        is TripAction.Customize -> state.copy(appearance = action.appearance).persist()
        is TripAction.ReadBook -> {
            if (!state.ready || action.year !in 1900..9999) return unchanged
            val request = book?.takeIf { it.uri == action.uri }?.copy(busy = true, year = action.year.toString())
                ?: ImportState(action.uri, action.year.toString())
            val next = state.copy(importing = request, importGeneration = state.importGeneration + 1, error = null)
            Transition(next, TripCommand.Preview(next.importGeneration, action.uri, action.year))
        }
        is TripAction.BookReady -> {
            if (book == null || action.generation != state.importGeneration) return unchanged
            Transition(state.copy(importing = book.copy(preview = action.preview, busy = false,
                title = book.title.ifBlank { action.preview.trip.name })))
        }
        is TripAction.BookFailed -> {
            if (book == null || action.generation != state.importGeneration) return unchanged
            Transition(state.copy(importing = book.takeIf { it.preview != null }?.copy(busy = false), error = action.message))
        }
        is TripAction.ImportTitle -> Transition(state.copy(importing = book?.copy(title = action.title)))
        is TripAction.ImportYear -> Transition(state.copy(importing = book?.copy(year = action.year.filter(Char::isDigit).take(4))))
        TripAction.CancelImport -> Transition(state.copy(importing = null))
        TripAction.ConfirmImport -> {
            val preview = book?.preview ?: return unchanged
            if (book.busy || book.year.toIntOrNull() != preview.year || book.title.isBlank()) return unchanged
            state.add(preview.trip.copy(name = book.title.trim()))
        }
        TripAction.DismissError -> Transition(state.copy(error = null))
        TripAction.RetrySave -> if (state.saveFailed) state.persist() else unchanged
        is TripAction.Saved -> if (state.revision == action.revision) Transition(state.copy(dirty = false, saveFailed = false)) else unchanged
        is TripAction.SaveFailed -> if (state.revision == action.revision) Transition(state.copy(saveFailed = true)) else unchanged
    }
}
