package io.github.koyatofu.astr.body.place

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Address
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import android.os.SystemClock
import android.util.Log
import androidx.core.location.LocationManagerCompat
import io.github.koyatofu.astr.mind.PlaceAccess
import java.io.IOException
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.nanoseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** スマホが今どこにいるか。聞かれたときに 1 回だけ見て、残さない。 */
class Whereabouts(
    private val context: Context,
    private val io: CoroutineDispatcher = Dispatchers.IO
) {
    private val manager = context.getSystemService(LocationManager::class.java)

    fun access(): PlaceAccess = when {
        allowed(Manifest.permission.ACCESS_FINE_LOCATION) -> PlaceAccess.EXACT
        allowed(Manifest.permission.ACCESS_COARSE_LOCATION) -> PlaceAccess.ROUGH
        else -> PlaceAccess.NONE
    }

    private fun allowed(permission: String) =
        context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    /** 今いる所。[exact] なら、使える中でいちばん細かく見る。分からなければ null。 */
    suspend fun here(exact: Boolean): Location? {
        val providers = providers(exact && access() == PlaceAccess.EXACT)
        return lastSeen(providers)?.takeIf { it.age() < FRESH }
            ?: withTimeoutOrNull(LOOK_LIMIT) { look(providers) }
            ?: lastSeen(providers)?.takeIf { it.age() < STALE }
    }

    private fun providers(exact: Boolean): List<String> {
        val wanted = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) add(LocationManager.FUSED_PROVIDER)
            add(LocationManager.NETWORK_PROVIDER)
            if (exact) add(LocationManager.GPS_PROVIDER)
        }
        return wanted.filter { it in manager.allProviders && manager.isProviderEnabled(it) }
    }

    private fun lastSeen(providers: List<String>): Location? = try {
        providers.mapNotNull(manager::getLastKnownLocation)
            .maxByOrNull { it.elapsedRealtimeNanos }
    } catch (e: SecurityException) {
        Log.w("Whereabouts", "場所を使う許可がない", e)
        null
    }

    private fun Location.age() =
        (SystemClock.elapsedRealtimeNanos() - elapsedRealtimeNanos).nanoseconds

    /** 全部の見方で同時に見て、いちばん早く分かったものを使う。 */
    private suspend fun look(providers: List<String>): Location? {
        val found = CompletableDeferred<Location?>()
        val cancel = CancellationSignal()
        var left = providers.size
        if (left == 0) return null
        try {
            providers.forEach { provider ->
                LocationManagerCompat.getCurrentLocation(
                    manager,
                    provider,
                    cancel,
                    context.mainExecutor
                ) { location: Location? ->
                    left--
                    if (location != null || left == 0) found.complete(location)
                }
            }
            return found.await()
        } catch (e: SecurityException) {
            Log.w("Whereabouts", "場所を使う許可がない", e)
            return null
        } finally {
            cancel.cancel()
        }
    }

    /** [place] の都道府県と市区町村の名前。スマホの地図の係に聞く。分からなければ null。 */
    suspend fun areaName(place: Location): String? {
        if (!Geocoder.isPresent()) return null
        val found = withTimeoutOrNull(NAME_LIMIT) { addressOf(place) } ?: return null
        val city = found.locality ?: found.subAdminArea
        return listOfNotNull(found.adminArea, city).distinct().joinToString("").ifEmpty { null }
    }

    private suspend fun addressOf(place: Location): Address? {
        val geocoder = Geocoder(context, Locale.JAPAN)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return suspendCancellableCoroutine { waiting ->
                geocoder.getFromLocation(
                    place.latitude,
                    place.longitude,
                    1,
                    object : Geocoder.GeocodeListener {
                        override fun onGeocode(addresses: MutableList<Address>) =
                            waiting.resume(addresses.firstOrNull())

                        override fun onError(errorMessage: String?) = waiting.resume(null)
                    }
                )
            }
        }
        return withContext(io) {
            try {
                // 待たせる形は非推奨だが、Android 12 までは代わりがない
                @Suppress("DEPRECATION")
                geocoder.getFromLocation(place.latitude, place.longitude, 1)?.firstOrNull()
            } catch (e: IOException) {
                Log.w("Whereabouts", "地域の名前が分からない", e)
                null
            }
        }
    }

    private companion object {
        val FRESH = 1.minutes
        val STALE = 15.minutes
        val LOOK_LIMIT = 10.seconds
        val NAME_LIMIT = 6.seconds
    }
}
