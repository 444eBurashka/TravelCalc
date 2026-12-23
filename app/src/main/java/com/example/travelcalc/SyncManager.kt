package com.example.travelcalc

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import com.example.travelcalc.domain.Trip
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import java.security.KeyStore
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import javax.crypto.*
import javax.crypto.spec.GCMParameterSpec

private fun AtomicFile.replace(bytes: ByteArray) {
    val stream = startWrite()
    try {
        stream.write(bytes)
        finishWrite(stream)
    } catch (e: Exception) {
        failWrite(stream)
        throw e
    }
}

private class TokenStore(context: Context) {
    private val file = AtomicFile(context.noBackupFilesDir.resolve("github.key"))
    private val alias = "TravelCalc.GitHub"
    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        return store.getKey(alias, null) as? SecretKey ?: KeyGenerator
            .getInstance("AES", "AndroidKeyStore").apply {
                init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or
                    KeyProperties.PURPOSE_DECRYPT).setBlockModes("GCM")
                    .setEncryptionPaddings("NoPadding").build())
            }.generateKey()
    }

    fun save(token: String) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        file.replace(cipher.iv + cipher.doFinal(token.toByteArray()))
    }

    fun read(): String? {
        if (!file.baseFile.exists()) return null
        val bytes = file.readFully()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, 12))
        return String(cipher.doFinal(bytes, 12, bytes.size - 12), Charsets.UTF_8)
    }

    fun clear() = file.delete()
}

internal class SyncManager(context: Context, scope: CoroutineScope) {
    private val vault = TokenStore(context)
    private val journal = AtomicFile(context.noBackupFilesDir.resolve("shared-trips.json"))
    private val prefs = context.getSharedPreferences("github-sync", Context.MODE_PRIVATE)
    val auto = MutableStateFlow(prefs.getBoolean("auto", true))
    val connected = MutableStateFlow(false)
    val status = MutableStateFlow("Только на устройстве")
    private val requests = Channel<Unit>(Channel.CONFLATED)
    private val worker = scope
    private var client: GitHubSync? = null
    private var active: Job? = null
    private var configuration: Job? = null
    private var generation = 0

    fun start(repository: TripsRepository) {
        worker.launch {
            val initial = generation
            try {
                val value = withContext(Dispatchers.IO) { vault.read() }
                if (initial == generation && value != null) enable(value, auto.value)
            } catch (_: Exception) {
                status.value = "Введите токен заново"
            }
        }
        worker.launch {
            for (request in requests) {
                val api = client ?: continue
                active = launch {
                    status.value = "Синхронизация…"
                    try {
                        withContext(Dispatchers.IO) {
                            val snapshot = repository.snapshot()
                            val result = api.exchange(snapshot)
                            repository.applyRemote(snapshot, result)
                        }
                        status.value = "Обновлено в " + LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm"))
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        status.value = (e as? SyncIssue)?.reason ?: "Сбой синхронизации. Данные на устройстве сохранены"
                    }
                }
                active?.join()
            }
        }
    }

    fun configure(token: String?) {
        generation++
        val version = generation
        active?.cancel()
        connected.value = false
        client = null
        val previous = configuration
        status.value = "Сохранение настроек…"
        configuration = worker.launch {
            previous?.join()
            try {
                withContext(Dispatchers.IO) {
                    if (token == null) vault.clear() else vault.save(token)
                }
                if (generation != version) return@launch
                if (token == null) status.value = "Только на устройстве" else enable(token, true)
            } catch (_: Exception) {
                if (generation == version) status.value = "Не удалось изменить ключ доступа"
            }
        }
    }

    private fun enable(token: String, refresh: Boolean) {
        client = GitHubSync(token)
        connected.value = true
        if (refresh) request() else status.value = "Ручной режим"
    }

    suspend fun tokenForQr() = withContext(Dispatchers.IO) { vault.read() }
    fun request() { requests.trySend(Unit) }
    fun automatic() { if (auto.value) request() }
    fun toggle(value: Boolean) {
        auto.value = value
        prefs.edit().putBoolean("auto", value).apply()
        automatic()
    }

    // Вызывается под блокировкой репозитория. Room остаётся источником локальных правок.
    fun current(trips: List<Trip>): SharedTrips {
        val prior = if (journal.baseFile.exists()) SharedTrips.parse(String(journal.readFully(), Charsets.UTF_8))
            else SharedTrips()
        return if (prior.trips == trips) prior else prior.edit(trips, System.currentTimeMillis()).also(::record)
    }

    fun record(value: SharedTrips) = journal.replace(value.json().toByteArray())
}
