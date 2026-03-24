package com.example.blemeshemergency

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import org.json.JSONObject
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import kotlin.math.roundToInt

class WeatherAlertWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    companion object {
        private const val CHANNEL_ID = "arcnet_disaster_alerts"
        private const val NOTIFICATION_ID = 2001

        private const val EXTRA_LAUNCH_BT_PROMPT = "launch_bt_prompt"


        private const val OPEN_WEATHER_API_KEY = "//API_key"
    }

    override suspend fun doWork(): Result {
        val ctx = applicationContext

        // Need location permission to know where to check weather
        val hasLocationPerm = ContextCompat.checkSelfPermission(
            ctx,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        if (!hasLocationPerm) return Result.success()

        val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val providers = lm.getProviders(true)

        var best: Location? = null
        for (p in providers) {
            val loc = lm.getLastKnownLocation(p) ?: continue
            if (best == null || loc.accuracy < best!!.accuracy) best = loc
        }

        val loc = best ?: return Result.success()

        val lat = loc.latitude
        val lon = loc.longitude

        // Call OpenWeatherMap current weather API
        val urlStr =
            "https://api.openweathermap.org/data/2.5/weather?lat=$lat&lon=$lon&appid=$OPEN_WEATHER_API_KEY&units=metric"

        val conn = (URL(urlStr).openConnection() as HttpsURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8000
            readTimeout = 8000
        }

        val code = conn.responseCode
        if (code != 200) {
            conn.disconnect()
            return Result.retry()
        }

        val body = conn.inputStream.bufferedReader().use { it.readText() }
        conn.disconnect()

        val json = JSONObject(body)
        val weatherArray = json.optJSONArray("weather") ?: return Result.success()
        if (weatherArray.length() == 0) return Result.success()

        val weatherObj = weatherArray.getJSONObject(0)
        val weatherId = weatherObj.optInt("id")
        val description = weatherObj.optString("description", "severe weather")

        // Very simple “disaster-ish” rule based on weather codes
        val isDisaster = when (weatherId / 100) {
            2 -> true  // thunderstorm
            3 -> true  // drizzle
            5 -> true  // rain
            6 -> true  // snow
            7 -> true  // fog/dust/etc
            else -> false
        }

        if (!isDisaster) return Result.success()

        val main = json.optJSONObject("main")
        val temp = main?.optDouble("temp", Double.NaN)
        val tempPart = if (temp != null && !temp.isNaN()) {
            "Temp: ${temp.roundToInt()}°C. "
        } else ""

        val niceDesc = description.replaceFirstChar {
            if (it.isLowerCase()) it.titlecase() else it.toString()
        }

        val message =
            "Possible hazardous weather: $niceDesc. ${tempPart}Please stay alert and enable Bluetooth to receive local mesh updates."

        showNotification(ctx, message)

        return Result.success()
    }

    private fun showNotification(ctx: Context, message: String) {
        val mgr = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            if (mgr.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "ARCNET Disaster Alerts",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Alerts for potentially hazardous weather conditions"
                }
                mgr.createNotificationChannel(channel)
            }
        }

        val intent = Intent(ctx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_LAUNCH_BT_PROMPT, true)
        }

        val flags =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            else
                PendingIntent.FLAG_UPDATE_CURRENT

        val pendingIntent = PendingIntent.getActivity(
            ctx,
            3001,
            intent,
            flags
        )

        val notif = NotificationCompat.Builder(ctx, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Weather Alert")
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        mgr.notify(NOTIFICATION_ID, notif)
    }
}
